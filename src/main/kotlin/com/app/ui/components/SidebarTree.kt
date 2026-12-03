package com.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FilterAlt
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.window.Dialog
import org.jetbrains.jewel.ui.component.CheckboxRow
import org.jetbrains.jewel.ui.component.DefaultButton
import org.jetbrains.jewel.ui.component.OutlinedButton
import org.jetbrains.jewel.ui.component.Text
import org.jetbrains.jewel.ui.component.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.app.db.DbObjectDdl
import com.app.db.TableInfo
import com.app.storage.ConnectionProfile
import com.app.ui.theme.AppColors
import com.app.ui.theme.MonospaceFont

data class ConnectedDatabaseNode(
    val databases: List<String> = emptyList(),
    val tablesByDb: Map<String, List<TableInfo>> = emptyMap(),
    val objectsByDb: Map<String, List<DbObjectDdl>> = emptyMap(),
    val loading: Boolean = false,
    val error: String? = null
)

@Composable
fun SidebarTree(
    profiles: List<ConnectionProfile>,
    connectedIds: Set<String>,
    nodesByProfile: Map<String, ConnectedDatabaseNode>,
    onConnect: (ConnectionProfile) -> Unit,
    onDisconnect: (ConnectionProfile) -> Unit,
    onEditProfile: (ConnectionProfile) -> Unit,
    onDuplicateProfile: (ConnectionProfile) -> Unit,
    onDeleteProfile: (ConnectionProfile) -> Unit,
    onUpdateVisibleDatabases: (ConnectionProfile, List<String>) -> Unit,
    onExpandDatabase: (ConnectionProfile, String, Boolean) -> Unit,
    onOpenTableData: (ConnectionProfile, String, String) -> Unit,
    onOpenQueryTab: (ConnectionProfile, String?, String) -> Unit,
    onShowTableDdl: (ConnectionProfile, String, String) -> Unit,
    modifier: Modifier = Modifier
) {
    val expandedProfiles = remember { mutableStateMapOf<String, Boolean>() }
    val expandedDbs = remember { mutableStateMapOf<String, Boolean>() }
    var searchQuery by remember { mutableStateOf("") }
    var pendingDelete by remember { mutableStateOf<ConnectionProfile?>(null) }
    var filteringProfile by remember { mutableStateOf<ConnectionProfile?>(null) }

    Column(
        modifier = modifier
            .fillMaxHeight()
            .background(AppColors.Surface)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(AppColors.SurfaceElevated)
                .padding(horizontal = 12.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "CONNECTIONS",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = AppColors.TextSecondary
            )
            Text(
                text = "${connectedIds.size}/${profiles.size} active",
                style = MaterialTheme.typography.labelSmall,
                color = AppColors.TextMuted
            )
        }

        // Compact Search Box
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(AppColors.Surface)
                .padding(horizontal = 8.dp, vertical = 6.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(AppColors.Background)
                .border(1.dp, AppColors.Border, RoundedCornerShape(6.dp))
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Default.Search, contentDescription = null, tint = AppColors.TextMuted, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(6.dp))
            Box(modifier = Modifier.weight(1f)) {
                if (searchQuery.isEmpty()) {
                    Text("Filter connections, DBs, tables...", fontSize = 11.sp, color = AppColors.TextMuted)
                }
                BasicTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    singleLine = true,
                    textStyle = TextStyle(color = AppColors.TextPrimary, fontSize = 12.sp),
                    cursorBrush = SolidColor(AppColors.Primary),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
        HorizontalDivider(color = AppColors.Border)

        val query = searchQuery.trim()
        val visibleProfiles = remember(profiles, query, nodesByProfile.toMap()) {
            if (query.isEmpty()) profiles
            else profiles.filter { p ->
                val node = nodesByProfile[p.id]
                p.name.contains(query, ignoreCase = true) ||
                    p.host.contains(query, ignoreCase = true) ||
                    node?.databases?.any { db ->
                        db.contains(query, ignoreCase = true) ||
                            node.tablesByDb[db].orEmpty().any { it.name.contains(query, ignoreCase = true) }
                    } == true
            }
        }

        if (visibleProfiles.isEmpty()) {
            Box(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                Text(
                    if (profiles.isEmpty()) "No saved profiles yet.\nClick '+ New Connection' to start."
                    else "No connections or tables match '$query'.",
                    style = MaterialTheme.typography.bodySmall,
                    color = AppColors.TextMuted
                )
            }
        } else {
            LazyColumn(modifier = Modifier.fillMaxWidth().weight(1f)) {
                items(visibleProfiles, key = { it.id }) { profile ->
                    val isConnected = profile.id in connectedIds
                    val isExpanded = if (query.isNotEmpty()) true else (expandedProfiles[profile.id] ?: isConnected)
                    val node = nodesByProfile[profile.id]

                    var contextMenuOpen by remember(profile.id) { mutableStateOf(false) }

                    Column(modifier = Modifier.fillMaxWidth()) {
                        // Profile Row
                        Box {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(if (isConnected) AppColors.Primary.copy(alpha = 0.06f) else Color.Transparent)
                                    .pointerInput(profile.id) {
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
                                    .clickable {
                                        if (!isConnected) {
                                            onConnect(profile)
                                            expandedProfiles[profile.id] = true
                                        } else {
                                            expandedProfiles[profile.id] = !isExpanded
                                        }
                                    }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                            Box(
                                modifier = Modifier
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .background(Color(profile.colorTag.hexColor))
                            )
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Text(
                                        text = profile.name,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = if (isConnected) AppColors.TextPrimary else AppColors.TextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (profile.useSshTunnel) {
                                        Text(
                                            text = "SSH",
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = AppColors.Warning,
                                            modifier = Modifier
                                                .background(AppColors.Warning.copy(alpha = 0.15f), RoundedCornerShape(3.dp))
                                                .padding(horizontal = 4.dp, vertical = 1.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = "${profile.engine.displayName} • ${profile.host}:${profile.port}",
                                    fontSize = 11.sp,
                                    color = AppColors.TextMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            if (node?.loading == true) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            } else {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (isConnected) {
                                        IconButton(
                                            onClick = { filteringProfile = profile },
                                            modifier = Modifier.size(26.dp)
                                        ) {
                                            Icon(
                                                Icons.Default.FilterAlt,
                                                contentDescription = "Filter Visible Databases",
                                                tint = if (profile.visibleDatabases.isNotEmpty()) AppColors.Primary else AppColors.TextSecondary,
                                                modifier = Modifier.size(15.dp)
                                            )
                                        }
                                        IconButton(
                                            onClick = { onOpenQueryTab(profile, profile.defaultDatabase.ifBlank { null }, "SELECT 1;") },
                                            modifier = Modifier.size(26.dp)
                                        ) {
                                            Icon(Icons.Default.Terminal, contentDescription = "New SQL Query", tint = AppColors.Primary, modifier = Modifier.size(15.dp))
                                        }
                                    }
                                    IconButton(
                                        onClick = {
                                            if (isConnected) onDisconnect(profile)
                                            else {
                                                onConnect(profile)
                                                expandedProfiles[profile.id] = true
                                            }
                                        },
                                        modifier = Modifier.size(26.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (isConnected) Icons.Default.LinkOff else Icons.Default.Link,
                                            contentDescription = if (isConnected) "Disconnect" else "Connect",
                                            tint = if (isConnected) AppColors.Danger else AppColors.Secondary,
                                            modifier = Modifier.size(15.dp)
                                        )
                                    }
                                    IconButton(
                                        onClick = { onEditProfile(profile) },
                                        modifier = Modifier.size(26.dp)
                                    ) {
                                        Icon(Icons.Default.Edit, contentDescription = "Edit Profile", tint = AppColors.TextSecondary, modifier = Modifier.size(14.dp))
                                    }
                                    if (!isConnected) {
                                        IconButton(
                                            onClick = { pendingDelete = profile },
                                            modifier = Modifier.size(26.dp)
                                        ) {
                                            Icon(Icons.Default.Delete, contentDescription = "Delete Profile", tint = AppColors.TextMuted, modifier = Modifier.size(14.dp))
                                        }
                                    }
                                }
                            }
                        }

                        if (contextMenuOpen) {
                            Popup(
                                alignment = Alignment.TopStart,
                                offset = IntOffset(24, 36),
                                onDismissRequest = { contextMenuOpen = false },
                                properties = PopupProperties(focusable = true)
                            ) {
                                Column(
                                    modifier = Modifier
                                        .width(185.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(AppColors.Surface)
                                        .border(1.dp, AppColors.Border, RoundedCornerShape(6.dp))
                                        .padding(4.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    ProfileMenuOption(if (isConnected) "Disconnect" else "Connect") {
                                        contextMenuOpen = false
                                        if (isConnected) onDisconnect(profile) else {
                                            onConnect(profile)
                                            expandedProfiles[profile.id] = true
                                        }
                                    }
                                    if (isConnected) {
                                        ProfileMenuOption("New SQL Query") {
                                            contextMenuOpen = false
                                            onOpenQueryTab(profile, profile.defaultDatabase.ifBlank { null }, "SELECT 1;")
                                        }
                                    }
                                    ProfileMenuOption("Edit Connection") {
                                        contextMenuOpen = false
                                        onEditProfile(profile)
                                    }
                                    ProfileMenuOption("Duplicate Connection") {
                                        contextMenuOpen = false
                                        onDuplicateProfile(profile)
                                    }
                                    if (!isConnected) {
                                        HorizontalDivider(color = AppColors.Border)
                                        ProfileMenuOption("Delete Connection", textColor = AppColors.Danger) {
                                            contextMenuOpen = false
                                            pendingDelete = profile
                                        }
                                    }
                                }
                            }
                        }
                        }

                        if (node?.error != null) {
                            Text(
                                text = node.error,
                                fontSize = 11.sp,
                                color = AppColors.Danger,
                                modifier = Modifier.padding(start = 26.dp, end = 10.dp, bottom = 6.dp)
                            )
                        }

                        // Databases list
                        if (isConnected && isExpanded && node != null) {
                            val allowedSet = profile.visibleDatabases.map { it.lowercase() }.toSet()
                            val profileFilteredDbs = if (allowedSet.isEmpty()) node.databases
                            else node.databases.filter { it.lowercase() in allowedSet }

                            val dbs = if (query.isEmpty()) profileFilteredDbs else profileFilteredDbs.filter { db ->
                                db.contains(query, ignoreCase = true) ||
                                    node.tablesByDb[db].orEmpty().any { it.name.contains(query, ignoreCase = true) }
                            }
                            dbs.forEach { dbName ->
                                val dbKey = "${profile.id}::$dbName"
                                val dbExpanded = if (query.isNotEmpty() && node.tablesByDb[dbName].orEmpty().any { it.name.contains(query, ignoreCase = true) }) {
                                    true
                                } else {
                                    expandedDbs[dbKey] == true
                                }
                                val allTables = node.tablesByDb[dbName].orEmpty()
                                val tables = if (query.isEmpty() || dbName.contains(query, ignoreCase = true)) allTables
                                else allTables.filter { it.name.contains(query, ignoreCase = true) }
                                val objects = node.objectsByDb[dbName].orEmpty()

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            val next = !dbExpanded
                                            expandedDbs[dbKey] = next
                                            if (next && !node.tablesByDb.containsKey(dbName)) {
                                                onExpandDatabase(profile, dbName, false)
                                            }
                                        }
                                        .padding(start = 20.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = if (dbExpanded) "▾" else "▸",
                                        fontSize = 11.sp,
                                        color = AppColors.TextMuted
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Icon(Icons.Default.Storage, contentDescription = null, tint = AppColors.Warning, modifier = Modifier.size(13.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = dbName,
                                        fontSize = 12.sp,
                                        fontFamily = MonospaceFont,
                                        color = AppColors.TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(
                                        onClick = { onExpandDatabase(profile, dbName, true) },
                                        modifier = Modifier.size(22.dp)
                                    ) {
                                        Icon(Icons.Default.Refresh, contentDescription = "Refresh", tint = AppColors.TextMuted, modifier = Modifier.size(13.dp))
                                    }
                                    IconButton(
                                        onClick = { onOpenQueryTab(profile, dbName, "-- $dbName\nSELECT 1;") },
                                        modifier = Modifier.size(22.dp)
                                    ) {
                                        Icon(Icons.Default.Terminal, contentDescription = "Query $dbName", tint = AppColors.Primary, modifier = Modifier.size(13.dp))
                                    }
                                }

                                if (dbExpanded) {
                                    tables.forEach { tbl ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable { onOpenTableData(profile, dbName, tbl.name) }
                                                .padding(start = 38.dp, end = 6.dp, top = 3.dp, bottom = 3.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(Icons.Default.TableChart, contentDescription = null, tint = AppColors.Primary, modifier = Modifier.size(13.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                text = tbl.name,
                                                fontSize = 12.sp,
                                                fontFamily = MonospaceFont,
                                                color = AppColors.TextSecondary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Text(
                                                text = "~${tbl.rowCountEstimate}",
                                                fontSize = 10.sp,
                                                color = AppColors.TextMuted
                                            )
                                            Spacer(Modifier.width(4.dp))
                                            IconButton(
                                                onClick = { onShowTableDdl(profile, dbName, tbl.name) },
                                                modifier = Modifier.size(20.dp)
                                            ) {
                                                Icon(Icons.Default.Code, contentDescription = "View DDL", tint = AppColors.TextMuted, modifier = Modifier.size(13.dp))
                                            }
                                        }
                                    }
                                    objects.forEach { obj ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable { onOpenQueryTab(profile, dbName, obj.ddl) }
                                                .padding(start = 38.dp, end = 8.dp, top = 3.dp, bottom = 3.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(Icons.Default.Visibility, contentDescription = null, tint = AppColors.Secondary, modifier = Modifier.size(12.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                text = "${obj.name} (${obj.type.lowercase()})",
                                                fontSize = 11.sp,
                                                fontFamily = MonospaceFont,
                                                color = AppColors.TextMuted,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        HorizontalDivider(color = AppColors.Border.copy(alpha = 0.5f))
                    }
                }
            }
        }
    }

    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            containerColor = AppColors.Surface,
            title = { Text("Delete Connection Profile?", color = AppColors.TextPrimary, fontSize = 16.sp) },
            text = {
                Text(
                    "Remove '${target.name}' (${target.host}:${target.port}) from saved profiles?",
                    color = AppColors.TextSecondary,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                DefaultButton(
                    onClick = {
                        onDeleteProfile(target)
                        pendingDelete = null
                    }
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { pendingDelete = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    filteringProfile?.let { target ->
        val allDbs = nodesByProfile[target.id]?.databases.orEmpty()
        DatabaseFilterDialog(
            profile = target,
            allDatabases = allDbs,
            onDismiss = { filteringProfile = null },
            onApply = { selected ->
                onUpdateVisibleDatabases(target, selected)
                filteringProfile = null
            }
        )
    }
}

@Composable
private fun DatabaseFilterDialog(
    profile: ConnectionProfile,
    allDatabases: List<String>,
    onDismiss: () -> Unit,
    onApply: (List<String>) -> Unit
) {
    var filterText by remember { mutableStateOf("") }
    val checkedMap = remember(profile.id, allDatabases) {
        val initialSet = profile.visibleDatabases.map { it.lowercase() }.toSet()
        mutableStateMapOf<String, Boolean>().apply {
            allDatabases.forEach { db ->
                put(db, initialSet.isEmpty() || db.lowercase() in initialSet)
            }
        }
    }

    val visibleList = remember(allDatabases, filterText) {
        if (filterText.isBlank()) allDatabases
        else allDatabases.filter { it.contains(filterText, ignoreCase = true) }
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier
                .width(420.dp)
                .border(1.dp, AppColors.Border, RoundedCornerShape(10.dp)),
            shape = RoundedCornerShape(10.dp),
            color = AppColors.Surface
        ) {
            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Visible Databases — ${profile.name}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = AppColors.TextPrimary
                )
                TextField(
                    value = filterText,
                    onValueChange = { filterText = it },
                    placeholder = { Text("Search databases...", fontSize = 12.sp) },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    OutlinedButton(onClick = { allDatabases.forEach { checkedMap[it] = true } }) {
                        Text("Select All", fontSize = 11.sp)
                    }
                    OutlinedButton(onClick = { allDatabases.forEach { checkedMap[it] = false } }) {
                        Text("Unselect All", fontSize = 11.sp)
                    }
                    OutlinedButton(onClick = { onApply(emptyList()) }) {
                        Text("Show All (Reset)", fontSize = 11.sp, color = AppColors.Secondary)
                    }
                }
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(240.dp)
                        .background(AppColors.Background, RoundedCornerShape(6.dp))
                        .border(1.dp, AppColors.Border, RoundedCornerShape(6.dp))
                        .padding(6.dp)
                ) {
                    items(visibleList, key = { it }) { db ->
                        CheckboxRow(
                            checked = checkedMap[db] == true,
                            onCheckedChange = { checkedMap[db] = it },
                            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)
                        ) {
                            Text(db, fontSize = 12.sp, fontFamily = MonospaceFont, color = AppColors.TextPrimary)
                        }
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    OutlinedButton(onClick = onDismiss) { Text("Cancel") }
                    Spacer(Modifier.width(8.dp))
                    DefaultButton(
                        onClick = {
                            val selected = allDatabases.filter { checkedMap[it] == true }
                            val result = if (selected.size == allDatabases.size) emptyList() else selected
                            onApply(result)
                        }
                    ) {
                        Text("Apply Filter")
                    }
                }
            }
        }
    }
}

@Composable
private fun ProfileMenuOption(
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
