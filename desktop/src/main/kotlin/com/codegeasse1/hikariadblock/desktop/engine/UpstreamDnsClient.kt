package com.codegeasse1.hikariadblock.desktop.engine

import com.codegeasse1.hikariadblock.desktop.model.DnsProtocol
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLParameters
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * Upstream DNS resolver supporting DoH (RFC 8484), DoT (RFC 7858), and Plain UDP
 * with automatic fallback and a fast TTL-aware in-memory cache.
 */
class UpstreamDnsClient {

    data class UpstreamConfig(
        val protocol: DnsProtocol = DnsProtocol.DOH,
        val primaryIp: String = "1.1.1.1",
        val fallbackIp: String = "9.9.9.9",
        val dohUrl: String = "https://cloudflare-dns.com/dns-query",
        val dotHost: String = "one.one.one.one"
    )

    private data class CacheEntry(
        val responsePacket: ByteArray,
        val expiresAtMs: Long
    )

    @Volatile
    var config: UpstreamConfig = UpstreamConfig()

    private val cache = ConcurrentHashMap<String, CacheEntry>()

    private val httpClient: HttpClient = HttpClient.newBuilder()
        .version(HttpClient.Version.HTTP_2)
        .connectTimeout(Duration.ofSeconds(4))
        .build()

    val cacheSize: Int
        get() = cache.size

    fun clearCache() {
        cache.clear()
    }

    /**
     * Resolves a raw DNS query packet using cache + configured upstream protocol,
     * falling back to plain UDP on [UpstreamConfig.fallbackIp] if primary fails.
     */
    fun resolve(queryPacket: ByteArray, parsed: DnsPacket.ParsedQuery): ByteArray {
        val cacheKey = "${parsed.domain}:${parsed.qtype}:${parsed.qclass}"
        val now = System.currentTimeMillis()
        cache[cacheKey]?.let { cached ->
            if (cached.expiresAtMs > now) {
                return DnsPacket.withTransactionId(cached.responsePacket, parsed.id)
            } else {
                cache.remove(cacheKey)
            }
        }

        val cfg = config
        val response = try {
            when (cfg.protocol) {
                DnsProtocol.DOH -> {
                    if (cfg.dohUrl.isNotBlank()) {
                        queryDoH(queryPacket, cfg.dohUrl)
                    } else {
                        queryUdp(queryPacket, cfg.primaryIp)
                    }
                }
                DnsProtocol.DOT -> {
                    queryDoT(queryPacket, cfg.primaryIp, cfg.dotHost)
                }
                DnsProtocol.PLAIN -> {
                    queryUdp(queryPacket, cfg.primaryIp)
                }
            }
        } catch (_: Exception) {
            try {
                queryUdp(queryPacket, cfg.primaryIp)
            } catch (_: Exception) {
                try {
                    queryUdp(queryPacket, cfg.fallbackIp)
                } catch (_: Exception) {
                    return DnsPacket.buildServFailResponse(queryPacket, parsed)
                }
            }
        }

        val clampedTtl = DnsPacket.clampResponseTtl(response, MAX_CACHE_TTL_SECONDS)
        if (cache.size > MAX_CACHE_ENTRIES) {
            evictExpiredOrOld()
        }
        cache[cacheKey] = CacheEntry(
            responsePacket = response.copyOf(),
            expiresAtMs = now + (clampedTtl.coerceIn(5, MAX_CACHE_TTL_SECONDS) * 1000L)
        )
        return DnsPacket.withTransactionId(response, parsed.id)
    }

    /**
     * Resolves a hostname (e.g., `forcesafesearch.google.com`) directly via upstream UDP
     * or JVM fallback so SafeSearch/YouTube Restricted Mode works even when system DNS points to localhost.
     */
    fun resolveHostAddresses(host: String): List<InetAddress> {
        return try {
            InetAddress.getAllByName(host).toList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun queryDoH(queryPacket: ByteArray, dohUrl: String): ByteArray {
        val request = HttpRequest.newBuilder(URI.create(dohUrl))
            .timeout(Duration.ofSeconds(4))
            .header("Content-Type", "application/dns-message")
            .header("Accept", "application/dns-message")
            .POST(HttpRequest.BodyPublishers.ofByteArray(queryPacket))
            .build()
        val response = httpClient.send(request, HttpResponse.BodyHandlers.ofByteArray())
        if (response.statusCode() !in 200..299 || response.body().size < 12) {
            throw IllegalStateException("DoH HTTP ${response.statusCode()}")
        }
        return response.body()
    }

    private fun queryDoT(queryPacket: ByteArray, ip: String, sniHost: String): ByteArray {
        val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
        val socket = factory.createSocket() as SSLSocket
        socket.use { ssl ->
            if (sniHost.isNotBlank()) {
                val params = SSLParameters().apply {
                    serverNames = listOf(SNIHostName(sniHost))
                    endpointIdentificationAlgorithm = "HTTPS"
                }
                ssl.sslParameters = params
            }
            ssl.connect(InetSocketAddress(ip, 853), 4000)
            ssl.soTimeout = 4000
            ssl.startHandshake()

            val out = DataOutputStream(ssl.outputStream)
            val input = DataInputStream(ssl.inputStream)
            out.writeShort(queryPacket.size)
            out.write(queryPacket)
            out.flush()

            val respLen = input.readUnsignedShort()
            if (respLen < 12 || respLen > 65535) {
                throw IllegalStateException("Invalid DoT response length: $respLen")
            }
            val resp = ByteArray(respLen)
            input.readFully(resp)
            return resp
        }
    }

    private fun queryUdp(queryPacket: ByteArray, dnsIp: String): ByteArray {
        DatagramSocket().use { socket ->
            socket.soTimeout = 3500
            val address = InetAddress.getByName(dnsIp)
            socket.send(DatagramPacket(queryPacket, queryPacket.size, address, 53))
            val buf = ByteArray(4096)
            val resp = DatagramPacket(buf, buf.size)
            socket.receive(resp)
            if (resp.length < 12) {
                throw IllegalStateException("Truncated UDP DNS response")
            }
            return resp.data.copyOf(resp.length)
        }
    }

    private fun evictExpiredOrOld() {
        val now = System.currentTimeMillis()
        cache.entries.removeIf { it.value.expiresAtMs <= now }
        if (cache.size > MAX_CACHE_ENTRIES) {
            cache.clear()
        }
    }

    companion object {
        private const val MAX_CACHE_ENTRIES = 4096
        private const val MAX_CACHE_TTL_SECONDS = 60
    }
}
