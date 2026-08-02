package ru.garde.logstore.sql

import ru.garde.logstore.GardeLogStore
import ru.garde.logstore.core.LogRecord
import ru.garde.logstore.export.LogExportRange
import java.io.InterruptedIOException
import java.sql.Connection
import java.sql.Statement

object GardeLogSql {
    private val tableNamePattern = Regex("[A-Za-z0-9_]+")

    fun createTableSql(tableName: String): String {
        val safeTableName = validateTableName(tableName)
        return """
            CREATE TABLE IF NOT EXISTS $safeTableName (
                id BIGINT PRIMARY KEY,
                timestamp_millis BIGINT NOT NULL,
                type INTEGER NOT NULL,
                flags INTEGER NOT NULL,
                payload BLOB NOT NULL
            )
            """.trimIndent()
    }

    fun exportToJdbc(
        store: GardeLogStore,
        connection: Connection,
        tableName: String = "garde_log_records",
        range: LogExportRange = LogExportRange.All,
        batchSize: Int = 1_000,
    ): Int {
        return exportToJdbc(
            store,
            connection,
            tableName,
            range,
            SqlTransferOptions(batchSize = batchSize),
        )
    }

    fun exportToJdbc(
        store: GardeLogStore,
        connection: Connection,
        tableName: String,
        range: LogExportRange,
        options: SqlTransferOptions,
    ): Int {
        val safeTableName = validateTableName(tableName)
        val batchSize = options.batchSize
        val originalAutoCommit = connection.autoCommit
        var transactionTouched = false
        var exportedCount: Int? = null
        var failure: Exception? = null
        try {
            if (options.manageTransaction) {
                transactionTouched = true
                connection.autoCommit = false
            }
            exportedCount =
                connection.prepareStatement(
                    insertSql(safeTableName, options.duplicateMode, connection),
                ).use { preparedStatement ->
                    var count = 0
                    forEachRecord(store, range) { record ->
                        checkCancellation(options, preparedStatement)
                        preparedStatement.setLong(1, record.id)
                        preparedStatement.setLong(2, record.timestampMillis)
                        preparedStatement.setInt(3, record.type)
                        preparedStatement.setInt(4, record.flags)
                        preparedStatement.setBytes(5, record.payload)
                        preparedStatement.addBatch()
                        count = Math.addExact(count, 1)
                        if (count % batchSize == 0) {
                            preparedStatement.executeBatch()
                        }
                        options.progress?.invoke(count)
                    }
                    preparedStatement.executeBatch()
                    count
                }
            if (options.manageTransaction) connection.commit()
        } catch (exception: Exception) {
            failure = exception
            if (options.manageTransaction) {
                try {
                    connection.rollback()
                } catch (rollbackFailure: Exception) {
                    exception.addSuppressed(rollbackFailure)
                }
            }
        }
        if (options.manageTransaction && transactionTouched) {
            try {
                connection.autoCommit = originalAutoCommit
            } catch (restoreFailure: Exception) {
                if (failure != null) {
                    failure.addSuppressed(restoreFailure)
                } else {
                    failure = restoreFailure
                }
            }
        }
        failure?.let { throw it }
        return checkNotNull(exportedCount)
    }

    fun importFromJdbc(
        store: GardeLogStore,
        connection: Connection,
        tableName: String = "garde_log_records",
        preserveIds: Boolean = false,
    ): Int =
        importFromJdbc(
            store,
            connection,
            tableName,
            SqlTransferOptions(preserveIds = preserveIds),
        )

    fun importFromJdbc(
        store: GardeLogStore,
        connection: Connection,
        tableName: String,
        options: SqlTransferOptions,
    ): Int = importFromJdbcResult(store, connection, tableName, options).recordsImported

    /**
     * Imports rows in database-id order. This operation is not transactional
     * with respect to [store]: failure leaves successfully appended records in
     * place and throws [SqlImportException] carrying exact partial progress.
     */
    fun importFromJdbcResult(
        store: GardeLogStore,
        connection: Connection,
        tableName: String = "garde_log_records",
        options: SqlTransferOptions = SqlTransferOptions(),
    ): SqlImportResult {
        val safeTableName = validateTableName(tableName)
        var recordsRead = 0
        var recordsImported = 0
        var lastImportedDatabaseId: Long? = null
        try {
            connection.createStatement().use { statement ->
                statement.fetchSize = options.fetchSize
                statement.executeQuery(
                    "SELECT id, timestamp_millis, type, flags, payload FROM $safeTableName ORDER BY id",
                ).use { resultSet ->
                    while (resultSet.next()) {
                        checkCancellation(options, statement)
                        recordsRead = Math.addExact(recordsRead, 1)
                        val databaseId = resultSet.getLong("id")
                        val payload = resultSet.getBytes("payload")
                        require(payload.size <= options.maxPayloadBytes) {
                            "SQL payload exceeds maxPayloadBytes=${options.maxPayloadBytes}."
                        }
                        val record =
                            LogRecord(
                                id = databaseId,
                                timestampMillis = resultSet.getLong("timestamp_millis"),
                                type = resultSet.getInt("type"),
                                flags = resultSet.getInt("flags"),
                                payload = payload,
                            )
                        if (options.preserveIds) {
                            store.append(record)
                        } else {
                            store.append(
                                type = record.type,
                                payload = record.payload,
                                timestampMillis = record.timestampMillis,
                                flags = record.flags,
                            )
                        }
                        recordsImported = Math.addExact(recordsImported, 1)
                        lastImportedDatabaseId = databaseId
                        options.progress?.invoke(recordsImported)
                    }
                }
            }
            return SqlImportResult(
                recordsRead = recordsRead,
                recordsImported = recordsImported,
                lastImportedDatabaseId = lastImportedDatabaseId,
                completed = true,
                cancelled = false,
                partial = false,
            )
        } catch (exception: InterruptedIOException) {
            throw importFailure(
                exception,
                recordsRead,
                recordsImported,
                lastImportedDatabaseId,
                cancelled = true,
            )
        } catch (exception: Exception) {
            throw importFailure(
                exception,
                recordsRead,
                recordsImported,
                lastImportedDatabaseId,
                cancelled = false,
            )
        }
    }

