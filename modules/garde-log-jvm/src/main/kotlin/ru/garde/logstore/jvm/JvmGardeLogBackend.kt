package ru.garde.logstore.jvm

import ru.garde.logstore.backend.BackendAppendRecord
import ru.garde.logstore.backend.BackendIssue
import ru.garde.logstore.backend.BackendLogRecord
import ru.garde.logstore.backend.BackendRepairResult
import ru.garde.logstore.backend.BackendVerifyResult
import ru.garde.logstore.backend.GardeLogBackend
import ru.garde.logstore.backend.GardeLogBackendInfo
import ru.garde.logstore.core.LogRecord
import ru.garde.logstore.core.LogRepairResult
import ru.garde.logstore.core.LogStoreOptions
import ru.garde.logstore.core.LogVerifyIssue
import ru.garde.logstore.core.LogVerifyResult
import java.nio.file.Path

/**
 * Stable backend adapter over the existing JVM store implementation.
 */
class JvmGardeLogBackend private constructor(
    private val store: JvmGardeLogStore,
    override val info: GardeLogBackendInfo,
) : GardeLogBackend {
    override fun append(record: BackendAppendRecord): Long =
        store.append(
            type = record.type,
            payload = record.payload,
            timestampMillis = record.timestampMillis,
            flags = record.flags,
        )

    override fun readLast(limit: Int): List<BackendLogRecord> = store.readLast(limit).map(LogRecord::toBackendRecord)

    override fun readById(id: Long): BackendLogRecord? = store.readById(id)?.toBackendRecord()

    override fun readRange(
        startId: Long,
        limit: Int,
    ): List<BackendLogRecord> = store.readRange(startId, limit).map(LogRecord::toBackendRecord)

    override fun verify(): BackendVerifyResult = store.verify().toBackendResult()

    override fun rebuildIndex(): BackendRepairResult {
        val recovered = store.rebuildIndex()
        return BackendRepairResult(changed = true, recordsRecovered = recovered)
    }

    override fun repairPartialLastRecord(truncate: Boolean): BackendRepairResult = store.repairPartialLastRecord(truncate).toBackendResult()

    override fun flush() = store.flush()

    override fun close() = store.close()

    companion object {
        internal fun open(
            directory: Path,
            name: String,
            options: LogStoreOptions,
            minecraftAdapter: Boolean = false,
        ): JvmGardeLogBackend =
            JvmGardeLogBackend(
                store = JvmGardeLogStore.open(directory, name, options),
                info = info(minecraftAdapter),
            )

        internal fun info(minecraftAdapter: Boolean = false): GardeLogBackendInfo =
            GardeLogBackendInfo(
                id = if (minecraftAdapter) "minecraft-jvm" else "jvm",
                displayName = if (minecraftAdapter) "Minecraft JVM adapter" else "JVM backend",
                language = "Kotlin/JVM",
                platform = if (minecraftAdapter) "Minecraft JVM" else "JVM",
                experimental = false,
                available = true,
            )
    }
}

private fun LogRecord.toBackendRecord(): BackendLogRecord =
    BackendLogRecord(
        id = id,
        timestampMillis = timestampMillis,
        type = type,
        flags = flags,
        payload = payload,
    )

private fun LogVerifyResult.toBackendResult(): BackendVerifyResult =
    BackendVerifyResult(
        ok = isValid,
        recordCount = recordCount,
        indexEntryCount = indexEntryCount,
        issues = issues.map(LogVerifyIssue::toBackendIssue),
    )

private fun LogRepairResult.toBackendResult(): BackendRepairResult =
    BackendRepairResult(
        changed = changed,
        recordsRecovered = recordsRecovered,
        truncatedBytes = truncatedBytes,
        issues = issues.map(LogVerifyIssue::toBackendIssue),
    )

private fun LogVerifyIssue.toBackendIssue(): BackendIssue =
    BackendIssue(
        code = kind.name,
        message = message,
        source = this::class.simpleName ?: "verification",
        offset = (this as? ru.garde.logstore.core.LogFileIssue)?.offset,
    )
