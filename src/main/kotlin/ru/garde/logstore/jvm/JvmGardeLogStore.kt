package ru.garde.logstore.jvm

import ru.garde.logstore.GardeLogStore
import ru.garde.logstore.core.CorruptedRecordException
import ru.garde.logstore.core.IndexFileIssue
import ru.garde.logstore.core.IndexMismatchIssue
import ru.garde.logstore.core.InvalidLogFormatException
import ru.garde.logstore.core.LogFileIssue
import ru.garde.logstore.core.LogRecord
import ru.garde.logstore.core.LogRecordMeta
import ru.garde.logstore.core.LogRepairResult
import ru.garde.logstore.core.LogStoreClosedException
import ru.garde.logstore.core.LogStoreException
import ru.garde.logstore.core.LogStoreOptions
import ru.garde.logstore.core.LogVerifyIssue
import ru.garde.logstore.core.LogVerifyIssueKind
import ru.garde.logstore.core.LogVerifyResult
import ru.garde.logstore.core.PartialRecordException
import ru.garde.logstore.core.UnsupportedLogVersionException
import ru.garde.logstore.format.BinaryLogFormat
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.isDirectory

internal class JvmGardeLogStore private constructor(
    private val dataFile: Path,
    private val indexFile: Path,
    private val options: LogStoreOptions,
    private val dataAccess: RandomAccessFile,
    private val indexAccess: RandomAccessFile,
) : GardeLogStore() {
    private val lock = Any()
    private val metadata = ArrayList<LogRecordMeta>()
    private val metadataById = HashMap<Long, LogRecordMeta>()
    private var nextId: Long = 1
    private var closed = false

    private val dataChannel get() = dataAccess.channel
    private val indexChannel get() = indexAccess.channel

    override fun append(
        type: Int,
        payload: ByteArray,
        timestampMillis: Long,
        flags: Int,
    ): Long = synchronized(lock) {
        ensureOpen()
        val id = nextId
        if (id == Long.MAX_VALUE) {
            throw IllegalStateException("Record id space is exhausted.")
        }
        append(
            LogRecord(
                id = id,
                timestampMillis = timestampMillis,
                type = type,
                flags = flags,
                payload = payload,
            ),
        )
    }

    override fun append(record: LogRecord): Long = synchronized(lock) {
        ensureOpen()
        require(record.id > 0) { "Record id must be positive." }
        require(record.payload.size <= options.maxPayloadBytes) {
            "Payload size ${record.payload.size} exceeds maxPayloadBytes=${options.maxPayloadBytes}."
        }

        val lastId = metadata.lastOrNull()?.id ?: 0L
        require(record.id > lastId) { "Record id ${record.id} must be greater than the last id $lastId." }

        val safeRecord = record.copy(payload = record.payload.copyOf())
        val offset = dataChannel.size()
        val encodedRecord = BinaryLogFormat.encodeRecord(safeRecord, options.maxPayloadBytes)
        val totalLength = encodedRecord.remaining()

        dataChannel.position(offset)
        BinaryLogFormat.writeFully(dataChannel, encodedRecord)

        val meta = LogRecordMeta(
            id = safeRecord.id,
            timestampMillis = safeRecord.timestampMillis,
            type = safeRecord.type,
            flags = safeRecord.flags,
            offset = offset,
            length = totalLength,
        )
        indexChannel.position(indexChannel.size())
        BinaryLogFormat.writeFully(indexChannel, BinaryLogFormat.encodeIndexEntry(meta))

        metadata += meta
        metadataById[meta.id] = meta
        nextId = safeRecord.id + 1

        if (options.flushOnAppend) {
            flush()
        }

        safeRecord.id
    }

    override fun readLast(limit: Int): List<LogRecord> = synchronized(lock) {
        ensureOpen()
        require(limit >= 0) { "Limit must not be negative." }
        metadata.takeLast(limit).map(::readRecord)
    }

    override fun readAll(limit: Int): List<LogRecord> = synchronized(lock) {
        ensureOpen()
        require(limit >= 0) { "Limit must not be negative." }
        metadata.take(limit).map(::readRecord)
    }

    override fun readById(id: Long): LogRecord? = synchronized(lock) {
        ensureOpen()
        metadataById[id]?.let(::readRecord)
    }

    override fun readRange(startId: Long, limit: Int): List<LogRecord> = synchronized(lock) {
        ensureOpen()
        metadataRangeFrom(startId, limit).map(::readRecord)
    }

    override fun readAfter(id: Long, limit: Int): List<LogRecord> = synchronized(lock) {
        ensureOpen()
        metadataAfterId(id, limit).map(::readRecord)
    }

    override fun readBefore(id: Long, limit: Int): List<LogRecord> = synchronized(lock) {
        ensureOpen()
        metadataBeforeId(id, limit).map(::readRecord)
    }

    override fun metadataLast(limit: Int): List<LogRecordMeta> = synchronized(lock) {
        ensureOpen()
        require(limit >= 0) { "Limit must not be negative." }
        metadata.takeLast(limit)
    }

    override fun metadataRange(startId: Long, limit: Int): List<LogRecordMeta> = synchronized(lock) {
        ensureOpen()
        metadataRangeFrom(startId, limit)
    }

    override fun metadataAfter(id: Long, limit: Int): List<LogRecordMeta> = synchronized(lock) {
        ensureOpen()
        metadataAfterId(id, limit)
    }

    override fun metadataBefore(id: Long, limit: Int): List<LogRecordMeta> = synchronized(lock) {
        ensureOpen()
        metadataBeforeId(id, limit)
    }

    override fun rebuildIndex(): Int = repairIndex()

    override fun repairIndex(): Int = synchronized(lock) {
        ensureOpen()
        val rebuilt = scanLogMetadataStrict()
        writeIndex(rebuilt)
        replaceMetadata(rebuilt)
        rebuilt.size
    }

    override fun repairPartialLastRecord(truncate: Boolean): LogRepairResult = synchronized(lock) {
        ensureOpen()
        val scan = scanLogMetadataLenient()
        val issue = scan.issue
            ?: return@synchronized LogRepairResult(
                changed = false,
                recordsRecovered = scan.entries.size,
                truncatedBytes = 0,
            )

        val verifyIssue = toLogFileIssue(issue)
        if (issue !is PartialRecordException || !truncate) {
            return@synchronized LogRepairResult(
                changed = false,
                recordsRecovered = scan.entries.size,
                truncatedBytes = 0,
                issues = listOf(verifyIssue),
            )
        }

        val truncateOffset = issue.offset ?: dataChannel.size()
        val truncatedBytes = (dataChannel.size() - truncateOffset).coerceAtLeast(0)
        dataChannel.truncate(truncateOffset)
        dataChannel.force(true)
        writeIndex(scan.entries)
        replaceMetadata(scan.entries)

        LogRepairResult(
            changed = truncatedBytes > 0,
            recordsRecovered = scan.entries.size,
            truncatedBytes = truncatedBytes,
            issues = listOf(verifyIssue),
        )
    }

    override fun verify(): LogVerifyResult = synchronized(lock) {
        ensureOpen()

        val issues = ArrayList<LogVerifyIssue>()
        val logScan = scanLogMetadataLenient()
        logScan.issue?.let { issues += toLogFileIssue(it) }
        issues += findIdIssues(logScan.entries)

        val indexEntries = if (!indexFile.exists()) {
            issues += IndexFileIssue(
                kind = LogVerifyIssueKind.INDEX_MISSING,
                message = "Index file $indexFile is missing.",
            )
            emptyList()
        } else {
            try {
                BinaryLogFormat.readIndexEntries(indexChannel, indexFile)
            } catch (exception: LogStoreException) {
                issues += toIndexIssue(exception)
                emptyList()
            }
        }

        if (logScan.issue == null && (indexEntries.isNotEmpty() || logScan.entries.isNotEmpty())) {
            val maxSize = maxOf(indexEntries.size, logScan.entries.size)
            for (index in 0 until maxSize) {
                val expected = logScan.entries.getOrNull(index)
                val actual = indexEntries.getOrNull(index)
                if (expected != actual) {
                    issues += IndexMismatchIssue(expected = expected, actual = actual)
                    break
                }
            }
        }

        if (issues.isEmpty()) {
            LogVerifyResult.valid(
                recordCount = logScan.entries.size,
                indexEntryCount = indexEntries.size,
            )
        } else {
            LogVerifyResult.invalid(
                recordCount = logScan.entries.size,
                indexEntryCount = indexEntries.size,
                issues = issues,
            )
        }
    }

    override fun flush() = synchronized(lock) {
        ensureOpen()
        dataChannel.force(true)
        indexChannel.force(true)
    }

    override fun close() {
        synchronized(lock) {
            if (closed) {
                return
            }

            var failure: Throwable? = null
            fun rememberFailure(block: () -> Unit) {
                try {
                    block()
                } catch (throwable: Throwable) {
                    if (failure == null) {
                        failure = throwable
                    } else {
                        failure?.addSuppressed(throwable)
                    }
                }
            }

            rememberFailure { dataChannel.force(true) }
            rememberFailure { indexChannel.force(true) }
            rememberFailure { dataAccess.close() }
            rememberFailure { indexAccess.close() }
            closed = true

            failure?.let { throw it }
        }
    }

    private fun readRecord(meta: LogRecordMeta): LogRecord =
        BinaryLogFormat.readRecord(
            channel = dataChannel,
            offset = meta.offset,
            fileSize = dataChannel.size(),
            maxPayloadBytes = options.maxPayloadBytes,
        ).record

    private fun metadataRangeFrom(startId: Long, limit: Int): List<LogRecordMeta> {
        require(limit >= 0) { "Limit must not be negative." }
        if (limit == 0) {
            return emptyList()
        }

        val fromIndex = firstMetadataIndexAtOrAfter(startId)
        val remaining = metadata.size - fromIndex
        val toIndex = if (limit >= remaining) metadata.size else fromIndex + limit
        return metadata.subList(fromIndex, toIndex).toList()
    }

    private fun metadataAfterId(id: Long, limit: Int): List<LogRecordMeta> {
        require(limit >= 0) { "Limit must not be negative." }
        if (limit == 0) {
            return emptyList()
        }

        val fromIndex = firstMetadataIndexAfter(id)
        val remaining = metadata.size - fromIndex
        val toIndex = if (limit >= remaining) metadata.size else fromIndex + limit
        return metadata.subList(fromIndex, toIndex).toList()
    }

    private fun metadataBeforeId(id: Long, limit: Int): List<LogRecordMeta> {
        require(limit >= 0) { "Limit must not be negative." }
        if (limit == 0) {
            return emptyList()
        }

        val toIndex = firstMetadataIndexAtOrAfter(id)
        val fromIndex = if (limit >= toIndex) 0 else toIndex - limit
        return metadata.subList(fromIndex, toIndex).toList()
    }

    private fun firstMetadataIndexAtOrAfter(id: Long): Int {
        var low = 0
        var high = metadata.size
        while (low < high) {
            val middle = (low + high) ushr 1
            if (metadata[middle].id < id) {
                low = middle + 1
            } else {
                high = middle
            }
        }
        return low
    }

    private fun firstMetadataIndexAfter(id: Long): Int {
        var low = 0
        var high = metadata.size
        while (low < high) {
            val middle = (low + high) ushr 1
            if (metadata[middle].id <= id) {
                low = middle + 1
            } else {
                high = middle
            }
        }
        return low
    }

    private fun loadIndex() {
        replaceMetadata(BinaryLogFormat.readIndexEntries(indexChannel, indexFile))
    }

    private fun scanLogMetadataStrict(): List<LogRecordMeta> {
        val entries = ArrayList<LogRecordMeta>()
        BinaryLogFormat.scanLogRecords(dataChannel, dataFile, options.maxPayloadBytes) { decoded ->
            entries += decoded.meta
        }
        return entries
    }

    private fun scanLogMetadataLenient(): LogScanSnapshot {
        val entries = ArrayList<LogRecordMeta>()
        val issue = try {
            BinaryLogFormat.scanLogRecords(dataChannel, dataFile, options.maxPayloadBytes) { decoded ->
                entries += decoded.meta
            }
            null
        } catch (exception: LogStoreException) {
            exception
        }
        return LogScanSnapshot(entries = entries, issue = issue)
    }

    private fun writeIndex(entries: List<LogRecordMeta>) {
        indexChannel.truncate(0)
        BinaryLogFormat.writeIndexHeader(indexChannel)
        entries.forEach { meta ->
            BinaryLogFormat.writeFully(indexChannel, BinaryLogFormat.encodeIndexEntry(meta))
        }
        indexChannel.force(true)
    }

    private fun replaceMetadata(entries: List<LogRecordMeta>) {
        metadata.clear()
        metadata.addAll(entries)
        metadataById.clear()
        entries.forEach { meta ->
            metadataById[meta.id] = meta
        }
        nextId = (entries.lastOrNull()?.id ?: 0L) + 1L
    }

    private fun findIdIssues(entries: List<LogRecordMeta>): List<LogVerifyIssue> {
        val issues = ArrayList<LogVerifyIssue>()
        val seen = HashSet<Long>()
        var previousId: Long? = null

        for (entry in entries) {
            if (!seen.add(entry.id)) {
                issues += LogFileIssue(
                    kind = LogVerifyIssueKind.DUPLICATE_ID,
                    message = "Duplicate record id ${entry.id}.",
                    offset = entry.offset,
                )
            }
            val previous = previousId
            if (previous != null && entry.id <= previous) {
                issues += LogFileIssue(
                    kind = LogVerifyIssueKind.NON_MONOTONIC_ID,
                    message = "Record id ${entry.id} is not greater than previous id $previous.",
                    offset = entry.offset,
                )
            }
            previousId = entry.id
        }

        return issues
    }

    private fun toLogFileIssue(exception: LogStoreException): LogFileIssue {
        val kind = when (exception) {
            is PartialRecordException -> LogVerifyIssueKind.PARTIAL_LAST_RECORD
            is UnsupportedLogVersionException -> LogVerifyIssueKind.UNSUPPORTED_VERSION
            is InvalidLogFormatException -> LogVerifyIssueKind.INVALID_MAGIC
            is CorruptedRecordException -> LogVerifyIssueKind.CORRUPTED_RECORD
            else -> LogVerifyIssueKind.CORRUPTED_RECORD
        }
        val offset = (exception as? CorruptedRecordException)?.offset
        return LogFileIssue(
            kind = kind,
            message = exception.message ?: "Invalid log file.",
            offset = offset,
        )
    }

    private fun toIndexIssue(exception: LogStoreException): IndexFileIssue =
        IndexFileIssue(
            kind = LogVerifyIssueKind.INDEX_CORRUPT,
            message = exception.message ?: "Invalid index file.",
        )

    private fun hasFatalLogIssue(result: LogVerifyResult): Boolean =
        result.issues.any { issue ->
            issue.kind == LogVerifyIssueKind.INVALID_MAGIC ||
                issue.kind == LogVerifyIssueKind.UNSUPPORTED_VERSION ||
                issue.kind == LogVerifyIssueKind.CORRUPTED_RECORD ||
                issue.kind == LogVerifyIssueKind.PARTIAL_LAST_RECORD ||
                issue.kind == LogVerifyIssueKind.DUPLICATE_ID ||
                issue.kind == LogVerifyIssueKind.NON_MONOTONIC_ID
        }

    private fun ensureOpen() {
        if (closed) {
            throw LogStoreClosedException()
        }
    }

    private data class LogScanSnapshot(
        val entries: List<LogRecordMeta>,
        val issue: LogStoreException?,
    )

    companion object {
        fun open(
            directory: Path,
            name: String,
            options: LogStoreOptions,
        ): JvmGardeLogStore {
            require(options.maxPayloadBytes > 0) { "maxPayloadBytes must be positive." }
            require(name.isNotBlank()) { "Store name must not be blank." }
            require('/' !in name && '\\' !in name) { "Store name must not contain path separators." }

            if (!directory.exists()) {
                if (!options.createIfMissing) {
                    throw NoSuchFileException(directory.toString())
                }
                Files.createDirectories(directory)
            }
            require(directory.isDirectory()) { "Store directory must be a directory: $directory." }

            val dataFile = directory.resolve("$name.glog")
            val indexFile = directory.resolve("$name.gidx")
            val dataExisted = dataFile.exists()
            val indexExisted = indexFile.exists()

            if (!dataExisted && !options.createIfMissing) {
                throw NoSuchFileException(dataFile.toString())
            }

            val dataAccess = RandomAccessFile(dataFile.toFile(), "rw")
            val indexAccess = RandomAccessFile(indexFile.toFile(), "rw")
            val store = JvmGardeLogStore(
                dataFile = dataFile,
                indexFile = indexFile,
                options = options,
                dataAccess = dataAccess,
                indexAccess = indexAccess,
            )

            try {
                if (store.dataChannel.size() == 0L) {
                    BinaryLogFormat.writeLogHeader(store.dataChannel)
                    store.dataChannel.force(true)
                }
                BinaryLogFormat.validateLogHeader(store.dataChannel, dataFile)

                if (!indexExisted) {
                    if (!options.rebuildIndexIfMissing) {
                        throw NoSuchFileException(indexFile.toString())
                    }
                    store.repairIndex()
                } else {
                    try {
                        store.loadIndex()
                    } catch (exception: LogStoreException) {
                        if (!options.rebuildIndexIfCorrupt) {
                            throw exception
                        }
                        store.repairIndex()
                    }
                }

                if (options.verifyOnOpen || options.rebuildIndexIfOutOfSync) {
                    var result = store.verify()
                    if (store.hasFatalLogIssue(result)) {
                        val message = result.issues.joinToString("; ") { it.message }
                        throw CorruptedRecordException("Verification failed: $message")
                    }

                    val outOfSync = result.issues.any { it.kind == LogVerifyIssueKind.INDEX_OUT_OF_SYNC }
                    if (outOfSync && options.rebuildIndexIfOutOfSync) {
                        store.repairIndex()
                        result = store.verify()
                    }

                    if (options.verifyOnOpen && !result.isValid) {
                        val message = result.issues.joinToString("; ") { it.message }
                        throw CorruptedRecordException("Verification failed: $message")
                    }
                }

                return store
            } catch (throwable: Throwable) {
                runCatching { store.close() }
                throw throwable
            }
        }
    }
}