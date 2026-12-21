package com.codegeasse1.hikariadblock.desktop.system

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

enum class DesktopOs(val displayName: String) {
    WINDOWS("Windows"),
    MACOS("macOS"),
    LINUX("Linux"),
    UNKNOWN("Desktop")
}

data class SystemCommandResult(
    val success: Boolean,
    val message: String,
    val manualCommand: String? = null
)

data class HostsStatus(
    val hostsFilePath: String,
    val isApplied: Boolean,
    val managedDomainCount: Int,
    val writable: Boolean
)

/**
 * Cross-platform OS integration for Windows, macOS, and Linux.
 *
 * Handles:
 *  1. Automatic System DNS routing to `127.0.0.1` + safe restore on stop/exit
 *  2. System `hosts` file managed block (`# BEGIN HIKARI ADBLOCK` .. `# END HIKARI ADBLOCK`)
 *  3. OS DNS cache flushing
 *  4. Copyable elevated commands when running without Administrator / sudo privileges
 */
object SystemIntegrator {

    private const val HOSTS_BEGIN = "# BEGIN HIKARI ADBLOCK — DO NOT EDIT THIS SECTION MANUALLY"
    private const val HOSTS_END = "# END HIKARI ADBLOCK"

    val currentOs: DesktopOs by lazy {
        val os = System.getProperty("os.name", "").lowercase()
        when {
            os.contains("win") -> DesktopOs.WINDOWS
            os.contains("mac") || os.contains("darwin") -> DesktopOs.MACOS
            os.contains("nux") || os.contains("nix") -> DesktopOs.LINUX
            else -> DesktopOs.UNKNOWN
        }
    }

    fun getAppDataDir(): File {
        val home = System.getProperty("user.home", ".")
        return when (currentOs) {
            DesktopOs.WINDOWS -> {
                val appData = System.getenv("APPDATA")
                if (!appData.isNullOrBlank()) File(appData, "HikariAdBlock")
                else File(home, "AppData/Roaming/HikariAdBlock")
            }
            DesktopOs.MACOS -> File(home, "Library/Application Support/HikariAdBlock")
            else -> {
                val xdg = System.getenv("XDG_CONFIG_HOME")
                if (!xdg.isNullOrBlank()) File(xdg, "hikari-adblock")
                else File(home, ".config/hikari-adblock")
            }
        }.apply { mkdirs() }
    }

    fun getHostsFile(): File = when (currentOs) {
        DesktopOs.WINDOWS -> File(
            System.getenv("SystemRoot") ?: "C:\\Windows",
            "System32\\drivers\\etc\\hosts"
        )
        else -> File("/etc/hosts")
    }

    fun isElevated(): Boolean {
        return when (currentOs) {
            DesktopOs.WINDOWS -> {
                val res = runProcess(listOf("net", "session"), timeoutSec = 3)
                res.exitCode == 0
            }
            DesktopOs.MACOS, DesktopOs.LINUX -> {
                val res = runProcess(listOf("id", "-u"), timeoutSec = 3)
                res.exitCode == 0 && res.stdout.trim() == "0"
            }
            else -> false
        }
    }

    /**
     * Enables the current user's HTTP/HTTPS proxy on Windows (HKCU\...\Internet Settings)
     * **WITHOUT Administrator / root privileges**, and notifies WinINet so Edge, Chrome,
     * Brave, Firefox, and Windows apps pick it up immediately.
     */
    suspend fun applyUserProxy(host: String = "127.0.0.1", port: Int = 18080): SystemCommandResult =
        withContext(Dispatchers.IO) {
            when (currentOs) {
                DesktopOs.WINDOWS -> {
                    val regKey = "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Internet Settings"
                    val proxyAddr = "$host:$port"
                    val overrideList = "localhost;127.0.0.1;::1;*.local;<local>"

                    val r1 = runProcess(listOf("reg", "add", regKey, "/v", "ProxyServer", "/t", "REG_SZ", "/d", proxyAddr, "/f"), 5)
                    val r2 = runProcess(listOf("reg", "add", regKey, "/v", "ProxyOverride", "/t", "REG_SZ", "/d", overrideList, "/f"), 5)
                    val r3 = runProcess(listOf("reg", "add", regKey, "/v", "ProxyEnable", "/t", "REG_DWORD", "/d", "1", "/f"), 5)

                    notifyWindowsInternetSettingsChanged()

                    if (r1.exitCode == 0 && r2.exitCode == 0 && r3.exitCode == 0) {
                        SystemCommandResult(
                            success = true,
                            message = "Protección activada en Windows ($proxyAddr) sin permisos de administrador."
                        )
                    } else {
                        SystemCommandResult(
                            success = false,
                            message = "No se pudo configurar el proxy de usuario de Windows automáticamente."
                        )
                    }
                }
                DesktopOs.MACOS -> applyMacOsUserProxy(host, port)
                DesktopOs.LINUX -> applyLinuxUserProxy(host, port)
                DesktopOs.UNKNOWN -> SystemCommandResult(
                    success = false,
                    message = "Proxy local activo en $host:$port. Configura el proxy HTTP/HTTPS de tu navegador en $host:$port."
                )
            }
        }

