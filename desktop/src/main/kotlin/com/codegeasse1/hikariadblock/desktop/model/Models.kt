package com.codegeasse1.hikariadblock.desktop.model

import kotlinx.serialization.Serializable

@Serializable
enum class DnsProtocol(val label: String, val description: String) {
    DOH("DoH (HTTPS)", "DNS-over-HTTPS (RFC 8484) — encrypted"),
    DOT("DoT (TLS)", "DNS-over-TLS (RFC 7858) — port 853"),
    PLAIN("UDP / Plain", "Standard UDP DNS on port 53")
}

@Serializable
enum class BlockResponseType(val label: String, val description: String) {
    CUSTOM_IP("0.0.0.0 / ::", "Instant null-route IP (fastest page load)"),
    NXDOMAIN("NXDOMAIN", "Domain does not exist"),
    REFUSED("REFUSED", "Query refused by DNS server")
}

@Serializable
enum class DnsCategory {
    STANDARD,
    PRIVACY,
    FAMILY,
    CUSTOM
}

@Serializable
data class DnsProvider(
    val id: String,
    val name: String,
    val category: DnsCategory,
    val ipAddress: String,
    val dohUrl: String? = null,
    val dotHost: String? = null,
    val description: String
)

object DnsProviders {
    val CLOUDFLARE = DnsProvider(
        id = "cloudflare",
        name = "Cloudflare DNS",
        category = DnsCategory.PRIVACY,
        ipAddress = "1.1.1.1",
        dohUrl = "https://cloudflare-dns.com/dns-query",
        dotHost = "one.one.one.one",
        description = "Privacy-focused, fastest global DNS resolver"
    )

    val ADGUARD = DnsProvider(
        id = "adguard",
        name = "AdGuard DNS",
        category = DnsCategory.PRIVACY,
        ipAddress = "94.140.14.14",
        dohUrl = "https://dns.adguard-dns.com/dns-query",
        dotHost = "dns.adguard-dns.com",
        description = "Blocks ads and trackers upstream at DNS level"
    )

    val QUAD9 = DnsProvider(
        id = "quad9",
        name = "Quad9",
        category = DnsCategory.PRIVACY,
        ipAddress = "9.9.9.9",
        dohUrl = "https://dns.quad9.net/dns-query",
        dotHost = "dns.quad9.net",
        description = "Security and threat-blocking non-profit DNS"
    )

    val GOOGLE = DnsProvider(
        id = "google",
        name = "Google DNS",
        category = DnsCategory.STANDARD,
        ipAddress = "8.8.8.8",
        dohUrl = "https://dns.google/dns-query",
        dotHost = "dns.google",
        description = "Fast and reliable global DNS by Google"
    )

    val MULLVAD = DnsProvider(
        id = "mullvad",
        name = "Mullvad DNS",
        category = DnsCategory.PRIVACY,
        ipAddress = "194.242.2.2",
        dohUrl = "https://dns.mullvad.net/dns-query",
        dotHost = "dns.mullvad.net",
        description = "Audited no-logging DNS by Mullvad VPN"
    )

    val CLOUDFLARE_FAMILY = DnsProvider(
        id = "cloudflare_family",
        name = "Cloudflare Family",
        category = DnsCategory.FAMILY,
        ipAddress = "1.1.1.3",
        dohUrl = "https://family.cloudflare-dns.com/dns-query",
        dotHost = "family.cloudflare-dns.com",
        description = "Blocks malware and adult content"
    )

    val OPENDNS = DnsProvider(
        id = "opendns",
        name = "OpenDNS",
        category = DnsCategory.STANDARD,
        ipAddress = "208.67.222.222",
        dohUrl = "https://doh.opendns.com/dns-query",
        dotHost = "dns.opendns.com",
        description = "Reliable Cisco DNS with phishing protection"
    )

    val OPENDNS_FAMILY = DnsProvider(
        id = "opendns_family",
        name = "OpenDNS Family Shield",
        category = DnsCategory.FAMILY,
        ipAddress = "208.67.222.123",
        dohUrl = "https://doh.familyshield.opendns.com/dns-query",
        dotHost = "familyshield.opendns.com",
        description = "Family-safe DNS blocking adult content"
    )

    val ALL_PROVIDERS = listOf(
        CLOUDFLARE,
        ADGUARD,
        QUAD9,
        GOOGLE,
        MULLVAD,
        CLOUDFLARE_FAMILY,
        OPENDNS,
        OPENDNS_FAMILY
    )

    fun getById(id: String): DnsProvider = ALL_PROVIDERS.find { it.id == id } ?: CLOUDFLARE
}

@Serializable
enum class FilterCategory {
    AD,
    SECURITY
}

@Serializable
data class FilterListItem(
    val id: String,
    val name: String,
    val url: String,
    val description: String = "",
    val isEnabled: Boolean = false,
    val isBuiltIn: Boolean = true,
    val domainCount: Int = 0,
    val lastUpdated: Long = 0L,
    val category: FilterCategory = FilterCategory.AD
)

@Serializable
enum class RuleType {
    BLOCK,
    ALLOW,
    COMMENT
}

@Serializable
data class CustomDnsRule(
    val id: String,
    val rule: String,
    val ruleType: RuleType,
    val domain: String,
    val isEnabled: Boolean = true,
    val createdAt: Long = System.currentTimeMillis()
)

@Serializable
data class ProtectionProfile(
    val id: String,
    val name: String,
    val description: String,
    val safeSearchEnabled: Boolean = false,
    val youtubeRestrictedMode: Boolean = false,
    val youtubeAdBlockEnabled: Boolean = true,
    val recommendedFilterIds: List<String> = emptyList(),
    val preferredDnsProviderId: String? = null
)

