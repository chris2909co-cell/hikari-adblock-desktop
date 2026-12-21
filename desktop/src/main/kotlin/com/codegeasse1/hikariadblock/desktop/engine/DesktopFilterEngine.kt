package com.codegeasse1.hikariadblock.desktop.engine

import com.codegeasse1.hikariadblock.desktop.model.BlockReason
import com.codegeasse1.hikariadblock.desktop.model.CustomDnsRule
import com.codegeasse1.hikariadblock.desktop.model.FilterCategory
import com.codegeasse1.hikariadblock.desktop.model.FilterListItem
import com.codegeasse1.hikariadblock.desktop.model.RuleType
import com.codegeasse1.hikariadblock.desktop.util.DomainSanitizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

/**
 * Lock-free in-memory DNS domain filter engine for Hikari AdBlock Desktop.
 *
 * Evaluation precedence mirrors Hikari AdBlock Android:
 *  1. Custom Allow Rules (`@@||domain^`) & Whitelist  -> ALLOW
 *  2. Custom Block Rules (`||domain^`, wildcards) & Blocklist -> BLOCK (CUSTOM_RULE)
 *  3. YouTube Ad Blocking toggle                      -> BLOCK (YOUTUBE_ADS)
 *  4. Enabled Security Filter Lists                   -> BLOCK (SECURITY)
 *  5. Enabled Ad Filter Lists (and embedded starter)  -> BLOCK (FILTER_LIST)
 */
