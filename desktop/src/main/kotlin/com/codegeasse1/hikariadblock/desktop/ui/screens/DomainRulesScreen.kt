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
import androidx.compose.ui.unit.dp
import com.codegeasse1.hikariadblock.desktop.data.AppController
import com.codegeasse1.hikariadblock.desktop.data.AppUiState
import com.codegeasse1.hikariadblock.desktop.model.RuleType
import com.codegeasse1.hikariadblock.desktop.ui.components.HikariCard
import com.codegeasse1.hikariadblock.desktop.ui.components.HikariScrollableLazyColumn
import com.codegeasse1.hikariadblock.desktop.ui.components.StatusPill
import com.codegeasse1.hikariadblock.desktop.ui.theme.AccentBlue
import com.codegeasse1.hikariadblock.desktop.ui.theme.DangerRed
import com.codegeasse1.hikariadblock.desktop.ui.theme.WhitelistAmber
import com.codegeasse1.hikariadblock.desktop.util.UiStrings

@Composable
fun DomainRulesScreen(
    state: AppUiState,
    strings: UiStrings,
    controller: AppController
) {
    var selectedTab by remember { mutableStateOf(0) }
    var inputText by remember { mutableStateOf("") }
    var showBulkImport by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(start = 24.dp, top = 24.dp, end = 24.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = strings.domainRulesTitle,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold
            )
            if (selectedTab == 2) {
                OutlinedButton(onClick = { showBulkImport = true }) {
                    Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Importar reglas")
                }
            }
        }

        PrimaryTabRow(selectedTabIndex = selectedTab) {
            Tab(
                selected = selectedTab == 0,
                onClick = { selectedTab = 0 },
                text = { Text("${strings.blocklistTab} (${state.blocklist.size})") },
                icon = { Icon(Icons.Rounded.Block, contentDescription = null, modifier = Modifier.size(18.dp)) }
            )
            Tab(
                selected = selectedTab == 1,
                onClick = { selectedTab = 1 },
                text = { Text("${strings.whitelistTab} (${state.whitelist.size})") },
                icon = { Icon(Icons.Rounded.VerifiedUser, contentDescription = null, modifier = Modifier.size(18.dp)) }
            )
            Tab(
                selected = selectedTab == 2,
                onClick = { selectedTab = 2 },
                text = { Text("${strings.customRulesTab} (${state.customRules.size})") },
                icon = { Icon(Icons.Rounded.Code, contentDescription = null, modifier = Modifier.size(18.dp)) }
            )
        }

        // Instant add bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = inputText,
                onValueChange = { inputText = it },
                placeholder = {
                    Text(if (selectedTab == 2) strings.rulePlaceholder else strings.domainPlaceholder)
                },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = {
                    if (inputText.isNotBlank()) {
                        when (selectedTab) {
                            0 -> controller.addBlocklistDomain(inputText)
                            1 -> controller.addWhitelistDomain(inputText)
                            2 -> controller.addCustomRule(inputText)
                        }
                        inputText = ""
                    }
                },
                modifier = Modifier.height(54.dp)
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(if (selectedTab == 2) strings.addRule else strings.addDomain)
            }
        }

        // Content List
        when (selectedTab) {
            0 -> DomainListBody(
                domains = state.blocklist,
                badgeColor = DangerRed,
                badgeLabel = "BLOQUEADO",
                emptyHint = "Añade aquí dominios para bloquearlos al instante en Windows (soporta comodines como *.ads.ejemplo.com).",
                onRemove = { controller.removeBlocklistDomain(it) },
                modifier = Modifier.weight(1f).fillMaxWidth()
            )
            1 -> DomainListBody(
                domains = state.whitelist,
                badgeColor = WhitelistAmber,
                badgeLabel = "PERMITIDO",
                emptyHint = "Añade aquí dominios de confianza para permitirlos siempre sin importar las listas de filtros.",
                onRemove = { controller.removeWhitelistDomain(it) },
                modifier = Modifier.weight(1f).fillMaxWidth()
            )
            2 -> {
                if (state.customRules.isEmpty()) {
                    HikariCard(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "Sintaxis Adblock compatible:\n• ||ads.ejemplo.com^ (bloquea dominio y subdominios)\n• ||*.tracker.net^ (bloqueo con comodín)\n• @@||seguro.ejemplo.com^ (excepción permitida)\n• ! Comentario",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    HikariScrollableLazyColumn(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        verticalSpacing = 8.dp
                    ) {
                        items(state.customRules, key = { it.id }) { rule ->
                            HikariCard(
                                modifier = Modifier.fillMaxWidth(),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        val (color, label) = when (rule.ruleType) {
                                            RuleType.BLOCK -> DangerRed to "BLOQUEAR"
                                            RuleType.ALLOW -> MaterialTheme.colorScheme.primary to "PERMITIR"
                                            RuleType.COMMENT -> AccentBlue to "NOTA"
                                        }
                                        StatusPill(text = label, color = color)
                                        Text(
                                            text = rule.rule,
                                            fontFamily = FontFamily.Monospace,
                                            style = MaterialTheme.typography.bodyMedium
                                        )
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (rule.ruleType != RuleType.COMMENT) {
                                            Switch(
                                                checked = rule.isEnabled,
                                                onCheckedChange = { controller.toggleCustomRule(rule.id, it) }
                                            )
                                        }
                                        IconButton(onClick = { controller.deleteCustomRule(rule.id) }) {
                                            Icon(
                                                Icons.Rounded.DeleteOutline,
                                                contentDescription = "Eliminar regla",
                                                tint = DangerRed
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showBulkImport) {
        var bulkText by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showBulkImport = false },
            title = { Text("Importar reglas Adblock") },
            text = {
                OutlinedTextField(
                    value = bulkText,
                    onValueChange = { bulkText = it },
                    placeholder = { Text("||ads.ejemplo.com^\n@@||confiable.ejemplo.com^\n! Mi nota") },
                    minLines = 6,
                    maxLines = 12,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    controller.addCustomRule(bulkText)
                    showBulkImport = false
                }) {
                    Text("Importar")
                }
            },
            dismissButton = {
                TextButton(onClick = { showBulkImport = false }) { Text("Cancelar") }
            }
        )
    }
}

@Composable
private fun DomainListBody(
    domains: List<String>,
    badgeColor: androidx.compose.ui.graphics.Color,
    badgeLabel: String,
    emptyHint: String,
    onRemove: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    if (domains.isEmpty()) {
        Box(modifier = modifier) {
            HikariCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = emptyHint,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        return
    }

    HikariScrollableLazyColumn(
        modifier = modifier,
        verticalSpacing = 8.dp
    ) {
        items(domains, key = { it }) { domain ->
            HikariCard(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        StatusPill(text = badgeLabel, color = badgeColor)
                        Text(
                            text = domain,
                            style = MaterialTheme.typography.bodyLarge,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                    IconButton(onClick = { onRemove(domain) }) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Remove",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}
