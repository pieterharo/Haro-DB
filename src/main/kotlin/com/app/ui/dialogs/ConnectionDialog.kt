package com.app.ui.dialogs

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import org.jetbrains.jewel.ui.component.CheckboxRow
import org.jetbrains.jewel.ui.component.DefaultButton
import org.jetbrains.jewel.ui.component.OutlinedButton
import org.jetbrains.jewel.ui.component.Text
import org.jetbrains.jewel.ui.component.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.app.network.ConnectionTestResult
import com.app.network.SshTunnelManager
import com.app.storage.ConnectionProfile
import com.app.storage.DbEngine
import com.app.storage.ProfileColorTag
import com.app.storage.SshAuthType
import com.app.ui.theme.AppColors
import kotlinx.coroutines.launch
import java.util.UUID
import javax.swing.JFileChooser

private enum class DialogTab(val title: String) {
    GENERAL("General"),
    SSH("SSH Tunnel")
}

@Composable
fun ConnectionDialog(
    initialProfile: ConnectionProfile? = null,
    sshTunnelManager: SshTunnelManager,
    onDismiss: () -> Unit,
    onSave: (ConnectionProfile) -> Unit
) {
    val scope = rememberCoroutineScope()
    var activeTab by remember { mutableStateOf(DialogTab.GENERAL) }

    var name by remember { mutableStateOf(initialProfile?.name ?: "") }
    var colorTag by remember { mutableStateOf(initialProfile?.colorTag ?: ProfileColorTag.LOCAL) }
    var engine by remember { mutableStateOf(initialProfile?.engine ?: DbEngine.MYSQL) }
    var host by remember { mutableStateOf(initialProfile?.host ?: "127.0.0.1") }
    var portText by remember { mutableStateOf((initialProfile?.port ?: DbEngine.MYSQL.defaultPort).toString()) }
    var defaultDatabase by remember { mutableStateOf(initialProfile?.defaultDatabase ?: "") }
    var username by remember { mutableStateOf(initialProfile?.username ?: "root") }
    var password by remember { mutableStateOf(initialProfile?.password ?: "") }
    var visibleDatabasesText by remember { mutableStateOf(initialProfile?.visibleDatabases?.joinToString(", ") ?: "") }

    var useSshTunnel by remember { mutableStateOf(initialProfile?.useSshTunnel ?: false) }
    var sshHost by remember { mutableStateOf(initialProfile?.sshHost ?: "") }
    var sshPortText by remember { mutableStateOf((initialProfile?.sshPort ?: 22).toString()) }
    var sshUsername by remember { mutableStateOf(initialProfile?.sshUsername ?: "") }
    var sshAuthType by remember { mutableStateOf(initialProfile?.sshAuthType ?: SshAuthType.PRIVATE_KEY) }
    var sshPassword by remember { mutableStateOf(initialProfile?.sshPassword ?: "") }
    var sshPrivateKeyPath by remember { mutableStateOf(initialProfile?.sshPrivateKeyPath ?: "") }
    var sshPassphrase by remember { mutableStateOf(initialProfile?.sshPassphrase ?: "") }

    var isTesting by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<ConnectionTestResult?>(null) }

    fun buildProfile(): ConnectionProfile = ConnectionProfile(
        id = initialProfile?.id ?: UUID.randomUUID().toString(),
        name = name.trim().ifEmpty { "${engine.displayName} @ ${host.ifBlank { "localhost" }}" },
        colorTag = colorTag,
        engine = engine,
        host = host.trim().ifEmpty { "127.0.0.1" },
        port = portText.toIntOrNull() ?: engine.defaultPort,
        defaultDatabase = defaultDatabase.trim(),
        username = username.trim(),
        password = password,
        useSshTunnel = useSshTunnel,
        sshHost = sshHost.trim(),
        sshPort = sshPortText.toIntOrNull() ?: 22,
        sshUsername = sshUsername.trim(),
        sshAuthType = sshAuthType,
        sshPassword = sshPassword,
        sshPrivateKeyPath = sshPrivateKeyPath.trim(),
        sshPassphrase = sshPassphrase,
        visibleDatabases = visibleDatabasesText.split(",").map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    )

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier
                .width(660.dp)
                .border(1.dp, AppColors.Border, RoundedCornerShape(10.dp)),
            shape = RoundedCornerShape(10.dp),
            color = AppColors.Surface
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (initialProfile == null) "New Connection" else "Edit Connection",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = AppColors.TextPrimary
                    )
                    // Tab Switcher
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(AppColors.Background)
                            .border(1.dp, AppColors.Border, RoundedCornerShape(6.dp))
                            .padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        DialogTab.entries.forEach { tab ->
                            val selected = activeTab == tab
                            val label = if (tab == DialogTab.SSH && useSshTunnel) "${tab.title} (On)" else tab.title
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(if (selected) AppColors.Primary.copy(alpha = 0.22f) else Color.Transparent)
                                    .clickable { activeTab = tab }
                                    .padding(horizontal = 12.dp, vertical = 5.dp)
                            ) {
                                Text(
                                    text = label,
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (selected) AppColors.Primary else AppColors.TextSecondary
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))
                HorizontalDivider(color = AppColors.Border)
                Spacer(Modifier.height(14.dp))

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(370.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (activeTab == DialogTab.GENERAL) {
                        CompactTextField(
                            value = name,
                            onValueChange = { name = it },
                            label = "Profile Name (e.g. Production MySQL)",
                            modifier = Modifier.fillMaxWidth()
                        )

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Environment Tag", fontSize = 11.sp, color = AppColors.TextSecondary)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                ProfileColorTag.entries.forEach { tag ->
                                    val selected = colorTag == tag
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(if (selected) Color(tag.hexColor).copy(alpha = 0.2f) else AppColors.SurfaceElevated)
                                            .border(
                                                1.dp,
                                                if (selected) Color(tag.hexColor) else AppColors.Border,
                                                RoundedCornerShape(6.dp)
                                            )
                                            .clickable { colorTag = tag }
                                            .padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Box(Modifier.size(8.dp).clip(CircleShape).background(Color(tag.hexColor)))
                                        Text(tag.label, fontSize = 12.sp, color = AppColors.TextPrimary)
                                    }
                                }
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Database Engine", fontSize = 11.sp, color = AppColors.TextSecondary)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                DbEngine.entries.forEach { item ->
                                    val selected = engine == item
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(if (selected) AppColors.Primary.copy(alpha = 0.2f) else AppColors.SurfaceElevated)
                                            .border(1.dp, if (selected) AppColors.Primary else AppColors.Border, RoundedCornerShape(6.dp))
                                            .clickable {
                                                val prevDefault = engine.defaultPort.toString()
                                                engine = item
                                                if (portText == prevDefault || portText.isBlank()) {
                                                    portText = item.defaultPort.toString()
                                                }
                                            }
                                            .padding(horizontal = 14.dp, vertical = 7.dp)
                                    ) {
                                        Text(item.displayName, fontSize = 12.sp, color = AppColors.TextPrimary)
                                    }
                                }
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            CompactTextField(host, { host = it }, "Host", Modifier.weight(2f))
                            CompactTextField(portText, { portText = it.filter(Char::isDigit) }, "Port", Modifier.weight(0.8f))
                            CompactTextField(defaultDatabase, { defaultDatabase = it }, "Database (optional)", Modifier.weight(1.4f))
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            CompactTextField(username, { username = it }, "Username", Modifier.weight(1f))
                            CompactTextField(password, { password = it }, "Password", Modifier.weight(1f), isSecret = true)
                        }

                        CompactTextField(
                            value = visibleDatabasesText,
                            onValueChange = { visibleDatabasesText = it },
                            label = "Show Only Databases (comma-separated, blank = show all)",
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        CheckboxRow(
                            checked = useSshTunnel,
                            onCheckedChange = { useSshTunnel = it },
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .background(AppColors.SurfaceElevated)
                                .border(1.dp, AppColors.Border, RoundedCornerShape(6.dp))
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            Column {
                                Text("Enable SSH Tunneling", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = AppColors.TextPrimary)
                                Text("Route JDBC traffic through an encrypted SSH bastion", fontSize = 11.sp, color = AppColors.TextSecondary)
                            }
                        }

                        if (useSshTunnel) {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                CompactTextField(sshHost, { sshHost = it }, "SSH Host", Modifier.weight(2f))
                                CompactTextField(sshPortText, { sshPortText = it.filter(Char::isDigit) }, "SSH Port", Modifier.weight(0.8f))
                                CompactTextField(sshUsername, { sshUsername = it }, "SSH Username", Modifier.weight(1.4f))
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("Authentication:", fontSize = 12.sp, color = AppColors.TextSecondary)
                                SshAuthType.entries.forEach { auth ->
                                    val selected = sshAuthType == auth
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(if (selected) AppColors.Primary.copy(alpha = 0.2f) else AppColors.SurfaceElevated)
                                            .border(1.dp, if (selected) AppColors.Primary else AppColors.Border, RoundedCornerShape(6.dp))
                                            .clickable { sshAuthType = auth }
                                            .padding(horizontal = 12.dp, vertical = 6.dp)
                                    ) {
                                        Text(auth.displayName, fontSize = 12.sp, color = AppColors.TextPrimary)
                                    }
                                }
                            }

                            if (sshAuthType == SshAuthType.PASSWORD) {
                                CompactTextField(sshPassword, { sshPassword = it }, "SSH Password", Modifier.fillMaxWidth(), isSecret = true)
                            } else {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    CompactTextField(sshPrivateKeyPath, { sshPrivateKeyPath = it }, "Private Key File (OpenSSH / PEM)", Modifier.weight(1f))
                                    OutlinedButton(
                                        onClick = {
                                            val chooser = JFileChooser()
                                            if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
                                                sshPrivateKeyPath = chooser.selectedFile.absolutePath
                                            }
                                        },
                                        modifier = Modifier.padding(top = 4.dp)
                                    ) {
                                        Text("Browse...", fontSize = 12.sp)
                                    }
                                }
                                CompactTextField(sshPassphrase, { sshPassphrase = it }, "Key Passphrase (optional)", Modifier.fillMaxWidth(), isSecret = true)
                            }
                        }
                    }
                }

                testResult?.let { res ->
                    Spacer(Modifier.height(10.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (res.success) AppColors.Secondary.copy(alpha = 0.16f) else AppColors.Danger.copy(alpha = 0.16f))
                            .border(1.dp, if (res.success) AppColors.Secondary else AppColors.Danger, RoundedCornerShape(6.dp))
                            .padding(10.dp)
                    ) {
                        Text(
                            text = res.message,
                            fontSize = 12.sp,
                            color = if (res.success) AppColors.Secondary else AppColors.Danger
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        enabled = !isTesting,
                        onClick = {
                            val draft = buildProfile()
                            isTesting = true
                            testResult = null
                            scope.launch {
                                testResult = sshTunnelManager.testConnection(draft)
                                isTesting = false
                            }
                        }
                    ) {
                        if (isTesting) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text("Testing...", fontSize = 12.sp)
                        } else {
                            Text("Test Connection", fontSize = 12.sp)
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = onDismiss) { Text("Cancel") }
                        DefaultButton(onClick = { onSave(buildProfile()) }) {
                            Text("Save Profile")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    isSecret: Boolean = false
) {
    var revealed by remember { mutableStateOf(false) }
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, fontSize = 11.sp, color = AppColors.TextSecondary)
        TextField(
            value = value,
            onValueChange = onValueChange,
            visualTransformation = if (isSecret && !revealed) PasswordVisualTransformation() else VisualTransformation.None,
            trailingIcon = if (isSecret) {
                {
                    IconButton(onClick = { revealed = !revealed }, modifier = Modifier.size(18.dp)) {
                        Icon(
                            imageVector = if (revealed) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = if (revealed) "Hide" else "Show",
                            tint = AppColors.TextSecondary,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            } else null,
            modifier = Modifier.fillMaxWidth()
        )
    }
}
