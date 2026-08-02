package ru.garde.logstore.nativebridge

import ru.garde.logstore.backend.BackendAppendRecord
import ru.garde.logstore.backend.BackendLogRecord
import ru.garde.logstore.backend.BackendRepairResult
import ru.garde.logstore.backend.BackendVerifyResult
import ru.garde.logstore.backend.GardeLogBackend
import ru.garde.logstore.backend.GardeLogBackendException

abstract class UnavailableNativeBackend : GardeLogBackend {
    override fun append(record: BackendAppendRecord): Long = unavailable()

    override fun readLast(limit: Int): List<BackendLogRecord> = unavailable()

    override fun readById(id: Long): BackendLogRecord? = unavailable()

    override fun readRange(
        startId: Long,
        limit: Int,
    ): List<BackendLogRecord> = unavailable()

    override fun verify(): BackendVerifyResult = unavailable()

    override fun rebuildIndex(): BackendRepairResult = unavailable()

    override fun repairPartialLastRecord(truncate: Boolean): BackendRepairResult = unavailable()

    override fun flush() = unavailable<Unit>()

    override fun close() = Unit

    private fun <T> unavailable(): T = throw GardeLogBackendException.unavailable(info)
}
