package com.app.db

import com.app.storage.ConnectionProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MySqlInspector(
    private val profile: ConnectionProfile,
    private val connectionManager: ConnectionManager
) : DatabaseInspector {

    override suspend fun listDatabases(): List<String> = withContext(Dispatchers.IO) {
        connectionManager.getConnection(profile, null).use { conn ->
            conn.createStatement().use { stmt ->
                stmt.executeQuery("SHOW DATABASES").use { rs ->
                    buildList {
                        while (rs.next()) {
                            add(rs.getString(1))
                        }
                    }
                }
            }
        }
    }

    override suspend fun listTables(database: String): List<TableInfo> = withContext(Dispatchers.IO) {
        val sql = """
            SELECT TABLE_NAME,
                   COALESCE(TABLE_ROWS, 0) AS ROW_EST,
                   COALESCE(ENGINE, '') AS ENGINE_NAME,
                   COALESCE(DATA_LENGTH + INDEX_LENGTH, 0) AS SIZE_BYTES
            FROM information_schema.TABLES
            WHERE TABLE_SCHEMA = ? AND TABLE_TYPE = 'BASE TABLE'
            ORDER BY TABLE_NAME ASC
        """.trimIndent()
        connectionManager.getConnection(profile, database).use { conn ->
            conn.prepareStatement(sql).use { ps ->
                ps.setString(1, database)
                ps.executeQuery().use { rs ->
                    buildList {
                        while (rs.next()) {
                            add(
                                TableInfo(
                                    name = rs.getString("TABLE_NAME"),
                                    rowCountEstimate = rs.getLong("ROW_EST"),
                                    engine = rs.getString("ENGINE_NAME"),
                                    sizeBytes = rs.getLong("SIZE_BYTES")
                                )
                            )
                        }
                    }
                }
            }
        }
    }

    override suspend fun getCreateTableDdl(database: String, table: String): String = withContext(Dispatchers.IO) {
        val quotedDb = quoteId(database)
        val quotedTable = quoteId(table)
        connectionManager.getConnection(profile, database).use { conn ->
            conn.createStatement().use { stmt ->
                stmt.executeQuery("SHOW CREATE TABLE $quotedDb.$quotedTable").use { rs ->
                    if (rs.next()) rs.getString(2) else ""
                }
            }
        }
    }

    override suspend fun getViewsAndTriggers(database: String): List<DbObjectDdl> = withContext(Dispatchers.IO) {
        val results = mutableListOf<DbObjectDdl>()
        connectionManager.getConnection(profile, database).use { conn ->
            val viewsSql = """
                SELECT TABLE_NAME, VIEW_DEFINITION
                FROM information_schema.VIEWS
                WHERE TABLE_SCHEMA = ?
                ORDER BY TABLE_NAME ASC
            """.trimIndent()
            conn.prepareStatement(viewsSql).use { ps ->
                ps.setString(1, database)
                ps.executeQuery().use { rs ->
                    while (rs.next()) {
                        val name = rs.getString("TABLE_NAME")
                        val def = rs.getString("VIEW_DEFINITION").orEmpty()
                        results.add(DbObjectDdl(name, "VIEW", "CREATE VIEW ${quoteId(name)} AS $def"))
                    }
                }
            }

            val triggersSql = """
                SELECT TRIGGER_NAME, EVENT_MANIPULATION, EVENT_OBJECT_TABLE, ACTION_TIMING, ACTION_STATEMENT
                FROM information_schema.TRIGGERS
                WHERE TRIGGER_SCHEMA = ?
                ORDER BY TRIGGER_NAME ASC
            """.trimIndent()
            conn.prepareStatement(triggersSql).use { ps ->
                ps.setString(1, database)
                ps.executeQuery().use { rs ->
                    while (rs.next()) {
                        val name = rs.getString("TRIGGER_NAME")
                        val timing = rs.getString("ACTION_TIMING")
                        val event = rs.getString("EVENT_MANIPULATION")
                        val table = rs.getString("EVENT_OBJECT_TABLE")
                        val body = rs.getString("ACTION_STATEMENT")
                        results.add(
                            DbObjectDdl(
                                name = name,
                                type = "TRIGGER",
                                ddl = "CREATE TRIGGER ${quoteId(name)} $timing $event ON ${quoteId(table)} FOR EACH ROW $body"
                            )
                        )
                    }
                }
            }
        }
        results
    }

    override suspend fun executeQuery(database: String?, sql: String, limit: Int): QueryResult =
        withContext(Dispatchers.IO) {
            connectionManager.getConnection(profile, database).use { conn ->
                conn.createStatement().use { stmt ->
                    JdbcResultMapper.executeStatement(stmt, sql, limit)
                }
            }
        }

    override suspend fun fetchTablePage(database: String, table: String, limit: Int, offset: Int): QueryResult {
        val sql = "SELECT * FROM ${quoteId(database)}.${quoteId(table)} LIMIT $limit OFFSET $offset"
        return executeQuery(database, sql, limit)
    }

    private fun quoteId(identifier: String): String = "`${identifier.replace("`", "``")}`"
}