    /**
     * Disables the current user's HTTP/HTTPS proxy on Windows (HKCU), macOS (networksetup),
     * or Linux GNOME (gsettings). Requires zero Administrator/root privileges.
     */
    suspend fun restoreUserProxy(): SystemCommandResult = withContext(Dispatchers.IO) {
        when (currentOs) {
            DesktopOs.WINDOWS -> {
                val regKey = "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Internet Settings"
                val r = runProcess(listOf("reg", "add", regKey, "/v", "ProxyEnable", "/t", "REG_DWORD", "/d", "0", "/f"), 5)
                notifyWindowsInternetSettingsChanged()
                if (r.exitCode == 0) {
                    SystemCommandResult(true, "Protección pausada y conexión normal de Windows restaurada.")
                } else {
                    SystemCommandResult(false, "No se pudo restaurar el proxy de usuario de Windows.")
                }
            }
            DesktopOs.MACOS -> restoreMacOsUserProxy()
            DesktopOs.LINUX -> restoreLinuxUserProxy()
            DesktopOs.UNKNOWN -> SystemCommandResult(true, "Protección pausada.")
        }
    }

    private fun applyMacOsUserProxy(host: String, port: Int): SystemCommandResult {
        val services = listMacOsNetworkServices()
        if (services.isEmpty()) {
            return SystemCommandResult(
                success = false,
                message = "Proxy local activo en $host:$port. No se detectaron interfaces activas en macOS."
            )
        }
        var applied = 0
        for (service in services) {
            val r1 = runProcess(listOf("networksetup", "-setwebproxy", service, host, port.toString()), 5)
            val r2 = runProcess(listOf("networksetup", "-setsecurewebproxy", service, host, port.toString()), 5)
            val r3 = runProcess(listOf("networksetup", "-setwebproxystate", service, "on"), 5)
            val r4 = runProcess(listOf("networksetup", "-setsecurewebproxystate", service, "on"), 5)
            runProcess(listOf("networksetup", "-setproxybypassdomains", service, "localhost", "127.0.0.1", "::1", "*.local"), 5)
            if (r1.exitCode == 0 && r2.exitCode == 0 && r3.exitCode == 0 && r4.exitCode == 0) {
                applied++
            }
        }
        return if (applied > 0) {
            SystemCommandResult(true, "Protección activada automáticamente en macOS ($host:$port) en $applied interfaz(es).")
        } else {
            SystemCommandResult(
                success = false,
                message = "Proxy local activo en $host:$port. Configura el proxy HTTP/HTTPS en Ajustes del Sistema → Red."
            )
        }
    }

    private fun restoreMacOsUserProxy(): SystemCommandResult {
        val services = listMacOsNetworkServices()
        var restored = 0
        for (service in services) {
            val r1 = runProcess(listOf("networksetup", "-setwebproxystate", service, "off"), 5)
            val r2 = runProcess(listOf("networksetup", "-setsecurewebproxystate", service, "off"), 5)
            if (r1.exitCode == 0 && r2.exitCode == 0) restored++
        }
        return if (restored > 0) {
            SystemCommandResult(true, "Protección pausada y conexión normal de macOS restaurada.")
        } else {
            SystemCommandResult(true, "Protección pausada.")
        }
    }