class DesktopFilterEngine(
    private val cacheDir: File
) {
    data class MatchResult(
        val isBlocked: Boolean,
        val reason: BlockReason = BlockReason.NONE,
        val matchedList: String = ""
    )

    private data class Snapshot(
        val allowDomains: Set<String> = emptySet(),
        val customBlockDomains: Set<String> = emptySet(),
        val youtubeAdDomains: Set<String> = emptySet(),
        val securityDomains: Map<String, String> = emptyMap(), // domain -> list name
        val adDomains: Map<String, String> = emptyMap(),       // domain -> list name
        val totalUniqueBlocked: Int = 0
    )

    @Volatile
    private var snapshot: Snapshot = Snapshot()

    private val httpClient: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(15))
        .followRedirects(HttpClient.Redirect.NORMAL)
        .build()

    private val json = Json { ignoreUnknownKeys = true }

    init {
        cacheDir.mkdirs()
    }

    val activeRuleCount: Int
        get() = snapshot.totalUniqueBlocked

    /**
     * Evaluates [domain] against the current atomic snapshot in O(labels) time.
     * Supports parent-domain matching and `*.example.com` wildcards.
     */
    fun evaluate(domain: String): MatchResult {
        val d = normalize(domain)
        if (d.isEmpty() || d == "localhost" || d.endsWith(".local")) {
            return MatchResult(false)
        }
        val snap = snapshot

        if (matchesSet(d, snap.allowDomains)) {
            return MatchResult(false)
        }
        if (matchesSet(d, snap.customBlockDomains)) {
            return MatchResult(true, BlockReason.CUSTOM_RULE, "Custom Rule")
        }
        if (snap.youtubeAdDomains.isNotEmpty() && matchesSet(d, snap.youtubeAdDomains)) {
            return MatchResult(true, BlockReason.YOUTUBE_ADS, "YouTube AdBlock")
        }
        val secList = findInMap(d, snap.securityDomains)
        if (secList != null) {
            return MatchResult(true, BlockReason.SECURITY, secList)
        }
        val adList = findInMap(d, snap.adDomains)
        if (adList != null) {
            return MatchResult(true, BlockReason.FILTER_LIST, adList)
        }
        return MatchResult(false)
    }

    /**
     * Returns all domains currently blocked (for System `hosts` file export/sync).
     */
    fun getBlockedDomainsForHosts(maxEntries: Int = 250_000): List<String> {
        val snap = snapshot
        val result = LinkedHashSet<String>()
        fun addIfAllowed(domain: String) {
            if (domain.startsWith("*.") || domain.contains('*')) return
            if (!matchesSet(domain, snap.allowDomains)) {
                result.add(domain)
            }
        }
        snap.customBlockDomains.forEach(::addIfAllowed)
        snap.youtubeAdDomains.forEach(::addIfAllowed)
        for (domain in snap.securityDomains.keys) {
            if (result.size >= maxEntries) break
            addIfAllowed(domain)
        }
        for (domain in snap.adDomains.keys) {
            if (result.size >= maxEntries) break
            addIfAllowed(domain)
        }
        return result.toList()
    }

    /**
     * Rebuilds the in-memory filter snapshot from disk caches + custom rules + whitelist + YouTube toggle.
     * Takes effect instantly on the next DNS query with zero server restart.
     */
    suspend fun rebuildSnapshot(
        filterLists: List<FilterListItem>,
        customRules: List<CustomDnsRule>,
        whitelist: List<String>,
        blocklist: List<String>,
        youtubeAdBlockEnabled: Boolean
    ): Int = withContext(Dispatchers.IO) {
        val allow = HashSet<String>()
        whitelist.forEach { d -> normalize(d).takeIf { it.isNotEmpty() }?.let(allow::add) }
        customRules.asSequence()
            .filter { it.isEnabled && it.ruleType == RuleType.ALLOW }
            .map { normalize(it.domain) }
            .filter { it.isNotEmpty() }
            .forEach(allow::add)

        val customBlock = HashSet<String>()
        blocklist.forEach { d -> normalize(d).takeIf { it.isNotEmpty() }?.let(customBlock::add) }
        customRules.asSequence()
            .filter { it.isEnabled && it.ruleType == RuleType.BLOCK }
            .map { normalize(it.domain) }
            .filter { it.isNotEmpty() }
            .forEach(customBlock::add)

        val ytSet = if (youtubeAdBlockEnabled) YOUTUBE_AD_DOMAINS else emptySet()

        val secMap = HashMap<String, String>()
        val adMap = HashMap<String, String>()

        val enabledLists = filterLists.filter { it.isEnabled }
        var loadedFromCache = 0

        for (list in enabledLists) {
            val file = cacheFileFor(list.id)
            if (!file.exists() || file.length() == 0L) continue
            loadedFromCache++
            val targetMap = if (list.category == FilterCategory.SECURITY) secMap else adMap
            file.bufferedReader().useLines { lines ->
                for (line in lines) {
                    val d = line.trim()
                    if (d.isNotEmpty() && !targetMap.containsKey(d)) {
                        targetMap[d] = list.name
                    }
                }
            }
        }

        // Always include embedded starter domains when at least one ad list is enabled
        // and no cached lists have been downloaded yet, so protection works immediately offline.
        if (enabledLists.isNotEmpty() && loadedFromCache == 0) {
            for (domain in EMBEDDED_STARTER_DOMAINS) {
                adMap.putIfAbsent(domain, "Hikari Built-in Starter")
            }
        }

        val totalUnique = HashSet<String>(customBlock.size + ytSet.size + secMap.size + adMap.size).apply {
            addAll(customBlock)
            addAll(ytSet)
            addAll(secMap.keys)
            addAll(adMap.keys)
            removeAll(allow)
        }.size

        snapshot = Snapshot(
            allowDomains = allow,
            customBlockDomains = customBlock,
            youtubeAdDomains = ytSet,
            securityDomains = secMap,
            adDomains = adMap,
            totalUniqueBlocked = totalUnique
        )
        totalUnique
    }

    /**
     * Fetches Hikari AdBlock's remote filter catalog (`blockads-default-filter/filter_lists.json`)
     * and merges it with any existing local/custom filter lists.
     */
    suspend fun syncRemoteCatalog(existing: List<FilterListItem>): Result<List<FilterListItem>> =
        withContext(Dispatchers.IO) {
            try {
                val request = HttpRequest.newBuilder(URI.create(REMOTE_CATALOG_URL))
                    .timeout(Duration.ofSeconds(20))
                    .header("User-Agent", "HikariAdBlock-Desktop/1.0")
                    .GET()
                    .build()
                val response = httpClient.send(request, HttpResponse.BodyHandlers.ofString())
                if (response.statusCode() !in 200..299) {
                    return@withContext Result.failure(IllegalStateException("HTTP ${response.statusCode()}"))
                }
                val remoteItems = json.decodeFromString<List<RemoteFilterEntry>>(response.body())
                val existingById = existing.associateBy { it.id }

                val merged = mutableListOf<FilterListItem>()
                for (remote in remoteItems) {
                    val url = remote.originalUrl?.takeIf { it.isNotBlank() } ?: continue
                    val prev = existingById[remote.id]
                    val category = if (remote.category.equals("security", ignoreCase = true)) {
                        FilterCategory.SECURITY
                    } else {
                        FilterCategory.AD
                    }
                    merged.add(
                        FilterListItem(
                            id = remote.id,
                            name = remote.name,
                            url = url,
                            description = remote.description ?: "",
                            isEnabled = prev?.isEnabled ?: remote.isEnabled,
                            isBuiltIn = true,
                            domainCount = prev?.domainCount?.takeIf { it > 0 } ?: remote.ruleCount,
                            lastUpdated = prev?.lastUpdated ?: 0L,
                            category = category
                        )
                    )
                }

                // Preserve user-added custom filter lists
                existing.filter { !it.isBuiltIn }.forEach { merged.add(it) }
                Result.success(merged)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    /**
     * Downloads a filter list from [item.url], validates URL scheme and payload size (max 25 MB),
     * parses Hosts / Adblock / plain domain rules, deduplicates them, and atomically writes
     * a clean domain-per-line cache file for instant startup.
     */
    suspend fun downloadAndCompileFilter(item: FilterListItem): Result<Int> =
        withContext(Dispatchers.IO) {
            try {
                val uri = URI.create(item.url.trim())
                val scheme = uri.scheme?.lowercase()
                if (scheme != "https" && scheme != "http") {
                    return@withContext Result.failure(IllegalArgumentException("Esquema de URL no permitido: $scheme"))
                }
                val request = HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofSeconds(30))
                    .header("User-Agent", "HikariAdBlock-Desktop/1.1")
                    .GET()
                    .build()
                val response = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream())
                if (response.statusCode() !in 200..299) {
                    response.body().close()
                    return@withContext Result.failure(IllegalStateException("HTTP ${response.statusCode()} para ${item.name}"))
                }

                val maxBytes = 25 * 1024 * 1024 // 25 MB safety cap
                val buffer = ByteArray(16 * 1024)
                val baos = java.io.ByteArrayOutputStream()
                response.body().use { input ->
                    var totalRead = 0
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        totalRead += read
                        if (totalRead > maxBytes) {
                            return@withContext Result.failure(IllegalStateException("Lista remota demasiado grande (>25 MB): ${item.name}"))
                        }
                        baos.write(buffer, 0, read)
                    }
                }

                val domains = parseFilterListContent(baos.toString(Charsets.UTF_8))
                val outFile = cacheFileFor(item.id)
                outFile.parentFile?.mkdirs()
                val tmpFile = File(outFile.parentFile, "${outFile.name}.tmp")
                tmpFile.bufferedWriter().use { writer ->
                    for (domain in domains) {
                        writer.write(domain)
                        writer.newLine()
                    }
                }
                if (!tmpFile.renameTo(outFile)) {
                    outFile.writeText(tmpFile.readText())
                    tmpFile.delete()
                }
                Result.success(domains.size)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    fun hasCachedFilter(filterId: String): Boolean {
        val f = cacheFileFor(filterId)
        return f.exists() && f.length() > 0L
    }

    private fun cacheFileFor(filterId: String): File {
        val safeName = filterId.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        return File(cacheDir, "$safeName.domains")
    }

    private fun normalize(domain: String): String =
        domain.trim().trimEnd('.').lowercase()

    private fun matchesSet(domain: String, set: Set<String>): Boolean {
        if (set.isEmpty()) return false
        if (set.contains(domain)) return true
        var d = domain
        while (true) {
            val dot = d.indexOf('.')
            if (dot < 0) break
            d = d.substring(dot + 1)
            if (set.contains(d) || set.contains("*.$d")) return true
        }
        return false
    }

    private fun findInMap(domain: String, map: Map<String, String>): String? {
        if (map.isEmpty()) return null
        map[domain]?.let { return it }
        var d = domain
        while (true) {
            val dot = d.indexOf('.')
            if (dot < 0) break
            d = d.substring(dot + 1)
            map[d]?.let { return it }
            map["*.$d"]?.let { return it }
        }
        return null
    }

    @Serializable
    private data class RemoteFilterEntry(
        val id: String,
        val name: String,
        val description: String? = null,
        val isEnabled: Boolean = false,
        val isBuiltIn: Boolean = true,
        val category: String? = "ads",
        val ruleCount: Int = 0,
        val originalUrl: String? = null
    )

    companion object {
        const val REMOTE_CATALOG_URL =
            "https://raw.githubusercontent.com/pass-with-high-score/blockads-default-filter/refs/heads/main/output/filter_lists.json"

        /**
         * Exact curated DNS-level YouTube ad blocklist from Hikari AdBlock Android.
         * Deliberately excludes googlevideo.com so actual videos play smoothly.
         */
        val YOUTUBE_AD_DOMAINS: Set<String> = setOf(
            "doubleclick.net",
            "googlesyndication.com",
            "googleadservices.com",
            "googletagservices.com",
            "adservice.google.com",
            "ads.youtube.com",
            "s.youtube.com"
        )

        /**
         * Default built-in catalog available immediately before any network sync.
         */
        val DEFAULT_FILTER_LISTS: List<FilterListItem> = listOf(
            FilterListItem(
                id = "stevenblack",
                name = "StevenBlack Unified",
                url = "https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts",
                description = "Unified hosts from multiple curated sources — ads & malware",
                isEnabled = true,
                isBuiltIn = true,
                domainCount = 79947,
                category = FilterCategory.AD
            ),
            FilterListItem(
                id = "adguard_dns",
                name = "AdGuard DNS Filter",
                url = "https://adguardteam.github.io/AdGuardSDNSFilter/Filters/filter.txt",
                description = "Comprehensive AdGuard DNS filter for ads & trackers",
                isEnabled = false,
                isBuiltIn = true,
                domainCount = 176500,
                category = FilterCategory.AD
            ),
            FilterListItem(
                id = "hagezi_light",
                name = "Hagezi Light",
                url = "https://cdn.jsdelivr.net/gh/hagezi/dns-blocklists@latest/adblock/light.txt",
                description = "Basic ad & tracker blocking with minimal false positives",
                isEnabled = false,
                isBuiltIn = true,
                domainCount = 34532,
                category = FilterCategory.AD
            ),
            FilterListItem(
                id = "hagezi_pro",
                name = "Hagezi Multi PRO",
                url = "https://cdn.jsdelivr.net/gh/hagezi/dns-blocklists@latest/adblock/pro.txt",
                description = "Strong balanced ad, tracker, telemetry & scam protection",
                isEnabled = false,
                isBuiltIn = true,
                domainCount = 210000,
                category = FilterCategory.AD
            ),
            FilterListItem(
                id = "oisd_big",
                name = "OISD Big",
                url = "https://big.oisd.nl/domainswild",
                description = "Huge curated domain blocklist designed not to break sites",
                isEnabled = false,
                isBuiltIn = true,
                domainCount = 240000,
                category = FilterCategory.AD
            ),
            FilterListItem(
                id = "stevenblack_gambling",
                name = "StevenBlack Gambling",
                url = "https://raw.githubusercontent.com/StevenBlack/hosts/master/alternates/gambling-only/hosts",
                description = "Block gambling & betting websites",
                isEnabled = false,
                isBuiltIn = true,
                domainCount = 6644,
                category = FilterCategory.AD
            ),
            FilterListItem(
                id = "urlhaus",
                name = "URLHaus Malware",
                url = "https://malware-filter.gitlab.io/malware-filter/urlhaus-filter-hosts-online.txt",
                description = "Blocks active malware & phishing distribution domains",
                isEnabled = true,
                isBuiltIn = true,
                domainCount = 4800,
                category = FilterCategory.SECURITY
            ),
            FilterListItem(
                id = "phishing_army",
                name = "Phishing Army",
                url = "https://phishing.army/download/phishing_army_blocklist_extended.txt",
                description = "Extended community blocklist against phishing domains",
                isEnabled = false,
                isBuiltIn = true,
                domainCount = 12500,
                category = FilterCategory.SECURITY
            )
        )

        /**
         * Embedded offline starter ad/tracker domains so protection is active
         * immediately on first launch even without internet filter downloads.
         */
        val EMBEDDED_STARTER_DOMAINS: Set<String> = setOf(
            "doubleclick.net",
            "googleadservices.com",
            "googlesyndication.com",
            "googletagservices.com",
            "pagead2.googlesyndication.com",
            "adservice.google.com",
            "ads.google.com",
            "google-analytics.com",
            "analytics.google.com",
            "ads.youtube.com",
            "ad.doubleclick.net",
            "adclick.g.doubleclick.net",
            "stats.g.doubleclick.net",
            "cm.g.doubleclick.net",
            "taboola.com",
            "cdn.taboola.com",
            "outbrain.com",
            "widgets.outbrain.com",
            "criteo.com",
            "criteo.net",
            "pubmatic.com",
            "rubiconproject.com",
            "openx.net",
            "adnxs.com",
            "ib.adnxs.com",
            "casalemedia.com",
            "scorecardresearch.com",
            "quantserve.com",
            "moatads.com",
            "adsrvr.org",
            "amazon-adsystem.com",
            "aax.amazon-adsystem.com",
            "fls-na.amazon-adsystem.com",
            "advertising.com",
            "ads.yahoo.com",
            "analytics.yahoo.com",
            "adcolony.com",
            "applovin.com",
            "unityads.unity3d.com",
            "vungle.com",
            "chartboost.com",
            "inmobi.com",
            "mopub.com",
            "branch.io",
            "app.adjust.com",
            "appsflyer.com",
            "mixpanel.com",
            "api.mixpanel.com",
            "segment.io",
            "api.segment.io",
            "hotjar.com",
            "static.hotjar.com",
            "clarity.ms",
            "bat.bing.com",
            "ads.linkedin.com",
            "px.ads.linkedin.com",
            "ads.twitter.com",
            "ads-api.twitter.com",
            "analytics.twitter.com",
            "an.facebook.com",
            "pixel.facebook.com",
            "ads.tiktok.com",
            "analytics.tiktok.com",
            "ads.pinterest.com",
            "events.redditmedia.com",
            "alb.reddit.com",
            "sentry.io",
            "bugsnag.com",
            "telemetry.microsoft.com",
            "vortex.data.microsoft.com",
            "settings-win.data.microsoft.com",
            "watson.telemetry.microsoft.com",
            "metrics.icloud.com",
            "iad.apple.com",
            "iadsdk.apple.com",
            "popads.net",
            "popcash.net",
            "propellerads.com",
            "exoclick.com",
            "juicyads.com",
            "mgid.com",
            "revcontent.com",
            "zedo.com",
            "bidswitch.net",
            "demdex.net",
            "omtrdc.net",
            "2o7.net",
            "krxd.net",
            "bluekai.com",
            "exelator.com",
            "rlcdn.com",
            "tapad.com",
            "mathtag.com",
            "turn.com",
            "sharethrough.com",
            "triplelift.com",
            "indexww.com",
            "33across.com",
            "spotxchange.com",
            "teads.tv",
            "smartadserver.com",
            "yieldmo.com",
            "media.net",
            "serving-sys.com",
            "flashtalking.com",
            "innovid.com",
            "doubleverify.com",
            "adsafeprotected.com"
        )

        /**
         * Parses Hosts files (`0.0.0.0 ad.com`), Adblock DNS rules (`||ad.com^`),
         * and plain domain/wildcard lists into a clean deduplicated domain set.
         */
        fun parseFilterListContent(content: String): Set<String> {
            val blocked = HashSet<String>(4096)
            val exceptions = HashSet<String>()

            for (rawLine in content.lineSequence()) {
                val line = rawLine.trim()
                if (line.isEmpty() || line.startsWith("#") || line.startsWith("!") || line.startsWith("[")) {
                    continue
                }
                // Skip cosmetic / element hiding rules
                if (line.contains("##") || line.contains("#@#") || line.contains("#?#")) {
                    continue
                }

                // Adblock exception rule: @@||domain.com^
                if (line.startsWith("@@||")) {
                    val domain = extractAdblockDomain(line.removePrefix("@@||"))
                    if (domain.isNotEmpty()) exceptions.add(domain)
                    continue
                }

                // Adblock block rule: ||domain.com^
                if (line.startsWith("||")) {
                    val domain = extractAdblockDomain(line.removePrefix("||"))
                    if (domain.isNotEmpty()) blocked.add(domain)
                    continue
                }

                // Hosts format: 0.0.0.0 domain.com  OR  127.0.0.1 domain.com
                if (line.startsWith("0.0.0.0") || line.startsWith("127.0.0.1") || line.startsWith("::")) {
                    val noComment = line.substringBefore('#').trim()
                    val parts = noComment.split(Regex("\\s+"))
                    for (i in 1 until parts.size) {
                        val candidate = DomainSanitizer.sanitizeDomain(parts[i])
                        if (isBlockableDomain(candidate)) {
                            blocked.add(candidate)
                        }
                    }
                    continue
                }

                // Plain domain / wildcard format
                if (!line.contains('/') && !line.contains(' ') && !line.contains('$')) {
                    val candidate = DomainSanitizer.sanitizeDomain(line.substringBefore('#'))
                    if (isBlockableDomain(candidate)) {
                        blocked.add(candidate)
                    }
                }
            }

            blocked.removeAll(exceptions)
            return blocked
        }

        private fun extractAdblockDomain(afterPrefix: String): String {
            // Skip path-specific rules that cannot be blocked purely at DNS level
            val withoutOptions = afterPrefix.substringBefore('$')
            val caretIdx = withoutOptions.indexOf('^')
            val hostPart = if (caretIdx >= 0) {
                val tail = withoutOptions.substring(caretIdx + 1)
                if (tail.isNotEmpty()) return ""
                withoutOptions.substring(0, caretIdx)
            } else {
                withoutOptions
            }
            if (hostPart.contains('/') || hostPart.contains('?') || hostPart.contains('=')) {
                return ""
            }
            val clean = DomainSanitizer.sanitizeDomain(hostPart)
            return if (isBlockableDomain(clean)) clean else ""
        }

        private fun isBlockableDomain(domain: String): Boolean {
            if (domain.isEmpty() || !domain.contains('.')) return false
            if (domain == "localhost" || domain == "localhost.localdomain" ||
                domain == "local" || domain == "broadcasthost" ||
                domain == "ip6-localhost" || domain == "ip6-loopback" ||
                domain == "0.0.0.0"
            ) return false
            return true
        }
    }
}
