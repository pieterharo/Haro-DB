package com.app.db

import com.app.network.SshTunnelManager
import com.app.storage.ConnectionProfile
import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import java.sql.Connection
import java.util.concurrent.ConcurrentHashMap

class ConnectionManager(
    private val sshTunnelManager: SshTunnelManager
) {
    private val pools = ConcurrentHashMap<String, HikariDataSource>()
    private val connectedProfiles = ConcurrentHashMap<String, ConnectionProfile>()

    fun connect(profile: ConnectionProfile) {
        connectedProfiles[profile.id] = profile
        if (profile.useSshTunnel && sshTunnelManager.getTunnel(tunnelKey(profile.id))?.isConnected() != true) {
            sshTunnelManager.openTunnel(tunnelKey(profile.id), profile)
        }
        // Eagerly validate primary pool
        getOrCreatePool(profile, profile.defaultDatabase.ifBlank { null })
    }

    fun isConnected(profileId: String): Boolean = connectedProfiles.containsKey(profileId)

    fun getConnection(profile: ConnectionProfile, database: String? = null): Connection {
        val pool = getOrCreatePool(profile, database)
        return pool.connection
    }

    private fun getOrCreatePool(profile: ConnectionProfile, database: String?): HikariDataSource {
        val dbKey = database?.trim().orEmpty()
        val poolKey = "${profile.id}::$dbKey"
        return pools.computeIfAbsent(poolKey) {
            val jdbcUrl = if (profile.useSshTunnel) {
                val tKey = tunnelKey(profile.id)
                val tunnel = sshTunnelManager.getTunnel(tKey)?.takeIf { it.isConnected() }
                    ?: sshTunnelManager.openTunnel(tKey, profile)
                tunnel.jdbcUrl(databaseOverride = dbKey.ifEmpty { null })
            } else {
                profile.buildJdbcUrl(databaseOverride = dbKey.ifEmpty { null })
            }

            val config = HikariConfig().apply {
                this.jdbcUrl = jdbcUrl
                this.username = profile.username
                this.password = profile.password
                this.maximumPoolSize = 4
                this.minimumIdle = 1
                this.connectionTimeout = 10_000
                this.idleTimeout = 120_000
                this.poolName = "HaroDB-${profile.name}-${dbKey.ifEmpty { "default" }}"
            }
            HikariDataSource(config)
        }
    }

    fun disconnect(profileId: String) {
        connectedProfiles.remove(profileId)
        val prefix = "$profileId::"
        val matchingKeys = pools.keys.filter { it.startsWith(prefix) }
        matchingKeys.forEach { key ->
            pools.remove(key)?.let { ds ->
                runCatching { ds.close() }
            }
        }
        sshTunnelManager.closeTunnel(tunnelKey(profileId))
    }

    fun disconnectAll() {
        val keys = pools.keys.toList()
        keys.forEach { key ->
            pools.remove(key)?.let { ds ->
                runCatching { ds.close() }
            }
        }
        connectedProfiles.clear()
        sshTunnelManager.closeAll()
    }

    private fun tunnelKey(profileId: String): String = "ui-$profileId"
}
