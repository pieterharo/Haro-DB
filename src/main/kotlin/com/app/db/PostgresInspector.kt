package com.app.db

import com.app.storage.ConnectionProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class PostgresInspector(
    private val profile: ConnectionProfile,
    private val connectionManager: ConnectionManager
) : DatabaseInspector {

    override suspend fun listDatabases(): List<String> = withContext(Dispatchers.IO) {
        val sql = "SELECT datname FROM pg_database WHERE datistemplate = false ORDER BY datname ASC"
        connectionManager.getConnection(profile, null).use { conn ->
            conn.createStatement().use { stmt ->
                stmt.executeQuery(sql).use { rs ->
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
            SELECT c.relname AS table_name,
                   GREATEST(c.reltuples::bigint, 0) AS row_est,
                   'PostgreSQL' AS engine_name,
                   pg_total_relation_size(c.oid) AS size_bytes
            FROM pg_class c
            JOIN pg_namespace n ON n.oid = c.relnamespace
            WHERE n.nspname = 'public' AND c.relkind = 'r'
            ORDER BY c.relname ASC
        """.trimIndent()
        connectionManager.getConnection(profile, database).use { conn ->
            conn.createStatement().use { stmt ->
                stmt.executeQuery(sql).use { rs ->
                    buildList {
                        while (rs.next()) {
                            add(
                                TableInfo(
                                    name = rs.getString("table_name"),
                                    rowCountEstimate = rs.getLong("row_est"),
                                    engine = rs.getString("engine_name"),
                                    sizeBytes = rs.getLong("size_bytes")
                                )
                            )
                        }
                    }
                }
            }
        }
    }

    override suspend fun getCreateTableDdl(database: String, table: String): String = withContext(Dispatchers.IO) {
        connectionManager.getConnection(profile, database).use { conn ->
            val columnsSql = """
                SELECT column_name,
                       data_type,
                       character_maximum_length,
                       numeric_precision,
                       numeric_scale,
                       is_nullable,
                       column_default
                FROM information_schema.columns
                WHERE table_schema = 'public' AND table_name = ?
                ORDER BY ordinal_position ASC
            """.trimIndent()

            val colDefs = mutableListOf<String>()
            conn.prepareStatement(columnsSql).use { ps ->
                ps.setString(1, table)
                ps.executeQuery().use { rs ->
                    while (rs.next()) {
                        val colName = quoteId(rs.getString("column_name"))
                        val rawType = rs.getString("data_type")
                        val charLen = rs.getObject("character_maximum_length")?.toString()?.toIntOrNull()
                        val numPrec = rs.getObject("numeric_precision")?.toString()?.toIntOrNull()
                        val numScale = rs.getObject("numeric_scale")?.toString()?.toIntOrNull()
                        val nullable = rs.getString("is_nullable") == "YES"
                        val defaultVal = rs.getString("column_default")

                        val typeStr = when {
                            rawType == "character varying" && charLen != null -> "VARCHAR($charLen)"
                            rawType == "character" && charLen != null -> "CHAR($charLen)"
                            rawType == "numeric" && numPrec != null -> if (numScale != null) "NUMERIC($numPrec,$numScale)" else "NUMERIC($numPrec)"
                            else -> rawType.uppercase()
                        }

                        val sb = StringBuilder("  $colName $typeStr")
                        if (!nullable) sb.append(" NOT NULL")
                        if (!defaultVal.isNullOrBlank()) sb.append(" DEFAULT $defaultVal")
                        colDefs.add(sb.toString())
                    }
                }
            }

            val pkSql = """
                SELECT kcu.column_name
                FROM information_schema.table_constraints tc
                JOIN information_schema.key_column_usage kcu
                  ON tc.constraint_name = kcu.constraint_name
                 AND tc.table_schema = kcu.table_schema
                WHERE tc.constraint_type = 'PRIMARY KEY'
                  AND tc.table_schema = 'public'
                  AND tc.table_name = ?
                ORDER BY kcu.ordinal_position ASC
            """.trimIndent()
            val pkCols = mutableListOf<String>()
            conn.prepareStatement(pkSql).use { ps ->
                ps.setString(1, table)
                ps.executeQuery().use { rs ->
                    while (rs.next()) {
                        pkCols.add(quoteId(rs.getString("column_name")))
                    }
                }
            }
            if (pkCols.isNotEmpty()) {
                colDefs.add("  PRIMARY KEY (${pkCols.joinToString(", ")})")
            }

            "CREATE TABLE ${quoteId(table)} (\n${colDefs.joinToString(",\n")}\n);"
        }
    }

    override suspend fun getViewsAndTriggers(database: String): List<DbObjectDdl> = withContext(Dispatchers.IO) {
        val results = mutableListOf<DbObjectDdl>()
        connectionManager.getConnection(profile, database).use { conn ->
            val viewsSql = """
                SELECT table_name, view_definition
                FROM information_schema.views
                WHERE table_schema = 'public'
                ORDER BY table_name ASC
            """.trimIndent()
            conn.createStatement().use { stmt ->
                stmt.executeQuery(viewsSql).use { rs ->
                    while (rs.next()) {
                        val name = rs.getString("table_name")
                        val def = rs.getString("view_definition").orEmpty()
                        results.add(DbObjectDdl(name, "VIEW", "CREATE OR REPLACE VIEW ${quoteId(name)} AS $def"))
                    }
                }
            }

            val triggersSql = """
                SELECT trigger_name, event_manipulation, event_object_table, action_timing, action_statement
                FROM information_schema.triggers
                WHERE trigger_schema = 'public'
                ORDER BY trigger_name ASC
            """.trimIndent()
            conn.createStatement().use { stmt ->
                stmt.executeQuery(triggersSql).use { rs ->
                    while (rs.next()) {
                        val name = rs.getString("trigger_name")
                        val timing = rs.getString("action_timing")
                        val event = rs.getString("event_manipulation")
                        val table = rs.getString("event_object_table")
                        val body = rs.getString("action_statement")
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
        val sql = "SELECT * FROM \"public\".${quoteId(table)} LIMIT $limit OFFSET $offset"
        return executeQuery(database, sql, limit)
    }

    private fun quoteId(identifier: String): String = "\"${identifier.replace("\"", "\"\"")}\""
}
