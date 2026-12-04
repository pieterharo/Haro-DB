package com.app.sync

import com.app.network.ActiveTunnel
import com.app.network.SshTunnelManager
import com.app.storage.ConnectionProfile
import com.app.storage.DbEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.sql.Connection
import java.sql.DriverManager
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.ResultSetMetaData
import java.sql.Types
import java.util.UUID

class DatabaseCopyEngine(
    private val sshTunnelManager: SshTunnelManager
) {
    fun executeCopy(config: CopyConfig): Flow<CopyProgress> = flow {
        require(config.selectedTables.isNotEmpty()) { "Select at least one table to copy." }
        require(config.batchSize > 0) { "Batch size must be positive." }

        val startMs = System.currentTimeMillis()
        val jobId = UUID.randomUUID().toString()
        val srcTunnelKey = "copy-src-$jobId"
        val tgtTunnelKey = "copy-tgt-$jobId"

        var srcTunnel: ActiveTunnel? = null
        var tgtTunnel: ActiveTunnel? = null
        var srcConn: Connection? = null
        var tgtConn: Connection? = null

        fun elapsed() = System.currentTimeMillis() - startMs

        try {
            emit(
                CopyProgress(
                    totalTables = config.selectedTables.size,
                    phase = CopyPhase.CONNECTING,
                    elapsedMs = elapsed(),
                    logMessage = "Opening independent connections to Source (${config.sourceProfile.name}) and Target (${config.targetProfile.name})..."
                )
            )

            val srcUrl = if (config.sourceProfile.useSshTunnel) {
                srcTunnel = sshTunnelManager.openTunnel(srcTunnelKey, config.sourceProfile)
                srcTunnel.jdbcUrl(databaseOverride = config.sourceDatabase)
            } else {
                config.sourceProfile.buildJdbcUrl(databaseOverride = config.sourceDatabase)
            }

            val tgtUrl = if (config.targetProfile.useSshTunnel) {
                tgtTunnel = sshTunnelManager.openTunnel(tgtTunnelKey, config.targetProfile)
                tgtTunnel.jdbcUrl(databaseOverride = config.targetDatabase)
            } else {
                config.targetProfile.buildJdbcUrl(databaseOverride = config.targetDatabase)
            }

            DriverManager.setLoginTimeout(15)
            srcConn = DriverManager.getConnection(srcUrl, config.sourceProfile.username, config.sourceProfile.password)
            tgtConn = DriverManager.getConnection(tgtUrl, config.targetProfile.username, config.targetProfile.password)

            // Configure Source session timeouts for long-running streaming reads
            if (isMySqlFamily(config.sourceProfile.engine)) {
                runCatching {
                    srcConn.createStatement().use { stmt ->
                        stmt.execute("SET SESSION net_write_timeout = 3600")
                        stmt.execute("SET SESSION net_read_timeout = 3600")
                    }
                }
            }

            // Configure Target session for fast batch writes
            tgtConn.autoCommit = false
            if (isMySqlFamily(config.targetProfile.engine)) {
                tgtConn.createStatement().use { stmt ->
                    stmt.execute("SET FOREIGN_KEY_CHECKS = 0")
                    stmt.execute("SET UNIQUE_CHECKS = 0")
                    runCatching { stmt.execute("SET SESSION sql_mode = 'NO_AUTO_VALUE_ON_ZERO'") }
                }
            }

            emit(
                CopyProgress(
                    totalTables = config.selectedTables.size,
                    phase = CopyPhase.CONNECTING,
                    elapsedMs = elapsed(),
                    logMessage = "Connections established. Estimating table row counts..."
                )
            )

            val rowEstimates = estimateRowCounts(srcConn, config.sourceProfile.engine, config.sourceDatabase, config.selectedTables)
            val totalTables = config.selectedTables.size

            for ((idx, tableName) in config.selectedTables.withIndex()) {
                currentCoroutineContext().ensureActive()
                val tableNum = idx + 1
                val estimatedRows = rowEstimates[tableName] ?: 0L

                // 1. DDL Phase
                if (config.copyMode == CopyMode.STRUCTURE_AND_DATA || config.copyMode == CopyMode.STRUCTURE_ONLY) {
                    emit(
                        CopyProgress(
                            currentTable = tableName,
                            tableIndex = tableNum,
                            totalTables = totalTables,
                            totalEstimatedRows = estimatedRows,
                            phase = CopyPhase.DDL,
                            elapsedMs = elapsed(),
                            logMessage = "[$tableNum/$totalTables] Extracting DDL for '$tableName'..."
                        )
                    )

                    val rawDdl = fetchCreateTableDdl(srcConn, config.sourceProfile.engine, tableName)
                    val adaptedDdl = adaptDdlIfCrossEngine(
                        ddl = rawDdl,
                        sourceEngine = config.sourceProfile.engine,
                        targetEngine = config.targetProfile.engine,
                        tableName = tableName
                    )

                    if (config.dropTargetIfExists) {
                        val dropSql = "DROP TABLE IF EXISTS ${quoteId(config.targetProfile.engine, tableName)}"
                        tgtConn.createStatement().use { it.execute(dropSql) }
                    }

                    val targetDdl = if (config.dropTargetIfExists) adaptedDdl else ensureCreateIfNotExists(adaptedDdl)
                    tgtConn.createStatement().use { it.execute(targetDdl) }
                    tgtConn.commit()

                    emit(
                        CopyProgress(
                            currentTable = tableName,
                            tableIndex = tableNum,
                            totalTables = totalTables,
                            totalEstimatedRows = estimatedRows,
                            phase = CopyPhase.DDL,
                            elapsedMs = elapsed(),
                            logMessage = "[$tableNum/$totalTables] Created table '$tableName' on target."
                        )
                    )
                }

                // 2. Data Streaming Phase
                if (config.copyMode == CopyMode.STRUCTURE_AND_DATA || config.copyMode == CopyMode.DATA_ONLY || config.copyMode == CopyMode.UPSERT_DATA) {
                    emit(
                        CopyProgress(
                            currentTable = tableName,
                            tableIndex = tableNum,
                            totalTables = totalTables,
                            rowsCopied = 0L,
                            totalEstimatedRows = estimatedRows,
                            phase = CopyPhase.STREAMING_DATA,
                            elapsedMs = elapsed(),
                            logMessage = "[$tableNum/$totalTables] Streaming rows for '$tableName'..."
                        )
                    )

                    if (config.sourceProfile.engine == DbEngine.POSTGRESQL) {
                        srcConn.autoCommit = false
                    }

                    val writableCols = fetchWritableColumns(srcConn, config.sourceProfile.engine, config.sourceDatabase, tableName)
                    val selectProjection = if (writableCols.isNotEmpty()) {
                        writableCols.joinToString(", ") { quoteId(config.sourceProfile.engine, it) }
                    } else {
                        "*"
                    }
                    val selectSql = "SELECT $selectProjection FROM ${quoteId(config.sourceProfile.engine, tableName)}"
                    srcConn.createStatement(ResultSet.TYPE_FORWARD_ONLY, ResultSet.CONCUR_READ_ONLY).use { selectStmt ->
                        selectStmt.fetchSize = when (config.sourceProfile.engine) {
                            DbEngine.MYSQL -> Integer.MIN_VALUE
                            DbEngine.MARIADB, DbEngine.POSTGRESQL -> 1000
                        }

                        selectStmt.executeQuery(selectSql).use { rs ->
                            val meta = rs.metaData
                            val colCount = meta.columnCount
                            val colNames = (1..colCount).map { i ->
                                meta.getColumnName(i)
                            }
                            val colTypes = (1..colCount).map { i ->
                                meta.getColumnType(i)
                            }
                            val colNotNull = (1..colCount).map { i ->
                                meta.isNullable(i) == ResultSetMetaData.columnNoNulls
                            }

                            val insertSql = if (config.copyMode == CopyMode.UPSERT_DATA) {
                                val pkCols = fetchPrimaryKeyColumns(tgtConn, config.targetProfile.engine, config.targetDatabase, tableName)
                                buildUpsertSql(
                                    engine = config.targetProfile.engine,
                                    tableName = tableName,
                                    columns = colNames,
                                    primaryKeys = pkCols
                                )
                            } else {
                                buildInsertSql(
                                    engine = config.targetProfile.engine,
                                    tableName = tableName,
                                    columns = colNames
                                )
                            }

                            var rowsCopied = 0L
                            var pendingInBatch = 0
                            val tableStartMs = System.currentTimeMillis()
                            var lastEmitMs = tableStartMs

                            tgtConn.prepareStatement(insertSql).use { insertPs ->
                                while (rs.next()) {
                                    currentCoroutineContext().ensureActive()
                                    bindRowParameters(insertPs, rs, colCount, colTypes, colNotNull, config.targetProfile.engine)
                                    insertPs.addBatch()
                                    pendingInBatch++
                                    rowsCopied++

                                    if (pendingInBatch >= config.batchSize) {
                                        insertPs.executeBatch()
                                        tgtConn.commit()
                                        pendingInBatch = 0

                                        val now = System.currentTimeMillis()
                                        if (now - lastEmitMs >= 150L) {
                                            lastEmitMs = now
                                            val tableSec = ((now - tableStartMs).coerceAtLeast(1L)) / 1000.0
                                            emit(
                                                CopyProgress(
                                                    currentTable = tableName,
                                                    tableIndex = tableNum,
                                                    totalTables = totalTables,
                                                    rowsCopied = rowsCopied,
                                                    totalEstimatedRows = maxOf(estimatedRows, rowsCopied),
                                                    speedRowsPerSec = (rowsCopied / tableSec).toLong(),
                                                    phase = CopyPhase.STREAMING_DATA,
                                                    elapsedMs = elapsed()
                                                )
                                            )
                                        }
                                    }
                                }

                                if (pendingInBatch > 0) {
                                    insertPs.executeBatch()
                                    tgtConn.commit()
                                }
                            }

                            val tableSec = ((System.currentTimeMillis() - tableStartMs).coerceAtLeast(1L)) / 1000.0
                            val speed = (rowsCopied / tableSec).toLong()
                            emit(
                                CopyProgress(
                                    currentTable = tableName,
                                    tableIndex = tableNum,
                                    totalTables = totalTables,
                                    rowsCopied = rowsCopied,
                                    totalEstimatedRows = maxOf(estimatedRows, rowsCopied),
                                    speedRowsPerSec = speed,
                                    phase = CopyPhase.STREAMING_DATA,
                                    elapsedMs = elapsed(),
                                    logMessage = "[$tableNum/$totalTables] Copied $rowsCopied rows from '$tableName' ($speed rows/s)."
                                )
                            )
                        }
                    }
                }
            }

            if (config.includeViewsAndTriggers && config.copyMode != CopyMode.DATA_ONLY && config.copyMode != CopyMode.UPSERT_DATA) {
                currentCoroutineContext().ensureActive()
                val copiedObjects = copyViewsAndTriggers(
                    srcConn = srcConn,
                    tgtConn = tgtConn,
                    srcEngine = config.sourceProfile.engine,
                    tgtEngine = config.targetProfile.engine,
                    srcDb = config.sourceDatabase
                )
                emit(
                    CopyProgress(
                        tableIndex = totalTables,
                        totalTables = totalTables,
                        phase = CopyPhase.DDL,
                        elapsedMs = elapsed(),
                        logMessage = "Copied $copiedObjects views/triggers."
                    )
                )
            }

            emit(
                CopyProgress(
                    tableIndex = totalTables,
                    totalTables = totalTables,
                    phase = CopyPhase.FINALIZING,
                    elapsedMs = elapsed(),
                    logMessage = "Restoring target session settings..."
                )
            )

            emit(
                CopyProgress(
                    tableIndex = totalTables,
                    totalTables = totalTables,
                    phase = CopyPhase.COMPLETED,
                    elapsedMs = elapsed(),
                    logMessage = "Copy completed successfully in ${elapsed()} ms."
                )
            )
        } catch (ce: CancellationException) {
            runCatching { tgtConn?.rollback() }
            emit(
                CopyProgress(
                    totalTables = config.selectedTables.size,
                    phase = CopyPhase.CANCELLED,
                    elapsedMs = elapsed(),
                    logMessage = "Copy cancelled by user. Uncommitted batches rolled back."
                )
            )
            throw ce
        } catch (t: Throwable) {
            runCatching { tgtConn?.rollback() }
            val causeMsg = t.cause?.message?.takeIf { it.isNotBlank() && it != t.message }?.let { " (cause: $it)" }.orEmpty()
            emit(
                CopyProgress(
                    totalTables = config.selectedTables.size,
                    phase = CopyPhase.FAILED,
                    elapsedMs = elapsed(),
                    logMessage = "Copy failed: ${t.message ?: t::class.simpleName}$causeMsg"
                )
            )
        } finally {
            if (tgtConn != null && isMySqlFamily(config.targetProfile.engine)) {
                runCatching {
                    tgtConn.createStatement().use { stmt ->
                        stmt.execute("SET FOREIGN_KEY_CHECKS = 1")
                        stmt.execute("SET UNIQUE_CHECKS = 1")
                    }
                    tgtConn.autoCommit = true
                }
            }
            runCatching { srcConn?.close() }
            runCatching { tgtConn?.close() }
            if (srcTunnel != null) sshTunnelManager.closeTunnel(srcTunnelKey)
            if (tgtTunnel != null) sshTunnelManager.closeTunnel(tgtTunnelKey)
        }
    }.flowOn(Dispatchers.IO)

    private fun bindRowParameters(
        ps: PreparedStatement,
        rs: ResultSet,
        colCount: Int,
        colTypes: List<Int>,
        colNotNull: List<Boolean>,
        targetEngine: DbEngine
    ) {
        for (i in 1..colCount) {
            val sqlType = colTypes[i - 1]
            val value = try {
                rs.getObject(i)
            } catch (e: java.sql.SQLException) {
                if (e.message?.contains("Zero date", ignoreCase = true) == true) null else throw e
            }
            if (value == null) {
                if (colNotNull[i - 1] && (sqlType == Types.DATE || sqlType == Types.TIMESTAMP || sqlType == Types.TIMESTAMP_WITH_TIMEZONE)) {
                    if (isMySqlFamily(targetEngine)) {
                        ps.setString(i, if (sqlType == Types.DATE) "0000-00-00" else "0000-00-00 00:00:00")
                    } else {
                        if (sqlType == Types.DATE) ps.setDate(i, java.sql.Date(0)) else ps.setTimestamp(i, java.sql.Timestamp(0))
                    }
                } else {
                    ps.setNull(i, sqlType)
                }
            } else {
                when (sqlType) {
                    Types.BLOB, Types.BINARY, Types.VARBINARY, Types.LONGVARBINARY -> {
                        val bytes = rs.getBytes(i)
                        if (bytes == null) ps.setNull(i, sqlType) else ps.setBytes(i, bytes)
                    }
                    Types.TIMESTAMP, Types.TIMESTAMP_WITH_TIMEZONE -> {
                        val ts = try {
                            rs.getTimestamp(i)
                        } catch (e: java.sql.SQLException) {
                            if (e.message?.contains("Zero date", ignoreCase = true) == true) null else throw e
                        }
                        if (ts == null) ps.setNull(i, sqlType) else ps.setTimestamp(i, ts)
                    }
                    Types.DATE -> {
                        val d = try {
                            rs.getDate(i)
                        } catch (e: java.sql.SQLException) {
                            if (e.message?.contains("Zero date", ignoreCase = true) == true) null else throw e
                        }
                        if (d == null) ps.setNull(i, sqlType) else ps.setDate(i, d)
                    }
                    Types.TIME -> {
                        val t = rs.getTime(i)
                        if (t == null) ps.setNull(i, sqlType) else ps.setTime(i, t)
                    }
                    else -> {
                        if (value::class.java.name == "org.postgresql.util.PGobject") {
                            ps.setString(i, value.toString())
                        } else {
                            ps.setObject(i, value)
                        }
                    }
                }
            }
        }
    }

    private fun estimateRowCounts(
        conn: Connection,
        engine: DbEngine,
        database: String,
        tables: List<String>
    ): Map<String, Long> {
        val map = mutableMapOf<String, Long>()
        if (isMySqlFamily(engine)) {
            val sql = "SELECT TABLE_NAME, COALESCE(TABLE_ROWS, 0) FROM information_schema.TABLES WHERE TABLE_SCHEMA = ?"
            conn.prepareStatement(sql).use { ps ->
                ps.setString(1, database)
                ps.executeQuery().use { rs ->
                    while (rs.next()) {
                        val name = rs.getString(1)
                        if (name in tables) {
                            map[name] = rs.getLong(2)
                        }
                    }
                }
            }
        } else {
            val sql = """
                SELECT c.relname, GREATEST(c.reltuples::bigint, 0)
                FROM pg_class c
                JOIN pg_namespace n ON n.oid = c.relnamespace
                WHERE n.nspname = 'public' AND c.relkind = 'r'
            """.trimIndent()
            conn.createStatement().use { stmt ->
                stmt.executeQuery(sql).use { rs ->
                    while (rs.next()) {
                        val name = rs.getString(1)
                        if (name in tables) {
                            map[name] = rs.getLong(2)
                        }
                    }
                }
            }
        }
        return map
    }

    private fun fetchCreateTableDdl(conn: Connection, engine: DbEngine, tableName: String): String {
        if (isMySqlFamily(engine)) {
            conn.createStatement().use { stmt ->
                stmt.executeQuery("SHOW CREATE TABLE ${quoteId(engine, tableName)}").use { rs ->
                    if (rs.next()) return rs.getString(2)
                }
            }
            error("Could not retrieve SHOW CREATE TABLE for $tableName")
        }

        // PostgreSQL fallback DDL reconstruction
        val colDefs = mutableListOf<String>()
        val colSql = """
            SELECT column_name, data_type, character_maximum_length, is_nullable
            FROM information_schema.columns
            WHERE table_schema = 'public' AND table_name = ?
            ORDER BY ordinal_position ASC
        """.trimIndent()
        conn.prepareStatement(colSql).use { ps ->
            ps.setString(1, tableName)
            ps.executeQuery().use { rs ->
                while (rs.next()) {
                    val col = quoteId(engine, rs.getString("column_name"))
                    val type = rs.getString("data_type").uppercase()
                    val len = rs.getObject("character_maximum_length")?.toString()?.toIntOrNull()
                    val nullable = rs.getString("is_nullable") == "YES"
                    val typeDef = if (type == "CHARACTER VARYING" && len != null) "VARCHAR($len)" else type
                    colDefs.add("  $col $typeDef" + if (!nullable) " NOT NULL" else "")
                }
            }
        }
        return "CREATE TABLE ${quoteId(engine, tableName)} (\n${colDefs.joinToString(",\n")}\n);"
    }

    internal fun ensureCreateIfNotExists(ddl: String): String {
        val trimmed = ddl.trimStart()
        val hasIfNotExists = Regex("^CREATE\\s+TABLE\\s+IF\\s+NOT\\s+EXISTS\\b", RegexOption.IGNORE_CASE)
            .containsMatchIn(trimmed)
        if (hasIfNotExists) return ddl
        return Regex("^CREATE\\s+TABLE\\s+", RegexOption.IGNORE_CASE)
            .replaceFirst(trimmed, "CREATE TABLE IF NOT EXISTS ")
    }

    private fun fetchWritableColumns(
        conn: Connection,
        engine: DbEngine,
        database: String,
        tableName: String
    ): List<String> = runCatching {
        if (isMySqlFamily(engine)) {
            val sql = """
                SELECT COLUMN_NAME
                FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = ? AND TABLE_NAME = ?
                  AND EXTRA NOT LIKE '%GENERATED%'
                ORDER BY ORDINAL_POSITION ASC
            """.trimIndent()
            conn.prepareStatement(sql).use { ps ->
                ps.setString(1, database)
                ps.setString(2, tableName)
                ps.executeQuery().use { rs ->
                    buildList {
                        while (rs.next()) add(rs.getString(1))
                    }
                }
            }
        } else {
            val sql = """
                SELECT column_name
                FROM information_schema.columns
                WHERE table_schema = 'public' AND table_name = ?
                  AND (is_generated IS NULL OR is_generated = 'NEVER')
                ORDER BY ordinal_position ASC
            """.trimIndent()
            conn.prepareStatement(sql).use { ps ->
                ps.setString(1, tableName)
                ps.executeQuery().use { rs ->
                    buildList {
                        while (rs.next()) add(rs.getString(1))
                    }
                }
            }
        }
    }.getOrDefault(emptyList())

    internal fun buildInsertSql(engine: DbEngine, tableName: String, columns: List<String>): String {
        val quotedCols = columns.joinToString(", ") { quoteId(engine, it) }
        val placeholders = columns.joinToString(", ") { "?" }
        return "INSERT INTO ${quoteId(engine, tableName)} ($quotedCols) VALUES ($placeholders)"
    }

    internal fun buildUpsertSql(
        engine: DbEngine,
        tableName: String,
        columns: List<String>,
        primaryKeys: List<String>
    ): String {
        val baseInsert = buildInsertSql(engine, tableName, columns)
        val nonPkCols = columns.filter { col -> primaryKeys.none { pk -> pk.equals(col, ignoreCase = true) } }
        val updateCols = nonPkCols.ifEmpty { columns }

        return if (isMySqlFamily(engine)) {
            val assignments = updateCols.joinToString(", ") { col ->
                val q = quoteId(engine, col)
                "$q = VALUES($q)"
            }
            "$baseInsert ON DUPLICATE KEY UPDATE $assignments"
        } else {
            if (primaryKeys.isEmpty()) return baseInsert
            val pkList = primaryKeys.joinToString(", ") { quoteId(engine, it) }
            val assignments = updateCols.joinToString(", ") { col ->
                val q = quoteId(engine, col)
                "$q = EXCLUDED.$q"
            }
            "$baseInsert ON CONFLICT ($pkList) DO UPDATE SET $assignments"
        }
    }

    private fun fetchPrimaryKeyColumns(
        conn: Connection,
        engine: DbEngine,
        database: String,
        tableName: String
    ): List<String> = runCatching {
        if (isMySqlFamily(engine)) {
            val sql = """
                SELECT COLUMN_NAME
                FROM information_schema.KEY_COLUMN_USAGE
                WHERE TABLE_SCHEMA = ? AND TABLE_NAME = ? AND CONSTRAINT_NAME = 'PRIMARY'
                ORDER BY ORDINAL_POSITION ASC
            """.trimIndent()
            conn.prepareStatement(sql).use { ps ->
                ps.setString(1, database)
                ps.setString(2, tableName)
                ps.executeQuery().use { rs ->
                    buildList { while (rs.next()) add(rs.getString(1)) }
                }
            }
        } else {
            val sql = """
                SELECT kcu.column_name
                FROM information_schema.table_constraints tc
                JOIN information_schema.key_column_usage kcu
                  ON tc.constraint_name = kcu.constraint_name AND tc.table_schema = kcu.table_schema
                WHERE tc.constraint_type = 'PRIMARY KEY'
                  AND tc.table_schema = 'public' AND tc.table_name = ?
                ORDER BY kcu.ordinal_position ASC
            """.trimIndent()
            conn.prepareStatement(sql).use { ps ->
                ps.setString(1, tableName)
                ps.executeQuery().use { rs ->
                    buildList { while (rs.next()) add(rs.getString(1)) }
                }
            }
        }
    }.getOrDefault(emptyList())

    private fun copyViewsAndTriggers(
        srcConn: Connection,
        tgtConn: Connection,
        srcEngine: DbEngine,
        tgtEngine: DbEngine,
        srcDb: String
    ): Int {
        var count = 0
        val schemaFilter = if (isMySqlFamily(srcEngine)) srcDb else "public"

        // Views
        val viewsSql = """
            SELECT TABLE_NAME, VIEW_DEFINITION
            FROM information_schema.VIEWS
            WHERE TABLE_SCHEMA = ?
            ORDER BY TABLE_NAME ASC
        """.trimIndent()
        srcConn.prepareStatement(viewsSql).use { ps ->
            ps.setString(1, schemaFilter)
            ps.executeQuery().use { rs ->
                while (rs.next()) {
                    val name = rs.getString(1)
                    val def = rs.getString(2).orEmpty().trim()
                    if (def.isNotEmpty()) {
                        val qName = quoteId(tgtEngine, name)
                        val adaptedDef = if (isMySqlFamily(srcEngine) != isMySqlFamily(tgtEngine)) {
                            if (tgtEngine == DbEngine.POSTGRESQL) def.replace("`", "\"") else def.replace("\"", "`")
                        } else def
                        tgtConn.createStatement().use { stmt ->
                            stmt.execute("DROP VIEW IF EXISTS $qName")
                            stmt.execute("CREATE VIEW $qName AS $adaptedDef")
                        }
                        count++
                    }
                }
            }
        }

        // Triggers (same-family only to avoid procedural body incompatibility)
        if (isMySqlFamily(srcEngine) == isMySqlFamily(tgtEngine)) {
            val triggersSql = """
                SELECT TRIGGER_NAME, ACTION_TIMING, EVENT_MANIPULATION, EVENT_OBJECT_TABLE, ACTION_STATEMENT
                FROM information_schema.TRIGGERS
                WHERE TRIGGER_SCHEMA = ?
                ORDER BY TRIGGER_NAME ASC
            """.trimIndent()
            srcConn.prepareStatement(triggersSql).use { ps ->
                ps.setString(1, schemaFilter)
                ps.executeQuery().use { rs ->
                    while (rs.next()) {
                        val name = rs.getString(1)
                        val timing = rs.getString(2)
                        val event = rs.getString(3)
                        val table = rs.getString(4)
                        val body = rs.getString(5)
                        val qName = quoteId(tgtEngine, name)
                        val qTable = quoteId(tgtEngine, table)
                        tgtConn.createStatement().use { stmt ->
                            stmt.execute("DROP TRIGGER IF EXISTS $qName")
                            stmt.execute("CREATE TRIGGER $qName $timing $event ON $qTable FOR EACH ROW $body")
                        }
                        count++
                    }
                }
            }
        }
        tgtConn.commit()
        return count
    }

    internal fun adaptDdlIfCrossEngine(
        ddl: String,
        sourceEngine: DbEngine,
        targetEngine: DbEngine,
        tableName: String
    ): String {
        if (isMySqlFamily(sourceEngine) && isMySqlFamily(targetEngine)) return ddl
        if (sourceEngine == targetEngine) return ddl

        // Basic cross-engine quote normalization
        return if (targetEngine == DbEngine.POSTGRESQL) {
            ddl.replace("`", "\"")
                .replace(Regex("\\s+ENGINE=.*$", RegexOption.IGNORE_CASE), "")
                .replace(Regex("\\s+AUTO_INCREMENT\\b", RegexOption.IGNORE_CASE), "")
        } else {
            ddl.replace("\"", "`")
        }
    }

    private fun isMySqlFamily(engine: DbEngine): Boolean =
        engine == DbEngine.MYSQL || engine == DbEngine.MARIADB

    private fun quoteId(engine: DbEngine, identifier: String): String =
        if (isMySqlFamily(engine)) "`${identifier.replace("`", "``")}`"
        else "\"${identifier.replace("\"", "\"\"")}\""
}
