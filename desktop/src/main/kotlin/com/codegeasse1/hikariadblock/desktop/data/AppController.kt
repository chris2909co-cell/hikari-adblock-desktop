package com.codegeasse1.hikariadblock.desktop.data

import com.codegeasse1.hikariadblock.desktop.engine.DesktopFilterEngine
import com.codegeasse1.hikariadblock.desktop.engine.LocalDnsServer
import com.codegeasse1.hikariadblock.desktop.engine.LocalHttpProxyServer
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
    val userProxyConfigured: Boolean = false,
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
 * Controlador principal de Hikari AdBlock para Windows/Escritorio.
 *
 * Por defecto usa [LocalHttpProxyServer] + Proxy de usuario de Windows (`HKCU`),
 * lo que funciona **sin permisos de Administrador, sin root y sin tocar archivos del sistema**.
 */
class AppController(
    private val store: DesktopStore = DesktopStore(SystemIntegrator.getAppDataDir())
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val filterEngine = DesktopFilterEngine(store.filterCacheDir)
    private val upstreamClient = UpstreamDnsClient()

    private val recentLogs = CopyOnWriteArrayList<DnsLogEntry>()
    private val hourFormatter = DateTimeFormatter.ofPattern("HH:00").withZone(ZoneId.systemDefault())

    private val proxyServer = LocalHttpProxyServer(
        filterEngine = filterEngine,
        onRequestProcessed = ::onTrafficEvent
    )

    private val dnsServer = LocalDnsServer(
        filterEngine = filterEngine,
        upstreamClient = upstreamClient,
        onQueryProcessed = ::onTrafficEvent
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
            // Si aún no hay ninguna lista descargada en caché, descargarlas en segundo plano automáticamente
            val enabledLists = loaded.filterLists.filter { it.isEnabled }
            if (enabledLists.isNotEmpty() && enabledLists.none { filterEngine.hasCachedFilter(it.id) }) {
                updateAllFilters(silent = true)
            }
            if (loaded.settings.autoStartProtection) {
                startProtection()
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

            when (settings.protectionMode) {
                ProtectionMode.WINDOWS_PROXY -> {
                    val startRes = proxyServer.start("127.0.0.1", settings.proxyPort)
                    if (startRes.isFailure) {
                        val err = startRes.exceptionOrNull()?.message ?: "Error desconocido"
                        _uiState.update {
                            it.copy(
                                isBusy = false,
                                isProtected = false,
                                errorBanner = "No se pudo iniciar el proxy local de bloqueo: $err"
                            )
                        }
                        return@launch
                    }
                    val boundPort = startRes.getOrThrow()
                    val proxyRes = SystemIntegrator.applyUserProxy("127.0.0.1", boundPort)
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            isProtected = true,
                            userProxyConfigured = proxyRes.success,
                            listeningEndpoint = "127.0.0.1:$boundPort",
                            statusMessage = if (proxyRes.success) {
                                "Protección activa en Windows (127.0.0.1:$boundPort). No requirió permisos de administrador."
                            } else {
                                proxyRes.message
                            },
                            errorBanner = null,
                            manualCommandHint = null
                        )
                    }
                }

                ProtectionMode.HOSTS_FILE -> {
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
                }

                ProtectionMode.LOCAL_DNS -> {
                    var startResult = dnsServer.start(settings.listenAddress, settings.listenPort)
                    var fallbackNotice: String? = null

                    if (startResult.isFailure && settings.listenPort == 53) {
                        val altResult = dnsServer.start(settings.listenAddress, 15353)
                        if (altResult.isSuccess) {
                            startResult = altResult
                            fallbackNotice = "El puerto 53 requiere Administrador — iniciado en ${settings.listenAddress}:15353. Para evitar permisos de Administrador, usa el modo Proxy Local de Windows."
                        }
                    }

                    if (startResult.isFailure) {
                        val err = startResult.exceptionOrNull()?.message ?: "No se pudo abrir el puerto DNS"
                        _uiState.update {
                            it.copy(
                                isBusy = false,
                                isProtected = false,
                                errorBanner = "No se pudo iniciar el servidor DNS local: $err"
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
                            sysMsg = "${sysRes.message} DNS local escuchando en ${settings.listenAddress}:53."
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
                            statusMessage = if (sysHint == null) (sysMsg ?: "Protección DNS activa en ${settings.listenAddress}:$boundPort") else null,
                            errorBanner = if (sysHint != null) sysMsg else null,
                            manualCommandHint = sysHint
                        )
                    }
                }
            }
        }
    }

    fun stopProtection() {
        scope.launch {
            _uiState.update { it.copy(isBusy = true, errorBanner = null, manualCommandHint = null) }
            val wasUserProxy = _uiState.value.userProxyConfigured
            val wasSystemDns = _uiState.value.systemDnsConfigured
            val mode = _uiState.value.settings.protectionMode

            if (proxyServer.isRunning) {
                proxyServer.stop()
            }
            if (dnsServer.isRunning) {
                dnsServer.stop()
            }

            var message = "Protección pausada."
            if (wasUserProxy) {
                val res = SystemIntegrator.restoreUserProxy()
                message = res.message
            } else if (wasSystemDns) {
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
                    userProxyConfigured = false,
                    systemDnsConfigured = false,
                    hostsStatus = SystemIntegrator.inspectHostsStatus(),
                    statusMessage = message
                )
            }
        }
    }

    /**
     * Se ejecuta al cerrar la app o terminar el proceso para restaurar siempre
     * la conexión normal de Windows y nunca dejar un proxy o DNS apuntando a un servidor cerrado.
     */
    fun shutdownCleanly() {
        if (proxyServer.isRunning) {
            proxyServer.stop()
        }
        if (dnsServer.isRunning) {
            dnsServer.stop()
        }
        if (_uiState.value.userProxyConfigured) {
            runBlocking {
                SystemIntegrator.restoreUserProxy()
            }
        }
        if (_uiState.value.systemDnsConfigured) {
            runBlocking {
                SystemIntegrator.restoreSystemDns()
            }
        }
        store.saveState(persistentState)
        scope.cancel()
    }

    // ─── Listas de filtros ────────────────────────────────────────────────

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
            _uiState.update { it.copy(errorBanner = "Ingresa un nombre válido y una URL que empiece con http:// o https://.") }
            return
        }
        val item = FilterListItem(
            id = "custom_${UUID.randomUUID().toString().take(8)}",
            name = cleanName,
            url = cleanUrl,
            description = description.trim().ifEmpty { "Lista personalizada" },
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
                        statusMessage = "${target.name} actualizada ($count dominios)."
                    )
                }
            } else {
                _uiState.update {
                    it.copy(
                        isUpdatingFilters = false,
                        errorBanner = "No se pudo descargar ${target.name}: ${res.exceptionOrNull()?.message}"
                    )
                }
            }
        }
    }

    fun updateAllFilters(silent: Boolean = false) {
        scope.launch {
            _uiState.update { it.copy(isUpdatingFilters = true, errorBanner = null) }

            val synced = filterEngine.syncRemoteCatalog(_uiState.value.filterLists)
            val currentLists = synced.getOrElse { _uiState.value.filterLists }
            if (synced.isSuccess) {
                updatePersistent(persistentState.copy(filterLists = currentLists))
            }

            var updatedCount = 0
            val mutable = currentLists.toMutableList()
            for (i in mutable.indices) {
                val item = mutable[i]
                if (!item.isEnabled) continue
                val res = filterEngine.downloadAndCompileFilter(item)
                if (res.isSuccess) {
                    val count = res.getOrThrow()
                    mutable[i] = item.copy(domainCount = count, lastUpdated = System.currentTimeMillis())
                    updatedCount++
                }
            }

            updatePersistent(persistentState.copy(filterLists = mutable))
            val activeUnique = rebuildFilterSnapshot()
            _uiState.update {
                it.copy(
                    isUpdatingFilters = false,
                    statusMessage = if (silent) it.statusMessage else "Se actualizaron $updatedCount lista(s) — $activeUnique reglas únicas activas."
                )
            }
        }
    }

    // ─── Reglas de dominio y Adblock ──────────────────────────────────────

    fun addWhitelistDomain(raw: String) {
        val domain = DomainSanitizer.sanitizeDomain(raw)
        if (domain.isEmpty()) {
            _uiState.update { it.copy(errorBanner = "Dominio no válido: $raw") }
            return
        }
        val current = _uiState.value.whitelist
        if (domain in current) return
        val updatedWhitelist = (current + domain).sorted()
        val updatedBlocklist = _uiState.value.blocklist.filterNot { it == domain }
        updatePersistent(persistentState.copy(whitelist = updatedWhitelist, blocklist = updatedBlocklist))
        scope.launch {
            rebuildFilterSnapshot()
            _uiState.update { it.copy(statusMessage = "Permitido al instante: $domain") }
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
            _uiState.update { it.copy(errorBanner = "Dominio no válido: $raw") }
            return
        }
        val current = _uiState.value.blocklist
        if (domain in current) return
        val updatedBlocklist = (current + domain).sorted()
        val updatedWhitelist = _uiState.value.whitelist.filterNot { it == domain }
        updatePersistent(persistentState.copy(blocklist = updatedBlocklist, whitelist = updatedWhitelist))
        scope.launch {
            rebuildFilterSnapshot()
            _uiState.update { it.copy(statusMessage = "Bloqueado al instante: $domain") }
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
            _uiState.update { it.copy(errorBanner = "No se encontraron reglas válidas.") }
            return
        }
        val existingRules = _uiState.value.customRules.map { it.rule }.toSet()
        val newRules = parsed.filterNot { it.rule in existingRules }
        val updated = _uiState.value.customRules + newRules
        updatePersistent(persistentState.copy(customRules = updated))
        scope.launch {
            rebuildFilterSnapshot()
            _uiState.update { it.copy(statusMessage = "Se añadieron ${newRules.size} regla(s) personalizada(s).") }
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

    // ─── Comprobador de dominios y Registro ───────────────────────────────

    fun testDomain(raw: String) {
        val domain = DomainSanitizer.sanitizeDomain(raw)
        if (domain.isEmpty()) {
            _uiState.update { it.copy(errorBanner = "Escribe un dominio válido para probar (ej. ads.youtube.com)") }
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
                statusMessage = "Registro de actividad limpiado."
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
                statusMessage = "Estadísticas reiniciadas."
            )
        }
    }

    // ─── Ajustes, Perfiles y Red ──────────────────────────────────────────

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
            _uiState.update { it.copy(statusMessage = "Perfil cambiado a ${profile.name}.") }
        }
    }

    fun restoreUserProxyNow() {
        scope.launch {
            val res = SystemIntegrator.restoreUserProxy()
            _uiState.update {
                it.copy(
                    userProxyConfigured = if (res.success) false else it.userProxyConfigured,
                    statusMessage = if (res.success) res.message else null,
                    errorBanner = if (!res.success) res.message else null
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
                    statusMessage = if (res.success) "Caché DNS de Windows y Hikari limpiada." else "Caché interna de Hikari limpiada."
                )
            }
        }
    }

    fun exportBackupToFile(): File {
        val outFile = File(store.dataDir, "hikari-windows-respaldo.json")
        outFile.writeText(store.exportBackupJson(persistentState))
        _uiState.update { it.copy(statusMessage = "Respaldo guardado en ${outFile.absolutePath}") }
        return outFile
    }

    fun importBackupFromJson(rawJson: String) {
        val parsed = store.parseBackupJson(rawJson)
        if (parsed.isFailure) {
            _uiState.update { it.copy(errorBanner = "JSON de respaldo inválido: ${parsed.exceptionOrNull()?.message}") }
            return
        }
        val b = parsed.getOrThrow()
        val updated = persistentState.copy(
            settings = b.settings.copy(schemaVersion = 2),
            filterLists = b.filterLists.ifEmpty { DesktopFilterEngine.DEFAULT_FILTER_LISTS },
            customRules = b.customRules,
            whitelist = b.whitelist,
            blocklist = b.blocklist
        )
        updatePersistent(updated)
        syncEngineRuntimeConfig(updated.settings)
        scope.launch {
            rebuildFilterSnapshot()
            _uiState.update { it.copy(statusMessage = "Respaldo importado correctamente.") }
        }
    }

    // ─── Internos ─────────────────────────────────────────────────────────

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
        proxyServer.runtimeConfig = LocalHttpProxyServer.RuntimeConfig(
            safeSearchEnabled = settings.safeSearchEnabled,
            youtubeRestrictedMode = settings.youtubeRestrictedMode,
            recordLogs = settings.recordLogs
        )
    }

    private fun onTrafficEvent(entry: DnsLogEntry) {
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