    private fun applyLinuxUserProxy(host: String, port: Int): SystemCommandResult {
        // GNOME / Ubuntu / Fedora desktop user proxy (no root required)
        val rMode = runProcess(listOf("gsettings", "set", "org.gnome.system.proxy", "mode", "manual"), 5)
        if (rMode.exitCode == 0) {
            runProcess(listOf("gsettings", "set", "org.gnome.system.proxy.http", "host", host), 5)
            runProcess(listOf("gsettings", "set", "org.gnome.system.proxy.http", "port", port.toString()), 5)
            runProcess(listOf("gsettings", "set", "org.gnome.system.proxy.https", "host", host), 5)
            runProcess(listOf("gsettings", "set", "org.gnome.system.proxy.https", "port", port.toString()), 5)
            runProcess(
                listOf("gsettings", "set", "org.gnome.system.proxy", "ignore-hosts", "['localhost', '127.0.0.0/8', '::1', '*.local']"),
                5
            )
            return SystemCommandResult(
                success = true,
                message = "Protección activada automáticamente en Linux GNOME ($host:$port) sin permisos root."
            )
        }
        return SystemCommandResult(
            success = false,
            message = "Proxy local activo en $host:$port. En escritorios sin GNOME, configura el proxy HTTP/HTTPS en $host:$port."
        )
    }

    private fun restoreLinuxUserProxy(): SystemCommandResult {
        val r = runProcess(listOf("gsettings", "set", "org.gnome.system.proxy", "mode", "none"), 5)
        return if (r.exitCode == 0) {
            SystemCommandResult(true, "Protección pausada y conexión normal de Linux restaurada.")
        } else {
            SystemCommandResult(true, "Protección pausada.")
        }
    }

    private fun notifyWindowsInternetSettingsChanged() {
        val psScript = """
            ${'$'}sig = '[DllImport("wininet.dll", SetLastError=true)] public static extern bool InternetSetOption(IntPtr hInternet, int dwOption, IntPtr lpBuffer, int dwBufferLength);'
            ${'$'}w = Add-Type -MemberDefinition ${'$'}sig -Name 'WinInetNotify' -Namespace 'Hikari' -PassThru
            ${'$'}w::InternetSetOption([IntPtr]::Zero, 39, [IntPtr]::Zero, 0) | Out-Null
            ${'$'}w::InternetSetOption([IntPtr]::Zero, 37, [IntPtr]::Zero, 0) | Out-Null
        """.trimIndent()
        runProcess(listOf("powershell", "-NoProfile", "-WindowStyle", "Hidden", "-Command", psScript), timeoutSec = 8)
    }

    /**
     * Configures the operating system's active network interface DNS to point to [dnsIp] (`127.0.0.1`).
     */
    suspend fun applySystemDns(dnsIp: String = "127.0.0.1"): SystemCommandResult =
        withContext(Dispatchers.IO) {
            when (currentOs) {
                DesktopOs.WINDOWS -> applyWindowsDns(dnsIp)
                DesktopOs.MACOS -> applyMacOsDns(dnsIp)
                DesktopOs.LINUX -> applyLinuxDns(dnsIp)
                DesktopOs.UNKNOWN -> SystemCommandResult(
                    success = false,
                    message = "Sistema operativo no soportado para configuración automática de DNS."
                )
            }
        }

    /**
     * Restores the OS network interface DNS back to DHCP / automatic.
     */
    suspend fun restoreSystemDns(): SystemCommandResult = withContext(Dispatchers.IO) {
        when (currentOs) {
            DesktopOs.WINDOWS -> restoreWindowsDns()
            DesktopOs.MACOS -> restoreMacOsDns()
            DesktopOs.LINUX -> restoreLinuxDns()
            DesktopOs.UNKNOWN -> SystemCommandResult(false, "Unsupported OS.")
        }
    }

    /**
     * Flushes the OS DNS resolver cache so block/allow changes take effect immediately.
     */
    suspend fun flushDnsCache(): SystemCommandResult = withContext(Dispatchers.IO) {
        val cmd = when (currentOs) {
            DesktopOs.WINDOWS -> listOf("ipconfig", "/flushdns")
            DesktopOs.MACOS -> listOf("dscacheutil", "-flushcache")
            DesktopOs.LINUX -> listOf("resolvectl", "flush-caches")
            DesktopOs.UNKNOWN -> return@withContext SystemCommandResult(false, "Unsupported OS")
        }
        val res = runProcess(cmd, timeoutSec = 5)
        if (res.exitCode == 0) {
            SystemCommandResult(true, "DNS cache flushed.")
        } else {
            SystemCommandResult(false, res.stderr.ifBlank { "Could not flush OS DNS cache." })
        }
    }

