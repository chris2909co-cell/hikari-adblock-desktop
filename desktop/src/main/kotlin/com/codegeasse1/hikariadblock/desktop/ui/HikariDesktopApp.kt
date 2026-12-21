package com.codegeasse1.hikariadblock.desktop.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.codegeasse1.hikariadblock.desktop.data.AppController
import com.codegeasse1.hikariadblock.desktop.ui.components.hikariScrollbarStyle
import com.codegeasse1.hikariadblock.desktop.ui.screens.*
import com.codegeasse1.hikariadblock.desktop.ui.theme.DangerRed
import com.codegeasse1.hikariadblock.desktop.ui.theme.HikariDesktopTheme
import com.codegeasse1.hikariadblock.desktop.ui.theme.WhitelistAmber
import com.codegeasse1.hikariadblock.desktop.util.stringsFor

enum class DesktopDestination {
    HOME,
    FILTERS,
    DOMAINS,
    LOGS,
    STATS,
    DNS,
    SETTINGS
}

@Composable
fun HikariDesktopApp(controller: AppController) {
    val state by controller.uiState.collectAsState()
    val strings = remember(state.settings.language) { stringsFor(state.settings.language) }
    var destination by remember { mutableStateOf(DesktopDestination.HOME) }
    val clipboard = LocalClipboardManager.current
    val sidebarScroll = rememberScrollState()

    HikariDesktopTheme(
        themeMode = state.settings.themeMode,
        accentColor = state.settings.accentColor
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            Row(modifier = Modifier.fillMaxSize()) {
                // Left Sidebar Navigation (scrollable so all items remain accessible on compact laptops)
                Surface(
                    modifier = Modifier.width(228.dp).fillMaxHeight(),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                ) {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Brand Header
                        Row(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Shield,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Column {
                                Text(
                                    text = "Hikari AdBlock",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "Desktop · ${state.os.displayName}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                        )

                        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(sidebarScroll)
                                    .padding(end = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                SidebarItem(
                                    label = strings.navHome,
                                    icon = Icons.Rounded.Home,
                                    selected = destination == DesktopDestination.HOME,
                                    onClick = { destination = DesktopDestination.HOME }
                                )
                                SidebarItem(
                                    label = strings.navFilters,
                                    icon = Icons.Rounded.FilterList,
                                    selected = destination == DesktopDestination.FILTERS,
                                    onClick = { destination = DesktopDestination.FILTERS }
                                )
                                SidebarItem(
                                    label = strings.navDomains,
                                    icon = Icons.Rounded.Rule,
                                    selected = destination == DesktopDestination.DOMAINS,
                                    onClick = { destination = DesktopDestination.DOMAINS }
                                )
                                SidebarItem(
                                    label = strings.navLogs,
                                    icon = Icons.Rounded.History,
                                    selected = destination == DesktopDestination.LOGS,
                                    onClick = { destination = DesktopDestination.LOGS }
                                )
                                SidebarItem(
                                    label = strings.navStats,
                                    icon = Icons.Rounded.BarChart,
                                    selected = destination == DesktopDestination.STATS,
                                    onClick = { destination = DesktopDestination.STATS }
                                )
                                SidebarItem(
                                    label = strings.navDns,
                                    icon = Icons.Rounded.Dns,
                                    selected = destination == DesktopDestination.DNS,
                                    onClick = { destination = DesktopDestination.DNS }
                                )
                                SidebarItem(
                                    label = strings.navSettings,
                                    icon = Icons.Rounded.Settings,
                                    selected = destination == DesktopDestination.SETTINGS,
                                    onClick = { destination = DesktopDestination.SETTINGS }
                                )
                            }
                            VerticalScrollbar(
                                adapter = rememberScrollbarAdapter(sidebarScroll),
                                style = hikariScrollbarStyle(),
                                modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight()
                            )
                        }

                        // Bottom Live Status Pill
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { controller.toggleProtection() },
                            shape = RoundedCornerShape(14.dp),
                            color = if (state.isProtected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                DangerRed.copy(alpha = 0.14f)
                            },
                            border = BorderStroke(
                                1.dp,
                                if (state.isProtected) MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                                else DangerRed.copy(alpha = 0.45f)
                            )
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (state.isProtected) MaterialTheme.colorScheme.primary else DangerRed
                                        )
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (state.isProtected) strings.protectedTitle else strings.unprotectedTitle,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = if (state.isProtected) MaterialTheme.colorScheme.primary else DangerRed
                                    )
                                    Text(
                                        text = state.listeningEndpoint.ifBlank { "Clic para activar" },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Icon(
                                    imageVector = Icons.Rounded.PowerSettingsNew,
                                    contentDescription = null,
                                    tint = if (state.isProtected) MaterialTheme.colorScheme.primary else DangerRed,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }

                // Main Content Area + Status/Error Banner
                Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    val bannerText = state.errorBanner ?: state.statusMessage
                    if (bannerText != null) {
                        val isError = state.errorBanner != null
                        val tint = if (isError) WhitelistAmber else MaterialTheme.colorScheme.primary
                        Surface(
                            modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 16.dp),
                            shape = RoundedCornerShape(14.dp),
                            color = tint.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, tint.copy(alpha = 0.45f))
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(
                                            imageVector = if (isError) Icons.Rounded.Info else Icons.Rounded.CheckCircle,
                                            contentDescription = null,
                                            tint = tint,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = bannerText,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                    IconButton(
                                        onClick = { controller.clearBanner() },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(Icons.Rounded.Close, contentDescription = "Dismiss", modifier = Modifier.size(16.dp))
                                    }
                                }
                                state.manualCommandHint?.let { cmd ->
                                    Spacer(Modifier.height(6.dp))
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = cmd,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = FontFamily.Monospace,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.weight(1f)
                                        )
                                        TextButton(onClick = { clipboard.setText(AnnotatedString(cmd)) }) {
                                            Text(strings.copyCommand)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        when (destination) {
                            DesktopDestination.HOME -> HomeScreen(
                                state = state,
                                strings = strings,
                                controller = controller,
                                onNavigateToDns = { destination = DesktopDestination.DNS },
                                onNavigateToLogs = { destination = DesktopDestination.LOGS }
                            )
                            DesktopDestination.FILTERS -> FilterSetsScreen(state, strings, controller)
                            DesktopDestination.DOMAINS -> DomainRulesScreen(state, strings, controller)
                            DesktopDestination.LOGS -> QueryLogScreen(state, strings, controller)
                            DesktopDestination.STATS -> StatisticsScreen(state, strings, controller)
                            DesktopDestination.DNS -> DnsSystemScreen(state, strings, controller)
                            DesktopDestination.SETTINGS -> SettingsScreen(state, strings, controller)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SidebarItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit
) {
    val bgColor = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent
    val contentColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(bgColor)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(20.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) MaterialTheme.colorScheme.onSurface else contentColor
        )
    }
}
