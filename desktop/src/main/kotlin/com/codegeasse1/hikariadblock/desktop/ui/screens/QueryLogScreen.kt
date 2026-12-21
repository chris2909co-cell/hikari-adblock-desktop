package com.codegeasse1.hikariadblock.desktop.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.codegeasse1.hikariadblock.desktop.data.AppController
import com.codegeasse1.hikariadblock.desktop.data.AppUiState
import com.codegeasse1.hikariadblock.desktop.model.BlockReason
import com.codegeasse1.hikariadblock.desktop.ui.components.HikariCard
import com.codegeasse1.hikariadblock.desktop.ui.components.HikariScrollableLazyColumn
import com.codegeasse1.hikariadblock.desktop.ui.components.StatusPill
import com.codegeasse1.hikariadblock.desktop.ui.theme.*
import com.codegeasse1.hikariadblock.desktop.util.UiStrings
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private enum class LogFilter { ALL, BLOCKED, ALLOWED, THREATS }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QueryLogScreen(
    state: AppUiState,
    strings: UiStrings,
    controller: AppController
) {
    var search by remember { mutableStateOf("") }
    var activeFilter by remember { mutableStateOf(LogFilter.ALL) }
    var testInput by remember { mutableStateOf("") }

    val timeFormatter = remember {
        DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault())
    }

    val filteredLogs = remember(state.logs, search, activeFilter) {
        state.logs.filter { entry ->
            val matchesFilter = when (activeFilter) {
                LogFilter.ALL -> true
                LogFilter.BLOCKED -> entry.isBlocked
                LogFilter.ALLOWED -> !entry.isBlocked
                LogFilter.THREATS -> entry.blockReason == BlockReason.SECURITY
            }
            val matchesQuery = search.isBlank() ||
                entry.domain.contains(search, ignoreCase = true) ||
                entry.matchedList.contains(search, ignoreCase = true) ||
                entry.responseSummary.contains(search, ignoreCase = true)
            matchesFilter && matchesQuery
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(start = 24.dp, top = 24.dp, end = 24.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = strings.queryLogTitle,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold
            )
            OutlinedButton(onClick = { controller.clearLogs() }) {
                Icon(Icons.Rounded.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(strings.clearLog)
            }
        }

        // Instant Domain Tester Card
        HikariCard(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = testInput,
                    onValueChange = { testInput = it },
                    placeholder = { Text(strings.testDomainPlaceholder) },
                    leadingIcon = { Icon(Icons.Rounded.TravelExplore, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = { controller.testDomain(testInput) },
                    modifier = Modifier.height(54.dp)
                ) {
                    Text(strings.testDomain)
                }
            }
            state.lastDomainTest?.let { res ->
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        StatusPill(
                            text = if (res.isBlocked) "BLOQUEADO" else "PERMITIDO",
                            color = if (res.isBlocked) DangerRed else MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = res.domain,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (res.matchedList.isNotBlank()) {
                            Text(
                                text = "· ${res.matchedList}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (res.isBlocked) {
                            TextButton(onClick = {
                                controller.addWhitelistDomain(res.domain)
                                controller.testDomain(res.domain)
                            }) {
                                Text(strings.allowAction, color = WhitelistAmber)
                            }
                        } else {
                            TextButton(onClick = {
                                controller.addBlocklistDomain(res.domain)
                                controller.testDomain(res.domain)
                            }) {
                                Text(strings.blockAction, color = DangerRed)
                            }
                        }
                    }
                }
            }
        }

        // Search & Filter Bar
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                placeholder = { Text("Filtrar por dominio o lista...") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier.widthIn(min = 240.dp).weight(1f, fill = true)
            )
            FilterChip(
                selected = activeFilter == LogFilter.ALL,
                onClick = { activeFilter = LogFilter.ALL },
                label = { Text(strings.allFilter) }
            )
            FilterChip(
                selected = activeFilter == LogFilter.BLOCKED,
                onClick = { activeFilter = LogFilter.BLOCKED },
                label = { Text(strings.blockedFilter) }
            )
            FilterChip(
                selected = activeFilter == LogFilter.ALLOWED,
                onClick = { activeFilter = LogFilter.ALLOWED },
                label = { Text(strings.allowedFilter) }
            )
            FilterChip(
                selected = activeFilter == LogFilter.THREATS,
                onClick = { activeFilter = LogFilter.THREATS },
                label = { Text(strings.threatsFilter) }
            )
        }

        if (filteredLogs.isEmpty()) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                HikariCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = strings.noLogsYet,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            HikariScrollableLazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalSpacing = 8.dp
            ) {
                items(filteredLogs, key = { it.id }) { entry ->
                    val statusColor = when {
                        entry.blockReason == BlockReason.SECURITY -> SecurityOrange
                        entry.blockReason == BlockReason.YOUTUBE_ADS -> NeonGreen
                        entry.blockReason == BlockReason.SAFESEARCH -> AccentBlue
                        entry.isBlocked -> DangerRed
                        else -> MaterialTheme.colorScheme.primary
                    }

                    HikariCard(
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = timeFormatter.format(Instant.ofEpochMilli(entry.timestamp)),
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            StatusPill(text = entry.queryType, color = AccentBlue)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = entry.domain,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = buildString {
                                        append(entry.responseSummary)
                                        if (entry.matchedList.isNotBlank()) append(" · ${entry.matchedList}")
                                        append(" · ${entry.latencyMs}ms")
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            StatusPill(
                                text = if (entry.isBlocked) entry.blockReason.labelEs else "OK",
                                color = statusColor
                            )
                            if (entry.isBlocked) {
                                TextButton(onClick = { controller.addWhitelistDomain(entry.domain) }) {
                                    Text(strings.allowAction, color = WhitelistAmber)
                                }
                            } else {
                                TextButton(onClick = { controller.addBlocklistDomain(entry.domain) }) {
                                    Text(strings.blockAction, color = DangerRed)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
