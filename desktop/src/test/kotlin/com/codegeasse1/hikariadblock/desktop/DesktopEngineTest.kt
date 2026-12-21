package com.codegeasse1.hikariadblock.desktop

import com.codegeasse1.hikariadblock.desktop.engine.DesktopFilterEngine
import com.codegeasse1.hikariadblock.desktop.engine.DnsPacket
import com.codegeasse1.hikariadblock.desktop.engine.LocalDnsServer
import com.codegeasse1.hikariadblock.desktop.engine.UpstreamDnsClient
import com.codegeasse1.hikariadblock.desktop.model.*
import com.codegeasse1.hikariadblock.desktop.system.SystemIntegrator
import com.codegeasse1.hikariadblock.desktop.util.CustomRuleParser
import com.codegeasse1.hikariadblock.desktop.util.DomainSanitizer
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList

class DesktopEngineTest {

    @Test
    fun domainSanitizerNormalizesUrlsAndRules() {
        assertEquals("example.com", DomainSanitizer.sanitizeDomain("https://Example.COM/path?a=1#frag"))
        assertEquals("ads.example.com", DomainSanitizer.sanitizeDomain("||ads.example.com^"))
        assertEquals("safe.example.com", DomainSanitizer.sanitizeDomain("@@||safe.example.com^"))
        assertEquals("*.tracker.net", DomainSanitizer.sanitizeDomain("*.TRACKER.NET."))
        assertEquals("", DomainSanitizer.sanitizeDomain("not a valid domain!!"))
    }

    @Test
    fun customRuleParserParsesBlockAllowWildcardAndComments() {
        val rules = CustomRuleParser.parseRules(
            """
            ! Adblock comment
            ||ads.example.com^
            ||*.telemetry.example.org^
            @@||allowed.example.com^
            simple-tracker.net
            """.trimIndent()
        )
        assertEquals(5, rules.size)
        assertEquals(RuleType.COMMENT, rules[0].ruleType)
        assertEquals(RuleType.BLOCK, rules[1].ruleType)
        assertEquals("ads.example.com", rules[1].domain)
        assertEquals(RuleType.BLOCK, rules[2].ruleType)
        assertEquals("*.telemetry.example.org", rules[2].domain)
        assertEquals(RuleType.ALLOW, rules[3].ruleType)
        assertEquals("allowed.example.com", rules[3].domain)
        assertEquals(RuleType.BLOCK, rules[4].ruleType)
        assertEquals("simple-tracker.net", rules[4].domain)
    }

    @Test
    fun filterListParserSupportsHostsAdblockAndExceptions() {
        val sample = """
            # Comment line
            ! Another comment
            0.0.0.0 ad1.example.com
            127.0.0.1 ad2.example.com # inline comment
            ||ad3.example.com^
            ||ad4.example.com^${'$'}important
            @@||ad2.example.com^
            example.com##.banner-ad
            ||site.com/ads.js^
            plain.tracker.org
            0.0.0.0 localhost
        """.trimIndent()

        val parsed = DesktopFilterEngine.parseFilterListContent(sample)
        assertTrue("ad1.example.com" in parsed)
        assertFalse("ad2.example.com should be excluded by @@ exception", "ad2.example.com" in parsed)
        assertTrue("ad3.example.com" in parsed)
        assertTrue("ad4.example.com" in parsed)
        assertTrue("plain.tracker.org" in parsed)
        assertFalse("localhost" in parsed)
        assertFalse("site.com" in parsed)
    }

