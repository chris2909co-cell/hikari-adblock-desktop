package com.codegeasse1.hikariadblock.desktop.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import com.codegeasse1.hikariadblock.desktop.model.DnsProviders
import com.codegeasse1.hikariadblock.desktop.model.ProtectionMode
import com.codegeasse1.hikariadblock.desktop.model.ProtectionProfiles
import com.codegeasse1.hikariadblock.desktop.ui.components.*
import com.codegeasse1.hikariadblock.desktop.ui.theme.*
import com.codegeasse1.hikariadblock.desktop.util.UiStrings
import com.codegeasse1.hikariadblock.desktop.util.formatCompactCount

@Composable
fun HomeScreen(
    state: AppUiState,
    strings: UiStrings,
    controller: AppController,
    onNavigateToDns: () -> Unit,
    onNavigateToLogs: () -> Unit
) {
    val activeProfile = ProtectionProfiles.getById(state.settings.activeProfileId)
    val activeProvider = DnsProviders.getById(state.settings.dnsProviderId)
    var profileMenuOpen by remember { mutableStateOf(false) }

    HikariScrollableColumn {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val isWide = maxWidth >= 820.dp

            @Composable
            fun HeroCard(modifier: Modifier = Modifier) {
                HikariCard(
                    modifier = modifier,
                    contentPadding = PaddingValues(24.dp)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = if (state.isProtected) strings.protectedTitle else strings.unprotectedTitle,
                            style = MaterialTheme.typography.headlineLarge,
                            fontWeight = FontWeight.Bold,
                            color = if (state.isProtected) MaterialTheme.colorScheme.primary else DangerRed
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = if (state.isProtected) strings.activeSubtitle else strings.tapToEnable,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(14.dp))

                        val modeText = when (state.settings.protectionMode) {
                            ProtectionMode.LOCAL_DNS -> {
                                val endpoint = state.listeningEndpoint.ifBlank {
                                    "${state.settings.dnsProtocol.label} · ${activeProvider.name}"
                                }
                                "Local DNS · $endpoint"
                            }
                            ProtectionMode.HOSTS_FILE -> "System Hosts Mode"
                        }
                        StatusPill(
                            text = modeText,
                            color = if (state.isProtected) MaterialTheme.colorScheme.primary else AccentBlue,
                            icon = Icons.Rounded.Dns
                        )

                        Spacer(Modifier.height(12.dp))

                        Box {
                            FilledTonalButton(
                                onClick = { profileMenuOpen = true },
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            ) {
                                Icon(Icons.Rounded.VerifiedUser, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(activeProfile.name, fontWeight = FontWeight.SemiBold)
                                Spacer(Modifier.width(4.dp))
                                Icon(Icons.Rounded.ExpandMore, contentDescription = null, modifier = Modifier.size(16.dp))
                            }
                            DropdownMenu(
                                expanded = profileMenuOpen,
                                onDismissRequest = { profileMenuOpen = false }
                            ) {
                                ProtectionProfiles.ALL.forEach { profile ->
                                    DropdownMenuItem(
                                        text = {
                                            Column {
                                                Text(profile.name, fontWeight = FontWeight.SemiBold)
                                                Text(
                                                    profile.description,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        },
                                        onClick = {
                                            profileMenuOpen = false
                                            controller.applyProfile(profile.id)
                                        }
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(20.dp))

                        PowerButton(
                            isProtected = state.isProtected,
                            isBusy = state.isBusy,
                            onClick = { controller.toggleProtection() }
                        )

                        Spacer(Modifier.height(16.dp))

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            StatusPill(
                                text = "${state.os.displayName} ${if (state.isElevated) "(Admin/Root)" else "(Standard)"}",
                                color = if (state.isElevated) NeonGreen else WhitelistAmber,
                                icon = Icons.Rounded.LaptopMac
                            )
                            TextButton(onClick = onNavigateToDns) {
                                Text(strings.navDns)
                                Spacer(Modifier.width(4.dp))
                                Icon(Icons.Rounded.ArrowForward, contentDescription = null, modifier = Modifier.size(15.dp))
                            }
                        }
                    }
                }
            }

            @Composable
            fun StatsAndQuickColumn(modifier: Modifier = Modifier) {
                Column(
                    modifier = modifier,
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        StatKpiCard(
                            icon = Icons.Rounded.QueryStats,
                            iconTint = AccentBlue,
                            value = formatCompactCount(state.stats.totalQueries),
                            label = strings.totalQueries,
                            modifier = Modifier.weight(1f)
                        )
                        StatKpiCard(
                            icon = Icons.Rounded.Block,
                            iconTint = DangerRed,
                            value = formatCompactCount(state.stats.blockedQueries),
                            label = strings.blocked,
                            modifier = Modifier.weight(1f)
                        )
                        StatKpiCard(
                            icon = Icons.Rounded.GppGood,
                            iconTint = SecurityOrange,
                            value = formatCompactCount(state.stats.threatsBlocked),
                            label = strings.threatsBlocked,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    HikariCard(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.Shield,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(34.dp)
                                )
                                Spacer(Modifier.width(14.dp))
                                Column {
                                    Text(
                                        text = strings.blockRate,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = String.format("%.1f%%", state.stats.blockRatePercent),
                                        style = MaterialTheme.typography.headlineSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }

                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = strings.filterRules,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = formatCompactCount(state.stats.activeFilterRules.toLong()),
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }

                    HikariCard(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = strings.quickProtections,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(Modifier.height(10.dp))
                        SettingToggleRow(
                            icon = Icons.Rounded.PlayCircle,
                            iconTint = DangerRed,
                            title = strings.youtubeAdBlock,
                            subtitle = strings.youtubeAdBlockDesc,
                            checked = state.settings.blockYoutubeAds,
                            onCheckedChange = { checked ->
                                controller.updateSettings { it.copy(blockYoutubeAds = checked) }
                            }
                        )
                        HorizontalDivider(
                            modifier = Modifier.padding(vertical = 4.dp),
                            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)
                        )
                        SettingToggleRow(
                            icon = Icons.Rounded.Search,
                            iconTint = AccentBlue,
                            title = strings.safeSearch,
                            subtitle = strings.safeSearchDesc,
                            checked = state.settings.safeSearchEnabled,
                            onCheckedChange = { checked ->
                                controller.updateSettings { it.copy(safeSearchEnabled = checked) }
                            }
                        )
                        HorizontalDivider(
                            modifier = Modifier.padding(vertical = 4.dp),
                            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)
                        )
                        SettingToggleRow(
                            icon = Icons.Rounded.FamilyRestroom,
                            iconTint = UpstreamDnsPurple,
                            title = strings.youtubeRestricted,
                            subtitle = strings.youtubeRestrictedDesc,
                            checked = state.settings.youtubeRestrictedMode,
                            onCheckedChange = { checked ->
                                controller.updateSettings { it.copy(youtubeRestrictedMode = checked) }
                            }
                        )
                    }
                }
            }

            if (isWide) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    HeroCard(modifier = Modifier.weight(1.05f))
                    StatsAndQuickColumn(modifier = Modifier.weight(1.25f))
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    HeroCard(modifier = Modifier.fillMaxWidth())
                    StatsAndQuickColumn(modifier = Modifier.fillMaxWidth())
                }
            }
        }

        // Bottom Card: Recent Activity Snapshot
        HikariCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = strings.queryLogTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                TextButton(onClick = onNavigateToLogs) {
                    Text("Ver todo / View all")
                    Spacer(Modifier.width(4.dp))
                    Icon(Icons.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                }
            }
            Spacer(Modifier.height(8.dp))
            val recent = state.logs.take(5)
            if (recent.isEmpty()) {
                Text(
                    text = strings.noLogsYet,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
            } else {
                recent.forEach { entry ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = if (entry.isBlocked) Icons.Rounded.Block else Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = if (entry.isBlocked) DangerRed else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = entry.domain,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                        }
                        StatusPill(
                            text = if (entry.isBlocked) entry.matchedList.ifBlank { entry.blockReason.name } else entry.responseSummary,
                            color = if (entry.isBlocked) DangerRed else MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
    }
}
