package com.codegeasse1.hikariadblock.desktop.data

import com.codegeasse1.hikariadblock.desktop.engine.DesktopFilterEngine
import com.codegeasse1.hikariadblock.desktop.engine.LocalDnsServer
import com.codegeasse1.hikariadblock.desktop.engine.UpstreamDnsClient
import com.codegeasse1.hikariadblock.desktop.model.*
import com.codegeasse1.hikariadblock.desktop.system.DesktopOs
import com.codegeasse1.hikariadblock.desktop.system.HostsStatus
import com.codegeasse1.hikariadblock.desktop.system.SystemIntegrator
import com.codegeasse1.hikariadblock.desktop.util.CustomRuleParser
import com.codegeasse1.hikariadblock.desktop.util.DomainSanitizer
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

data class DomainTestResult(
    val domain: String,
    val isBlocked: Boolean,
    val reason: BlockReason,
    val matchedList: String
)

data class AppUiState(
    val isProtected: Boolean = false,
    val isBusy: Boolean = false,
    val isUpdatingFilters: Boolean = false,
    val statusMessage: String? = null,
    val errorBanner: String? = null,
    val manualCommandHint: String? = null,
    val listeningEndpoint: String = "",
    val systemDnsConfigured: Boolean = false,
    val os: DesktopOs = SystemIntegrator.currentOs,
    val isElevated: Boolean = false,
    val hostsStatus: HostsStatus = HostsStatus(SystemIntegrator.getHostsFile().absolutePath, false, 0, false),
    val settings: DesktopSettings = DesktopSettings(),
    val filterLists: List<FilterListItem> = emptyList(),
    val customRules: List<CustomDnsRule> = emptyList(),
    val whitelist: List<String> = emptyList(),
    val blocklist: List<String> = emptyList(),
    val logs: List<DnsLogEntry> = emptyList(),
    val stats: DesktopUiStats = DesktopUiStats(),
    val lastDomainTest: DomainTestResult? = null
)

/**
 * Central desktop application controller connecting persistent storage,
 * the live DNS/filter engine, OS integration, and Compose UI state.
 */
