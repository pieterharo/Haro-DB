package com.app.ui.wizard

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import org.jetbrains.jewel.ui.component.CheckboxRow
import org.jetbrains.jewel.ui.component.DefaultButton
import org.jetbrains.jewel.ui.component.Dropdown
import org.jetbrains.jewel.ui.component.HorizontalProgressBar
import org.jetbrains.jewel.ui.component.OutlinedButton
import org.jetbrains.jewel.ui.component.Text
import org.jetbrains.jewel.ui.component.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.app.db.ConnectionManager
import com.app.db.DatabaseInspectorFactory
import com.app.db.TableInfo
import com.app.storage.ConnectionProfile
import com.app.sync.CopyConfig
import com.app.sync.CopyMode
import com.app.sync.CopyPhase
import com.app.sync.CopyProgress
import com.app.sync.DatabaseCopyEngine
import com.app.ui.components.SearchableDropdown
import com.app.ui.theme.AppColors
import com.app.ui.theme.MonospaceFont
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

@Composable
fun CopyDatabaseWizard(
    profiles: List<ConnectionProfile>,
    connectionManager: ConnectionManager,
    copyEngine: DatabaseCopyEngine,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()

    var sourceProfile by remember { mutableStateOf(profiles.firstOrNull()) }
    var targetProfile by remember { mutableStateOf(profiles.getOrNull(1) ?: profiles.firstOrNull()) }

    var sourceDatabases by remember { mutableStateOf<List<String>>(emptyList()) }
    var targetDatabases by remember { mutableStateOf<List<String>>(emptyList()) }
    var sourceDatabase by remember { mutableStateOf("") }
    var targetDatabase by remember { mutableStateOf("") }

    var sourceTables by remember { mutableStateOf<List<TableInfo>>(emptyList()) }
    var tableFilter by remember { mutableStateOf("") }
    var tableSort by remember { mutableStateOf(TableSortOption.NAME_ASC) }
    val selectedTables = remember { mutableStateMapOf<String, Boolean>() }
    var loadingSourceMeta by remember { mutableStateOf(false) }

    var copyMode by remember { mutableStateOf(CopyMode.STRUCTURE_AND_DATA) }
    var dropTargetIfExists by remember { mutableStateOf(false) }
    var includeViewsAndTriggers by remember { mutableStateOf(false) }

    var activeJob by remember { mutableStateOf<Job?>(null) }
    var isRunning by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<CopyProgress?>(null) }
    val logs = remember { mutableStateListOf<String>() }

    LaunchedEffect(sourceProfile?.id) {
        val p = sourceProfile ?: return@LaunchedEffect
        loadingSourceMeta = true
        runCatching {
            val allDbs = DatabaseInspectorFactory.create(p, connectionManager).listDatabases()
            applyProfileDbFilter(allDbs, p)
        }.onSuccess { dbs ->
            sourceDatabases = dbs
            sourceDatabase = p.defaultDatabase.takeIf { it in dbs } ?: dbs.firstOrNull().orEmpty()
        }.onFailure { err ->
            logs.add("Source metadata error: ${err.message}")
        }
        loadingSourceMeta = false
    }

    LaunchedEffect(sourceProfile?.id, sourceDatabase) {
        val p = sourceProfile ?: return@LaunchedEffect
        if (sourceDatabase.isBlank()) return@LaunchedEffect
        loadingSourceMeta = true
        runCatching {
            DatabaseInspectorFactory.create(p, connectionManager).listTables(sourceDatabase)
        }.onSuccess { tables ->
            sourceTables = tables
            selectedTables.clear()
            tables.forEach { selectedTables[it.name] = true }
        }.onFailure { err ->
            logs.add("Table list error: ${err.message}")
        }
        loadingSourceMeta = false
    }

    LaunchedEffect(targetProfile?.id) {
        val p = targetProfile ?: return@LaunchedEffect
        runCatching {
            val allDbs = DatabaseInspectorFactory.create(p, connectionManager).listDatabases()
            applyProfileDbFilter(allDbs, p)
        }.onSuccess { dbs ->
            targetDatabases = dbs
            targetDatabase = p.defaultDatabase.takeIf { it in dbs } ?: dbs.firstOrNull().orEmpty()
        }.onFailure { err ->
            logs.add("Target metadata error: ${err.message}")
        }
    }

    val sortedTables = remember(sourceTables, tableSort) {
        when (tableSort) {
            TableSortOption.NAME_ASC -> sourceTables.sortedBy { it.name.lowercase() }
            TableSortOption.NAME_DESC -> sourceTables.sortedByDescending { it.name.lowercase() }
            TableSortOption.SIZE_DESC -> sourceTables.sortedByDescending { it.sizeBytes }
            TableSortOption.SIZE_ASC -> sourceTables.sortedBy { it.sizeBytes }
            TableSortOption.ROWS_DESC -> sourceTables.sortedByDescending { it.rowCountEstimate }
        }
    }
    val filteredTables = remember(sortedTables, tableFilter) {
        if (tableFilter.isBlank()) sortedTables
        else sortedTables.filter { it.name.contains(tableFilter, ignoreCase = true) }
    }

    Dialog(onDismissRequest = { if (!isRunning) onDismiss() }) {
        Surface(
            modifier = Modifier
                .width(880.dp)
                .border(1.dp, AppColors.Border, RoundedCornerShape(10.dp)),
            shape = RoundedCornerShape(10.dp),
            color = AppColors.Surface
        ) {
            Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            "Cross-Connection Copy Database Wizard",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = AppColors.TextPrimary
                        )
                        Text(
                            "Stream schema and rows across servers with independent SSH tunnels",
                            style = MaterialTheme.typography.bodySmall,
                            color = AppColors.TextSecondary
                        )
                    }
                    if (loadingSourceMeta) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    }
                }
                HorizontalDivider(color = AppColors.Border)

                // Source & Target Dropdown Selectors
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    EndpointDropdownCard(
                        title = "SOURCE",
                        accentColor = AppColors.Primary,
                        profiles = profiles,
                        selectedProfile = sourceProfile,
                        onSelectProfile = { sourceProfile = it },
                        databases = sourceDatabases,
                        selectedDatabase = sourceDatabase,
                        onSelectDatabase = { sourceDatabase = it },
                        enabled = !isRunning,
                        modifier = Modifier.weight(1f)
                    )
                    EndpointDropdownCard(
                        title = "TARGET",
                        accentColor = AppColors.Secondary,
                        profiles = profiles,
                        selectedProfile = targetProfile,
                        onSelectProfile = { targetProfile = it },
                        databases = targetDatabases,
                        selectedDatabase = targetDatabase,
                        onSelectDatabase = { targetDatabase = it },
                        enabled = !isRunning,
                        modifier = Modifier.weight(1f)
                    )
                }

                // Table Selection & Options
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Column(
                        modifier = Modifier
                            .weight(1.35f)
                            .height(235.dp)
                            .background(AppColors.Background, RoundedCornerShape(6.dp))
                            .border(1.dp, AppColors.Border, RoundedCornerShape(6.dp))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "Tables (${selectedTables.count { it.value }}/${sourceTables.size})",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = AppColors.TextPrimary
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedButton(enabled = !isRunning, onClick = { filteredTables.forEach { selectedTables[it.name] = true } }) {
                                    Text("Select All", fontSize = 11.sp)
                                }
                                OutlinedButton(enabled = !isRunning, onClick = { filteredTables.forEach { selectedTables[it.name] = false } }) {
                                    Text("None", fontSize = 11.sp)
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextField(
                                value = tableFilter,
                                onValueChange = { tableFilter = it },
                                placeholder = { Text("Filter tables...", fontSize = 11.sp) },
                                modifier = Modifier.weight(1f)
                            )
                            Dropdown(
                                enabled = !isRunning,
                                menuContent = {
                                    TableSortOption.entries.forEach { opt ->
                                        selectableItem(
                                            selected = opt == tableSort,
                                            onClick = { tableSort = opt }
                                        ) {
                                            Text(opt.label, fontSize = 11.sp)
                                        }
                                    }
                                }
                            ) {
                                Text("Sort: ${tableSort.shortLabel}", fontSize = 11.sp)
                            }
                        }

                        LazyColumn(modifier = Modifier.weight(1f)) {
                            items(filteredTables, key = { it.name }) { tbl ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    CheckboxRow(
                                        checked = selectedTables[tbl.name] == true,
                                        enabled = !isRunning,
                                        onCheckedChange = { selectedTables[tbl.name] = it },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text(
                                            tbl.name,
                                            fontSize = 12.sp,
                                            fontFamily = MonospaceFont,
                                            color = AppColors.TextPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Text(
                                        text = "${formatBytes(tbl.sizeBytes)} • ~${tbl.rowCountEstimate} rows",
                                        fontSize = 10.sp,
                                        color = AppColors.TextMuted
                                    )
                                }
                            }
                        }
                    }

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .height(235.dp)
                            .background(AppColors.Background, RoundedCornerShape(6.dp))
                            .border(1.dp, AppColors.Border, RoundedCornerShape(6.dp))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text("Copy Options", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = AppColors.TextPrimary)
                        CopyMode.entries.forEach { mode ->
                            val selected = copyMode == mode
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(if (selected) AppColors.Primary.copy(alpha = 0.2f) else AppColors.Surface)
                                    .border(1.dp, if (selected) AppColors.Primary else AppColors.Border, RoundedCornerShape(5.dp))
                                    .clickable(enabled = !isRunning) { copyMode = mode }
                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                            ) {
                                Text(mode.displayName, fontSize = 12.sp, color = AppColors.TextPrimary)
                            }
                        }
                        CheckboxRow(
                            checked = dropTargetIfExists,
                            enabled = !isRunning && copyMode != CopyMode.DATA_ONLY && copyMode != CopyMode.UPSERT_DATA,
                            onCheckedChange = { dropTargetIfExists = it }
                        ) {
                            Text("Drop target table if exists", fontSize = 11.sp, color = AppColors.TextSecondary)
                        }
                        CheckboxRow(
                            checked = includeViewsAndTriggers,
                            enabled = !isRunning && copyMode != CopyMode.DATA_ONLY && copyMode != CopyMode.UPSERT_DATA,
                            onCheckedChange = { includeViewsAndTriggers = it }
                        ) {
                            Text("Include Views & Triggers", fontSize = 11.sp, color = AppColors.TextSecondary)
                        }
                    }
                }

                // Live Progress & Console
                progress?.let { p ->
                    val fraction = if (p.totalEstimatedRows > 0) {
                        (p.rowsCopied.toFloat() / p.totalEstimatedRows.toFloat()).coerceIn(0f, 1f)
                    } else 0f

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(AppColors.SurfaceElevated, RoundedCornerShape(6.dp))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(
                                text = "${p.phase.name} • ${p.currentTable.ifBlank { "-" }} (${p.tableIndex}/${p.totalTables})",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = AppColors.TextPrimary
                            )
                            Text(
                                text = "${p.rowsCopied}/${p.totalEstimatedRows} rows • ${p.speedRowsPerSec} rows/s • ${p.elapsedMs} ms",
                                fontSize = 11.sp,
                                fontFamily = MonospaceFont,
                                color = AppColors.Secondary
                            )
                        }
                        HorizontalProgressBar(
                            progress = if (p.phase == CopyPhase.COMPLETED) 1f else fraction,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                // Selectable, auto-scrolling log console
                val logScrollState = rememberScrollState()
                val logHorizScroll = rememberScrollState()
                val clipboard = LocalClipboardManager.current

                LaunchedEffect(logs.size) {
                    if (logs.isNotEmpty()) {
                        logScrollState.animateScrollTo(logScrollState.maxValue)
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(AppColors.Background, RoundedCornerShape(6.dp))
                        .border(1.dp, AppColors.Border, RoundedCornerShape(6.dp))
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Execution Log (${logs.size})", fontSize = 11.sp, color = AppColors.TextMuted)
                        if (logs.isNotEmpty()) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedButton(
                                    onClick = { clipboard.setText(AnnotatedString(logs.joinToString("\n"))) }
                                ) {
                                    Text("Copy Log", fontSize = 10.sp)
                                }
                                OutlinedButton(
                                    enabled = !isRunning,
                                    onClick = { logs.clear() }
                                ) {
                                    Text("Clear Log", fontSize = 10.sp)
                                }
                            }
                        }
                    }

                    SelectionContainer {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(110.dp)
                                .verticalScroll(logScrollState)
                                .horizontalScroll(logHorizScroll)
                        ) {
                            logs.forEach { line ->
                                val isError = line.startsWith("Copy failed", ignoreCase = true) ||
                                    line.startsWith("Error:", ignoreCase = true) ||
                                    line.contains("error", ignoreCase = true)
                                Text(
                                    text = line,
                                    fontSize = 11.sp,
                                    fontFamily = MonospaceFont,
                                    color = if (isError) AppColors.Danger else AppColors.TextSecondary
                                )
                            }
                        }
                    }
                }

                // Footer Actions
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    if (isRunning) {
                        OutlinedButton(onClick = { activeJob?.cancel() }) {
                            Text("Cancel Copy", color = AppColors.Danger)
                        }
                    } else {
                        Spacer(Modifier.width(1.dp))
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(enabled = !isRunning, onClick = onDismiss) { Text("Close") }
                        DefaultButton(
                            enabled = !isRunning && sourceProfile != null && targetProfile != null &&
                                sourceDatabase.isNotBlank() && targetDatabase.isNotBlank() &&
                                selectedTables.any { it.value },
                            onClick = {
                                val src = sourceProfile ?: return@DefaultButton
                                val tgt = targetProfile ?: return@DefaultButton
                                val tables = sortedTables.map { it.name }.filter { selectedTables[it] == true }
                                logs.clear()
                                val cfg = CopyConfig(
                                    sourceProfile = src,
                                    sourceDatabase = sourceDatabase,
                                    targetProfile = tgt,
                                    targetDatabase = targetDatabase,
                                    selectedTables = tables,
                                    copyMode = copyMode,
                                    dropTargetIfExists = dropTargetIfExists,
                                    includeViewsAndTriggers = includeViewsAndTriggers
                                )
                                isRunning = true
                                activeJob = scope.launch {
                                    try {
                                        copyEngine.executeCopy(cfg)
                                            .catch { err -> logs.add("Error: ${err.message}") }
                                            .collect { update ->
                                                progress = update
                                                update.logMessage?.let { logs.add(it) }
                                            }
                                    } finally {
                                        isRunning = false
                                    }
                                }
                            }
                        ) {
                            Text("Start Copy")
                        }
                    }
                }
            }
        }
    }
}

