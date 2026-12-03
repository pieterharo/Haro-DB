package com.app.sync

import com.app.storage.ConnectionProfile

enum class CopyMode(val displayName: String) {
    STRUCTURE_AND_DATA("Structure & Data"),
    STRUCTURE_ONLY("Structure Only"),
    DATA_ONLY("Data Only"),
    UPSERT_DATA("Sync / Upsert Data")
}

enum class CopyPhase {
    CONNECTING,
    DDL,
    STREAMING_DATA,
    FINALIZING,
    COMPLETED,
    CANCELLED,
    FAILED
}

data class CopyConfig(
    val sourceProfile: ConnectionProfile,
    val sourceDatabase: String,
    val targetProfile: ConnectionProfile,
    val targetDatabase: String,
    val selectedTables: List<String>,
    val copyMode: CopyMode = CopyMode.STRUCTURE_AND_DATA,
    val dropTargetIfExists: Boolean = false,
    val includeViewsAndTriggers: Boolean = false,
    val batchSize: Int = 1000
)

data class CopyProgress(
    val currentTable: String = "",
    val tableIndex: Int = 0,
    val totalTables: Int = 0,
    val rowsCopied: Long = 0L,
    val totalEstimatedRows: Long = 0L,
    val speedRowsPerSec: Long = 0L,
    val elapsedMs: Long = 0L,
    val phase: CopyPhase = CopyPhase.CONNECTING,
    val logMessage: String? = null
)