class AppController(
    private val store: DesktopStore = DesktopStore(SystemIntegrator.getAppDataDir())
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val filterEngine = DesktopFilterEngine(store.filterCacheDir)
    private val upstreamClient = UpstreamDnsClient()

    private val recentLogs = CopyOnWriteArrayList<DnsLogEntry>()
    private val hourFormatter = DateTimeFormatter.ofPattern("HH:00").withZone(ZoneId.systemDefault())

    private val dnsServer = LocalDnsServer(
        filterEngine = filterEngine,
        upstreamClient = upstreamClient,
        onQueryProcessed = ::onDnsQueryProcessed
    )

    private val _uiState = MutableStateFlow(AppUiState())
    val uiState: StateFlow<AppUiState> = _uiState.asStateFlow()

    @Volatile
    private var persistentState: PersistentState = store.loadState()

    @Volatile
    private var lastPersistMs: Long = 0L

    init {
        val loaded = persistentState
        val elevated = SystemIntegrator.isElevated()
        val hostsStatus = SystemIntegrator.inspectHostsStatus()

        _uiState.value = AppUiState(
            os = SystemIntegrator.currentOs,
            isElevated = elevated,
            hostsStatus = hostsStatus,
            settings = loaded.settings,
            filterLists = loaded.filterLists,
            customRules = loaded.customRules,
            whitelist = loaded.whitelist,
            blocklist = loaded.blocklist,
            stats = DesktopUiStats(
                totalQueries = loaded.totalQueries,
                blockedQueries = loaded.totalBlocked,
                threatsBlocked = loaded.totalThreatsBlocked
            )
        )

        syncEngineRuntimeConfig(loaded.settings)

        scope.launch {
            rebuildFilterSnapshot()
            if (loaded.settings.autoStartProtection) {
                toggleProtection()
            }
        }
    }

    fun clearBanner() {
        _uiState.update { it.copy(statusMessage = null, errorBanner = null, manualCommandHint = null) }
    }

    fun toggleProtection() {
        if (_uiState.value.isProtected) {
            stopProtection()
        } else {
            startProtection()
        }
    }

    fun startProtection() {
        scope.launch {
            _uiState.update { it.copy(isBusy = true, errorBanner = null, manualCommandHint = null) }
            val settings = _uiState.value.settings
            syncEngineRuntimeConfig(settings)

            if (settings.protectionMode == ProtectionMode.HOSTS_FILE) {
                val domains = filterEngine.getBlockedDomainsForHosts()
                val res = SystemIntegrator.applyHostsFile(domains)
                val updatedHosts = SystemIntegrator.inspectHostsStatus()
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        isProtected = res.success || updatedHosts.isApplied,
                        hostsStatus = updatedHosts,
                        listeningEndpoint = if (res.success) "Hosts (${domains.size})" else "",
                        statusMessage = if (res.success) res.message else null,
                        errorBanner = if (!res.success) res.message else null,
                        manualCommandHint = res.manualCommand
                    )
                }
                return@launch
            }

            // Local DNS mode
            var startResult = dnsServer.start(settings.listenAddress, settings.listenPort)
            var fallbackNotice: String? = null

            // If port 53 failed (usually permission denied without Admin/root), automatically try 15353
            if (startResult.isFailure && settings.listenPort == 53) {
                val altResult = dnsServer.start(settings.listenAddress, 15353)
                if (altResult.isSuccess) {
                    startResult = altResult
                    fallbackNotice = "Port 53 requires Admin/root privileges — started local DNS on ${settings.listenAddress}:15353."
                }
            }

            if (startResult.isFailure) {
                val err = startResult.exceptionOrNull()?.message ?: "Failed to bind DNS port"
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        isProtected = false,
                        errorBanner = "Could not start local DNS server: $err"
                    )
                }
                return@launch
            }

            val boundPort = startResult.getOrThrow()
            var sysConfigured = false
            var sysHint: String? = null
            var sysMsg = fallbackNotice

            if (settings.autoConfigureSystemDns && boundPort == 53) {
                val sysRes = SystemIntegrator.applySystemDns(settings.listenAddress)
                sysConfigured = sysRes.success
                if (sysRes.success) {
                    sysMsg = sysRes.message
                } else {
                    sysHint = sysRes.manualCommand
                    sysMsg = "${sysRes.message} Local DNS is listening on ${settings.listenAddress}:53."
                }
            } else if (boundPort != 53 && fallbackNotice != null) {
                sysHint = SystemIntegrator.getManualEnableDnsCommand(settings.listenAddress)
            }

            _uiState.update {
                it.copy(
                    isBusy = false,
                    isProtected = true,
                    listeningEndpoint = "${settings.listenAddress}:$boundPort",
                    systemDnsConfigured = sysConfigured,
                    statusMessage = if (sysHint == null) (sysMsg ?: "Protection active on ${settings.listenAddress}:$boundPort") else null,
                    errorBanner = if (sysHint != null) sysMsg else null,
                    manualCommandHint = sysHint
                )
            }
        }
    }

    fun stopProtection() {
        scope.launch {
            _uiState.update { it.copy(isBusy = true, errorBanner = null, manualCommandHint = null) }
            val wasSystemConfigured = _uiState.value.systemDnsConfigured
            val mode = _uiState.value.settings.protectionMode

            if (dnsServer.isRunning) {
                dnsServer.stop()
            }

            var message = "Protection paused."
            if (wasSystemConfigured) {
                val res = SystemIntegrator.restoreSystemDns()
                message = res.message
            } else if (mode == ProtectionMode.HOSTS_FILE) {
                val res = SystemIntegrator.removeHostsFileBlock()
                message = res.message
            }

            _uiState.update {
                it.copy(
                    isBusy = false,
                    isProtected = false,
                    listeningEndpoint = "",
                    systemDnsConfigured = false,
                    hostsStatus = SystemIntegrator.inspectHostsStatus(),
                    statusMessage = message
                )
            }
        }
    }

    /**
     * Called on JVM shutdown to make sure we never leave the user's system DNS pointing to a dead server.
     */
    fun shutdownCleanly() {
        if (dnsServer.isRunning) {
            dnsServer.stop()
        }
        if (_uiState.value.systemDnsConfigured) {
            runBlocking {
                SystemIntegrator.restoreSystemDns()
            }
        }
        store.saveState(persistentState)
        scope.cancel()
    }

    // ─── Filter Lists ─────────────────────────────────────────────────────

    fun toggleFilterList(id: String, enabled: Boolean) {
        val updated = _uiState.value.filterLists.map {
            if (it.id == id) it.copy(isEnabled = enabled) else it
        }
        updatePersistent(persistentState.copy(filterLists = updated))
        scope.launch {
            val target = updated.find { it.id == id }
            if (enabled && target != null && !filterEngine.hasCachedFilter(target.id)) {
                _uiState.update { it.copy(isUpdatingFilters = true) }
                val res = filterEngine.downloadAndCompileFilter(target)
                if (res.isSuccess) {
                    val count = res.getOrThrow()
                    val withCount = _uiState.value.filterLists.map {
                        if (it.id == id) it.copy(domainCount = count, lastUpdated = System.currentTimeMillis()) else it
                    }
                    updatePersistent(persistentState.copy(filterLists = withCount))
                }
                _uiState.update { it.copy(isUpdatingFilters = false) }
            }
            rebuildFilterSnapshot()
        }
    }

    fun addCustomFilterList(name: String, url: String, description: String, category: FilterCategory) {
        val cleanName = name.trim()
        val cleanUrl = url.trim()
        if (cleanName.isEmpty() || (!cleanUrl.startsWith("http://") && !cleanUrl.startsWith("https://"))) {
            _uiState.update { it.copy(errorBanner = "Please enter a valid filter name and http(s) URL.") }
            return
        }
        val item = FilterListItem(
            id = "custom_${UUID.randomUUID().toString().take(8)}",
            name = cleanName,
            url = cleanUrl,
            description = description.trim().ifEmpty { "Custom filter list" },
            isEnabled = true,
            isBuiltIn = false,
            category = category
        )
        val updated = _uiState.value.filterLists + item
        updatePersistent(persistentState.copy(filterLists = updated))
        scope.launch {
            updateSingleFilter(item.id)
        }
    }

    fun deleteCustomFilterList(id: String) {
        val updated = _uiState.value.filterLists.filterNot { it.id == id && !it.isBuiltIn }
        updatePersistent(persistentState.copy(filterLists = updated))
        scope.launch { rebuildFilterSnapshot() }
    }

    fun updateSingleFilter(id: String) {
        scope.launch {
            val target = _uiState.value.filterLists.find { it.id == id } ?: return@launch
            _uiState.update { it.copy(isUpdatingFilters = true, errorBanner = null) }
            val res = filterEngine.downloadAndCompileFilter(target)
            if (res.isSuccess) {
                val count = res.getOrThrow()
                val updated = _uiState.value.filterLists.map {
                    if (it.id == id) it.copy(domainCount = count, lastUpdated = System.currentTimeMillis()) else it
                }
                updatePersistent(persistentState.copy(filterLists = updated))
                rebuildFilterSnapshot()
                _uiState.update {
                    it.copy(
                        isUpdatingFilters = false,
                        statusMessage = "${target.name} updated ($count domains)."
                    )
                }
            } else {
                _uiState.update {
                    it.copy(
                        isUpdatingFilters = false,
                        errorBanner = "Failed to download ${target.name}: ${res.exceptionOrNull()?.message}"
                    )
                }
            }
        }
    }

    fun updateAllFilters() {
        scope.launch {
            _uiState.update { it.copy(isUpdatingFilters = true, errorBanner = null) }

            // First sync Hikari's remote catalog from GitHub
            val synced = filterEngine.syncRemoteCatalog(_uiState.value.filterLists)
            var currentLists = synced.getOrElse { _uiState.value.filterLists }
            if (synced.isSuccess) {
                updatePersistent(persistentState.copy(filterLists = currentLists))
            }

            var updatedCount = 0
            var totalDomains = 0
            val mutable = currentLists.toMutableList()
            for (i in mutable.indices) {
                val item = mutable[i]
                if (!item.isEnabled) continue
                val res = filterEngine.downloadAndCompileFilter(item)
                if (res.isSuccess) {
                    val count = res.getOrThrow()
                    mutable[i] = item.copy(domainCount = count, lastUpdated = System.currentTimeMillis())
                    updatedCount++
                    totalDomains += count
                }
            }

            updatePersistent(persistentState.copy(filterLists = mutable))
            val activeUnique = rebuildFilterSnapshot()
            _uiState.update {
                it.copy(
                    isUpdatingFilters = false,
                    statusMessage = "Updated $updatedCount enabled filter list(s) — $activeUnique unique rules active."
                )
            }
        }
    }

    // ─── Domain Rules & Custom Adblock Rules ──────────────────────────────

    fun addWhitelistDomain(raw: String) {
        val domain = DomainSanitizer.sanitizeDomain(raw)
        if (domain.isEmpty()) {
            _uiState.update { it.copy(errorBanner = "Invalid domain: $raw") }
            return
        }
        val current = _uiState.value.whitelist
        if (domain in current) return
        val updatedWhitelist = (current + domain).sorted()
        val updatedBlocklist = _uiState.value.blocklist.filterNot { it == domain }
        updatePersistent(persistentState.copy(whitelist = updatedWhitelist, blocklist = updatedBlocklist))
        scope.launch {
            rebuildFilterSnapshot()
            _uiState.update { it.copy(statusMessage = "Allowed $domain (instant).") }
        }
    }

    fun removeWhitelistDomain(domain: String) {
        val updated = _uiState.value.whitelist.filterNot { it == domain }
        updatePersistent(persistentState.copy(whitelist = updated))
        scope.launch { rebuildFilterSnapshot() }
    }

    fun addBlocklistDomain(raw: String) {
        val domain = DomainSanitizer.sanitizeDomain(raw)
        if (domain.isEmpty()) {
            _uiState.update { it.copy(errorBanner = "Invalid domain: $raw") }
            return
        }
        val current = _uiState.value.blocklist
        if (domain in current) return
        val updatedBlocklist = (current + domain).sorted()
        val updatedWhitelist = _uiState.value.whitelist.filterNot { it == domain }
        updatePersistent(persistentState.copy(blocklist = updatedBlocklist, whitelist = updatedWhitelist))
        scope.launch {
            rebuildFilterSnapshot()
            _uiState.update { it.copy(statusMessage = "Blocked $domain (instant).") }
        }
    }

    fun removeBlocklistDomain(domain: String) {
        val updated = _uiState.value.blocklist.filterNot { it == domain }
        updatePersistent(persistentState.copy(blocklist = updated))
        scope.launch { rebuildFilterSnapshot() }
    }

    fun addCustomRule(rawText: String) {
        val parsed = CustomRuleParser.parseRules(rawText)
        if (parsed.isEmpty()) {
            _uiState.update { it.copy(errorBanner = "No valid Adblock/DNS rules found.") }
            return
        }
        val existingRules = _uiState.value.customRules.map { it.rule }.toSet()
        val newRules = parsed.filterNot { it.rule in existingRules }
        val updated = _uiState.value.customRules + newRules
        updatePersistent(persistentState.copy(customRules = updated))
        scope.launch {
            rebuildFilterSnapshot()
            _uiState.update { it.copy(statusMessage = "Added ${newRules.size} custom rule(s).") }
        }
    }

    fun toggleCustomRule(id: String, enabled: Boolean) {
        val updated = _uiState.value.customRules.map {
            if (it.id == id) it.copy(isEnabled = enabled) else it
        }
        updatePersistent(persistentState.copy(customRules = updated))
        scope.launch { rebuildFilterSnapshot() }
    }

    fun deleteCustomRule(id: String) {
        val updated = _uiState.value.customRules.filterNot { it.id == id }
        updatePersistent(persistentState.copy(customRules = updated))
        scope.launch { rebuildFilterSnapshot() }
    }

    fun exportCustomRulesText(): String =
        _uiState.value.customRules.joinToString("\n") { it.rule }

    // ─── Domain Tester & Query Logs ───────────────────────────────────────

    fun testDomain(raw: String) {
        val domain = DomainSanitizer.sanitizeDomain(raw)
        if (domain.isEmpty()) {
            _uiState.update { it.copy(errorBanner = "Enter a valid domain to test (e.g. ads.youtube.com)") }
            return
        }
        val match = filterEngine.evaluate(domain)
        _uiState.update {
            it.copy(
                lastDomainTest = DomainTestResult(
                    domain = domain,
                    isBlocked = match.isBlocked,
                    reason = match.reason,
                    matchedList = match.matchedList
                )
            )
        }
    }

    fun clearLogs() {
        recentLogs.clear()
        _uiState.update {
            it.copy(
                logs = emptyList(),
                stats = it.stats.copy(
                    hourlyBuckets = emptyList(),
                    topBlockedDomains = emptyList(),
                    reasonCounts = emptyMap()
                ),
                statusMessage = "Query log cleared."
            )
        }
    }

    fun resetStatistics() {
        recentLogs.clear()
        updatePersistent(
            persistentState.copy(
                totalQueries = 0L,
                totalBlocked = 0L,
                totalThreatsBlocked = 0L
            )
        )
        _uiState.update {
            it.copy(
                logs = emptyList(),
                stats = DesktopUiStats(
                    activeFilterRules = filterEngine.activeRuleCount,
                    cacheSize = upstreamClient.cacheSize
                ),
                statusMessage = "Statistics reset."
            )
        }
    }

    // ─── Settings, Profiles & System Tools ────────────────────────────────

    fun updateSettings(transform: (DesktopSettings) -> DesktopSettings) {
        val oldSettings = _uiState.value.settings
        val newSettings = transform(oldSettings)
        updatePersistent(persistentState.copy(settings = newSettings))
        syncEngineRuntimeConfig(newSettings)

        if (oldSettings.blockYoutubeAds != newSettings.blockYoutubeAds) {
            scope.launch { rebuildFilterSnapshot() }
        }
        if (oldSettings.dnsProviderId != newSettings.dnsProviderId ||
            oldSettings.dnsProtocol != newSettings.dnsProtocol ||
            oldSettings.useCustomDns != newSettings.useCustomDns ||
            oldSettings.customDnsIp != newSettings.customDnsIp ||
            oldSettings.customDohUrl != newSettings.customDohUrl ||
            oldSettings.safeSearchEnabled != newSettings.safeSearchEnabled ||
            oldSettings.youtubeRestrictedMode != newSettings.youtubeRestrictedMode
        ) {
            upstreamClient.clearCache()
        }
    }

    fun applyProfile(profileId: String) {
        val profile = ProtectionProfiles.getById(profileId)
        val recommended = profile.recommendedFilterIds.toSet()
        val updatedLists = _uiState.value.filterLists.map { list ->
            if (list.isBuiltIn) {
                list.copy(isEnabled = list.id in recommended)
            } else {
                list
            }
        }
        val updatedSettings = _uiState.value.settings.copy(
            activeProfileId = profile.id,
            safeSearchEnabled = profile.safeSearchEnabled,
            youtubeRestrictedMode = profile.youtubeRestrictedMode,
            blockYoutubeAds = profile.youtubeAdBlockEnabled,
            dnsProviderId = profile.preferredDnsProviderId ?: _uiState.value.settings.dnsProviderId,
            useCustomDns = false
        )
        updatePersistent(persistentState.copy(settings = updatedSettings, filterLists = updatedLists))
        syncEngineRuntimeConfig(updatedSettings)
        upstreamClient.clearCache()

        scope.launch {
            rebuildFilterSnapshot()
            _uiState.update { it.copy(statusMessage = "Switched to ${profile.name} profile.") }
        }
    }

    fun applyHostsFileNow() {
        scope.launch {
            _uiState.update { it.copy(isBusy = true, errorBanner = null, manualCommandHint = null) }
            val domains = filterEngine.getBlockedDomainsForHosts()
            val res = SystemIntegrator.applyHostsFile(domains)
            _uiState.update {
                it.copy(
                    isBusy = false,
                    hostsStatus = SystemIntegrator.inspectHostsStatus(),
                    statusMessage = if (res.success) res.message else null,
                    errorBanner = if (!res.success) res.message else null,
                    manualCommandHint = res.manualCommand
                )
            }
        }
    }

    fun removeHostsFileNow() {
        scope.launch {
            _uiState.update { it.copy(isBusy = true, errorBanner = null, manualCommandHint = null) }
            val res = SystemIntegrator.removeHostsFileBlock()
            _uiState.update {
                it.copy(
                    isBusy = false,
                    hostsStatus = SystemIntegrator.inspectHostsStatus(),
                    statusMessage = if (res.success) res.message else null,
                    errorBanner = if (!res.success) res.message else null
                )
            }
        }
    }

    fun applySystemDnsNow() {
        scope.launch {
            val ip = _uiState.value.settings.listenAddress
            val res = SystemIntegrator.applySystemDns(ip)
            _uiState.update {
                it.copy(
                    systemDnsConfigured = res.success || it.systemDnsConfigured,
                    statusMessage = if (res.success) res.message else null,
                    errorBanner = if (!res.success) res.message else null,
                    manualCommandHint = res.manualCommand
                )
            }
        }
    }

    fun restoreSystemDnsNow() {
        scope.launch {
            val res = SystemIntegrator.restoreSystemDns()
            _uiState.update {
                it.copy(
                    systemDnsConfigured = if (res.success) false else it.systemDnsConfigured,
                    statusMessage = if (res.success) res.message else null,
                    errorBanner = if (!res.success) res.message else null,
                    manualCommandHint = res.manualCommand
                )
            }
        }
    }

    fun flushDnsCaches() {
        upstreamClient.clearCache()
        scope.launch {
            val res = SystemIntegrator.flushDnsCache()
            _uiState.update {
                it.copy(
                    stats = it.stats.copy(cacheSize = 0),
                    statusMessage = if (res.success) "Hikari + OS DNS cache flushed." else "Hikari DNS cache cleared."
                )
            }
        }
    }

    fun exportBackupToFile(): File {
        val outFile = File(store.dataDir, "hikari-desktop-backup.json")
        outFile.writeText(store.exportBackupJson(persistentState))
        _uiState.update { it.copy(statusMessage = "Backup saved to ${outFile.absolutePath}") }
        return outFile
    }

    fun importBackupFromJson(rawJson: String) {
        val parsed = store.parseBackupJson(rawJson)
        if (parsed.isFailure) {
            _uiState.update { it.copy(errorBanner = "Invalid backup JSON: ${parsed.exceptionOrNull()?.message}") }
            return
        }
        val b = parsed.getOrThrow()
        val updated = persistentState.copy(
            settings = b.settings,
            filterLists = b.filterLists.ifEmpty { DesktopFilterEngine.DEFAULT_FILTER_LISTS },
            customRules = b.customRules,
            whitelist = b.whitelist,
            blocklist = b.blocklist
        )
        updatePersistent(updated)
        syncEngineRuntimeConfig(b.settings)
        scope.launch {
            rebuildFilterSnapshot()
            _uiState.update { it.copy(statusMessage = "Settings backup imported successfully.") }
        }
    }

    // ─── Internal Helpers ─────────────────────────────────────────────────

    private suspend fun rebuildFilterSnapshot(): Int {
        val state = persistentState
        val count = filterEngine.rebuildSnapshot(
            filterLists = state.filterLists,
            customRules = state.customRules,
            whitelist = state.whitelist,
            blocklist = state.blocklist,
            youtubeAdBlockEnabled = state.settings.blockYoutubeAds
        )
        upstreamClient.clearCache()
        _uiState.update {
            it.copy(stats = it.stats.copy(activeFilterRules = count, cacheSize = 0))
        }
        return count
    }

    private fun syncEngineRuntimeConfig(settings: DesktopSettings) {
        val provider = DnsProviders.getById(settings.dnsProviderId)
        upstreamClient.config = UpstreamDnsClient.UpstreamConfig(
            protocol = settings.dnsProtocol,
            primaryIp = if (settings.useCustomDns) settings.customDnsIp else provider.ipAddress,
            fallbackIp = settings.fallbackDnsIp,
            dohUrl = if (settings.useCustomDns) settings.customDohUrl else (provider.dohUrl ?: ""),
            dotHost = if (settings.useCustomDns) settings.customDotHost else (provider.dotHost ?: "")
        )
        dnsServer.runtimeConfig = LocalDnsServer.RuntimeConfig(
            blockResponseType = settings.blockResponseType,
            safeSearchEnabled = settings.safeSearchEnabled,
            youtubeRestrictedMode = settings.youtubeRestrictedMode,
            recordLogs = settings.recordLogs
        )
    }

    private fun onDnsQueryProcessed(entry: DnsLogEntry) {
        val isThreat = entry.isBlocked && entry.blockReason == BlockReason.SECURITY
        val newTotal = persistentState.totalQueries + 1
        val newBlocked = persistentState.totalBlocked + if (entry.isBlocked) 1 else 0
        val newThreats = persistentState.totalThreatsBlocked + if (isThreat) 1 else 0

        persistentState = persistentState.copy(
            totalQueries = newTotal,
            totalBlocked = newBlocked,
            totalThreatsBlocked = newThreats
        )

        if (_uiState.value.settings.recordLogs) {
            recentLogs.add(0, entry)
            while (recentLogs.size > MAX_MEMORY_LOGS) {
                recentLogs.removeAt(recentLogs.size - 1)
            }
        }

        val logsSnapshot = recentLogs.toList()
        val statsSnapshot = computeAnalytics(logsSnapshot, newTotal, newBlocked, newThreats)

        _uiState.update {
            it.copy(
                logs = logsSnapshot,
                stats = statsSnapshot
            )
        }

        val now = System.currentTimeMillis()
        if (now - lastPersistMs > 5_000L) {
            lastPersistMs = now
            scope.launch(Dispatchers.IO) { store.saveState(persistentState) }
        }
    }

    private fun computeAnalytics(
        logs: List<DnsLogEntry>,
        total: Long,
        blocked: Long,
        threats: Long
    ): DesktopUiStats {
        val byHour = linkedMapOf<String, Pair<Int, Int>>()
        val domainHits = hashMapOf<String, Pair<Int, BlockReason>>()
        val reasons = hashMapOf<BlockReason, Int>()

        for (log in logs) {
            val hourKey = hourFormatter.format(Instant.ofEpochMilli(log.timestamp))
            val prevHour = byHour[hourKey] ?: (0 to 0)
            byHour[hourKey] = (prevHour.first + 1) to (prevHour.second + if (log.isBlocked) 1 else 0)

            if (log.isBlocked) {
                val prevDom = domainHits[log.domain]
                domainHits[log.domain] = ((prevDom?.first ?: 0) + 1) to log.blockReason
                reasons[log.blockReason] = (reasons[log.blockReason] ?: 0) + 1
            }
        }

        val hourlyBuckets = byHour.entries.toList().take(12).reversed().map { (label, pair) ->
            HourlyBucket(hourLabel = label, total = pair.first, blocked = pair.second)
        }

        val topBlocked = domainHits.entries
            .sortedByDescending { it.value.first }
            .take(10)
            .map { DomainCount(domain = it.key, count = it.value.first, reason = it.value.second) }

        return DesktopUiStats(
            totalQueries = total,
            blockedQueries = blocked,
            threatsBlocked = threats,
            activeFilterRules = filterEngine.activeRuleCount,
            cacheSize = upstreamClient.cacheSize,
            hourlyBuckets = hourlyBuckets,
            topBlockedDomains = topBlocked,
            reasonCounts = reasons
        )
    }

    private fun updatePersistent(newState: PersistentState) {
        persistentState = newState
        _uiState.update {
            it.copy(
                settings = newState.settings,
                filterLists = newState.filterLists,
                customRules = newState.customRules,
                whitelist = newState.whitelist,
                blocklist = newState.blocklist
            )
        }
        scope.launch(Dispatchers.IO) { store.saveState(newState) }
    }

    companion object {
        private const val MAX_MEMORY_LOGS = 1000
    }
}