    /**
     * Returns the exact manual/elevated command for the user's current OS to point DNS to `127.0.0.1`.
     */
    fun getManualEnableDnsCommand(dnsIp: String = "127.0.0.1"): String = when (currentOs) {
        DesktopOs.WINDOWS ->
            """powershell -Command "Get-NetAdapter | Where-Object Status -eq 'Up' | Set-DnsClientServerAddress -ServerAddresses ('$dnsIp'); ipconfig /flushdns""""
        DesktopOs.MACOS ->
            """sudo sh -c 'for s in "${'$'}(networksetup -listallnetworkservices | tail -n +2 | grep -v "^\*")"; do networksetup -setdnsservers "${'$'}s" $dnsIp; done; dscacheutil -flushcache; killall -HUP mDNSResponder'"""
        DesktopOs.LINUX ->
            """sudo sh -c 'nmcli -t -f NAME con show --active | while read c; do nmcli con mod "${'$'}c" ipv4.ignore-auto-dns yes ipv4.dns "$dnsIp" && nmcli con up "${'$'}c"; done'"""
        DesktopOs.UNKNOWN ->
            "Set your system DNS server to $dnsIp"
    }

    fun getManualRestoreDnsCommand(): String = when (currentOs) {
        DesktopOs.WINDOWS ->
            """powershell -Command "Get-NetAdapter | Where-Object Status -eq 'Up' | Set-DnsClientServerAddress -ResetServerAddresses; ipconfig /flushdns""""
        DesktopOs.MACOS ->
            """sudo sh -c 'for s in "${'$'}(networksetup -listallnetworkservices | tail -n +2 | grep -v "^\*")"; do networksetup -setdnsservers "${'$'}s" Empty; done; dscacheutil -flushcache; killall -HUP mDNSResponder'"""
        DesktopOs.LINUX ->
            """sudo sh -c 'nmcli -t -f NAME con show --active | while read c; do nmcli con mod "${'$'}c" ipv4.ignore-auto-dns no ipv4.dns "" && nmcli con up "${'$'}c"; done'"""
        DesktopOs.UNKNOWN ->
            "Reset your system DNS server to Automatic (DHCP)"
    }

    fun inspectHostsStatus(hostsFile: File = getHostsFile()): HostsStatus {
        if (!hostsFile.exists()) {
            return HostsStatus(hostsFile.absolutePath, false, 0, hostsFile.parentFile?.canWrite() == true)
        }
        return try {
            var inside = false
            var count = 0
            hostsFile.bufferedReader().useLines { lines ->
                for (line in lines) {
                    val t = line.trim()
                    if (t == HOSTS_BEGIN) {
                        inside = true
                        continue
                    }
                    if (t == HOSTS_END) {
                        inside = false
                        continue
                    }
                    if (inside && t.isNotEmpty() && !t.startsWith("#")) {
                        count++
                    }
                }
            }
            HostsStatus(
                hostsFilePath = hostsFile.absolutePath,
                isApplied = count > 0,
                managedDomainCount = count,
                writable = hostsFile.canWrite()
            )
        } catch (_: Exception) {
            HostsStatus(hostsFile.absolutePath, false, 0, false)
        }
    }

    /**
     * Writes or updates Hikari AdBlock's managed block inside the system `hosts` file.
     * Preserves all user entries outside the Hikari markers.
     */
    suspend fun applyHostsFile(
        blockedDomains: List<String>,
        hostsFile: File = getHostsFile()
    ): SystemCommandResult = withContext(Dispatchers.IO) {
        try {
            val cleaned = stripManagedBlock(if (hostsFile.exists()) hostsFile.readText() else "")
            val sb = StringBuilder(cleaned.trimEnd())
            if (sb.isNotEmpty()) sb.append("\n\n")
            sb.append(HOSTS_BEGIN).append('\n')
            sb.append("# Managed by Hikari AdBlock Desktop (${blockedDomains.size} domains)\n")
            for (domain in blockedDomains) {
                sb.append("0.0.0.0 ").append(domain).append('\n')
            }
            sb.append(HOSTS_END).append('\n')

            hostsFile.writeText(sb.toString())
            flushDnsCache()
            SystemCommandResult(
                success = true,
                message = "Applied ${blockedDomains.size} domains to ${hostsFile.absolutePath}"
            )
        } catch (e: Exception) {
            val exportFile = File(getAppDataDir(), "hikari-hosts.txt")
            exportHostsBlock(blockedDomains, exportFile)
            val manualCmd = when (currentOs) {
                DesktopOs.WINDOWS ->
                    """Run PowerShell as Administrator: Add-Content -Path "${hostsFile.absolutePath}" -Value (Get-Content -Raw "${exportFile.absolutePath}")"""
                else ->
                    """sudo sh -c 'cat "${exportFile.absolutePath}" >> "${hostsFile.absolutePath}"'"""
            }
            SystemCommandResult(
                success = false,
                message = "Permission denied writing ${hostsFile.absolutePath}. Exported ready-to-apply block to ${exportFile.absolutePath}.",
                manualCommand = manualCmd
            )
        }
    }

