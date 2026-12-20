package com.codegeasse1.hikariadblock.desktop.engine

import com.codegeasse1.hikariadblock.desktop.model.BlockReason
import com.codegeasse1.hikariadblock.desktop.model.BlockResponseType
import com.codegeasse1.hikariadblock.desktop.model.DnsLogEntry
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Concurrent local DNS server (UDP + TCP) for Hikari AdBlock Desktop.
 *
 * Evaluates every DNS query against [DesktopFilterEngine] in real time,
 * supports SafeSearch & YouTube Restricted Mode overrides, forwards allowed
 * queries to [UpstreamDnsClient] (DoH / DoT / Plain UDP), and emits live logs.
 */
class LocalDnsServer(
    private val filterEngine: DesktopFilterEngine,
    private val upstreamClient: UpstreamDnsClient,
    private val onQueryProcessed: (DnsLogEntry) -> Unit
) {
    data class RuntimeConfig(
        val blockResponseType: BlockResponseType = BlockResponseType.CUSTOM_IP,
        val safeSearchEnabled: Boolean = false,
        val youtubeRestrictedMode: Boolean = false,
        val recordLogs: Boolean = true
    )

    @Volatile
    var runtimeConfig: RuntimeConfig = RuntimeConfig()

    private val running = AtomicBoolean(false)
    private val logIdGen = AtomicLong(1L)

    private var udpSocket: DatagramSocket? = null
    private var tcpServer: ServerSocket? = null
    private var executor: ExecutorService? = null

    @Volatile
    var boundAddress: String = "127.0.0.1"
        private set

    @Volatile
    var boundPort: Int = 53
        private set

    val isRunning: Boolean
        get() = running.get()

    /**
     * Starts listening on [address]:[port] (UDP + TCP).
     * Returns [Result.success] with the actual bound port, or [Result.failure] with a diagnostic error
     * (e.g., permission denied on port 53 without root/Admin).
     */
    fun start(address: String = "127.0.0.1", port: Int = 53): Result<Int> {
        if (running.get()) return Result.success(boundPort)

        return try {
            val bindHost = InetAddress.getByName(address)
            val udp = DatagramSocket(null).apply {
                reuseAddress = true
                bind(InetSocketAddress(bindHost, port))
            }
            val tcp = try {
                ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(bindHost, port))
                }
            } catch (_: Exception) {
                null
            }

            val pool = Executors.newCachedThreadPool { runnable ->
                Thread(runnable, "hikari-dns-worker").apply { isDaemon = true }
            }

            udpSocket = udp
            tcpServer = tcp
            executor = pool
            boundAddress = address
            boundPort = udp.localPort
            running.set(true)

            pool.execute { runUdpLoop(udp, pool) }
            if (tcp != null) {
                pool.execute { runTcpLoop(tcp, pool) }
            }

            Result.success(udp.localPort)
        } catch (e: Exception) {
            stop()
            Result.failure(e)
        }
    }

    fun stop() {
        running.set(false)
        try { udpSocket?.close() } catch (_: Exception) {}
        try { tcpServer?.close() } catch (_: Exception) {}
        udpSocket = null
        tcpServer = null
        try { executor?.shutdownNow() } catch (_: Exception) {}
        executor = null
    }

    /**
     * Processes a single raw DNS query packet and returns the wire-format response.
     * Public so unit tests and the in-app Domain Tester can exercise the exact server pipeline.
     */
    fun processQueryPacket(queryPacket: ByteArray, clientAddress: String = "127.0.0.1"): ByteArray? {
        val startNs = System.nanoTime()
        val parsed = DnsPacket.parseQuery(queryPacket) ?: return null
        val cfg = runtimeConfig

        // 1. SafeSearch / YouTube Restricted Mode redirect check
        val safeTarget = resolveSafeRedirectHost(parsed.domain, cfg)
        if (safeTarget != null && (parsed.qtype == DnsPacket.TYPE_A || parsed.qtype == DnsPacket.TYPE_AAAA)) {
            val redirectIps = upstreamClient.resolveHostAddresses(safeTarget)
            if (redirectIps.isNotEmpty()) {
                val resp = DnsPacket.buildRedirectIpResponse(queryPacket, parsed, redirectIps)
                emitLog(
                    parsed = parsed,
                    isBlocked = false,
                    reason = BlockReason.SAFESEARCH,
                    matchedList = safeTarget,
                    responseSummary = "SafeSearch → ${redirectIps.first().hostAddress}",
                    latencyMs = elapsedMs(startNs),
                    clientAddress = clientAddress
                )
                return resp
            }
        }

        // 2. Filter Engine evaluation (Allow/Whitelist -> Custom Block -> YouTube Ads -> Security -> Ad Lists)
        val match = filterEngine.evaluate(parsed.domain)
        if (match.isBlocked) {
            val resp = DnsPacket.buildBlockedResponse(queryPacket, parsed, cfg.blockResponseType)
            emitLog(
                parsed = parsed,
                isBlocked = true,
                reason = match.reason,
                matchedList = match.matchedList,
                responseSummary = when (cfg.blockResponseType) {
                    BlockResponseType.CUSTOM_IP -> if (parsed.qtype == DnsPacket.TYPE_AAAA) "::" else "0.0.0.0"
                    BlockResponseType.NXDOMAIN -> "NXDOMAIN"
                    BlockResponseType.REFUSED -> "REFUSED"
                },
                latencyMs = elapsedMs(startNs),
                clientAddress = clientAddress
            )
            return resp
        }

        // 3. Forward allowed query to upstream DNS (DoH / DoT / Plain UDP)
        val upstreamResp = upstreamClient.resolve(queryPacket, parsed)
        emitLog(
            parsed = parsed,
            isBlocked = false,
            reason = BlockReason.NONE,
            matchedList = "",
            responseSummary = DnsPacket.summarizeResponse(upstreamResp),
            latencyMs = elapsedMs(startNs),
            clientAddress = clientAddress
        )
        return upstreamResp
    }

    private fun runUdpLoop(socket: DatagramSocket, pool: ExecutorService) {
        while (running.get() && !socket.isClosed) {
            try {
                val buf = ByteArray(4096)
                val packet = DatagramPacket(buf, buf.size)
                socket.receive(packet)
                val queryBytes = packet.data.copyOf(packet.length)
                val clientAddr = packet.address
                val clientPort = packet.port
                pool.execute {
                    val response = processQueryPacket(queryBytes, clientAddr.hostAddress)
                    if (response != null && !socket.isClosed) {
                        try {
                            socket.send(DatagramPacket(response, response.size, clientAddr, clientPort))
                        } catch (_: Exception) {}
                    }
                }
            } catch (_: Exception) {
                if (!running.get() || socket.isClosed) break
            }
        }
    }

    private fun runTcpLoop(server: ServerSocket, pool: ExecutorService) {
        while (running.get() && !server.isClosed) {
            try {
                val client = server.accept()
                pool.execute { handleTcpClient(client) }
            } catch (_: Exception) {
                if (!running.get() || server.isClosed) break
            }
        }
    }

    private fun handleTcpClient(client: Socket) {
        client.use { sock ->
            try {
                sock.soTimeout = 4000
                val input = DataInputStream(sock.getInputStream())
                val output = DataOutputStream(sock.getOutputStream())
                val len = input.readUnsignedShort()
                if (len < 12 || len > 65535) return
                val query = ByteArray(len)
                input.readFully(query)
                val resp = processQueryPacket(query, sock.inetAddress.hostAddress) ?: return
                output.writeShort(resp.size)
                output.write(resp)
                output.flush()
            } catch (_: Exception) {}
        }
    }

    private fun resolveSafeRedirectHost(domain: String, cfg: RuntimeConfig): String? {
        val d = domain.lowercase()
        if (cfg.youtubeRestrictedMode && d in YOUTUBE_RESTRICTED_HOSTS) {
            return "restrict.youtube.com"
        }
        if (cfg.safeSearchEnabled) {
            if (isGoogleSearchDomain(d)) return "forcesafesearch.google.com"
            if (d == "bing.com" || d == "www.bing.com") return "strict.bing.com"
            if (d == "duckduckgo.com" || d == "www.duckduckgo.com") return "safe.duckduckgo.com"
        }
        return null
    }

    private fun isGoogleSearchDomain(domain: String): Boolean {
        return domain == "google.com" ||
            domain == "www.google.com" ||
            domain.matches(GOOGLE_REGIONAL_REGEX)
    }

    private fun emitLog(
        parsed: DnsPacket.ParsedQuery,
        isBlocked: Boolean,
        reason: BlockReason,
        matchedList: String,
        responseSummary: String,
        latencyMs: Long,
        clientAddress: String
    ) {
        onQueryProcessed(
            DnsLogEntry(
                id = logIdGen.getAndIncrement(),
                timestamp = System.currentTimeMillis(),
                domain = parsed.domain,
                queryType = parsed.typeName,
                isBlocked = isBlocked,
                blockReason = reason,
                matchedList = matchedList,
                responseSummary = responseSummary,
                latencyMs = latencyMs,
                clientAddress = clientAddress
            )
        )
    }

    private fun elapsedMs(startNs: Long): Long =
        ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L)

    companion object {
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
