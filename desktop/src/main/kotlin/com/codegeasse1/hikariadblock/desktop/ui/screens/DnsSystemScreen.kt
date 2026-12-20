package com.codegeasse1.hikariadblock.desktop.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.codegeasse1.hikariadblock.desktop.data.AppController
import com.codegeasse1.hikariadblock.desktop.data.AppUiState
import com.codegeasse1.hikariadblock.desktop.model.*
import com.codegeasse1.hikariadblock.desktop.system.SystemIntegrator
import com.codegeasse1.hikariadblock.desktop.ui.components.HikariCard
import com.codegeasse1.hikariadblock.desktop.ui.components.StatusPill
import com.codegeasse1.hikariadblock.desktop.ui.theme.*
import com.codegeasse1.hikariadblock.desktop.util.UiStrings

@Composable
fun DnsSystemScreen(
    state: AppUiState,
    strings: UiStrings,
    controller: AppController
) {
    val scroll = rememberScrollState()
    val clipboard = LocalClipboardManager.current
    val settings = state.settings
    var portInput by remember(settings.listenPort) { mutableStateOf(settings.listenPort.toString()) }
    var customIp by remember(settings.customDnsIp) { mutableStateOf(settings.customDnsIp) }
    var customDoh by remember(settings.customDohUrl) { mutableStateOf(settings.customDohUrl) }
    var customDot by remember(settings.customDotHost) { mutableStateOf(settings.customDotHost) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        Text(
            text = strings.dnsSystemTitle,
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold
        )

        // Protection Mode Card (Local DNS vs Hosts File)
        HikariCard(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = strings.protectionModeTitle,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ModeSelectCard(
                    title = strings.localDnsMode,
                    description = "Real-time DNS proxy with DoH/DoT encryption, live query log, YouTube AdBlock & SafeSearch.",
                    icon = Icons.Rounded.Dns,
                    selected = settings.protectionMode == ProtectionMode.LOCAL_DNS,
                    onClick = { controller.updateSettings { it.copy(protectionMode = ProtectionMode.LOCAL_DNS) } },
                    modifier = Modifier.weight(1f)
                )
                ModeSelectCard(
                    title = strings.hostsFileMode,
                    description = "Writes enabled blocklists directly into OS hosts file (${state.hostsStatus.hostsFilePath}). Zero background daemon needed.",
                    icon = Icons.Rounded.Description,
                    selected = settings.protectionMode == ProtectionMode.HOSTS_FILE,
                    onClick = { controller.updateSettings { it.copy(protectionMode = ProtectionMode.HOSTS_FILE) } },
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Upstream Protocol & Response Type
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.Top
        ) {
            HikariCard(modifier = Modifier.weight(1f)) {
                Text(
                    text = strings.dnsProtocolTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(10.dp))
                DnsProtocol.entries.forEach { proto ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { controller.updateSettings { it.copy(dnsProtocol = proto) } }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = settings.dnsProtocol == proto,
                            onClick = { controller.updateSettings { it.copy(dnsProtocol = proto) } }
                        )
                        Spacer(Modifier.width(8.dp))
                        Column {
                            Text(proto.label, fontWeight = FontWeight.Medium)
                            Text(
                                proto.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            HikariCard(modifier = Modifier.weight(1f)) {
                Text(
                    text = strings.blockResponseTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(10.dp))
                BlockResponseType.entries.forEach { respType ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { controller.updateSettings { it.copy(blockResponseType = respType) } }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = settings.blockResponseType == respType,
                            onClick = { controller.updateSettings { it.copy(blockResponseType = respType) } }
                        )
                        Spacer(Modifier.width(8.dp))
                        Column {
                            Text(respType.label, fontWeight = FontWeight.Medium)
                            Text(
                                respType.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        // Upstream DNS Providers Grid
        HikariCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = strings.upstreamDnsTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Custom DNS", style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.width(8.dp))
                    Switch(
                        checked = settings.useCustomDns,
                        onCheckedChange = { useCustom ->
                            controller.updateSettings { it.copy(useCustomDns = useCustom) }
                        }
                    )
                }
            }
            Spacer(Modifier.height(12.dp))

            if (settings.useCustomDns) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = customIp,
                        onValueChange = {
                            customIp = it
                            controller.updateSettings { s -> s.copy(customDnsIp = it.trim()) }
                        },
                        label = { Text("Primary IP") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = customDoh,
                        onValueChange = {
                            customDoh = it
                            controller.updateSettings { s -> s.copy(customDohUrl = it.trim()) }
                        },
                        label = { Text("DoH URL") },
                        singleLine = true,
                        modifier = Modifier.weight(1.8f)
                    )
                    OutlinedTextField(
                        value = customDot,
                        onValueChange = {
                            customDot = it
                            controller.updateSettings { s -> s.copy(customDotHost = it.trim()) }
                        },
                        label = { Text("DoT Hostname") },
                        singleLine = true,
                        modifier = Modifier.weight(1.2f)
                    )
                }
            } else {
                val rows = DnsProviders.ALL_PROVIDERS.chunked(2)
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    rows.forEach { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            pair.forEach { provider ->
                                val isSelected = settings.dnsProviderId == provider.id
                                Surface(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clickable {
                                            controller.updateSettings { it.copy(dnsProviderId = provider.id, useCustomDns = false) }
                                        },
                                    shape = RoundedCornerShape(14.dp),
                                    color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                    border = BorderStroke(
                                        1.dp,
                                        if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
                                    )
                                ) {
                                    Column(modifier = Modifier.padding(14.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(provider.name, fontWeight = FontWeight.SemiBold)
                                            StatusPill(text = provider.ipAddress, color = AccentBlue)
                                        }
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            text = provider.description,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        // OS System Integration & Hosts Management Card
        HikariCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${strings.systemIntegrationTitle} (${state.os.displayName})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                StatusPill(
                    text = if (state.isElevated) "Admin / Root Ready" else "Standard User",
                    color = if (state.isElevated) NeonGreen else WhitelistAmber
                )
            }
            Spacer(Modifier.height(12.dp))

            // Listen port + auto system DNS
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = portInput,
                    onValueChange = { v ->
                        portInput = v.filter { it.isDigit() }
                        portInput.toIntOrNull()?.takeIf { it in 1..65535 }?.let { valid ->
                            controller.updateSettings { it.copy(listenPort = valid) }
                        }
                    },
                    label = { Text("Local DNS Port") },
                    singleLine = true,
                    modifier = Modifier.width(150.dp)
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Checkbox(
                        checked = settings.autoConfigureSystemDns,
                        onCheckedChange = { checked ->
                            controller.updateSettings { it.copy(autoConfigureSystemDns = checked) }
                        }
                    )
                    Text(
                        text = "Auto-configure OS DNS to 127.0.0.1 on Start and restore on Stop/Exit",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            // Action Buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(onClick = { controller.applySystemDnsNow() }) {
                    Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(strings.applySystemDns)
                }
                OutlinedButton(onClick = { controller.restoreSystemDnsNow() }) {
                    Icon(Icons.Rounded.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(strings.restoreSystemDns)
                }
                OutlinedButton(onClick = { controller.flushDnsCaches() }) {
                    Icon(Icons.Rounded.CleaningServices, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(strings.flushCache)
                }
            }

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 16.dp),
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
            )

            // Hosts File Section
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "System Hosts File: ${state.hostsStatus.hostsFilePath}",
                        fontWeight = FontWeight.SemiBold,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        text = if (state.hostsStatus.isApplied) {
                            "Active — ${state.hostsStatus.managedDomainCount} Hikari domains written"
                        } else {
                            "Not applied — zero daemon alternative when port 53 is unavailable"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = { controller.applyHostsFileNow() }) {
                        Text(strings.applyHosts)
                    }
                    if (state.hostsStatus.isApplied) {
                        OutlinedButton(onClick = { controller.removeHostsFileNow() }) {
                            Text(strings.removeHosts, color = DangerRed)
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            // Copyable OS command card (always helpful when user runs unprivileged)
            val manualCmd = SystemIntegrator.getManualEnableDnsCommand(settings.listenAddress)
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Manual Elevated DNS Command (${state.os.displayName}):",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = manualCmd,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                    OutlinedButton(onClick = { clipboard.setText(AnnotatedString(manualCmd)) }) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(strings.copyCommand)
                    }
                }
            }
        }
    }
}

@Composable
private fun ModeSelectCard(
    title: String,
    description: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        border = BorderStroke(
            1.5.dp,
            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(title, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