    /**
     * Removes only Hikari AdBlock's managed section from the system `hosts` file.
     */
    suspend fun removeHostsFileBlock(hostsFile: File = getHostsFile()): SystemCommandResult =
        withContext(Dispatchers.IO) {
            try {
                if (!hostsFile.exists()) {
                    return@withContext SystemCommandResult(true, "Hosts file does not exist.")
                }
                val cleaned = stripManagedBlock(hostsFile.readText()).trimEnd() + "\n"
                hostsFile.writeText(cleaned)
                flushDnsCache()
                SystemCommandResult(true, "Removed Hikari AdBlock entries from ${hostsFile.absolutePath}")
            } catch (e: Exception) {
                SystemCommandResult(
                    success = false,
                    message = "Permission denied editing ${hostsFile.absolutePath}: ${e.message}"
                )
            }
        }

    fun stripManagedBlock(content: String): String {
        val out = StringBuilder()
        var skipping = false
        for (line in content.lines()) {
            val trimmed = line.trim()
            if (trimmed == HOSTS_BEGIN) {
                skipping = true
                continue
            }
            if (trimmed == HOSTS_END) {
                skipping = false
                continue
            }
            if (!skipping) {
                out.append(line).append('\n')
            }
        }
        return out.toString()
    }

    private fun exportHostsBlock(domains: List<String>, target: File) {
        target.parentFile?.mkdirs()
        target.bufferedWriter().use { w ->
            w.write(HOSTS_BEGIN)
            w.newLine()
            for (d in domains) {
                w.write("0.0.0.0 $d")
                w.newLine()
            }
            w.write(HOSTS_END)
            w.newLine()
        }
    }

    private fun applyWindowsDns(dnsIp: String): SystemCommandResult {
        val script = "Get-NetAdapter | Where-Object {\$_.Status -eq 'Up'} | Set-DnsClientServerAddress -ServerAddresses ('$dnsIp')"
        val res = runProcess(listOf("powershell", "-NoProfile", "-Command", script), timeoutSec = 10)
        return if (res.exitCode == 0) {
            runProcess(listOf("ipconfig", "/flushdns"), timeoutSec = 5)
            SystemCommandResult(true, "Windows system DNS set to $dnsIp")
        } else {
            SystemCommandResult(
                success = false,
                message = "Administrator privileges required to set Windows DNS.",
                manualCommand = getManualEnableDnsCommand(dnsIp)
            )
        }
    }

    private fun restoreWindowsDns(): SystemCommandResult {
        val script = "Get-NetAdapter | Where-Object {\$_.Status -eq 'Up'} | Set-DnsClientServerAddress -ResetServerAddresses"
        val res = runProcess(listOf("powershell", "-NoProfile", "-Command", script), timeoutSec = 10)
        return if (res.exitCode == 0) {
            runProcess(listOf("ipconfig", "/flushdns"), timeoutSec = 5)
            SystemCommandResult(true, "Windows system DNS restored to Automatic (DHCP).")
        } else {
            SystemCommandResult(
                success = false,
                message = "Administrator privileges required to restore Windows DNS.",
                manualCommand = getManualRestoreDnsCommand()
            )
        }
    }

    private fun applyMacOsDns(dnsIp: String): SystemCommandResult {
        val services = listMacOsNetworkServices()
        if (services.isEmpty()) {
            return SystemCommandResult(
                success = false,
                message = "No active macOS network services found.",
                manualCommand = getManualEnableDnsCommand(dnsIp)
            )
        }
        var applied = 0
        for (service in services) {
            val res = runProcess(listOf("networksetup", "-setdnsservers", service, dnsIp), timeoutSec = 5)
            if (res.exitCode == 0) applied++
        }
        return if (applied > 0) {
            runProcess(listOf("dscacheutil", "-flushcache"), timeoutSec = 5)
            SystemCommandResult(true, "macOS DNS set to $dnsIp on $applied network service(s).")
        } else {
            SystemCommandResult(
                success = false,
                message = "Root/sudo privileges required to modify macOS DNS.",
                manualCommand = getManualEnableDnsCommand(dnsIp)
            )
        }
    }

