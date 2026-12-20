package com.codegeasse1.hikariadblock.desktop.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.codegeasse1.hikariadblock.desktop.data.AppController
import com.codegeasse1.hikariadblock.desktop.data.AppUiState
import com.codegeasse1.hikariadblock.desktop.model.BlockReason
import com.codegeasse1.hikariadblock.desktop.ui.components.HikariCard
import com.codegeasse1.hikariadblock.desktop.ui.components.HourlyBarChart
import com.codegeasse1.hikariadblock.desktop.ui.components.StatKpiCard
import com.codegeasse1.hikariadblock.desktop.ui.components.StatusPill
import com.codegeasse1.hikariadblock.desktop.ui.theme.*
import com.codegeasse1.hikariadblock.desktop.util.UiStrings
import com.codegeasse1.hikariadblock.desktop.util.formatCompactCount

@Composable
fun StatisticsScreen(
    state: AppUiState,
    strings: UiStrings,
    controller: AppController
) {
    val scroll = rememberScrollState()
    val stats = state.stats

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = strings.statsTitle,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold
            )
            OutlinedButton(onClick = { controller.resetStatistics() }) {
                Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(strings.resetStats)
            }
        }

        // KPI Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            StatKpiCard(
                icon = Icons.Rounded.QueryStats,
                iconTint = AccentBlue,
                value = formatCompactCount(stats.totalQueries),
                label = strings.totalQueries,
                modifier = Modifier.weight(1f)
            )
            StatKpiCard(
                icon = Icons.Rounded.Block,
                iconTint = DangerRed,
                value = formatCompactCount(stats.blockedQueries),
                label = strings.blocked,
                modifier = Modifier.weight(1f)
            )
            StatKpiCard(
                icon = Icons.Rounded.GppGood,
                iconTint = SecurityOrange,
                value = formatCompactCount(stats.threatsBlocked),
                label = strings.threatsBlocked,
                modifier = Modifier.weight(1f)
            )
            StatKpiCard(
                icon = Icons.Rounded.Percent,
                iconTint = MaterialTheme.colorScheme.primary,
                value = String.format("%.1f%%", stats.blockRatePercent),
                label = strings.blockRate,
                modifier = Modifier.weight(1f)
            )
        }

        // Hourly Chart Card
        HikariCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = strings.hourlyActivity,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatusPill(text = "Total", color = AccentBlue)
                    StatusPill(text = strings.blocked, color = DangerRed)
                }
            }
            Spacer(Modifier.height(16.dp))
            HourlyBarChart(buckets = stats.hourlyBuckets)
        }

        // Bottom Two Columns: Top Blocked Domains + Breakdown
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.Top
        ) {
            HikariCard(modifier = Modifier.weight(1.3f)) {
                Text(
                    text = strings.topBlockedDomains,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(12.dp))
                if (stats.topBlockedDomains.isEmpty()) {
                    Text(
                        text = strings.noLogsYet,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    val maxHits = stats.topBlockedDomains.maxOf { it.count }.coerceAtLeast(1)
                    stats.topBlockedDomains.forEach { item ->
                        Column(modifier = Modifier.padding(vertical = 6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = item.domain,
                                    fontFamily = FontFamily.Monospace,
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = "${item.count}x",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = DangerRed
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            LinearProgressIndicator(
                                progress = { item.count.toFloat() / maxHits.toFloat() },
                                modifier = Modifier.fillMaxWidth().height(5.dp),
                                color = if (item.reason == BlockReason.SECURITY) SecurityOrange else DangerRed,
                                trackColor = MaterialTheme.colorScheme.surfaceVariant
                            )
                        }
                    }
                }
            }

            HikariCard(modifier = Modifier.weight(1f)) {
                Text(
                    text = strings.blockBreakdown,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(12.dp))
                val reasons = listOf(
                    BlockReason.FILTER_LIST to ("Filter Lists" to DangerRed),
                    BlockReason.SECURITY to ("Security / Malware" to SecurityOrange),
                    BlockReason.YOUTUBE_ADS to ("YouTube Ads" to NeonGreen),
                    BlockReason.CUSTOM_RULE to ("Custom Rules" to AccentBlue)
                )
                reasons.forEach { (reason, pair) ->
                    val count = stats.reasonCounts[reason] ?: 0
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StatusPill(text = pair.first, color = pair.second)
                        Text(
                            text = count.toString(),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 10.dp),
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "DNS Cache Entries",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = stats.cacheSize.toString(),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}
