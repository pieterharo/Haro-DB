package com.app.ui.workspace

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CompareArrows
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.window.Dialog
import com.app.db.ResultExporter
import com.app.storage.QueryHistoryEntry
import org.jetbrains.jewel.ui.component.DefaultButton
import org.jetbrains.jewel.ui.component.OutlinedButton
import org.jetbrains.jewel.ui.component.Text
import org.jetbrains.jewel.ui.component.TextField
import java.io.File
import javax.swing.JFileChooser
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.app.db.QueryResult
import com.app.storage.ConnectionProfile
import com.app.ui.components.DataGrid
import com.app.ui.components.SearchableDropdown
import com.app.ui.components.SqlEditor
import com.app.ui.theme.AppColors
import com.app.ui.theme.MonospaceFont
import java.awt.Cursor
import java.util.UUID

sealed interface WorkspaceTab {
    val id: String
    val title: String
    val profile: ConnectionProfile
    val database: String?

    data class QueryTab(
        override val id: String = UUID.randomUUID().toString(),
        override val title: String,
        override val profile: ConnectionProfile,
        override val database: String?,
        val sql: String = "SELECT 1;",
        val result: QueryResult? = null,
        val isRunning: Boolean = false,
        val error: String? = null
    ) : WorkspaceTab

    data class TableDataTab(
        override val id: String = UUID.randomUUID().toString(),
        override val title: String,
        override val profile: ConnectionProfile,
        override val database: String,
        val tableName: String,
        val offset: Int = 0,
        val pageSize: Int = 100,
        val result: QueryResult? = null,
        val isLoading: Boolean = false,
        val error: String? = null
    ) : WorkspaceTab
}

@Composable
fun WorkspaceArea(
    profiles: List<ConnectionProfile>,
    databasesByProfile: Map<String, List<String>>,
    tabs: List<WorkspaceTab>,
    activeTabId: String?,
    onSelectTab: (String) -> Unit,
    onCloseTab: (String) -> Unit,
    onCloseOtherTabs: (String) -> Unit,
    onCloseAllTabs: () -> Unit,
    onUpdateQuerySql: (String, String) -> Unit,
    onChangeQueryDatabase: (String, String) -> Unit,
    onRunQuery: (String) -> Unit,
    onLoadQueryHistory: () -> List<QueryHistoryEntry>,
    onLoadTablePage: (String, Int) -> Unit,
    onShowTableDdl: (ConnectionProfile, String, String) -> Unit,
    onNewConnection: () -> Unit,
    onOpenCopyWizard: () -> Unit,
    onQuickConnect: (ConnectionProfile) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxSize().background(AppColors.Background)) {
        if (tabs.isEmpty()) {
            WelcomeScreen(
                profiles = profiles,
                onNewConnection = onNewConnection,
                onOpenCopyWizard = onOpenCopyWizard,
                onQuickConnect = onQuickConnect
            )
            return
        }

        // Tab bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(AppColors.SurfaceElevated)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            tabs.forEach { tab ->
                val isSelected = tab.id == activeTabId
                var contextMenuOpen by remember(tab.id) { mutableStateOf(false) }

                Box {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (isSelected) AppColors.Background else AppColors.Surface)
                            .border(
                                1.dp,
                                if (isSelected) AppColors.Primary else AppColors.Border,
                                RoundedCornerShape(6.dp)
                            )
                            .pointerInput(tab.id) {
                                awaitPointerEventScope {
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        if (event.type == PointerEventType.Press && event.buttons.isSecondaryPressed) {
                                            event.changes.forEach { it.consume() }
                                            contextMenuOpen = true
                                        }
                                    }
                                }
                            }
                            .clickable { onSelectTab(tab.id) }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = tab.title,
                            fontSize = 12.sp,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (isSelected) AppColors.TextPrimary else AppColors.TextSecondary
                        )
                        Text(
                            text = "×",
                            fontSize = 14.sp,
                            color = AppColors.TextMuted,
                            modifier = Modifier.clickable { onCloseTab(tab.id) }
                        )
                    }

                    if (contextMenuOpen) {
                        Popup(
                            alignment = Alignment.TopStart,
                            offset = IntOffset(0, 32),
                            onDismissRequest = { contextMenuOpen = false },
                            properties = PopupProperties(focusable = true)
                        ) {
                            Column(
                                modifier = Modifier
                                    .width(165.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(AppColors.Surface)
                                    .border(1.dp, AppColors.Border, RoundedCornerShape(6.dp))
                                    .padding(4.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                TabMenuOption("Close") {
                                    contextMenuOpen = false
                                    onCloseTab(tab.id)
                                }
                                if (tabs.size > 1) {
                                    TabMenuOption("Close Other Tabs") {
                                        contextMenuOpen = false
                                        onCloseOtherTabs(tab.id)
                                    }
                                }
                                HorizontalDivider(color = AppColors.Border)
                                TabMenuOption("Close All Tabs", textColor = AppColors.Danger) {
                                    contextMenuOpen = false
                                    onCloseAllTabs()
                                }
                            }
                        }
                    }
                }
            }
        }
        HorizontalDivider(color = AppColors.Border)

        val activeTab = tabs.firstOrNull { it.id == activeTabId } ?: tabs.firstOrNull()
        when (activeTab) {
            is WorkspaceTab.QueryTab -> QueryTabContent(
                tab = activeTab,
                availableDatabases = databasesByProfile[activeTab.profile.id].orEmpty(),
                onSqlChange = { onUpdateQuerySql(activeTab.id, it) },
                onDatabaseChange = { onChangeQueryDatabase(activeTab.id, it) },
                onRun = { onRunQuery(activeTab.id) },
                onLoadHistory = onLoadQueryHistory
            )
            is WorkspaceTab.TableDataTab -> TableDataTabContent(
                tab = activeTab,
                onLoadPage = { newOffset -> onLoadTablePage(activeTab.id, newOffset) },
                onShowDdl = { onShowTableDdl(activeTab.profile, activeTab.database, activeTab.tableName) }
            )
            null -> Unit
        }
    }
}

