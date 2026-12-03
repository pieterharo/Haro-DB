package com.app.storage

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.sql.DriverManager

data class QueryHistoryEntry(
    val id: Long = 0,
    val profileName: String,
    val databaseName: String,
    val sqlText: String,
    val executionTimeMs: Long,
    val executedAt: Long
)

class QueryHistoryRepository(
    private val appDir: Path = Paths.get(System.getProperty("user.home"), ".dbclient")
) {
    private val dbPath: Path = appDir.resolve("profiles.db")
    private val jdbcUrl: String = "jdbc:sqlite:${dbPath.toAbsolutePath()}"

    init {
        Files.createDirectories(appDir)
        DriverManager.getConnection(jdbcUrl).use { conn ->
            conn.createStatement().use { stmt ->
                stmt.execute(
                    """
                    CREATE TABLE IF NOT EXISTS query_history (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        profile_name TEXT NOT NULL,
                        database_name TEXT NOT NULL,
                        sql_text TEXT NOT NULL,
                        execution_time_ms INTEGER NOT NULL,
                        executed_at INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }
    }

    fun record(profileName: String, databaseName: String?, sqlText: String, executionTimeMs: Long) {
        val trimmed = sqlText.trim()
        if (trimmed.isEmpty()) return
        DriverManager.getConnection(jdbcUrl).use { conn ->
            val insertSql = """
                INSERT INTO query_history (profile_name, database_name, sql_text, execution_time_ms, executed_at)
                VALUES (?, ?, ?, ?, ?)
            """.trimIndent()
            conn.prepareStatement(insertSql).use { ps ->
                ps.setString(1, profileName)
                ps.setString(2, databaseName.orEmpty())
                ps.setString(3, trimmed)
                ps.setLong(4, executionTimeMs)
                ps.setLong(5, System.currentTimeMillis())
                ps.executeUpdate()
            }
            // Keep latest 200 entries
            conn.createStatement().use { stmt ->
                stmt.execute(
                    """
                    DELETE FROM query_history
                    WHERE id NOT IN (SELECT id FROM query_history ORDER BY executed_at DESC LIMIT 200)
                    """.trimIndent()
                )
            }
        }
    }

    fun getRecent(limit: Int = 50): List<QueryHistoryEntry> = DriverManager.getConnection(jdbcUrl).use { conn ->
        val items = mutableListOf<QueryHistoryEntry>()
        val sql = "SELECT id, profile_name, database_name, sql_text, execution_time_ms, executed_at FROM query_history ORDER BY executed_at DESC LIMIT ?"
        conn.prepareStatement(sql).use { ps ->
            ps.setInt(1, limit)
            ps.executeQuery().use { rs ->
                while (rs.next()) {
                    items.add(
                        QueryHistoryEntry(
                            id = rs.getLong("id"),
                            profileName = rs.getString("profile_name"),
                            databaseName = rs.getString("database_name"),
                            sqlText = rs.getString("sql_text"),
                            executionTimeMs = rs.getLong("execution_time_ms"),
                            executedAt = rs.getLong("executed_at")
                        )
                    )
                }
            }
        }
        items
    }
}
