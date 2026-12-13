package ru.glog.nativebridge

import ru.glog.backend.BackendAppendRecord
import ru.glog.backend.BackendLogRecord
import ru.glog.backend.BackendRepairResult
import ru.glog.backend.BackendVerifyResult
import ru.glog.backend.GlogBackend
import ru.glog.backend.GlogBackendException

abstract class UnavailableNativeBackend : GlogBackend {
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

    private fun <T> unavailable(): T = throw GlogBackendException.unavailable(info)
}