@Composable
private fun WelcomeScreen(
    profiles: List<ConnectionProfile>,
    onNewConnection: () -> Unit,
    onOpenCopyWizard: () -> Unit,
    onQuickConnect: (ConnectionProfile) -> Unit
) {
    Box(modifier = Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Column(
            modifier = Modifier.width(560.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = "Welcome to HaroDB",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = AppColors.TextPrimary
            )
            Text(
                text = "Connect to MySQL, MariaDB, or PostgreSQL directly or via SSH Tunnel, inspect schemas, run SQL, or stream tables across servers.",
                style = MaterialTheme.typography.bodySmall,
                color = AppColors.TextSecondary
            )

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                DefaultButton(onClick = onNewConnection) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("New Connection")
                }
                OutlinedButton(
                    onClick = onOpenCopyWizard,
                    enabled = profiles.isNotEmpty()
                ) {
                    Icon(Icons.AutoMirrored.Filled.CompareArrows, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Copy Database Wizard")
                }
            }

            if (profiles.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(AppColors.Surface, RoundedCornerShape(8.dp))
                        .border(1.dp, AppColors.Border, RoundedCornerShape(8.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Quick Connect", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = AppColors.TextSecondary)
                    profiles.take(5).forEach { p ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .background(AppColors.Background)
                                .border(1.dp, AppColors.Border, RoundedCornerShape(6.dp))
                                .clickable { onQuickConnect(p) }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(Modifier.size(8.dp).clip(CircleShape).background(Color(p.colorTag.hexColor)))
                                Text(p.name, fontSize = 13.sp, color = AppColors.TextPrimary, fontWeight = FontWeight.Medium)
                            }
                            Text(
                                "${p.engine.displayName} • ${p.host}:${p.port}" + if (p.useSshTunnel) " (SSH)" else "",
                                fontSize = 11.sp,
                                color = AppColors.TextMuted
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QueryTabContent(
    tab: WorkspaceTab.QueryTab,
    availableDatabases: List<String>,
    onSqlChange: (String) -> Unit,
    onDatabaseChange: (String) -> Unit,
    onRun: () -> Unit,
    onLoadHistory: () -> List<QueryHistoryEntry>
) {
    var editorHeight by remember { mutableStateOf(200.dp) }
    val density = LocalDensity.current
    var showHistoryDialog by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "${tab.profile.name} (${tab.profile.engine.displayName})",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = AppColors.TextPrimary
                )
                SearchableDropdown(
                    items = availableDatabases,
                    selectedItem = tab.database,
                    itemLabel = { it },
                    onSelect = onDatabaseChange,
                    placeholder = "DB: (default)",
                    searchPlaceholder = "Search database...",
                    enabled = availableDatabases.isNotEmpty(),
                    fontFamily = MonospaceFont,
                    modifier = Modifier.width(220.dp)
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { showHistoryDialog = true }) {
                    Icon(Icons.Default.History, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("History", fontSize = 12.sp)
                }
                OutlinedButton(onClick = { onSqlChange("") }, enabled = !tab.isRunning) {
                    Text("Clear", fontSize = 12.sp)
                }
                DefaultButton(
                    onClick = onRun,
                    enabled = !tab.isRunning
                ) {
                    if (tab.isRunning) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = AppColors.TextPrimary)
                        Spacer(Modifier.width(8.dp))
                        Text("Running...", fontSize = 12.sp)
                    } else {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Run Query (Ctrl+Enter)", fontSize = 12.sp)
                    }
                }
            }
        }

        SqlEditor(
            sql = tab.sql,
            onSqlChange = onSqlChange,
            onRunQuery = onRun,
            modifier = Modifier.fillMaxWidth().height(editorHeight)
        )

        // Draggable vertical splitter
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .background(AppColors.SurfaceElevated, RoundedCornerShape(3.dp))
                .pointerHoverIcon(PointerIcon(Cursor.getPredefinedCursor(Cursor.N_RESIZE_CURSOR)))
                .pointerInput(Unit) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        val deltaDp = with(density) { dragAmount.y.toDp() }
                        editorHeight = (editorHeight + deltaDp).coerceIn(90.dp, 460.dp)
                    }
                }
        )

        if (tab.error != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(AppColors.Danger.copy(alpha = 0.14f), RoundedCornerShape(6.dp))
                    .border(1.dp, AppColors.Danger, RoundedCornerShape(6.dp))
                    .padding(10.dp)
            ) {
                Text(tab.error, fontSize = 12.sp, color = AppColors.Danger, fontFamily = MonospaceFont)
            }
        }

        if (tab.result != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (tab.result.isResultSet) "Rows: ${tab.result.rows.size} (limit 500)" else "Affected rows: ${tab.result.affectedRows ?: 0}",
                    fontSize = 11.sp,
                    color = AppColors.TextSecondary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (tab.result.isResultSet && tab.result.columns.isNotEmpty()) {
                        ExportButtons(result = tab.result, defaultName = "query_result")
                    }
                    Text("Elapsed: ${tab.result.executionTimeMs} ms", fontSize = 11.sp, color = AppColors.Secondary, fontFamily = MonospaceFont)
                }
            }
            DataGrid(result = tab.result, modifier = Modifier.weight(1f).fillMaxWidth())
        } else {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text("Write a SQL statement above and press Ctrl+Enter to execute.", fontSize = 12.sp, color = AppColors.TextMuted)
            }
        }
    }

    if (showHistoryDialog) {
        QueryHistoryDialog(
            entries = onLoadHistory(),
            onDismiss = { showHistoryDialog = false },
            onSelect = { sql ->
                onSqlChange(sql)
                showHistoryDialog = false
            }
        )
    }
}

