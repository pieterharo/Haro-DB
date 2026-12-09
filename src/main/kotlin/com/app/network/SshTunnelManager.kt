package com.app.network

import com.app.storage.ConnectionProfile
import com.app.storage.SshAuthType
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import com.jcraft.jsch.UserInfo
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.net.ServerSocket
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.sql.DriverManager
import java.util.Properties
import java.util.concurrent.ConcurrentHashMap

data class HostKeyPromptRequest(
    val host: String,
    val port: Int,
    val message: String,
    val deferred: CompletableDeferred<Boolean>
)

data class ActiveTunnelInfo(
    val tunnelKey: String,
    val profileId: String,
    val profileName: String,
    val localPort: Int,
    val remoteHost: String,
    val remotePort: Int,
    val sshHost: String,
    val isConnected: Boolean
)

data class ConnectionTestResult(
    val success: Boolean,
    val message: String,
    val latencyMs: Long = 0L
)

class ActiveTunnel(
    val tunnelKey: String,
    val profile: ConnectionProfile,
    val localPort: Int,
    private val session: Session
) {
    fun isConnected(): Boolean = session.isConnected

    fun jdbcUrl(databaseOverride: String? = null): String =
        profile.buildJdbcUrl(
            hostOverride = "127.0.0.1",
            portOverride = localPort,
            databaseOverride = databaseOverride
        )

    fun close() {
        try {
            if (session.isConnected) {
                session.delPortForwardingL("127.0.0.1", localPort)
            }
        } catch (_: Exception) {
            // Ignore port forwarding cleanup errors on already-closed sessions
        }
        try {
            if (session.isConnected) {
                session.disconnect()
            }
        } catch (_: Exception) {
            // Ignore disconnect errors
        }
    }
}

/**
 * Thread-safe SSH tunnel manager using com.github.mwiede:jsch (supporting Ed25519 & RSA-SHA2).
 * Tracks active tunnels by tunnelKey so UI tabs and background copy jobs can manage independent lifetimes.
 */
class SshTunnelManager(
    private val appDir: Path = Paths.get(System.getProperty("user.home"), ".dbclient")
) {
    private val tunnels = ConcurrentHashMap<String, ActiveTunnel>()
    private val knownHostsPath: Path = appDir.resolve("known_hosts")

    @Volatile
    var hostKeyPromptHandler: ((HostKeyPromptRequest) -> Unit)? = null

    init {
        Files.createDirectories(appDir)
        if (!Files.exists(knownHostsPath)) {
            Files.createFile(knownHostsPath)
        }
    }

    fun openTunnel(tunnelKey: String, profile: ConnectionProfile): ActiveTunnel {
        require(profile.useSshTunnel) { "Profile ${profile.name} does not have SSH tunnel enabled" }
        require(profile.sshHost.isNotBlank()) { "SSH Host is required" }
        require(profile.sshUsername.isNotBlank()) { "SSH Username is required" }

        // Close any stale tunnel with the same key before opening a new one
        closeTunnel(tunnelKey)

        val localPort = ServerSocket(0).use { it.localPort }
        val jsch = JSch()
        Files.createDirectories(appDir)
        if (!Files.exists(knownHostsPath)) {
            Files.createFile(knownHostsPath)
        }
        jsch.setKnownHosts(knownHostsPath.toAbsolutePath().toString())

        if (profile.sshAuthType == SshAuthType.PRIVATE_KEY) {
            require(profile.sshPrivateKeyPath.isNotBlank()) { "SSH Private Key path is required" }
            val passphrase = profile.sshPassphrase.ifEmpty { null }
            jsch.addIdentity(profile.sshPrivateKeyPath, passphrase)
        }

        val session = jsch.getSession(profile.sshUsername, profile.sshHost, profile.sshPort)
        if (profile.sshAuthType == SshAuthType.PASSWORD) {
            session.setPassword(profile.sshPassword)
        }

        val config = Properties().apply {
            put("StrictHostKeyChecking", "ask")
            put("PreferredAuthentications", "publickey,keyboard-interactive,password")
            put("ServerAliveInterval", "30000")
            put("ServerAliveCountMax", "3")
        }
        session.setConfig(config)
        session.userInfo = object : UserInfo {
            override fun getPassphrase(): String? = profile.sshPassphrase.ifEmpty { null }
            override fun getPassword(): String? = profile.sshPassword.ifEmpty { null }
            override fun promptPassword(message: String?): Boolean = profile.sshAuthType == SshAuthType.PASSWORD
            override fun promptPassphrase(message: String?): Boolean = profile.sshPassphrase.isNotEmpty()
            override fun showMessage(message: String?) {}
            override fun promptYesNo(message: String): Boolean {
                val handler = hostKeyPromptHandler ?: return false
                val deferred = CompletableDeferred<Boolean>()
                handler(HostKeyPromptRequest(profile.sshHost, profile.sshPort, message, deferred))
                return runBlocking { deferred.await() }
            }
        }
        session.connect(15_000)

        try {
            session.setPortForwardingL("127.0.0.1", localPort, profile.host, profile.port)
        } catch (e: Exception) {
            session.disconnect()
            throw e
        }

        val active = ActiveTunnel(tunnelKey, profile, localPort, session)
        tunnels[tunnelKey] = active
        return active
    }

    fun getTunnel(tunnelKey: String): ActiveTunnel? = tunnels[tunnelKey]

    fun closeTunnel(tunnelKey: String) {
        tunnels.remove(tunnelKey)?.close()
    }

    fun closeAll() {
        val keys = tunnels.keys.toList()
        for (key in keys) {
            closeTunnel(key)
        }
    }

    fun listActiveTunnels(): List<ActiveTunnelInfo> = tunnels.values.map {
        ActiveTunnelInfo(
            tunnelKey = it.tunnelKey,
            profileId = it.profile.id,
            profileName = it.profile.name,
            localPort = it.localPort,
            remoteHost = it.profile.host,
            remotePort = it.profile.port,
            sshHost = it.profile.sshHost,
            isConnected = it.isConnected()
        )
    }

    /**
     * Tests connectivity to the database (opening and closing a temporary SSH tunnel if enabled).
     */
    suspend fun testConnection(profile: ConnectionProfile): ConnectionTestResult = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        val tempTunnelKey = "test-${System.nanoTime()}"
        var tunnel: ActiveTunnel? = null
        try {
            val jdbcUrl = if (profile.useSshTunnel) {
                tunnel = openTunnel(tempTunnelKey, profile)
                tunnel.jdbcUrl()
            } else {
                profile.buildJdbcUrl()
            }

            DriverManager.setLoginTimeout(10)
            DriverManager.getConnection(jdbcUrl, profile.username, profile.password).use { conn ->
                conn.createStatement().use { stmt ->
                    stmt.execute("SELECT 1")
                }
            }

            val elapsed = System.currentTimeMillis() - start
            val mode = if (profile.useSshTunnel) "via SSH (${profile.sshHost}:${profile.sshPort})" else "direct"
            ConnectionTestResult(
                success = true,
                message = "Connected successfully $mode in ${elapsed}ms",
                latencyMs = elapsed
            )
        } catch (e: Exception) {
            val elapsed = System.currentTimeMillis() - start
            val detail = e.message ?: e::class.simpleName ?: "Unknown error"
            ConnectionTestResult(
                success = false,
                message = "Connection failed (${elapsed}ms): $detail",
                latencyMs = elapsed
            )
        } finally {
            if (tunnel != null) {
                closeTunnel(tempTunnelKey)
            }
        }
    }
}
