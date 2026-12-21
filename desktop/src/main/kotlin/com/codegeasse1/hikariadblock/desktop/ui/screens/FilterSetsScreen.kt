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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.codegeasse1.hikariadblock.desktop.data.AppController
import com.codegeasse1.hikariadblock.desktop.data.AppUiState
import com.codegeasse1.hikariadblock.desktop.model.FilterCategory
import com.codegeasse1.hikariadblock.desktop.model.FilterListItem
import com.codegeasse1.hikariadblock.desktop.ui.components.HikariCard
import com.codegeasse1.hikariadblock.desktop.ui.components.HikariScrollableLazyColumn
import com.codegeasse1.hikariadblock.desktop.ui.components.StatusPill
import com.codegeasse1.hikariadblock.desktop.ui.theme.AccentBlue
import com.codegeasse1.hikariadblock.desktop.ui.theme.DangerRed
import com.codegeasse1.hikariadblock.desktop.ui.theme.SecurityOrange
import com.codegeasse1.hikariadblock.desktop.util.UiStrings
import com.codegeasse1.hikariadblock.desktop.util.formatCompactCount

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FilterSetsScreen(
    state: AppUiState,
    strings: UiStrings,
    controller: AppController
) {
    var query by remember { mutableStateOf("") }
    var showAddDialog by remember { mutableStateOf(false) }

    val filtered = remember(state.filterLists, query) {
        if (query.isBlank()) state.filterLists
        else state.filterLists.filter {
            it.name.contains(query, ignoreCase = true) ||
                it.description.contains(query, ignoreCase = true) ||
                it.url.contains(query, ignoreCase = true)
        }
    }

    val adLists = filtered.filter { it.category == FilterCategory.AD }
    val securityLists = filtered.filter { it.category == FilterCategory.SECURITY }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(start = 24.dp, top = 24.dp, end = 24.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Header Row (wraps cleanly on compact laptops)
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column {
                Text(
                    text = strings.filterSetsTitle,
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "${state.filterLists.count { it.isEnabled }} ${strings.activeLabel} · ${formatCompactCount(state.stats.activeFilterRules.toLong())} ${strings.filterRules.lowercase()}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = { showAddDialog = true }) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(strings.addCustomFilter)
                }
                Button(
                    onClick = { controller.updateAllFilters() },
                    enabled = !state.isUpdatingFilters
                ) {
                    if (state.isUpdatingFilters) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    } else {
                        Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(strings.updateAllFilters)
                }
            }
        }

        // Search Field
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text(strings.searchFilters) },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        HikariScrollableLazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalSpacing = 12.dp
        ) {
            if (adLists.isNotEmpty()) {
                item {
                    SectionLabel(
                        title = strings.adBlockingSection,
                        activeCount = adLists.count { it.isEnabled },
                        activeLabel = strings.activeLabel
                    )
                }
                items(adLists, key = { it.id }) { item ->
                    FilterListRowCard(
                        item = item,
                        strings = strings,
                        isUpdating = state.isUpdatingFilters,
                        onToggle = { controller.toggleFilterList(item.id, it) },
                        onRefresh = { controller.updateSingleFilter(item.id) },
                        onDelete = if (!item.isBuiltIn) ({ controller.deleteCustomFilterList(item.id) }) else null
                    )
                }
            }

            if (securityLists.isNotEmpty()) {
                item {
                    Spacer(Modifier.height(8.dp))
                    SectionLabel(
                        title = strings.securitySection,
                        activeCount = securityLists.count { it.isEnabled },
                        activeLabel = strings.activeLabel
                    )
                }
                items(securityLists, key = { it.id }) { item ->
                    FilterListRowCard(
                        item = item,
                        strings = strings,
                        isUpdating = state.isUpdatingFilters,
                        onToggle = { controller.toggleFilterList(item.id, it) },
                        onRefresh = { controller.updateSingleFilter(item.id) },
                        onDelete = if (!item.isBuiltIn) ({ controller.deleteCustomFilterList(item.id) }) else null
                    )
                }
            }
        }
    }

    if (showAddDialog) {
        AddFilterListDialog(
            onDismiss = { showAddDialog = false },
            onConfirm = { name, url, desc, category ->
                controller.addCustomFilterList(name, url, desc, category)
                showAddDialog = false
            }
        )
    }
}

@Composable
private fun SectionLabel(title: String, activeCount: Int, activeLabel: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = "$activeCount $activeLabel",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary
        )
    }
}

@Composable
private fun FilterListRowCard(
    item: FilterListItem,
    strings: UiStrings,
    isUpdating: Boolean,
    onToggle: (Boolean) -> Unit,
    onRefresh: () -> Unit,
    onDelete: (() -> Unit)?
) {
    HikariCard(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = item.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    StatusPill(
                        text = if (item.isBuiltIn) strings.builtIn else strings.customBadge,
                        color = if (item.category == FilterCategory.SECURITY) SecurityOrange else MaterialTheme.colorScheme.primary,
                        icon = if (item.category == FilterCategory.SECURITY) Icons.Rounded.Security else Icons.Rounded.Shield
                    )
                }
                if (item.description.isNotBlank()) {
                    Text(
                        text = item.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${formatCompactCount(item.domainCount.toLong())} reglas",
                        style = MaterialTheme.typography.labelMedium,
                        color = AccentBlue,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = item.url,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                IconButton(onClick = onRefresh, enabled = !isUpdating) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Actualizar lista",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (onDelete != null) {
                    IconButton(onClick = onDelete) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "Eliminar lista",
                            tint = DangerRed
                        )
                    }
                }
                Switch(
                    checked = item.isEnabled,
                    onCheckedChange = onToggle
                )
            }
        }
    }
}

@Composable
private fun AddFilterListDialog(
    onDismiss: () -> Unit,
    onConfirm: (name: String, url: String, description: String, category: FilterCategory) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var desc by remember { mutableStateOf("") }
    var category by remember { mutableStateOf(FilterCategory.AD) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Añadir lista de filtros personalizada") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Nombre") },
                    placeholder = { Text("ej. Mi lista de bloqueos") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("URL de la lista (Hosts / Adblock / Dominios)") },
                    placeholder = { Text("https://ejemplo.com/hosts.txt") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = desc,
                    onValueChange = { desc = it },
                    label = { Text("Descripción (opcional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = category == FilterCategory.AD,
                        onClick = { category = FilterCategory.AD },
                        label = { Text("Anuncios y rastreadores") }
                    )
                    FilterChip(
                        selected = category == FilterCategory.SECURITY,
                        onClick = { category = FilterCategory.SECURITY },
                        label = { Text("Seguridad y malware") }
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(name, url, desc, category) },
                enabled = name.isNotBlank() && url.startsWith("http")
            ) {
                Text("Añadir y descargar")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar") }
        }
    )
}