@Composable
private fun TableDataTabContent(
    tab: WorkspaceTab.TableDataTab,
    onLoadPage: (Int) -> Unit,
    onShowDdl: () -> Unit
) {
    LaunchedEffect(tab.id) {
        if (tab.result == null && !tab.isLoading && tab.error == null) {
            onLoadPage(tab.offset)
        }
    }

    Column(modifier = Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "${tab.database}.${tab.tableName} • OFFSET ${tab.offset} (LIMIT ${tab.pageSize})",
                fontSize = 12.sp,
                fontFamily = MonospaceFont,
                color = AppColors.TextPrimary
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (tab.isLoading) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                }
                OutlinedButton(enabled = !tab.isLoading, onClick = { onLoadPage(tab.offset) }) {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Refresh", fontSize = 12.sp)
                }
                OutlinedButton(onClick = onShowDdl) {
                    Icon(Icons.Default.Code, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("DDL", fontSize = 12.sp)
                }
                if (tab.result != null && tab.result.columns.isNotEmpty()) {
                    ExportButtons(result = tab.result, defaultName = tab.tableName)
                }
                OutlinedButton(
                    enabled = tab.offset > 0 && !tab.isLoading,
                    onClick = { onLoadPage((tab.offset - tab.pageSize).coerceAtLeast(0)) }
                ) {
                    Text("Prev", fontSize = 12.sp)
                }
                OutlinedButton(
                    enabled = (tab.result?.rows?.size ?: 0) >= tab.pageSize && !tab.isLoading,
                    onClick = { onLoadPage(tab.offset + tab.pageSize) }
                ) {
                    Text("Next", fontSize = 12.sp)
                }
            }
        }

        if (tab.error != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(AppColors.Danger.copy(alpha = 0.14f), RoundedCornerShape(6.dp))
                    .border(1.dp, AppColors.Danger, RoundedCornerShape(6.dp))
                    .padding(10.dp)
            ) {
                Text(tab.error, fontSize = 12.sp, color = AppColors.Danger, fontFamily = MonospaceFont)
            }
        }

        if (tab.result != null) {
            DataGrid(result = tab.result, modifier = Modifier.weight(1f).fillMaxWidth())
        } else {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text("Loading table data...", fontSize = 12.sp, color = AppColors.TextMuted)
            }
        }
    }
}

