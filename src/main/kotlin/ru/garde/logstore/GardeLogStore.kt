package ru.garde.logstore

import ru.garde.logstore.core.LogRecord
import ru.garde.logstore.core.LogRecordMeta
import ru.garde.logstore.core.LogRepairResult
import ru.garde.logstore.core.LogStoreOptions
import ru.garde.logstore.core.LogVerifyResult
import ru.garde.logstore.jvm.JvmGardeLogStore
import java.nio.file.Path

abstract class GardeLogStore : AutoCloseable {
    abstract fun append(
        type: Int,
        payload: ByteArray,
        timestampMillis: Long = System.currentTimeMillis(),
        flags: Int = 0,
    ): Long

    abstract fun append(record: LogRecord): Long

    abstract fun readLast(limit: Int): List<LogRecord>

    abstract fun readAll(limit: Int = Int.MAX_VALUE): List<LogRecord>

    abstract fun readById(id: Long): LogRecord?

    abstract fun metadataLast(limit: Int): List<LogRecordMeta>

    abstract fun rebuildIndex(): Int

    abstract fun repairIndex(): Int

    abstract fun repairPartialLastRecord(truncate: Boolean = false): LogRepairResult

    abstract fun verify(): LogVerifyResult

    abstract fun flush()

    companion object {
        @JvmStatic
        fun open(
            directory: Path,
            name: String = "history",
            options: LogStoreOptions = LogStoreOptions(),
        ): GardeLogStore = JvmGardeLogStore.open(directory, name, options)
    }
}