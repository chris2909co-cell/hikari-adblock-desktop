package com.codegeasse1.hikariadblock.desktop.engine

import com.codegeasse1.hikariadblock.desktop.model.BlockReason
import com.codegeasse1.hikariadblock.desktop.model.DnsLogEntry
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * High-performance local HTTP & HTTPS (CONNECT) filtering proxy for Windows.
 *
 * Works **without Administrator/root privileges**:
 * - Listens on `127.0.0.1:18080` (or next available local port).
 * - For HTTPS `CONNECT host:443` requests, inspects only the target hostname (never breaks TLS
 *   or installs root certificates). If blocked, returns `403 Forbidden` immediately; if allowed,
 *   opens a direct tunnel and relays encrypted bytes at full speed.
 * - For plain HTTP requests, inspects the target host and either returns `403 Forbidden` or
 *   forwards the request transparently.
 * - Supports SafeSearch & YouTube Restricted Mode host redirection without restarting.
 */
class LocalHttpProxyServer(
    private val filterEngine: DesktopFilterEngine,
    private val onRequestProcessed: (DnsLogEntry) -> Unit
) {
    data class RuntimeConfig(
        val safeSearchEnabled: Boolean = false,
        val youtubeRestrictedMode: Boolean = false,
        val recordLogs: Boolean = true
    )

    @Volatile
    var runtimeConfig: RuntimeConfig = RuntimeConfig()

    private val running = AtomicBoolean(false)
    private val logIdGen = AtomicLong(100_000L)

    private var serverSocket: ServerSocket? = null
    private var executor: ExecutorService? = null

    @Volatile
    var boundAddress: String = "127.0.0.1"
        private set

    @Volatile
    var boundPort: Int = DEFAULT_PORT
        private set

    val isRunning: Boolean
        get() = running.get()

    fun start(address: String = "127.0.0.1", preferredPort: Int = DEFAULT_PORT): Result<Int> {
        if (running.get()) return Result.success(boundPort)

        return try {
            val host = InetAddress.getByName(address)
            val srv = bindWithFallback(host, preferredPort)
            val pool = Executors.newCachedThreadPool { r ->
                Thread(r, "hikari-proxy-worker").apply { isDaemon = true }
            }

            serverSocket = srv
            executor = pool
            boundAddress = address
            boundPort = srv.localPort
            running.set(true)

            pool.execute { acceptLoop(srv, pool) }
            Result.success(srv.localPort)
        } catch (e: Exception) {
            stop()
            Result.failure(e)
        }
    }

    fun stop() {
        running.set(false)
        try { serverSocket?.close() } catch (_: Exception) {}
        serverSocket = null
        try { executor?.shutdownNow() } catch (_: Exception) {}
        executor = null
    }

    private fun bindWithFallback(host: InetAddress, preferredPort: Int): ServerSocket {
        val candidates = if (preferredPort == 0) {
            listOf(0)
        } else {
            listOf(preferredPort, preferredPort + 1, preferredPort + 2, 0)
        }
        var lastError: Exception? = null
        for (port in candidates) {
            try {
                return ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(host, port), 256)
                }
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw lastError ?: IllegalStateException("No se pudo abrir un puerto local para el proxy.")
    }

    private fun acceptLoop(server: ServerSocket, pool: ExecutorService) {
        while (running.get() && !server.isClosed) {
            try {
                val client = server.accept()
                pool.execute { handleClient(client, pool) }
            } catch (_: Exception) {
                if (!running.get() || server.isClosed) break
            }
        }
    }

    private fun handleClient(client: Socket, pool: ExecutorService) {
        val startNs = System.nanoTime()
        client.use { sock ->
            try {
                sock.soTimeout = HEADER_TIMEOUT_MS
                sock.tcpNoDelay = true
                val clientIn = sock.getInputStream()
                val clientOut = sock.getOutputStream()

                val headerBytes = readHttpHeaders(clientIn) ?: return
                val headerText = String(headerBytes, Charsets.ISO_8859_1)
                val lines = headerText.split("\r\n")
                val requestLine = lines.firstOrNull()?.trim() ?: return
                val parts = requestLine.split(" ")
                if (parts.size < 3 || !parts[2].startsWith("HTTP/")) {
                    clientOut.write(BAD_REQUEST_RESPONSE)
                    clientOut.flush()
                    return
                }

                val method = parts[0].uppercase()
                val target = parts[1]
                val version = parts[2]
                val isConnect = method == "CONNECT"

                val parsedTarget = parseTargetHostPort(isConnect, target, lines)
                if (parsedTarget == null || parsedTarget.second !in 1..65535) {
                    clientOut.write(BAD_REQUEST_RESPONSE)
                    clientOut.flush()
                    return
                }
                val (rawHost, port) = parsedTarget
                val host = rawHost.trim().trimEnd('.').lowercase()
                if (host.isEmpty() || host.contains(' ') || host.contains('\r') || host.contains('\n')) {
                    clientOut.write(BAD_REQUEST_RESPONSE)
                    clientOut.flush()
                    return
                }

                // Never block loopback traffic
                if (host == "localhost" || host == "127.0.0.1" || host == "::1") {
                    relay(sock, clientIn, clientOut, isConnect, host, port, method, target, version, lines, pool)
                    return
                }

                // 1. Evaluate against Hikari Filter Engine
                val match = filterEngine.evaluate(host)
                if (match.isBlocked) {
                    clientOut.write(BLOCKED_RESPONSE)
                    clientOut.flush()
                    emitLog(
                        domain = host,
                        protocolLabel = if (isConnect) "HTTPS" else "HTTP",
                        isBlocked = true,
                        reason = match.reason,
                        matchedList = match.matchedList,
                        summary = "Bloqueado (403)",
                        latencyMs = elapsedMs(startNs),
                        clientAddress = sock.inetAddress.hostAddress
                    )
                    return
                }

                // 2. SafeSearch / YouTube Restricted Mode redirect check
                val cfg = runtimeConfig
                val safeTarget = resolveSafeRedirectHost(host, cfg)
                val connectHost = safeTarget ?: host

                // 3. Connect upstream and relay
                val upstream = Socket()
                try {
                    upstream.connect(InetSocketAddress(connectHost, port), CONNECT_TIMEOUT_MS)
                    upstream.soTimeout = RELAY_TIMEOUT_MS
                    upstream.tcpNoDelay = true
                    sock.soTimeout = RELAY_TIMEOUT_MS

                    emitLog(
                        domain = host,
                        protocolLabel = if (isConnect) "HTTPS" else "HTTP",
                        isBlocked = false,
                        reason = if (safeTarget != null) BlockReason.SAFESEARCH else BlockReason.NONE,
                        matchedList = safeTarget ?: "",
                        summary = if (safeTarget != null) "SafeSearch → $safeTarget" else (upstream.inetAddress?.hostAddress ?: "Permitido"),
                        latencyMs = elapsedMs(startNs),
                        clientAddress = sock.inetAddress.hostAddress
                    )

                    if (isConnect) {
                        clientOut.write(CONNECT_OK_RESPONSE)
                        clientOut.flush()
                    } else {
                        val forwarded = buildForwardedHttpRequest(method, target, version, lines)
                        upstream.getOutputStream().write(forwarded)
                        upstream.getOutputStream().flush()
                    }

                    relayBidirectional(sock, clientIn, clientOut, upstream, pool)
                } finally {
                    try { upstream.close() } catch (_: Exception) {}
                }
            } catch (_: Exception) {
                // Normal client disconnects / timeouts
            }
        }
    }

    private fun relay(
        sock: Socket,
        clientIn: InputStream,
        clientOut: OutputStream,
        isConnect: Boolean,
        host: String,
        port: Int,
        method: String,
        target: String,
        version: String,
        lines: List<String>,
        pool: ExecutorService
    ) {
        val upstream = Socket()
        try {
            upstream.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)
            upstream.soTimeout = RELAY_TIMEOUT_MS
            upstream.tcpNoDelay = true
            sock.soTimeout = RELAY_TIMEOUT_MS
            if (isConnect) {
                clientOut.write(CONNECT_OK_RESPONSE)
                clientOut.flush()
            } else {
                upstream.getOutputStream().write(buildForwardedHttpRequest(method, target, version, lines))
                upstream.getOutputStream().flush()
            }
            relayBidirectional(sock, clientIn, clientOut, upstream, pool)
        } finally {
            try { upstream.close() } catch (_: Exception) {}
        }
    }

    private fun relayBidirectional(
        client: Socket,
        clientIn: InputStream,
        clientOut: OutputStream,
        upstream: Socket,
        pool: ExecutorService
    ) {
        val upIn = upstream.getInputStream()
        val upOut = upstream.getOutputStream()

        val c2u = pool.submit {
            copyStream(clientIn, upOut)
            try { upstream.shutdownOutput() } catch (_: Exception) {}
        }
        copyStream(upIn, clientOut)
        try { client.shutdownOutput() } catch (_: Exception) {}
        try { c2u.get() } catch (_: Exception) {}
    }

    private fun copyStream(input: InputStream, output: OutputStream) {
        val buf = ByteArray(16 * 1024)
        try {
            while (running.get()) {
                val read = input.read(buf)
                if (read <= 0) break
                output.write(buf, 0, read)
                output.flush()
            }
        } catch (_: Exception) {
        }
    }

    private fun readHttpHeaders(input: InputStream): ByteArray? {
        val out = ByteArrayOutputStream(1024)
        var state = 0
        var total = 0
        while (total < MAX_HEADER_BYTES) {
            val b = input.read()
            if (b == -1) return null
            out.write(b)
            total++
            state = when (state) {
                0 -> if (b == '\r'.code) 1 else 0
                1 -> if (b == '\n'.code) 2 else if (b == '\r'.code) 1 else 0
                2 -> if (b == '\r'.code) 3 else 0
                3 -> if (b == '\n'.code) return out.toByteArray() else 0
                else -> 0
            }
        }
        return null
    }

    private fun parseTargetHostPort(
        isConnect: Boolean,
        target: String,
        lines: List<String>
    ): Pair<String, Int>? {
        if (isConnect) {
            if (target.startsWith("[")) {
                val closeIdx = target.indexOf(']')
                if (closeIdx > 1) {
                    val host = target.substring(1, closeIdx)
                    val port = target.substringAfter("]:", "443").toIntOrNull() ?: 443
                    return host to port
                }
            }
            val colonIdx = target.lastIndexOf(':')
            return if (colonIdx > 0) {
                val host = target.substring(0, colonIdx)
                val port = target.substring(colonIdx + 1).toIntOrNull() ?: 443
                host to port
            } else {
                target to 443
            }
        }

        // Plain HTTP: try absolute URI first (e.g. GET http://example.com/path HTTP/1.1)
        if (target.startsWith("http://", ignoreCase = true) || target.startsWith("https://", ignoreCase = true)) {
            try {
                val uri = URI(target)
                val host = uri.host
                if (!host.isNullOrBlank()) {
                    val defaultPort = if (uri.scheme.equals("https", true)) 443 else 80
                    val port = if (uri.port > 0) uri.port else defaultPort
                    return host to port
                }
            } catch (_: Exception) {}
        }

        // Fallback: Host header
        val hostHeader = lines.drop(1)
            .firstOrNull { it.startsWith("Host:", ignoreCase = true) }
            ?.substringAfter(":")?.trim() ?: return null
        val colonIdx = hostHeader.lastIndexOf(':')
        return if (colonIdx > 0 && !hostHeader.endsWith("]")) {
            val h = hostHeader.substring(0, colonIdx)
            val p = hostHeader.substring(colonIdx + 1).toIntOrNull() ?: 80
            h to p
        } else {
            hostHeader to 80
        }
    }

    private fun buildForwardedHttpRequest(
        method: String,
        target: String,
        version: String,
        lines: List<String>
    ): ByteArray {
        val relativePath = if (target.startsWith("http://", ignoreCase = true) || target.startsWith("https://", ignoreCase = true)) {
            try {
                val uri = URI(target)
                val p = uri.rawPath?.takeIf { it.isNotEmpty() } ?: "/"
                val q = uri.rawQuery?.let { "?$it" } ?: ""
                "$p$q"
            } catch (_: Exception) {
                "/"
            }
        } else {
            target
        }

        val sb = StringBuilder()
        sb.append("$method $relativePath $version\r\n")
        for (line in lines.drop(1)) {
            if (line.isEmpty()) break
            if (line.startsWith("Proxy-Connection:", ignoreCase = true) ||
                line.startsWith("Proxy-Authorization:", ignoreCase = true)
            ) {
                continue
            }
            sb.append(line).append("\r\n")
        }
        sb.append("Connection: close\r\n\r\n")
        return sb.toString().toByteArray(Charsets.ISO_8859_1)
    }

    private fun resolveSafeRedirectHost(domain: String, cfg: RuntimeConfig): String? {
        val d = domain.lowercase()
        if (cfg.youtubeRestrictedMode && d in YOUTUBE_RESTRICTED_HOSTS) {
            return "restrict.youtube.com"
        }
        if (cfg.safeSearchEnabled) {
            if (d == "google.com" || d == "www.google.com" || d.matches(GOOGLE_REGIONAL_REGEX)) {
                return "forcesafesearch.google.com"
            }
            if (d == "bing.com" || d == "www.bing.com") return "strict.bing.com"
            if (d == "duckduckgo.com" || d == "www.duckduckgo.com") return "safe.duckduckgo.com"
        }
        return null
    }

    private fun emitLog(
        domain: String,
        protocolLabel: String,
        isBlocked: Boolean,
        reason: BlockReason,
        matchedList: String,
        summary: String,
        latencyMs: Long,
        clientAddress: String
    ) {
        onRequestProcessed(
            DnsLogEntry(
                id = logIdGen.getAndIncrement(),
                timestamp = System.currentTimeMillis(),
                domain = domain,
                queryType = protocolLabel,
                isBlocked = isBlocked,
                blockReason = reason,
                matchedList = matchedList,
                responseSummary = summary,
                latencyMs = latencyMs,
                clientAddress = clientAddress
            )
        )
    }

    private fun elapsedMs(startNs: Long): Long =
        ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L)

    companion object {
        const val DEFAULT_PORT = 18080
        private const val MAX_HEADER_BYTES = 64 * 1024
        private const val HEADER_TIMEOUT_MS = 10_000
        private const val CONNECT_TIMEOUT_MS = 8_000
        private const val RELAY_TIMEOUT_MS = 60_000

        private val CONNECT_OK_RESPONSE =
            "HTTP/1.1 200 Connection Established\r\nProxy-Agent: HikariAdBlock/1.1\r\n\r\n"
                .toByteArray(Charsets.ISO_8859_1)

        private val BLOCKED_RESPONSE =
            "HTTP/1.1 403 Forbidden\r\nContent-Type: text/plain; charset=utf-8\r\nContent-Length: 27\r\nConnection: close\r\n\r\nBlocked by Hikari AdBlock\r\n"
                .toByteArray(Charsets.ISO_8859_1)

        private val BAD_REQUEST_RESPONSE =
            "HTTP/1.1 400 Bad Request\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                .toByteArray(Charsets.ISO_8859_1)

        private val YOUTUBE_RESTRICTED_HOSTS = setOf(
            "youtube.com",
            "www.youtube.com",
            "m.youtube.com",
            "youtubei.googleapis.com",
            "youtube.googleapis.com",
            "www.youtube-nocookie.com"
        )

        private val GOOGLE_REGIONAL_REGEX = Regex("^(www\\.)?google\\.[a-z]{2,3}(\\.[a-z]{2})?$")
    }
}