@Composable
private fun ExportButtons(result: QueryResult, defaultName: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedButton(onClick = {
            val chooser = JFileChooser().apply { selectedFile = File("$defaultName.csv") }
            if (chooser.showSaveDialog(null) == JFileChooser.APPROVE_OPTION) {
                ResultExporter.writeToFile(chooser.selectedFile, ResultExporter.toCsv(result))
            }
        }) {
            Text("Export CSV", fontSize = 11.sp)
        }
        OutlinedButton(onClick = {
            val chooser = JFileChooser().apply { selectedFile = File("$defaultName.sql") }
            if (chooser.showSaveDialog(null) == JFileChooser.APPROVE_OPTION) {
                ResultExporter.writeToFile(chooser.selectedFile, ResultExporter.toSqlInserts(result, defaultName))
            }
        }) {
            Text("Export SQL", fontSize = 11.sp)
        }
    }
}

@Composable
private fun QueryHistoryDialog(
    entries: List<QueryHistoryEntry>,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit
) {
    var filter by remember { mutableStateOf("") }
    val filtered = remember(entries, filter) {
        if (filter.isBlank()) entries
        else entries.filter {
            it.sqlText.contains(filter, ignoreCase = true) ||
                it.profileName.contains(filter, ignoreCase = true) ||
                it.databaseName.contains(filter, ignoreCase = true)
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier
                .width(680.dp)
                .border(1.dp, AppColors.Border, RoundedCornerShape(10.dp)),
            shape = RoundedCornerShape(10.dp),
            color = AppColors.Surface
        ) {
            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Query History (${entries.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = AppColors.TextPrimary)
                TextField(
                    value = filter,
                    onValueChange = { filter = it },
                    placeholder = { Text("Search SQL history...", fontSize = 12.sp) },
                    modifier = Modifier.fillMaxWidth()
                )
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(300.dp)
                        .background(AppColors.Background, RoundedCornerShape(6.dp))
                        .border(1.dp, AppColors.Border, RoundedCornerShape(6.dp))
                        .padding(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(filtered, key = { it.id }) { item ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(5.dp))
                                .background(AppColors.Surface)
                                .border(1.dp, AppColors.Border, RoundedCornerShape(5.dp))
                                .clickable { onSelect(item.sqlText) }
                                .padding(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(
                                    text = "${item.profileName}${if (item.databaseName.isNotBlank()) " • ${item.databaseName}" else ""}",
                                    fontSize = 11.sp,
                                    color = AppColors.Primary,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text("${item.executionTimeMs} ms", fontSize = 10.sp, color = AppColors.Secondary, fontFamily = MonospaceFont)
                            }
                            Text(
                                text = item.sqlText,
                                fontSize = 11.sp,
                                fontFamily = MonospaceFont,
                                color = AppColors.TextPrimary,
                                maxLines = 3
                            )
                        }
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    OutlinedButton(onClick = onDismiss) { Text("Close") }
                }
            }
        }
    }
}

@Composable
private fun TabMenuOption(
    label: String,
    textColor: Color = AppColors.TextPrimary,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(4.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Text(text = label, fontSize = 12.sp, color = textColor)
    }
}