private enum class TableSortOption(val label: String, val shortLabel: String) {
    NAME_ASC("Name (A → Z)", "A-Z"),
    NAME_DESC("Name (Z → A)", "Z-A"),
    SIZE_DESC("Size (Largest first)", "Size ↓"),
    SIZE_ASC("Size (Smallest first)", "Size ↑"),
    ROWS_DESC("Rows (Most first)", "Rows ↓")
}

private fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = 1024.0
    val mb = kb * 1024.0
    val gb = mb * 1024.0
    return when {
        bytes >= gb -> String.format("%.1f GB", bytes / gb)
        bytes >= mb -> String.format("%.1f MB", bytes / mb)
        bytes >= kb -> String.format("%.1f KB", bytes / kb)
        else -> "$bytes B"
    }
}

private fun applyProfileDbFilter(dbs: List<String>, profile: ConnectionProfile): List<String> {
    val allowed = profile.visibleDatabases.map { it.lowercase() }.toSet()
    return if (allowed.isEmpty()) dbs else dbs.filter { it.lowercase() in allowed }
}

@Composable
private fun EndpointDropdownCard(
    title: String,
    accentColor: androidx.compose.ui.graphics.Color,
    profiles: List<ConnectionProfile>,
    selectedProfile: ConnectionProfile?,
    onSelectProfile: (ConnectionProfile) -> Unit,
    databases: List<String>,
    selectedDatabase: String,
    onSelectDatabase: (String) -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .background(AppColors.Background, RoundedCornerShape(6.dp))
            .border(1.dp, AppColors.Border, RoundedCornerShape(6.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(title, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = accentColor)

        SearchableDropdown(
            items = profiles,
            selectedItem = selectedProfile,
            itemLabel = { "${it.name} (${it.engine.displayName} • ${it.host})" },
            onSelect = onSelectProfile,
            placeholder = "Select Connection...",
            searchPlaceholder = "Search connection...",
            enabled = enabled,
            modifier = Modifier.fillMaxWidth()
        )

        SearchableDropdown(
            items = databases,
            selectedItem = selectedDatabase.takeIf { it.isNotBlank() },
            itemLabel = { it },
            onSelect = onSelectDatabase,
            placeholder = if (databases.isEmpty()) "No databases loaded" else "Select Database...",
            searchPlaceholder = "Search database...",
            enabled = enabled && databases.isNotEmpty(),
            fontFamily = MonospaceFont,
            modifier = Modifier.fillMaxWidth()
        )
    }
}