    private fun restoreMacOsDns(): SystemCommandResult {
        val services = listMacOsNetworkServices()
        var restored = 0
        for (service in services) {
            val res = runProcess(listOf("networksetup", "-setdnsservers", service, "Empty"), timeoutSec = 5)
            if (res.exitCode == 0) restored++
        }
        return if (restored > 0) {
            runProcess(listOf("dscacheutil", "-flushcache"), timeoutSec = 5)
            SystemCommandResult(true, "macOS DNS restored to Automatic on $restored service(s).")
        } else {
            SystemCommandResult(
                success = false,
                message = "Root/sudo privileges required to restore macOS DNS.",
                manualCommand = getManualRestoreDnsCommand()
            )
        }
    }

    private fun listMacOsNetworkServices(): List<String> {
        val res = runProcess(listOf("networksetup", "-listallnetworkservices"), timeoutSec = 5)
        if (res.exitCode != 0) return emptyList()
        return res.stdout.lines()
            .drop(1)
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("*") }
    }

    private fun applyLinuxDns(dnsIp: String): SystemCommandResult {
        val active = runProcess(listOf("nmcli", "-t", "-f", "NAME", "con", "show", "--active"), timeoutSec = 5)
        if (active.exitCode == 0 && active.stdout.isNotBlank()) {
            val connections = active.stdout.lines().map { it.trim() }.filter { it.isNotEmpty() && it != "lo" }
            var applied = 0
            for (con in connections) {
                val mod = runProcess(
                    listOf("nmcli", "con", "mod", con, "ipv4.ignore-auto-dns", "yes", "ipv4.dns", dnsIp),
                    timeoutSec = 5
                )
                if (mod.exitCode == 0) {
                    runProcess(listOf("nmcli", "con", "up", con), timeoutSec = 10)
                    applied++
                }
            }
            if (applied > 0) {
                return SystemCommandResult(true, "Linux NetworkManager DNS set to $dnsIp ($applied connection(s)).")
            }
        }
        return SystemCommandResult(
            success = false,
            message = "Elevated privileges or NetworkManager required to auto-configure Linux DNS.",
            manualCommand = getManualEnableDnsCommand(dnsIp)
        )
    }

    private fun restoreLinuxDns(): SystemCommandResult {
        val active = runProcess(listOf("nmcli", "-t", "-f", "NAME", "con", "show", "--active"), timeoutSec = 5)
        if (active.exitCode == 0 && active.stdout.isNotBlank()) {
            val connections = active.stdout.lines().map { it.trim() }.filter { it.isNotEmpty() && it != "lo" }
            var restored = 0
            for (con in connections) {
                val mod = runProcess(
                    listOf("nmcli", "con", "mod", con, "ipv4.ignore-auto-dns", "no", "ipv4.dns", ""),
                    timeoutSec = 5
                )
                if (mod.exitCode == 0) {
                    runProcess(listOf("nmcli", "con", "up", con), timeoutSec = 10)
                    restored++
                }
            }
            if (restored > 0) {
                return SystemCommandResult(true, "Linux NetworkManager DNS restored to Automatic.")
            }
        }
        return SystemCommandResult(
            success = false,
            message = "Could not auto-restore Linux DNS.",
            manualCommand = getManualRestoreDnsCommand()
        )
    }

    private data class ProcessOutput(val exitCode: Int, val stdout: String, val stderr: String)

    private fun runProcess(command: List<String>, timeoutSec: Long = 5): ProcessOutput {
        return try {
            val proc = ProcessBuilder(command).start()
            val finished = proc.waitFor(timeoutSec, TimeUnit.SECONDS)
            if (!finished) {
                proc.destroyForcibly()
                return ProcessOutput(-1, "", "Command timed out")
            }
            val stdout = proc.inputStream.bufferedReader().readText()
            val stderr = proc.errorStream.bufferedReader().readText()
            ProcessOutput(proc.exitValue(), stdout, stderr)
        } catch (e: Exception) {
            ProcessOutput(-1, "", e.message ?: "Process failed")
        }
    }
}