    private fun importFailure(
        cause: Exception,
        recordsRead: Int,
        recordsImported: Int,
        lastImportedDatabaseId: Long?,
        cancelled: Boolean,
    ): SqlImportException {
        val result =
            SqlImportResult(
                recordsRead = recordsRead,
                recordsImported = recordsImported,
                lastImportedDatabaseId = lastImportedDatabaseId,
                completed = false,
                cancelled = cancelled,
                partial = recordsImported > 0,
            )
        val state = if (cancelled) "cancelled" else "failed"
        return SqlImportException(
            message = "SQL import was $state after importing $recordsImported of $recordsRead read records.",
            result = result,
            cause = cause,
        )
    }

    private fun insertSql(
        tableName: String,
        mode: SqlDuplicateMode,
        connection: Connection,
    ): String {
        val values = "(id, timestamp_millis, type, flags, payload) VALUES (?, ?, ?, ?, ?)"
        return when (mode) {
            SqlDuplicateMode.INSERT -> "INSERT INTO $tableName $values"
            SqlDuplicateMode.IGNORE ->
                when (connection.metaData.databaseProductName.lowercase()) {
                    "sqlite" -> "INSERT OR IGNORE INTO $tableName $values"
                    "mysql", "mariadb" -> "INSERT IGNORE INTO $tableName $values"
                    else -> "INSERT INTO $tableName $values ON CONFLICT (id) DO NOTHING"
                }
            SqlDuplicateMode.UPSERT ->
                when (connection.metaData.databaseProductName.lowercase()) {
                    "h2" -> "MERGE INTO $tableName KEY(id) $values"
                    "mysql", "mariadb" ->
                        "INSERT INTO $tableName $values ON DUPLICATE KEY UPDATE " +
                            "timestamp_millis=VALUES(timestamp_millis), type=VALUES(type), " +
                            "flags=VALUES(flags), payload=VALUES(payload)"
                    else ->
                        "INSERT INTO $tableName $values ON CONFLICT (id) DO UPDATE SET " +
                            "timestamp_millis=EXCLUDED.timestamp_millis, type=EXCLUDED.type, " +
                            "flags=EXCLUDED.flags, payload=EXCLUDED.payload"
                }
        }
    }

    private fun checkCancellation(
        options: SqlTransferOptions,
        statement: Statement,
    ) {
        if (Thread.currentThread().isInterrupted || options.isCancelled()) {
            statement.cancel()
            throw java.io.InterruptedIOException("SQL transfer was cancelled.")
        }
    }

    internal fun validateTableName(tableName: String): String {
        require(tableName.isNotEmpty()) { "tableName must not be empty." }
        require(tableNamePattern.matches(tableName)) {
            "tableName may contain only letters, numbers, and underscores."
        }
        return tableName
    }

    private fun forEachRecord(
        store: GardeLogStore,
        range: LogExportRange,
        block: (LogRecord) -> Unit,
    ) {
        val records =
            when (range) {
                LogExportRange.All -> store.records()
                is LogExportRange.FromId -> store.records(range.startId)
                is LogExportRange.AfterId ->
                    if (range.id == Long.MAX_VALUE) emptySequence() else store.records(range.id + 1L)
                is LogExportRange.BeforeId -> recordsBefore(store, range.id, range.limit)
                is LogExportRange.Last -> lastRecords(store, range.limit)
            }
        records.forEach(block)
    }

    private fun recordsBefore(
        store: GardeLogStore,
        exclusiveId: Long,
        limit: Int,
    ): Sequence<LogRecord> {
        if (limit == 0) return emptySequence()
        var cursor = exclusiveId
        var oldestId: Long? = null
        repeat(limit) {
            val meta = store.metadataBefore(cursor, 1).singleOrNull() ?: return@repeat
            oldestId = meta.id
            cursor = meta.id
        }
        val startId = oldestId ?: return emptySequence()
        return store.records(startId, limit.toLong()).takeWhile { it.id < exclusiveId }
    }

    private fun lastRecords(
        store: GardeLogStore,
        limit: Int,
    ): Sequence<LogRecord> {
        if (limit == 0) return emptySequence()
        val last = store.metadataLast(1).singleOrNull() ?: return emptySequence()
        var oldestId = last.id
        var cursor = last.id
        repeat(limit - 1) {
            val previous = store.metadataBefore(cursor, 1).singleOrNull() ?: return@repeat
            oldestId = previous.id
            cursor = previous.id
        }
        return store.records(oldestId, limit.toLong())
    }
}
