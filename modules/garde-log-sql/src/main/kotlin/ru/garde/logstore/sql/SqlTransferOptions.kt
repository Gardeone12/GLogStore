package ru.garde.logstore.sql

/**
 * JDBC transfer controls. [manageTransaction] applies only to export into
 * JDBC. Import into an append-only log cannot roll back records already
 * appended and reports partial progress through [SqlImportResult].
 */
data class SqlTransferOptions(
    val batchSize: Int = 1_000,
    val fetchSize: Int = 1_000,
    val maxPayloadBytes: Int = 16 * 1024 * 1024,
    val preserveIds: Boolean = false,
    val manageTransaction: Boolean = true,
    val duplicateMode: SqlDuplicateMode = SqlDuplicateMode.INSERT,
    val progress: ((recordsProcessed: Int) -> Unit)? = null,
    val isCancelled: () -> Boolean = { false },
) {
    init {
        require(batchSize > 0) { "batchSize must be positive." }
        require(fetchSize >= 0) { "fetchSize must not be negative." }
        require(maxPayloadBytes >= 0) { "maxPayloadBytes must not be negative." }
    }
}

enum class SqlDuplicateMode {
    INSERT,
    UPSERT,
    IGNORE,
}
