package com.app.storage

import java.util.UUID

enum class DbEngine(
    val displayName: String,
    val defaultPort: Int,
    val jdbcScheme: String
) {
    MYSQL("MySQL", 3306, "mysql"),
    MARIADB("MariaDB", 3306, "mariadb"),
    POSTGRESQL("PostgreSQL", 5432, "postgresql");

    fun buildJdbcUrl(host: String, port: Int, database: String): String {
        val dbSegment = database.trim().takeIf { it.isNotEmpty() }?.let { "/$it" } ?: "/"
        return when (this) {
            MYSQL -> "jdbc:mysql://$host:$port$dbSegment?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC&zeroDateTimeBehavior=CONVERT_TO_NULL&connectTimeout=10000"
            MARIADB -> "jdbc:mariadb://$host:$port$dbSegment?connectTimeout=15000&tcpKeepAlive=true"
            POSTGRESQL -> "jdbc:postgresql://$host:$port$dbSegment?connectTimeout=10"
        }
    }

    fun quoteIdentifier(identifier: String): String = when (this) {
        MYSQL, MARIADB -> "`${identifier.replace("`", "``")}`"
        POSTGRESQL -> "\"${identifier.replace("\"", "\"\"")}\""
    }
}

enum class ProfileColorTag(val label: String, val hexColor: Long) {
    PRODUCTION("Production", 0xFFFF5630),
    STAGING("Staging", 0xFFFFAB00),
    LOCAL("Local", 0xFF36B37E),
    DEFAULT("Default", 0xFF4C9AFF)
}

enum class SshAuthType(val displayName: String) {
    PASSWORD("Password"),
    PRIVATE_KEY("Private Key")
}

data class ConnectionProfile(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val colorTag: ProfileColorTag = ProfileColorTag.DEFAULT,
    val engine: DbEngine = DbEngine.MYSQL,
    val host: String = "127.0.0.1",
    val port: Int = engine.defaultPort,
    val defaultDatabase: String = "",
    val username: String = "root",
    val password: String = "",
    val useSshTunnel: Boolean = false,
    val sshHost: String = "",
    val sshPort: Int = 22,
    val sshUsername: String = "",
    val sshAuthType: SshAuthType = SshAuthType.PRIVATE_KEY,
    val sshPassword: String = "",
    val sshPrivateKeyPath: String = "",
    val sshPassphrase: String = "",
    val visibleDatabases: List<String> = emptyList()
) {
    fun buildJdbcUrl(
        hostOverride: String = host,
        portOverride: Int = port,
        databaseOverride: String? = null
    ): String = engine.buildJdbcUrl(hostOverride, portOverride, databaseOverride ?: defaultDatabase)
}
