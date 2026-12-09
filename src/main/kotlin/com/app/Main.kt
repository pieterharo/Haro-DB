package com.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.app.db.ConnectionManager
import com.app.db.DatabaseInspectorFactory
import com.app.network.HostKeyPromptRequest
import com.app.network.SshTunnelManager
import com.app.storage.ConnectionProfile
import com.app.storage.ProfileRepository
import com.app.storage.QueryHistoryRepository
import com.app.sync.DatabaseCopyEngine
import com.app.ui.components.ConnectedDatabaseNode
import com.app.ui.components.SidebarTree
import com.app.ui.dialogs.ConnectionDialog
import com.app.ui.theme.AppColors
import com.app.ui.theme.HaroDbTheme
import com.app.ui.theme.MonospaceFont
import com.app.ui.wizard.CopyDatabaseWizard
import com.app.ui.workspace.WorkspaceArea
import com.app.ui.workspace.WorkspaceTab
import org.jetbrains.jewel.ui.component.DefaultButton
import org.jetbrains.jewel.ui.component.OutlinedButton
import org.jetbrains.jewel.ui.component.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.Cursor

@Composable
fun App(
    profileRepository: ProfileRepository,
    queryHistoryRepository: QueryHistoryRepository,
    sshTunnelManager: SshTunnelManager,
    connectionManager: ConnectionManager,
    copyEngine: DatabaseCopyEngine
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    var profiles by remember { mutableStateOf(profileRepository.getAll()) }
    val connectedIds = remember { mutableStateListOf<String>() }
    val nodesByProfile = remember { mutableStateMapOf<String, ConnectedDatabaseNode>() }

    val tabs = remember { mutableStateListOf<WorkspaceTab>() }
    var activeTabId by remember { mutableStateOf<String?>(null) }

    var sidebarWidth by remember { mutableStateOf(310.dp) }
    var isDarkTheme by remember { mutableStateOf(true) }
    var showConnectionDialog by remember { mutableStateOf(false) }
    var editingProfile by remember { mutableStateOf<ConnectionProfile?>(null) }
    var showCopyWizard by remember { mutableStateOf(false) }
    var pendingHostKeyPrompt by remember { mutableStateOf<HostKeyPromptRequest?>(null) }

    DisposableEffect(sshTunnelManager) {
        sshTunnelManager.hostKeyPromptHandler = { req ->
            pendingHostKeyPrompt = req
        }
        onDispose {
            sshTunnelManager.hostKeyPromptHandler = null
        }
    }

    fun connectProfile(profile: ConnectionProfile) {
        nodesByProfile[profile.id] = ConnectedDatabaseNode(loading = true)
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    connectionManager.connect(profile)
                    val inspector = DatabaseInspectorFactory.create(profile, connectionManager)
                    inspector.listDatabases()
                }
            }.onSuccess { dbs ->
                if (profile.id !in connectedIds) connectedIds.add(profile.id)
                nodesByProfile[profile.id] = ConnectedDatabaseNode(databases = dbs, loading = false)
            }.onFailure { err ->
                nodesByProfile[profile.id] = ConnectedDatabaseNode(
                    loading = false,
                    error = err.message ?: "Connection failed"
                )
            }
        }
    }

    fun disconnectProfile(profile: ConnectionProfile) {
        scope.launch {
            withContext(Dispatchers.IO) {
                connectionManager.disconnect(profile.id)
            }
            connectedIds.remove(profile.id)
            nodesByProfile.remove(profile.id)
        }
    }

    fun expandDatabase(profile: ConnectionProfile, dbName: String, forceRefresh: Boolean) {
        if (!forceRefresh && nodesByProfile[profile.id]?.tablesByDb?.containsKey(dbName) == true) return
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val inspector = DatabaseInspectorFactory.create(profile, connectionManager)
                    val tables = inspector.listTables(dbName)
                    val objects = inspector.getViewsAndTriggers(dbName)
                    tables to objects
                }
            }.onSuccess { (tables, objects) ->
                val current = nodesByProfile[profile.id] ?: ConnectedDatabaseNode()
                nodesByProfile[profile.id] = current.copy(
                    tablesByDb = current.tablesByDb + (dbName to tables),
                    objectsByDb = current.objectsByDb + (dbName to objects)
                )
            }.onFailure { err ->
                val current = nodesByProfile[profile.id] ?: ConnectedDatabaseNode()
                nodesByProfile[profile.id] = current.copy(error = err.message)
            }
        }
    }

    fun openQueryTab(profile: ConnectionProfile, dbName: String?, initialSql: String) {
        val tab = WorkspaceTab.QueryTab(
            title = "${profile.name}${if (dbName != null) " ($dbName)" else ""}",
            profile = profile,
            database = dbName,
            sql = initialSql
        )
        tabs.add(tab)
        activeTabId = tab.id
    }

    fun openTableData(profile: ConnectionProfile, dbName: String, tableName: String) {
        val existing = tabs.filterIsInstance<WorkspaceTab.TableDataTab>()
            .firstOrNull { it.profile.id == profile.id && it.database == dbName && it.tableName == tableName }
        if (existing != null) {
            activeTabId = existing.id
            return
        }
        val tab = WorkspaceTab.TableDataTab(
            title = "$dbName.$tableName",
            profile = profile,
            database = dbName,
            tableName = tableName
        )
        tabs.add(tab)
        activeTabId = tab.id
    }

    fun showTableDdl(profile: ConnectionProfile, dbName: String, tableName: String) {
        scope.launch {
            val ddl = runCatching {
                withContext(Dispatchers.IO) {
                    DatabaseInspectorFactory.create(profile, connectionManager).getCreateTableDdl(dbName, tableName)
                }
            }.getOrElse { "-- Failed to fetch DDL: ${it.message}" }
            openQueryTab(profile, dbName, ddl)
        }
    }

    fun runQueryTab(tabId: String) {
        val idx = tabs.indexOfFirst { it.id == tabId }
        val tab = tabs.getOrNull(idx) as? WorkspaceTab.QueryTab ?: return
        tabs[idx] = tab.copy(isRunning = true, error = null)
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    DatabaseInspectorFactory.create(tab.profile, connectionManager)
                        .executeQuery(tab.database, tab.sql, limit = 500)
                }
            }.onSuccess { result ->
                queryHistoryRepository.record(tab.profile.name, tab.database, tab.sql, result.executionTimeMs)
                val curIdx = tabs.indexOfFirst { it.id == tabId }
                val cur = tabs.getOrNull(curIdx) as? WorkspaceTab.QueryTab ?: return@onSuccess
                tabs[curIdx] = cur.copy(isRunning = false, result = result, error = null)
            }.onFailure { err ->
                val curIdx = tabs.indexOfFirst { it.id == tabId }
                val cur = tabs.getOrNull(curIdx) as? WorkspaceTab.QueryTab ?: return@onFailure
                tabs[curIdx] = cur.copy(isRunning = false, error = err.message ?: "Query failed")
            }
        }
    }

    fun loadTablePage(tabId: String, offset: Int) {
        val idx = tabs.indexOfFirst { it.id == tabId }
        val tab = tabs.getOrNull(idx) as? WorkspaceTab.TableDataTab ?: return
        tabs[idx] = tab.copy(offset = offset, isLoading = true, error = null)
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    DatabaseInspectorFactory.create(tab.profile, connectionManager)
                        .fetchTablePage(tab.database, tab.tableName, limit = tab.pageSize, offset = offset)
                }
            }.onSuccess { result ->
                val curIdx = tabs.indexOfFirst { it.id == tabId }
                val cur = tabs.getOrNull(curIdx) as? WorkspaceTab.TableDataTab ?: return@onSuccess
                tabs[curIdx] = cur.copy(isLoading = false, result = result, error = null)
            }.onFailure { err ->
                val curIdx = tabs.indexOfFirst { it.id == tabId }
                val cur = tabs.getOrNull(curIdx) as? WorkspaceTab.TableDataTab ?: return@onFailure
                tabs[curIdx] = cur.copy(isLoading = false, error = err.message ?: "Load failed")
            }
        }
    }

    val activeTunnels = sshTunnelManager.listActiveTunnels().filter { it.isConnected }
    val databasesByProfile = nodesByProfile.mapValues { it.value.databases }

    HaroDbTheme(isDark = isDarkTheme) {
        Surface(modifier = Modifier.fillMaxSize(), color = AppColors.Background) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Top Toolbar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(AppColors.SurfaceElevated)
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("HaroDB", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = AppColors.TextPrimary)
                        OutlinedButton(onClick = {
                            editingProfile = null
                            showConnectionDialog = true
                        }) {
                            Text("+ New Connection", fontSize = 12.sp)
                        }
                        DefaultButton(
                            onClick = { showCopyWizard = true },
                            enabled = profiles.isNotEmpty()
                        ) {
                            Text("Copy Database Wizard", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(onClick = { isDarkTheme = !isDarkTheme }) {
                            Text(if (isDarkTheme) "Light Mode" else "Dark Mode", fontSize = 11.sp)
                        }
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(AppColors.Surface)
                                .border(1.dp, AppColors.Border, RoundedCornerShape(6.dp))
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(if (activeTunnels.isNotEmpty()) AppColors.Secondary else AppColors.TextMuted)
                            )
                            Text(
                                text = if (activeTunnels.isEmpty()) "SSH Tunnels: Idle"
                                else "SSH Tunnels Active: ${activeTunnels.size}",
                                fontSize = 11.sp,
                                color = AppColors.TextSecondary
                            )
                        }
                    }
                }
                HorizontalDivider(color = AppColors.Border)

                // Resizable Split Area: Left Sidebar + Draggable Divider + Tabbed Workspace
                Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    SidebarTree(
                        profiles = profiles,
                        connectedIds = connectedIds.toSet(),
                        nodesByProfile = nodesByProfile,
                        onConnect = ::connectProfile,
                        onDisconnect = ::disconnectProfile,
                        onEditProfile = { p ->
                            editingProfile = p
                            showConnectionDialog = true
                        },
                        onDuplicateProfile = { p ->
                            val duplicate = p.copy(
                                id = java.util.UUID.randomUUID().toString(),
                                name = "${p.name} (Copy)"
                            )
                            profileRepository.save(duplicate)
                            profiles = profileRepository.getAll()
                        },
                        onDeleteProfile = { p ->
                            profileRepository.delete(p.id)
                            profiles = profileRepository.getAll()
                        },
                        onUpdateVisibleDatabases = { p, visibleDbs ->
                            val updated = p.copy(visibleDatabases = visibleDbs)
                            profileRepository.save(updated)
                            profiles = profileRepository.getAll()
                        },
                        onExpandDatabase = ::expandDatabase,
                        onOpenTableData = ::openTableData,
                        onOpenQueryTab = ::openQueryTab,
                        onShowTableDdl = ::showTableDdl,
                        modifier = Modifier.width(sidebarWidth)
                    )

                    Box(
                        modifier = Modifier
                            .width(5.dp)
                            .fillMaxHeight()
                            .background(AppColors.Border)
                            .pointerHoverIcon(PointerIcon(Cursor.getPredefinedCursor(Cursor.E_RESIZE_CURSOR)))
                            .pointerInput(Unit) {
                                detectDragGestures { change, dragAmount ->
                                    change.consume()
                                    val deltaDp = with(density) { dragAmount.x.toDp() }
                                    sidebarWidth = (sidebarWidth + deltaDp).coerceIn(230.dp, 500.dp)
                                }
                            }
                    )

                    WorkspaceArea(
                        profiles = profiles,
                        databasesByProfile = databasesByProfile,
                        tabs = tabs,
                        activeTabId = activeTabId,
                        onSelectTab = { activeTabId = it },
                        onCloseTab = { id ->
                            tabs.removeAll { it.id == id }
                            if (activeTabId == id) activeTabId = tabs.lastOrNull()?.id
                        },
                        onCloseOtherTabs = { keepId ->
                            tabs.removeAll { it.id != keepId }
                            activeTabId = keepId
                        },
                        onCloseAllTabs = {
                            tabs.clear()
                            activeTabId = null
                        },
                        onUpdateQuerySql = { id, newSql ->
                            val idx = tabs.indexOfFirst { it.id == id }
                            val tab = tabs.getOrNull(idx) as? WorkspaceTab.QueryTab
                            if (tab != null) tabs[idx] = tab.copy(sql = newSql)
                        },
                        onChangeQueryDatabase = { id, newDb ->
                            val idx = tabs.indexOfFirst { it.id == id }
                            val tab = tabs.getOrNull(idx) as? WorkspaceTab.QueryTab
                            if (tab != null) {
                                tabs[idx] = tab.copy(database = newDb, title = "${tab.profile.name} ($newDb)")
                            }
                        },
                        onRunQuery = ::runQueryTab,
                        onLoadQueryHistory = { queryHistoryRepository.getRecent(50) },
                        onLoadTablePage = ::loadTablePage,
                        onShowTableDdl = ::showTableDdl,
                        onNewConnection = {
                            editingProfile = null
                            showConnectionDialog = true
                        },
                        onOpenCopyWizard = { showCopyWizard = true },
                        onQuickConnect = ::connectProfile,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            if (showConnectionDialog) {
                ConnectionDialog(
                    initialProfile = editingProfile,
                    sshTunnelManager = sshTunnelManager,
                    onDismiss = { showConnectionDialog = false },
                    onSave = { saved ->
                        profileRepository.save(saved)
                        profiles = profileRepository.getAll()
                        showConnectionDialog = false
                    }
                )
            }

            if (showCopyWizard) {
                CopyDatabaseWizard(
                    profiles = profiles,
                    connectionManager = connectionManager,
                    copyEngine = copyEngine,
                    onDismiss = { showCopyWizard = false }
                )
            }

            pendingHostKeyPrompt?.let { prompt ->
                androidx.compose.ui.window.Dialog(onDismissRequest = {
                    prompt.deferred.complete(false)
                    pendingHostKeyPrompt = null
                }) {
                    Surface(
                        modifier = Modifier
                            .width(520.dp)
                            .border(1.dp, AppColors.Border, RoundedCornerShape(10.dp)),
                        shape = RoundedCornerShape(10.dp),
                        color = AppColors.Surface
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = "SSH Host Key Verification",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = AppColors.Warning
                            )
                            Text(
                                text = "Host: ${prompt.host}:${prompt.port}",
                                fontSize = 12.sp,
                                fontFamily = MonospaceFont,
                                color = AppColors.TextPrimary
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(AppColors.Background, RoundedCornerShape(6.dp))
                                    .border(1.dp, AppColors.Border, RoundedCornerShape(6.dp))
                                    .padding(10.dp)
                            ) {
                                Text(
                                    text = prompt.message,
                                    fontSize = 12.sp,
                                    fontFamily = MonospaceFont,
                                    color = AppColors.TextSecondary
                                )
                            }
                            Text(
                                text = "If you trust this host, the fingerprint will be saved to ~/.dbclient/known_hosts.",
                                fontSize = 11.sp,
                                color = AppColors.TextMuted
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedButton(onClick = {
                                    prompt.deferred.complete(false)
                                    pendingHostKeyPrompt = null
                                }) {
                                    Text("Reject", fontSize = 12.sp)
                                }
                                Box(Modifier.width(8.dp))
                                DefaultButton(onClick = {
                                    prompt.deferred.complete(true)
                                    pendingHostKeyPrompt = null
                                }) {
                                    Text("Trust & Save", fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

fun main() {
    val profileRepository = ProfileRepository()
    val queryHistoryRepository = QueryHistoryRepository()
    val sshTunnelManager = SshTunnelManager()
    val connectionManager = ConnectionManager(sshTunnelManager)
    val copyEngine = DatabaseCopyEngine(sshTunnelManager)

    Runtime.getRuntime().addShutdownHook(Thread {
        connectionManager.disconnectAll()
    })

    application {
        val windowState = rememberWindowState(
            placement = WindowPlacement.Floating,
            width = 1360.dp,
            height = 840.dp
        )
        Window(
            onCloseRequest = {
                connectionManager.disconnectAll()
                exitApplication()
            },
            title = "HaroDB — Native Database Client",
            state = windowState
        ) {
            App(
                profileRepository = profileRepository,
                queryHistoryRepository = queryHistoryRepository,
                sshTunnelManager = sshTunnelManager,
                connectionManager = connectionManager,
                copyEngine = copyEngine
            )
        }
    }
}
