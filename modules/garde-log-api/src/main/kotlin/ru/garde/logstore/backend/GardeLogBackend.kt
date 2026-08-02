package ru.garde.logstore.backend

/**
 * Common storage contract implemented by each language or platform backend.
 *
 * The JVM implementation is the reference backend. Experimental backends must
 * use the same `.glog` and `.gidx` format and must not silently invent their own
 * on-disk representation.
 */
interface GardeLogBackend : AutoCloseable {
    val info: GardeLogBackendInfo

    fun append(record: BackendAppendRecord): Long

    fun readLast(limit: Int): List<BackendLogRecord>

    fun readById(id: Long): BackendLogRecord?

    fun readRange(
        startId: Long,
        limit: Int,
    ): List<BackendLogRecord>

    fun verify(): BackendVerifyResult

    fun rebuildIndex(): BackendRepairResult

    fun repairPartialLastRecord(truncate: Boolean = false): BackendRepairResult

    fun flush()

    override fun close()
}
