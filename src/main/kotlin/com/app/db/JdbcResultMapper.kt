package com.app.db

import java.sql.ResultSet
import java.sql.Statement

internal object JdbcResultMapper {
    fun executeStatement(stmt: Statement, sql: String, limit: Int): QueryResult {
        val start = System.currentTimeMillis()
        stmt.maxRows = limit
        val hasResultSet = stmt.execute(sql)
        val elapsed = System.currentTimeMillis() - start

        return if (hasResultSet) {
            stmt.resultSet.use { rs ->
                readResultSet(rs, elapsed)
            }
        } else {
            QueryResult(
                columns = emptyList(),
                rows = emptyList(),
                executionTimeMs = elapsed,
                affectedRows = stmt.updateCount.takeIf { it >= 0 },
                isResultSet = false
            )
        }
    }

    fun readResultSet(rs: ResultSet, executionTimeMs: Long): QueryResult {
        val meta = rs.metaData
        val colCount = meta.columnCount
        val columns = (1..colCount).map { idx ->
            meta.getColumnLabel(idx).takeIf { it.isNotBlank() } ?: meta.getColumnName(idx)
        }
        val rows = mutableListOf<List<String?>>()
        while (rs.next()) {
            val row = ArrayList<String?>(colCount)
            for (i in 1..colCount) {
                val value = rs.getObject(i)
                row.add(
                    when (value) {
                        null -> null
                        is ByteArray -> "<BLOB ${value.size} bytes>"
                        else -> value.toString()
                    }
                )
            }
            rows.add(row)
        }
        return QueryResult(
            columns = columns,
            rows = rows,
            executionTimeMs = executionTimeMs,
            affectedRows = null,
            isResultSet = true
        )
    }
}
