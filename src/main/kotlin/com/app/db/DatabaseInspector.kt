package com.app.db

import com.app.storage.ConnectionProfile
import com.app.storage.DbEngine

data class TableInfo(
    val name: String,
    val rowCountEstimate: Long,
    val engine: String,
    val sizeBytes: Long
)

data class DbObjectDdl(
    val name: String,
    val type: String,
    val ddl: String
)

data class QueryResult(
    val columns: List<String>,
    val rows: List<List<String?>>,
    val executionTimeMs: Long,
    val affectedRows: Int? = null,
    val isResultSet: Boolean = true
)

interface DatabaseInspector {
    suspend fun listDatabases(): List<String>
    suspend fun listTables(database: String): List<TableInfo>
    suspend fun getCreateTableDdl(database: String, table: String): String
    suspend fun getViewsAndTriggers(database: String): List<DbObjectDdl>
    suspend fun executeQuery(database: String?, sql: String, limit: Int = 500): QueryResult
    suspend fun fetchTablePage(database: String, table: String, limit: Int = 100, offset: Int = 0): QueryResult
}

object DatabaseInspectorFactory {
    fun create(profile: ConnectionProfile, connectionManager: ConnectionManager): DatabaseInspector =
        when (profile.engine) {
            DbEngine.MYSQL, DbEngine.MARIADB -> MySqlInspector(profile, connectionManager)
            DbEngine.POSTGRESQL -> PostgresInspector(profile, connectionManager)
        }
}
