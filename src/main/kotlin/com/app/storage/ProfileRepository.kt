package com.app.storage

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.sql.Connection
import java.sql.DriverManager

class ProfileRepository(
    private val appDir: Path = Paths.get(System.getProperty("user.home"), ".dbclient"),
    private val cryptoService: CryptoService = CryptoService(appDir)
) {
    private val dbPath: Path = appDir.resolve("profiles.db")
    private val jdbcUrl: String = "jdbc:sqlite:${dbPath.toAbsolutePath()}"

    init {
        Files.createDirectories(appDir)
        withConnection { conn ->
            conn.createStatement().use { stmt ->
                stmt.execute(
                    """
                    CREATE TABLE IF NOT EXISTS connection_profiles (
                        id TEXT PRIMARY KEY,
                        name TEXT NOT NULL,
                        color_tag TEXT NOT NULL,
                        engine TEXT NOT NULL,
                        host TEXT NOT NULL,
                        port INTEGER NOT NULL,
                        default_database TEXT NOT NULL,
                        username TEXT NOT NULL,
                        password_enc TEXT NOT NULL,
                        use_ssh_tunnel INTEGER NOT NULL,
                        ssh_host TEXT NOT NULL,
                        ssh_port INTEGER NOT NULL,
                        ssh_username TEXT NOT NULL,
                        ssh_auth_type TEXT NOT NULL,
                        ssh_password_enc TEXT NOT NULL,
                        ssh_private_key_path TEXT NOT NULL,
                        ssh_passphrase_enc TEXT NOT NULL,
                        visible_databases TEXT NOT NULL DEFAULT '',
                        updated_at INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
            ensureVisibleDatabasesColumn(conn)
        }
    }

    private fun ensureVisibleDatabasesColumn(conn: Connection) {
        val hasColumn = conn.createStatement().use { stmt ->
            stmt.executeQuery("PRAGMA table_info(connection_profiles)").use { rs ->
                var found = false
                while (rs.next()) {
                    if (rs.getString("name") == "visible_databases") {
                        found = true
                        break
                    }
                }
                found
            }
        }
        if (!hasColumn) {
            conn.createStatement().use { stmt ->
                stmt.execute("ALTER TABLE connection_profiles ADD COLUMN visible_databases TEXT NOT NULL DEFAULT ''")
            }
        }
    }

    fun getAll(): List<ConnectionProfile> = withConnection { conn ->
        val profiles = mutableListOf<ConnectionProfile>()
        val sql = "SELECT * FROM connection_profiles ORDER BY name COLLATE NOCASE ASC"
        conn.prepareStatement(sql).use { ps ->
            ps.executeQuery().use { rs ->
                while (rs.next()) {
                    profiles.add(
                        ConnectionProfile(
                            id = rs.getString("id"),
                            name = rs.getString("name"),
                            colorTag = ProfileColorTag.valueOf(rs.getString("color_tag")),
                            engine = DbEngine.valueOf(rs.getString("engine")),
                            host = rs.getString("host"),
                            port = rs.getInt("port"),
                            defaultDatabase = rs.getString("default_database"),
                            username = rs.getString("username"),
                            password = cryptoService.decrypt(rs.getString("password_enc")),
                            useSshTunnel = rs.getInt("use_ssh_tunnel") == 1,
                            sshHost = rs.getString("ssh_host"),
                            sshPort = rs.getInt("ssh_port"),
                            sshUsername = rs.getString("ssh_username"),
                            sshAuthType = SshAuthType.valueOf(rs.getString("ssh_auth_type")),
                            sshPassword = cryptoService.decrypt(rs.getString("ssh_password_enc")),
                            sshPrivateKeyPath = rs.getString("ssh_private_key_path"),
                            sshPassphrase = cryptoService.decrypt(rs.getString("ssh_passphrase_enc")),
                            visibleDatabases = rs.getString("visible_databases")
                                .orEmpty()
                                .split(",")
                                .map { it.trim() }
                                .filter { it.isNotEmpty() }
                        )
                    )
                }
            }
        }
        profiles
    }

    fun getById(id: String): ConnectionProfile? = getAll().firstOrNull { it.id == id }

    fun save(profile: ConnectionProfile) {
        withConnection { conn ->
            val sql = """
                INSERT INTO connection_profiles (
                    id, name, color_tag, engine, host, port, default_database, username, password_enc,
                    use_ssh_tunnel, ssh_host, ssh_port, ssh_username, ssh_auth_type,
                    ssh_password_enc, ssh_private_key_path, ssh_passphrase_enc, visible_databases, updated_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT(id) DO UPDATE SET
                    name = excluded.name,
                    color_tag = excluded.color_tag,
                    engine = excluded.engine,
                    host = excluded.host,
                    port = excluded.port,
                    default_database = excluded.default_database,
                    username = excluded.username,
                    password_enc = excluded.password_enc,
                    use_ssh_tunnel = excluded.use_ssh_tunnel,
                    ssh_host = excluded.ssh_host,
                    ssh_port = excluded.ssh_port,
                    ssh_username = excluded.ssh_username,
                    ssh_auth_type = excluded.ssh_auth_type,
                    ssh_password_enc = excluded.ssh_password_enc,
                    ssh_private_key_path = excluded.ssh_private_key_path,
                    ssh_passphrase_enc = excluded.ssh_passphrase_enc,
                    visible_databases = excluded.visible_databases,
                    updated_at = excluded.updated_at
            """.trimIndent()
            conn.prepareStatement(sql).use { ps ->
                ps.setString(1, profile.id)
                ps.setString(2, profile.name)
                ps.setString(3, profile.colorTag.name)
                ps.setString(4, profile.engine.name)
                ps.setString(5, profile.host)
                ps.setInt(6, profile.port)
                ps.setString(7, profile.defaultDatabase)
                ps.setString(8, profile.username)
                ps.setString(9, cryptoService.encrypt(profile.password))
                ps.setInt(10, if (profile.useSshTunnel) 1 else 0)
                ps.setString(11, profile.sshHost)
                ps.setInt(12, profile.sshPort)
                ps.setString(13, profile.sshUsername)
                ps.setString(14, profile.sshAuthType.name)
                ps.setString(15, cryptoService.encrypt(profile.sshPassword))
                ps.setString(16, profile.sshPrivateKeyPath)
                ps.setString(17, cryptoService.encrypt(profile.sshPassphrase))
                ps.setString(18, profile.visibleDatabases.joinToString(","))
                ps.setLong(19, System.currentTimeMillis())
                ps.executeUpdate()
            }
        }
    }

    fun delete(id: String) {
        withConnection { conn ->
            conn.prepareStatement("DELETE FROM connection_profiles WHERE id = ?").use { ps ->
                ps.setString(1, id)
                ps.executeUpdate()
            }
        }
    }

    private inline fun <T> withConnection(block: (Connection) -> T): T {
        DriverManager.getConnection(jdbcUrl).use { conn ->
            return block(conn)
        }
    }
}