object ProtectionProfiles {
    val DEFAULT = ProtectionProfile(
        id = "default",
        name = "Default",
        description = "Balanced ad & tracker protection with minimal false positives",
        safeSearchEnabled = false,
        youtubeRestrictedMode = false,
        youtubeAdBlockEnabled = true,
        recommendedFilterIds = listOf("stevenblack", "adguard_dns"),
        preferredDnsProviderId = "cloudflare"
    )

    val STRICT = ProtectionProfile(
        id = "strict",
        name = "Strict",
        description = "Aggressive ads, trackers, telemetry & malware blocking",
        safeSearchEnabled = false,
        youtubeRestrictedMode = false,
        youtubeAdBlockEnabled = true,
        recommendedFilterIds = listOf("stevenblack", "adguard_dns", "hagezi_pro", "oisd_big", "urlhaus"),
        preferredDnsProviderId = "quad9"
    )

    val FAMILY = ProtectionProfile(
        id = "family",
        name = "Family",
        description = "SafeSearch, YouTube Restricted Mode & family-safe DNS",
        safeSearchEnabled = true,
        youtubeRestrictedMode = true,
        youtubeAdBlockEnabled = true,
        recommendedFilterIds = listOf("stevenblack", "adguard_dns", "stevenblack_gambling"),
        preferredDnsProviderId = "cloudflare_family"
    )

    val GAMING = ProtectionProfile(
        id = "gaming",
        name = "Gaming",
        description = "Low-latency DNS with lightweight ad blocking so games never break",
        safeSearchEnabled = false,
        youtubeRestrictedMode = false,
        youtubeAdBlockEnabled = true,
        recommendedFilterIds = listOf("hagezi_light"),
        preferredDnsProviderId = "cloudflare"
    )

    val ALL = listOf(DEFAULT, STRICT, FAMILY, GAMING)

    fun getById(id: String): ProtectionProfile = ALL.find { it.id == id } ?: DEFAULT
}

@Serializable
enum class BlockReason {
    NONE,
    FILTER_LIST,
    SECURITY,
    CUSTOM_RULE,
    YOUTUBE_ADS,
    SAFESEARCH
}

@Serializable
data class DnsLogEntry(
    val id: Long,
    val timestamp: Long,
    val domain: String,
    val queryType: String,
    val isBlocked: Boolean,
    val blockReason: BlockReason = BlockReason.NONE,
    val matchedList: String = "",
    val responseSummary: String = "",
    val latencyMs: Long = 0L,
    val clientAddress: String = "127.0.0.1"
)

@Serializable
enum class ProtectionMode {
    LOCAL_DNS,
    HOSTS_FILE
}

@Serializable
enum class AppLanguage(val code: String, val displayName: String) {
    ES("es", "Español"),
    EN("en", "English")
}

@Serializable
data class DesktopSettings(
    val protectionMode: ProtectionMode = ProtectionMode.LOCAL_DNS,
    val dnsProviderId: String = DnsProviders.CLOUDFLARE.id,
    val customDnsIp: String = "1.1.1.1",
    val customDohUrl: String = "https://cloudflare-dns.com/dns-query",
    val customDotHost: String = "one.one.one.one",
    val useCustomDns: Boolean = false,
    val fallbackDnsIp: String = "9.9.9.9",
    val dnsProtocol: DnsProtocol = DnsProtocol.DOH,
    val listenAddress: String = "127.0.0.1",
    val listenPort: Int = 53,
    val autoConfigureSystemDns: Boolean = true,
    val blockResponseType: BlockResponseType = BlockResponseType.CUSTOM_IP,
    val blockYoutubeAds: Boolean = true,
    val safeSearchEnabled: Boolean = false,
    val youtubeRestrictedMode: Boolean = false,
    val recordLogs: Boolean = true,
    val activeProfileId: String = ProtectionProfiles.DEFAULT.id,
    val autoStartProtection: Boolean = false,
    val minimizeToTray: Boolean = true,
    val themeMode: String = "dark",
    val accentColor: String = "green",
    val language: AppLanguage = AppLanguage.ES
)

@Serializable
data class PersistentState(
    val settings: DesktopSettings = DesktopSettings(),
    val filterLists: List<FilterListItem> = emptyList(),
    val customRules: List<CustomDnsRule> = emptyList(),
    val whitelist: List<String> = emptyList(),
    val blocklist: List<String> = emptyList(),
    val totalQueries: Long = 0L,
    val totalBlocked: Long = 0L,
    val totalThreatsBlocked: Long = 0L
)

@Serializable
data class SettingsBackup(
    val version: Int = 1,
    val exportedAt: Long = System.currentTimeMillis(),
    val settings: DesktopSettings,
    val filterLists: List<FilterListItem>,
    val customRules: List<CustomDnsRule>,
    val whitelist: List<String>,
    val blocklist: List<String>
)

data class HourlyBucket(
    val hourLabel: String,
    val total: Int,
    val blocked: Int
)

data class DomainCount(
    val domain: String,
    val count: Int,
    val reason: BlockReason
)

data class DesktopUiStats(
    val totalQueries: Long = 0L,
    val blockedQueries: Long = 0L,
    val threatsBlocked: Long = 0L,
    val activeFilterRules: Int = 0,
    val cacheSize: Int = 0,
    val hourlyBuckets: List<HourlyBucket> = emptyList(),
    val topBlockedDomains: List<DomainCount> = emptyList(),
    val reasonCounts: Map<BlockReason, Int> = emptyMap()
) {
    val blockRatePercent: Double
        get() = if (totalQueries == 0L) 0.0 else (blockedQueries.toDouble() / totalQueries.toDouble()) * 100.0
}
