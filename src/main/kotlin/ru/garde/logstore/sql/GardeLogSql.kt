package ru.garde.logstore.sql

import ru.garde.logstore.GardeLogStore
import ru.garde.logstore.core.LogRecord
import ru.garde.logstore.export.LogExportRange
import java.sql.Connection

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
        require(batchSize > 0) { "batchSize must be positive." }
        val safeTableName = validateTableName(tableName)
        val statement = connection.prepareStatement(
            "INSERT INTO $safeTableName (id, timestamp_millis, type, flags, payload) VALUES (?, ?, ?, ?, ?)",
        )
        try {
            var count = 0
            forEachRecord(store, range, batchSize) { record ->
                statement.setLong(1, record.id)
                statement.setLong(2, record.timestampMillis)
                statement.setInt(3, record.type)
                statement.setInt(4, record.flags)
                statement.setBytes(5, record.payload)
                statement.addBatch()
                count += 1
                if (count % batchSize == 0) {
                    statement.executeBatch()
                }
            }
            statement.executeBatch()
            return count
        } finally {
            statement.close()
        }
    }

    fun importFromJdbc(
        store: GardeLogStore,
        connection: Connection,
        tableName: String = "garde_log_records",
        preserveIds: Boolean = false,
    ): Int {
        val safeTableName = validateTableName(tableName)
        val statement = connection.createStatement()
        try {
            val resultSet = statement.executeQuery(
                "SELECT id, timestamp_millis, type, flags, payload FROM $safeTableName ORDER BY id",
            )
            try {
                var count = 0
                while (resultSet.next()) {
                    val record = LogRecord(
                        id = resultSet.getLong("id"),
                        timestampMillis = resultSet.getLong("timestamp_millis"),
                        type = resultSet.getInt("type"),
                        flags = resultSet.getInt("flags"),
                        payload = resultSet.getBytes("payload"),
                    )
                    if (preserveIds) {
                        store.append(record)
                    } else {
                        store.append(
                            type = record.type,
                            payload = record.payload,
                            timestampMillis = record.timestampMillis,
                            flags = record.flags,
                        )
                    }
                    count += 1
                }
                return count
            } finally {
                resultSet.close()
            }
        } finally {
            statement.close()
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
        batchSize: Int,
        block: (LogRecord) -> Unit,
    ) {
        when (range) {
            LogExportRange.All -> forwardBatches(store, startId = 1L, batchSize = batchSize, block = block)
            is LogExportRange.FromId -> forwardBatches(store, range.startId, batchSize, block)
            is LogExportRange.AfterId -> afterBatches(store, range.id, batchSize, block)
            is LogExportRange.BeforeId -> store.readBefore(range.id, range.limit).forEach(block)
            is LogExportRange.Last -> store.readLast(range.limit).forEach(block)
        }
    }

    private fun forwardBatches(
        store: GardeLogStore,
        startId: Long,
        batchSize: Int,
        block: (LogRecord) -> Unit,
    ) {
        var nextStartId = startId
        while (true) {
            val records = store.readRange(nextStartId, batchSize)
            if (records.isEmpty()) {
                return
            }
            records.forEach(block)
            val lastId = records.last().id
            if (lastId == Long.MAX_VALUE) {
                return
            }
            nextStartId = lastId + 1L
        }
    }

    private fun afterBatches(
        store: GardeLogStore,
        id: Long,
        batchSize: Int,
        block: (LogRecord) -> Unit,
    ) {
        var afterId = id
        while (true) {
            val records = store.readAfter(afterId, batchSize)
            if (records.isEmpty()) {
                return
            }
            records.forEach(block)
            afterId = records.last().id
            if (afterId == Long.MAX_VALUE) {
                return
            }
        }
    }
}