    @Test
    fun filterEngineEnforcesPrecedenceAndParentMatching() = runTest {
        val tempDir = Files.createTempDirectory("hikari-filter-test").toFile()
        try {
            val engine = DesktopFilterEngine(tempDir)
            val customRules = CustomRuleParser.parseRules(
                """
                ||custom-blocked.test^
                @@||allowed.doubleclick.net^
                """.trimIndent()
            )
            engine.rebuildSnapshot(
                filterLists = DesktopFilterEngine.DEFAULT_FILTER_LISTS,
                customRules = customRules,
                whitelist = listOf("ok.custom-blocked.test"),
                blocklist = listOf("manual.block.test"),
                youtubeAdBlockEnabled = true
            )

            // YouTube AdBlock catches subdomains of doubleclick.net
            val ytMatch = engine.evaluate("googleads.g.doubleclick.net")
            assertTrue(ytMatch.isBlocked)
            assertEquals(BlockReason.YOUTUBE_ADS, ytMatch.reason)

            // Custom allow overrides YouTube AdBlock
            val allowedOverride = engine.evaluate("allowed.doubleclick.net")
            assertFalse(allowedOverride.isBlocked)

            // Custom block catches subdomains, whitelist overrides specific child
            assertTrue(engine.evaluate("sub.custom-blocked.test").isBlocked)
            assertFalse(engine.evaluate("ok.custom-blocked.test").isBlocked)
            assertTrue(engine.evaluate("manual.block.test").isBlocked)

            // Clean domain is allowed
            assertFalse(engine.evaluate("github.com").isBlocked)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun dnsPacketParsesAndSynthesizesBlockedResponses() {
        val query = buildTestDnsQuery(txId = 0x1A2B, domain = "ads.youtube.com", qtype = DnsPacket.TYPE_A)
        val parsed = DnsPacket.parseQuery(query)
        assertNotNull(parsed)
        assertEquals(0x1A2B, parsed!!.id)
        assertEquals("ads.youtube.com", parsed.domain)
        assertEquals(DnsPacket.TYPE_A, parsed.qtype)

        val ipBlock = DnsPacket.buildBlockedResponse(query, parsed, BlockResponseType.CUSTOM_IP)
        assertEquals("0.0.0.0", DnsPacket.summarizeResponse(ipBlock))

        val nxBlock = DnsPacket.buildBlockedResponse(query, parsed, BlockResponseType.NXDOMAIN)
        assertEquals("NXDOMAIN", DnsPacket.summarizeResponse(nxBlock))

        val refBlock = DnsPacket.buildBlockedResponse(query, parsed, BlockResponseType.REFUSED)
        assertEquals("REFUSED", DnsPacket.summarizeResponse(refBlock))
    }

    @Test
    fun localDnsServerBlocksOverLiveLoopbackUdp() = runTest {
        val tempDir = Files.createTempDirectory("hikari-dns-test").toFile()
        val logs = CopyOnWriteArrayList<DnsLogEntry>()
        val engine = DesktopFilterEngine(tempDir)
        engine.rebuildSnapshot(
            filterLists = DesktopFilterEngine.DEFAULT_FILTER_LISTS,
            customRules = emptyList(),
            whitelist = emptyList(),
            blocklist = listOf("blocked.hikari.test"),
            youtubeAdBlockEnabled = true
        )

        val server = LocalDnsServer(
            filterEngine = engine,
            upstreamClient = UpstreamDnsClient(),
            onQueryProcessed = { logs.add(it) }
        )

        try {
            val startRes = server.start("127.0.0.1", 0)
            assertTrue("Server should bind ephemeral loopback port", startRes.isSuccess)
            val port = startRes.getOrThrow()

            val queryBytes = buildTestDnsQuery(txId = 0x4242, domain = "sub.blocked.hikari.test", qtype = DnsPacket.TYPE_A)
            DatagramSocket().use { client ->
                client.soTimeout = 3000
                client.send(DatagramPacket(queryBytes, queryBytes.size, InetAddress.getByName("127.0.0.1"), port))
                val respBuf = ByteArray(512)
                val respPacket = DatagramPacket(respBuf, respBuf.size)
                client.receive(respPacket)
                val resp = respPacket.data.copyOf(respPacket.length)
                assertEquals("0.0.0.0", DnsPacket.summarizeResponse(resp))
            }

            assertTrue(logs.any { it.domain == "sub.blocked.hikari.test" && it.isBlocked })
        } finally {
            server.stop()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun hostsFileManagerPreservesExistingEntriesAndCleansUp() = runTest {
        val tempHosts = File.createTempFile("hikari-hosts-test", ".txt")
        try {
            val original = "127.0.0.1 localhost\n::1 localhost\n192.168.1.10 my-nas.lan\n"
            tempHosts.writeText(original)

            val applyRes = SystemIntegrator.applyHostsFile(
                blockedDomains = listOf("ads.example.com", "tracker.example.net"),
                hostsFile = tempHosts
            )
            assertTrue(applyRes.success)

            val statusAfterApply = SystemIntegrator.inspectHostsStatus(tempHosts)
            assertTrue(statusAfterApply.isApplied)
            assertEquals(2, statusAfterApply.managedDomainCount)
            assertTrue(tempHosts.readText().contains("192.168.1.10 my-nas.lan"))

            val removeRes = SystemIntegrator.removeHostsFileBlock(tempHosts)
            assertTrue(removeRes.success)

            val statusAfterRemove = SystemIntegrator.inspectHostsStatus(tempHosts)
            assertFalse(statusAfterRemove.isApplied)
            assertEquals(0, statusAfterRemove.managedDomainCount)
            val finalContent = tempHosts.readText()
            assertTrue(finalContent.contains("192.168.1.10 my-nas.lan"))
            assertFalse(finalContent.contains("ads.example.com"))
        } finally {
            tempHosts.delete()
        }
    }

    @Test
    fun localHttpProxyServerBlocksAndLogsHttpsConnect() = runTest {
        val tempDir = Files.createTempDirectory("hikari-proxy-test").toFile()
        val logs = CopyOnWriteArrayList<DnsLogEntry>()
        val engine = DesktopFilterEngine(tempDir)
        engine.rebuildSnapshot(
            filterLists = DesktopFilterEngine.DEFAULT_FILTER_LISTS,
            customRules = emptyList(),
            whitelist = emptyList(),
            blocklist = listOf("ads.test.local"),
            youtubeAdBlockEnabled = true
        )

        val proxy = com.codegeasse1.hikariadblock.desktop.engine.LocalHttpProxyServer(
            filterEngine = engine,
            onRequestProcessed = { logs.add(it) }
        )

        try {
            val startRes = proxy.start("127.0.0.1", 0)
            assertTrue("Proxy should bind loopback port without admin", startRes.isSuccess)
            val port = startRes.getOrThrow()

            java.net.Socket("127.0.0.1", port).use { client ->
                client.soTimeout = 3000
                client.getOutputStream().write(
                    "CONNECT googleads.g.doubleclick.net:443 HTTP/1.1\r\nHost: googleads.g.doubleclick.net:443\r\n\r\n"
                        .toByteArray(Charsets.ISO_8859_1)
                )
                client.getOutputStream().flush()
                val response = client.getInputStream().bufferedReader().readLine() ?: ""
                assertTrue("Expected 403 Forbidden, got: $response", response.contains("403"))
            }

            assertTrue(
                "Blocked HTTPS request should appear in live logs",
                logs.any { it.domain == "googleads.g.doubleclick.net" && it.isBlocked && it.queryType == "HTTPS" }
            )
        } finally {
            proxy.stop()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun localHttpProxyRejectsMalformedRequestsWith400() = runTest {
        val tempDir = Files.createTempDirectory("hikari-proxy-sec-test").toFile()
        val engine = DesktopFilterEngine(tempDir)
        val proxy = com.codegeasse1.hikariadblock.desktop.engine.LocalHttpProxyServer(
            filterEngine = engine,
            onRequestProcessed = {}
        )
        try {
            val port = proxy.start("127.0.0.1", 0).getOrThrow()
            java.net.Socket("127.0.0.1", port).use { client ->
                client.soTimeout = 3000
                client.getOutputStream().write("GARBAGE_REQUEST\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
                client.getOutputStream().flush()
                val response = client.getInputStream().bufferedReader().readLine() ?: ""
                assertTrue("Expected 400 Bad Request, got: $response", response.contains("400"))
            }
        } finally {
            proxy.stop()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun filterEngineRejectsNonHttpUrlSchemes() = runTest {
        val tempDir = Files.createTempDirectory("hikari-scheme-test").toFile()
        try {
            val engine = DesktopFilterEngine(tempDir)
            val badFilter = FilterListItem(
                id = "bad_file_scheme",
                name = "Local File Attempt",
                url = "file:///etc/passwd",
                isEnabled = true,
                isBuiltIn = false
            )
            val result = engine.downloadAndCompileFilter(badFilter)
            assertTrue("Non-HTTP(S) filter URLs must be rejected", result.isFailure)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun upstreamDnsClientFailsGracefullyToServFailWhenUnreachable() {
        val client = UpstreamDnsClient()
        client.config = UpstreamDnsClient.UpstreamConfig(
            protocol = DnsProtocol.DOH,
            primaryIp = "127.0.0.1",
            fallbackIp = "127.0.0.1",
            dohUrl = "https://127.0.0.1:1/dns-query"
        )
        val query = buildTestDnsQuery(txId = 0x55AA, domain = "example.invalid", qtype = DnsPacket.TYPE_A)
        val parsed = DnsPacket.parseQuery(query)!!
        val response = client.resolve(query, parsed)
        assertNotNull(response)
        assertEquals("SERVFAIL", DnsPacket.summarizeResponse(response))
    }

    private fun buildTestDnsQuery(txId: Int, domain: String, qtype: Int): ByteArray {
        val out = ByteArrayOutputStream()
        out.write((txId shr 8) and 0xFF)
        out.write(txId and 0xFF)
        // Standard query with RD=1
        out.write(0x01)
        out.write(0x00)
        // QDCOUNT=1, ANCOUNT=0, NSCOUNT=0, ARCOUNT=0
        out.write(0x00); out.write(0x01)
        out.write(0x00); out.write(0x00)
        out.write(0x00); out.write(0x00)
        out.write(0x00); out.write(0x00)

        for (label in domain.split('.')) {
            out.write(label.length)
            out.write(label.toByteArray(Charsets.US_ASCII))
        }
        out.write(0x00)
        out.write((qtype shr 8) and 0xFF)
        out.write(qtype and 0xFF)
        out.write(0x00)
        out.write(DnsPacket.CLASS_IN)
        return out.toByteArray()
    }
}
