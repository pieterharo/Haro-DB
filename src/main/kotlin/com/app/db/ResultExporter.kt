package com.app.db

import java.io.File

object ResultExporter {
    fun toCsv(result: QueryResult): String {
        val sb = StringBuilder()
        sb.appendLine(result.columns.joinToString(",") { escapeCsv(it) })
        for (row in result.rows) {
            sb.appendLine(row.joinToString(",") { cell -> if (cell == null) "" else escapeCsv(cell) })
        }
        return sb.toString()
    }

    fun toSqlInserts(result: QueryResult, tableName: String): String {
        if (result.columns.isEmpty()) return ""
        val safeTable = tableName.ifBlank { "exported_table" }
        val cols = result.columns.joinToString(", ") { "`${it.replace("`", "``")}`" }
        val sb = StringBuilder()
        for (row in result.rows) {
            val values = row.joinToString(", ") { cell ->
                if (cell == null) "NULL"
                else "'${cell.replace("'", "''")}'"
            }
            sb.appendLine("INSERT INTO `$safeTable` ($cols) VALUES ($values);")
        }
        return sb.toString()
    }

    fun writeToFile(file: File, content: String) {
        file.writeText(content, Charsets.UTF_8)
    }

    private fun escapeCsv(value: String): String {
        val needsQuotes = value.contains(',') || value.contains('"') || value.contains('\n') || value.contains('\r')
        return if (needsQuotes) "\"${value.replace("\"", "\"\"")}\"" else value
    }
}
