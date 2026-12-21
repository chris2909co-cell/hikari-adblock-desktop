package com.codegeasse1.hikariadblock.desktop.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.codegeasse1.hikariadblock.desktop.data.AppController
import com.codegeasse1.hikariadblock.desktop.data.AppUiState
import com.codegeasse1.hikariadblock.desktop.model.*
import com.codegeasse1.hikariadblock.desktop.ui.components.HikariCard
import com.codegeasse1.hikariadblock.desktop.ui.components.HikariScrollableColumn
import com.codegeasse1.hikariadblock.desktop.ui.components.StatusPill
import com.codegeasse1.hikariadblock.desktop.ui.theme.*
import com.codegeasse1.hikariadblock.desktop.util.UiStrings

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DnsSystemScreen(
    state: AppUiState,
    strings: UiStrings,
    controller: AppController
) {
    val settings = state.settings
    var proxyPortInput by remember(settings.proxyPort) { mutableStateOf(settings.proxyPort.toString()) }
    var customIp by remember(settings.customDnsIp) { mutableStateOf(settings.customDnsIp) }
    var customDoh by remember(settings.customDohUrl) { mutableStateOf(settings.customDohUrl) }
    var customDot by remember(settings.customDotHost) { mutableStateOf(settings.customDotHost) }

    HikariScrollableColumn {
        Text(
            text = strings.dnsSystemTitle,
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold
        )

        // Guía completa de activación en Windows
        HikariCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.LaptopWindows,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
                Text(
                    text = "Guía de activación en Windows (100% sin Administrador)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = "• Paso 1 — Activar: Ve a Inicio y haz clic en el botón de encendido. Hikari abre un filtro local en 127.0.0.1:${settings.proxyPort} y activa el proxy de tu usuario de Windows automáticamente (no modifica archivos del sistema ni pide permisos de Administrador).\n" +
                    "• Paso 2 — Navegadores compatibles al instante: Microsoft Edge, Google Chrome, Brave, Opera, Vivaldi y la mayoría de apps de Windows usan automáticamente esta configuración.\n" +
                    "• Paso 3 — Mozilla Firefox: Abre Ajustes de Firefox → General → Configuración de red → Configuración → selecciona «Usar la configuración de proxy del sistema».\n" +
                    "• Paso 4 — Ver bloqueos en vivo: Abre cualquier página con anuncios y entra a la pestaña Registro o Estadísticas; verás cada dominio bloqueado en tiempo real y podrás permitirlo o bloquearlo en un clic.\n" +
                    "• Paso 5 — Desactivar: Al pulsar de nuevo el botón de encendido o salir de Hikari, tu conexión normal de Windows se restaura automáticamente.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Modo de protección en Windows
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
                    title = "Proxy Local de Windows (Recomendado)",
                    description = "Funciona en Windows sin Administrador ni root. Bloquea anuncios HTTP/HTTPS en navegadores y apps y registra todo en vivo.",
                    icon = Icons.Rounded.VerifiedUser,
                    selected = settings.protectionMode == ProtectionMode.WINDOWS_PROXY,
                    onClick = { controller.updateSettings { it.copy(protectionMode = ProtectionMode.WINDOWS_PROXY) } },
                    modifier = Modifier.weight(1f)
                )
                ModeSelectCard(
                    title = "DNS Local Avanzado (DoH / DoT)",
                    description = "Opcional para usuarios avanzados: servidor DNS local con cifrado DoH/DoT. Requiere abrir Hikari como Administrador para el puerto 53.",
                    icon = Icons.Rounded.Dns,
                    selected = settings.protectionMode == ProtectionMode.LOCAL_DNS,
                    onClick = { controller.updateSettings { it.copy(protectionMode = ProtectionMode.LOCAL_DNS) } },
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Configuración del Proxy Local y herramientas seguras de Windows
        HikariCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = strings.systemIntegrationTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                StatusPill(
                    text = if (state.isProtected) "Activo · ${state.listeningEndpoint}" else "En espera",
                    color = if (state.isProtected) NeonGreen else AccentBlue
                )
            }
            Spacer(Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = proxyPortInput,
                    onValueChange = { v ->
                        proxyPortInput = v.filter { it.isDigit() }
                        proxyPortInput.toIntOrNull()?.takeIf { it in 1024..65535 }?.let { valid ->
                            controller.updateSettings { it.copy(proxyPort = valid) }
                        }
                    },
                    label = { Text("Puerto local del proxy") },
                    singleLine = true,
                    modifier = Modifier.width(200.dp)
                )
                Text(
                    text = "Puerto local en 127.0.0.1 (por defecto 18080). No requiere permisos de Administrador.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(Modifier.height(16.dp))

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(onClick = { controller.restoreUserProxyNow() }) {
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
        }

        // Opciones DNS avanzadas (solo visibles cuando se elige el modo DNS Local Avanzado)
        if (settings.protectionMode == ProtectionMode.LOCAL_DNS) {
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
                        Text("DNS personalizado", style = MaterialTheme.typography.bodySmall)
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
                            label = { Text("IP Principal") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = customDoh,
                            onValueChange = {
                                customDoh = it
                                controller.updateSettings { s -> s.copy(customDohUrl = it.trim()) }
                            },
                            label = { Text("URL DoH") },
                            singleLine = true,
                            modifier = Modifier.weight(1.8f)
                        )
                        OutlinedTextField(
                            value = customDot,
                            onValueChange = {
                                customDot = it
                                controller.updateSettings { s -> s.copy(customDotHost = it.trim()) }
                            },
                            label = { Text("Host DoT") },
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
