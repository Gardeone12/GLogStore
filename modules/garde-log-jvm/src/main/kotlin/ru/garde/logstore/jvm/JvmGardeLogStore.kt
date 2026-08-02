package ru.garde.logstore.jvm

import ru.garde.logstore.GardeLogStore
import ru.garde.logstore.core.CorruptedRecordException
import ru.garde.logstore.core.DurabilityMode
import ru.garde.logstore.core.IndexFileIssue
import ru.garde.logstore.core.IndexMismatchIssue
import ru.garde.logstore.core.InvalidLogFormatException
import ru.garde.logstore.core.LogFileIssue
import ru.garde.logstore.core.LogRecord
import ru.garde.logstore.core.LogRecordMeta
import ru.garde.logstore.core.LogRepairResult
import ru.garde.logstore.core.LogStoreClosedException
import ru.garde.logstore.core.LogStoreException
import ru.garde.logstore.core.LogStoreLockedException
import ru.garde.logstore.core.LogStoreOptions
import ru.garde.logstore.core.LogVerifyIssue
import ru.garde.logstore.core.LogVerifyIssueKind
import ru.garde.logstore.core.LogVerifyResult
import ru.garde.logstore.core.PartialRecordException
import ru.garde.logstore.core.ReadOnlyLogStoreException
import ru.garde.logstore.core.UnsupportedLogVersionException
import ru.garde.logstore.format.BinaryLogFormat
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.util.UUID
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write
import kotlin.io.path.exists
import kotlin.io.path.isDirectory

/** JVM reference implementation backed by one data file and one fixed-record index. */
internal class JvmGardeLogStore private constructor(
    private val dataFile: Path,
    private val indexFile: Path,
    private val options: LogStoreOptions,
    private val dataChannel: FileChannel,
    private var indexChannel: FileChannel?,
    private val lockChannel: FileChannel?,
    private val writerFileLock: FileLock?,
) : GardeLogStore() {
    private val accessLock = ReentrantReadWriteLock()

    @Volatile
    private var closed = false
    private var indexedRecordCount = 0L
    private var lastId = 0L

    override fun append(
        type: Int,
        payload: ByteArray,
        timestampMillis: Long,
        flags: Int,
    ): Long =
        withWriteAccess {
            if (lastId == Long.MAX_VALUE) {
                throw IllegalStateException("Record id space is exhausted.")
            }
            appendLocked(
                LogRecord(
                    id = Math.addExact(lastId, 1L),
                    timestampMillis = timestampMillis,
                    type = type,
                    flags = flags,
                    payload = payload,
                ),
            )
        }

    override fun append(record: LogRecord): Long = withWriteAccess { appendLocked(record) }

    private fun appendLocked(record: LogRecord): Long {
        require(record.id > 0) { "Record id must be positive." }
        require(record.id > lastId) { "Record id ${record.id} must be greater than the last id $lastId." }
        require(record.payload.size <= options.maxPayloadBytes) {
            "Payload size ${record.payload.size} exceeds maxPayloadBytes=${options.maxPayloadBytes}."
        }

        val safeRecord = record.copy(payload = record.payload.copyOf())
        val originalDataSize = dataChannel.size()
        val targetIndex = requireIndexChannel()
        val originalIndexSize = targetIndex.size()
        val expectedIndexSize = checkedIndexSize(indexedRecordCount)
        if (originalIndexSize != expectedIndexSize) {
            throw InvalidLogFormatException(
                "Index size changed unexpectedly: expected $expectedIndexSize, found $originalIndexSize.",
            )
        }

        val encodedRecord = BinaryLogFormat.encodeRecord(safeRecord, options.maxPayloadBytes)
        val totalLength = encodedRecord.remaining()
        val recordEnd =
            try {
                Math.addExact(originalDataSize, totalLength.toLong())
            } catch (exception: ArithmeticException) {
                throw IllegalStateException("Appending this record would overflow the data file offset.", exception)
            }
        if (recordEnd < 0) {
            throw IllegalStateException("Appending this record would create a negative file offset.")
        }

        try {
            dataChannel.position(originalDataSize)
            BinaryLogFormat.writeFully(dataChannel, encodedRecord)
            if (effectiveDurability() != DurabilityMode.NONE) {
                dataChannel.force(true)
            }

            val meta =
                LogRecordMeta(
                    id = safeRecord.id,
                    timestampMillis = safeRecord.timestampMillis,
                    type = safeRecord.type,
                    flags = safeRecord.flags,
                    offset = originalDataSize,
                    length = totalLength,
                )
            targetIndex.position(originalIndexSize)
            BinaryLogFormat.writeFully(targetIndex, BinaryLogFormat.encodeIndexEntry(meta))
            if (effectiveDurability() == DurabilityMode.DATA_AND_INDEX) {
                targetIndex.force(true)
            }

            indexedRecordCount = Math.addExact(indexedRecordCount, 1L)
            lastId = safeRecord.id
            return safeRecord.id
        } catch (exception: Exception) {
            rollbackAppend(originalDataSize, originalIndexSize, exception)
            throw exception
        }
    }

    override fun readLast(limit: Int): List<LogRecord> =
        withReadAccess {
            val count = materializedCount(indexedRecordCount, limit)
            val start = indexedRecordCount - count
            recordsByOrdinal(start, count)
        }

    override fun readAll(limit: Int): List<LogRecord> =
        withReadAccess {
            val count = materializedCount(indexedRecordCount, limit)
            recordsByOrdinal(0, count)
        }

    override fun readById(id: Long): LogRecord? =
        withReadAccess {
            findOrdinal(id)?.let { ordinal -> readRecord(readMeta(ordinal)) }
        }

    override fun readRange(
        startId: Long,
        limit: Int,
    ): List<LogRecord> =
        withReadAccess {
            val start = lowerBound(startId, strict = false)
            recordsByOrdinal(start, materializedCount(indexedRecordCount - start, limit))
        }

    override fun readAfter(
        id: Long,
        limit: Int,
    ): List<LogRecord> =
        withReadAccess {
            val start = lowerBound(id, strict = true)
            recordsByOrdinal(start, materializedCount(indexedRecordCount - start, limit))
        }

    override fun readBefore(
        id: Long,
        limit: Int,
    ): List<LogRecord> =
        withReadAccess {
            val end = lowerBound(id, strict = false)
            val count = materializedCount(end, limit)
            recordsByOrdinal(end - count, count)
        }

    override fun metadataLast(limit: Int): List<LogRecordMeta> =
        withReadAccess {
            val count = materializedCount(indexedRecordCount, limit)
            metadataByOrdinal(indexedRecordCount - count, count)
        }

    override fun metadataRange(
        startId: Long,
        limit: Int,
    ): List<LogRecordMeta> =
        withReadAccess {
            val start = lowerBound(startId, strict = false)
            metadataByOrdinal(start, materializedCount(indexedRecordCount - start, limit))
        }

    override fun metadataAfter(
        id: Long,
        limit: Int,
    ): List<LogRecordMeta> =
        withReadAccess {
            val start = lowerBound(id, strict = true)
            metadataByOrdinal(start, materializedCount(indexedRecordCount - start, limit))
        }

    override fun metadataBefore(
        id: Long,
        limit: Int,
    ): List<LogRecordMeta> =
        withReadAccess {
            val end = lowerBound(id, strict = false)
            val count = materializedCount(end, limit)
            metadataByOrdinal(end - count, count)
        }

    override fun streamRecords(
        startId: Long,
        limit: Long,
    ): Sequence<LogRecord> = ordinalSequence(startId, limit) { ordinal -> readRecord(readMeta(ordinal)) }

    override fun streamMetadata(
        startId: Long,
        limit: Long,
    ): Sequence<LogRecordMeta> = ordinalSequence(startId, limit, ::readMeta)

    override fun rebuildIndex(): Int = repairIndex()

    override fun repairIndex(): Int =
        withWriteAccess {
            val count = rebuildIndexAtomically()
            refreshIndexState()
            checkedIntCount(count, "recovered record count")
        }

    override fun repairPartialLastRecord(truncate: Boolean): LogRepairResult =
        withWriteAccess {
            val scan = scanLogLenient()
            val issue =
                scan.issue
                    ?: return@withWriteAccess LogRepairResult(
                        changed = false,
                        recordsRecovered = checkedIntCount(scan.count, "recovered record count"),
                        truncatedBytes = 0,
                    )

            val verifyIssue = toLogFileIssue(issue)
            if (issue !is PartialRecordException || !truncate) {
                return@withWriteAccess LogRepairResult(
                    changed = false,
                    recordsRecovered = checkedIntCount(scan.count, "recovered record count"),
                    truncatedBytes = 0,
                    issues = listOf(verifyIssue),
                )
            }

            val oldSize = dataChannel.size()
            val truncatedBytes = oldSize - scan.safeEndOffset
            dataChannel.truncate(scan.safeEndOffset)
            dataChannel.force(true)
            rebuildIndexAtomically()
            refreshIndexState()
            LogRepairResult(
                changed = truncatedBytes > 0,
                recordsRecovered = checkedIntCount(scan.count, "recovered record count"),
                truncatedBytes = truncatedBytes,
                issues = listOf(verifyIssue),
            )
        }

    override fun verify(): LogVerifyResult = withReadAccess { verifyLocked() }

    private fun verifyLocked(): LogVerifyResult {
        val issues = ArrayList<LogVerifyIssue>()
        var logCount = 0L
        var indexCount = 0L
        var mismatchReported = false
        var logScanCompleted = false
        var previousId = 0L

        try {
            indexCount = BinaryLogFormat.indexEntryCount(requireIndexChannel(), indexFile)
        } catch (exception: LogStoreException) {
            issues += toIndexIssue(exception)
        }

        try {
            BinaryLogFormat.scanLogRecords(dataChannel, dataFile, options.maxPayloadBytes) { decoded ->
                if (decoded.meta.id <= previousId) {
                    issues +=
                        LogFileIssue(
                            kind =
                                if (decoded.meta.id == previousId) {
                                    LogVerifyIssueKind.DUPLICATE_ID
                                } else {
                                    LogVerifyIssueKind.NON_MONOTONIC_ID
                                },
                            message = "Record id ${decoded.meta.id} is not greater than previous id $previousId.",
                            offset = decoded.meta.offset,
                        )
                }
                previousId = decoded.meta.id
                if (!mismatchReported) {
                    val indexed =
                        if (logCount < indexCount) {
                            runCatching { readMeta(logCount) }.getOrNull()
                        } else {
                            null
                        }
                    if (indexed != decoded.meta) {
                        issues += IndexMismatchIssue(expected = decoded.meta, actual = indexed)
                        mismatchReported = true
                    }
                }
                logCount = Math.addExact(logCount, 1L)
            }
            logScanCompleted = true
        } catch (exception: LogStoreException) {
            issues += toLogFileIssue(exception)
        }

        if (logScanCompleted && !mismatchReported && indexCount != logCount) {
            val extra = if (indexCount > logCount) runCatching { readMeta(logCount) }.getOrNull() else null
            issues += IndexMismatchIssue(expected = null, actual = extra)
        }

        val result =
            LogVerifyResult(
                isValid = issues.isEmpty(),
                recordCount = checkedReportCount(logCount),
                indexEntryCount = checkedReportCount(indexCount),
                issues = issues,
            )
        return result
    }

    override fun flush() =
        withWriteAccess {
            dataChannel.force(true)
            requireIndexChannel().force(true)
        }

    override fun close() {
        accessLock.write {
            if (closed) return
            closed = true

            var failure: Exception? = null

            fun closeStep(block: () -> Unit) {
                try {
                    block()
                } catch (exception: Exception) {
                    if (failure == null) failure = exception else failure?.addSuppressed(exception)
                }
            }

            if (!options.readOnly) {
                closeStep { dataChannel.force(true) }
                indexChannel?.let { channel -> closeStep { channel.force(true) } }
            }
            indexChannel?.let { channel -> closeStep { channel.close() } }
            closeStep { dataChannel.close() }
            writerFileLock?.let { fileLock -> closeStep { fileLock.release() } }
            lockChannel?.let { channel -> closeStep { channel.close() } }
            failure?.let { throw it }
        }
    }

    private fun readRecord(meta: LogRecordMeta): LogRecord {
        val end = BinaryLogFormat.checkedRecordEnd(meta)
        if (end > dataChannel.size()) {
            throw InvalidLogFormatException("Index entry for id ${meta.id} lies outside $dataFile.")
        }
        val decoded =
            BinaryLogFormat.readRecord(
                channel = dataChannel,
                offset = meta.offset,
                fileSize = dataChannel.size(),
                maxPayloadBytes = options.maxPayloadBytes,
            )
        if (decoded.meta != meta) {
            throw InvalidLogFormatException("Index entry for id ${meta.id} does not match the data record.")
        }
        return decoded.record
    }

    private fun recordsByOrdinal(
        start: Long,
        count: Int,
    ): List<LogRecord> = List(count) { offset -> readRecord(readMeta(start + offset)) }

    private fun metadataByOrdinal(
        start: Long,
        count: Int,
    ): List<LogRecordMeta> = List(count) { offset -> readMeta(start + offset) }

    private fun readMeta(ordinal: Long): LogRecordMeta = BinaryLogFormat.readIndexEntry(requireIndexChannel(), indexFile, ordinal)

    private fun <T> ordinalSequence(
        startId: Long,
        limit: Long,
        read: (Long) -> T,
    ): Sequence<T> =
        sequence {
            var ordinal = withReadAccess { lowerBound(startId, strict = false) }
            var remaining = limit
            while (remaining > 0) {
                val item =
                    withReadAccess {
                        if (ordinal >= indexedRecordCount) null else read(ordinal)
                    } ?: break
                yield(item)
                ordinal = Math.addExact(ordinal, 1L)
                remaining--
            }
        }

    private fun findOrdinal(id: Long): Long? {
        val ordinal = lowerBound(id, strict = false)
        return ordinal.takeIf { it < indexedRecordCount && readMeta(it).id == id }
    }

    private fun lowerBound(
        id: Long,
        strict: Boolean,
    ): Long {
        var low = 0L
        var high = indexedRecordCount
        while (low < high) {
            val middle = low + ((high - low) ushr 1)
            val middleId = readMeta(middle).id
            val advance = if (strict) middleId <= id else middleId < id
            if (advance) low = middle + 1 else high = middle
        }
        return low
    }

    private fun materializedCount(
        available: Long,
        requested: Int,
    ): Int {
        require(requested >= 0) { "Limit must not be negative." }
        val actual = minOf(available, requested.toLong())
        require(actual <= options.maxListRecords) {
            "Request would materialize $actual records; maxListRecords=${options.maxListRecords}. Use records() instead."
        }
        return actual.toInt()
    }

    private fun rollbackAppend(
        dataSize: Long,
        indexSize: Long,
        original: Exception,
    ) {
        fun rollback(block: () -> Unit) {
            try {
                block()
            } catch (rollbackFailure: Exception) {
                original.addSuppressed(rollbackFailure)
            }
        }
        rollback { dataChannel.truncate(dataSize) }
        rollback { requireIndexChannel().truncate(indexSize) }
        rollback { dataChannel.force(true) }
        rollback { requireIndexChannel().force(true) }
    }

    private fun rebuildIndexAtomically(): Long {
        val tempFile = indexFile.resolveSibling("${indexFile.fileName}.tmp-${UUID.randomUUID()}")
        var count = 0L
        try {
            FileChannel.open(
                tempFile,
                StandardOpenOption.CREATE_NEW,
                StandardOpenOption.READ,
                StandardOpenOption.WRITE,
            ).use { temporaryIndex ->
                BinaryLogFormat.writeIndexHeader(temporaryIndex)
                BinaryLogFormat.scanLogRecords(dataChannel, dataFile, options.maxPayloadBytes) { decoded ->
                    BinaryLogFormat.writeFully(temporaryIndex, BinaryLogFormat.encodeIndexEntry(decoded.meta))
                    count = Math.addExact(count, 1L)
                }
                temporaryIndex.force(true)
                validateIndexAgainstData(temporaryIndex, tempFile)
            }

            indexChannel?.close()
            indexChannel = null
            try {
                try {
                    Files.move(
                        tempFile,
                        indexFile,
                        StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING,
                    )
                } catch (_: AtomicMoveNotSupportedException) {
                    Files.move(tempFile, indexFile, StandardCopyOption.REPLACE_EXISTING)
                }
            } catch (exception: Exception) {
                reopenExistingIndex(exception)
                throw exception
            }
            indexChannel = openIndexChannel(indexFile, readOnly = false)
            return count
        } finally {
            Files.deleteIfExists(tempFile)
        }
    }

    private fun validateIndexAgainstData(
        channel: FileChannel,
        file: Path,
    ): Long {
        val count = BinaryLogFormat.indexEntryCount(channel, file)
        var expectedOffset = BinaryLogFormat.LOG_HEADER_BYTES.toLong()
        var previousId = 0L
        var ordinal = 0L
        val dataSize = dataChannel.size()
        while (ordinal < count) {
            val meta = BinaryLogFormat.readIndexEntry(channel, file, ordinal)
            if (meta.id <= previousId) {
                throw InvalidLogFormatException("Index ids are not strictly increasing at ordinal $ordinal.")
            }
            if (meta.offset != expectedOffset) {
                throw InvalidLogFormatException("Index offset mismatch at ordinal $ordinal.")
            }
            val end = BinaryLogFormat.checkedRecordEnd(meta)
            if (end > dataSize) {
                throw InvalidLogFormatException("Index entry at ordinal $ordinal lies outside the data file.")
            }
            val decoded = BinaryLogFormat.readRecord(dataChannel, meta.offset, dataSize, options.maxPayloadBytes)
            if (decoded.meta != meta) {
                throw InvalidLogFormatException("Index entry at ordinal $ordinal does not match the data file.")
            }
            previousId = meta.id
            expectedOffset = end
            ordinal += 1
        }
        if (expectedOffset != dataSize) {
            throw InvalidLogFormatException("Index does not cover the complete data file.")
        }
        return count
    }

    private fun validateIndexStructure(): Long {
        val channel = requireIndexChannel()
        val count = BinaryLogFormat.indexEntryCount(channel, indexFile)
        var previousId = 0L
        var previousEnd = BinaryLogFormat.LOG_HEADER_BYTES.toLong()
        var ordinal = 0L
        while (ordinal < count) {
            val meta = BinaryLogFormat.readIndexEntry(channel, indexFile, ordinal)
            val end = BinaryLogFormat.checkedRecordEnd(meta)
            if (meta.id <= previousId || meta.offset != previousEnd) {
                throw InvalidLogFormatException("Unsafe index entry at ordinal $ordinal.")
            }
            previousId = meta.id
            previousEnd = end
            ordinal += 1
        }
        return count
    }

    private fun refreshIndexState() {
        indexedRecordCount = validateIndexStructure()
        lastId = if (indexedRecordCount == 0L) 0L else readMeta(indexedRecordCount - 1).id
    }

    private fun scanLogLenient(): LogScanSnapshot {
        var count = 0L
        var safeEnd = BinaryLogFormat.LOG_HEADER_BYTES.toLong()
        var previousId = 0L
        val issue =
            try {
                BinaryLogFormat.scanLogRecords(dataChannel, dataFile, options.maxPayloadBytes) { decoded ->
                    if (decoded.meta.id <= previousId) {
                        throw CorruptedRecordException(
                            "Record id ${decoded.meta.id} is not greater than previous id $previousId.",
                            decoded.meta.offset,
                        )
                    }
                    previousId = decoded.meta.id
                    safeEnd = decoded.nextOffset
                    count = Math.addExact(count, 1L)
                }
                null
            } catch (exception: LogStoreException) {
                exception
            }
        return LogScanSnapshot(count, safeEnd, issue)
    }

    private fun effectiveDurability(): DurabilityMode = if (options.flushOnAppend) DurabilityMode.DATA_AND_INDEX else options.durabilityMode

    private fun checkedIndexSize(count: Long): Long =
        try {
            Math.addExact(
                BinaryLogFormat.INDEX_HEADER_BYTES.toLong(),
                Math.multiplyExact(count, BinaryLogFormat.INDEX_ENTRY_BYTES.toLong()),
            )
        } catch (exception: ArithmeticException) {
            throw InvalidLogFormatException("Index entry count $count overflows the file size.", exception)
        }

    private fun checkedIntCount(
        value: Long,
        label: String,
    ): Int {
        if (value > Int.MAX_VALUE) throw IllegalStateException("$label $value exceeds the legacy Int API.")
        return value.toInt()
    }

    private fun checkedReportCount(value: Long): Int = value.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

    private fun reopenExistingIndex(original: Exception) {
        if (!indexFile.exists()) return
        try {
            indexChannel = openIndexChannel(indexFile, options.readOnly)
        } catch (reopenFailure: Exception) {
            original.addSuppressed(reopenFailure)
        }
    }

    private fun requireIndexChannel(): FileChannel = indexChannel ?: throw IOException("Index channel is not available for $indexFile.")

    private inline fun <T> withReadAccess(block: () -> T): T =
        accessLock.read {
            ensureOpen()
            block()
        }

    private inline fun <T> withWriteAccess(block: () -> T): T =
        accessLock.write {
            ensureOpen()
            ensureWritable()
            block()
        }

    private fun ensureOpen() {
        if (closed) throw LogStoreClosedException()
    }

    private fun ensureWritable() {
        if (options.readOnly) throw ReadOnlyLogStoreException()
    }

    private fun toLogFileIssue(exception: LogStoreException): LogFileIssue {
        val kind =
            when (exception) {
                is PartialRecordException -> LogVerifyIssueKind.PARTIAL_LAST_RECORD
                is UnsupportedLogVersionException -> LogVerifyIssueKind.UNSUPPORTED_VERSION
                is InvalidLogFormatException -> LogVerifyIssueKind.INVALID_MAGIC
                is CorruptedRecordException ->
                    when {
                        exception.message.orEmpty().contains("record id", ignoreCase = true) ->
                            LogVerifyIssueKind.INVALID_ID
                        exception.message.orEmpty().contains("CRC32", ignoreCase = true) ->
                            LogVerifyIssueKind.CRC_MISMATCH
                        exception.message.orEmpty().contains("length", ignoreCase = true) ->
                            LogVerifyIssueKind.INVALID_LENGTH
                        else -> LogVerifyIssueKind.CORRUPTED_RECORD
                    }
                else -> LogVerifyIssueKind.CORRUPTED_RECORD
            }
        return LogFileIssue(
            kind = kind,
            message = exception.message ?: "Invalid log file.",
            offset = (exception as? CorruptedRecordException)?.offset,
        )
    }

    private fun toIndexIssue(exception: LogStoreException): IndexFileIssue =
        IndexFileIssue(LogVerifyIssueKind.INDEX_CORRUPT, exception.message ?: "Invalid index file.")

    private fun hasFatalLogIssue(result: LogVerifyResult): Boolean =
        result.issues.any { issue ->
            issue.kind == LogVerifyIssueKind.INVALID_MAGIC ||
                issue.kind == LogVerifyIssueKind.UNSUPPORTED_VERSION ||
                issue.kind == LogVerifyIssueKind.INVALID_ID ||
                issue.kind == LogVerifyIssueKind.INVALID_LENGTH ||
                issue.kind == LogVerifyIssueKind.CRC_MISMATCH ||
                issue.kind == LogVerifyIssueKind.CORRUPTED_RECORD ||
                issue.kind == LogVerifyIssueKind.PARTIAL_LAST_RECORD ||
                issue.kind == LogVerifyIssueKind.DUPLICATE_ID ||
                issue.kind == LogVerifyIssueKind.NON_MONOTONIC_ID
        }

    private data class LogScanSnapshot(
        val count: Long,
        val safeEndOffset: Long,
        val issue: LogStoreException?,
    )

    companion object {
        fun open(
            directory: Path,
            name: String,
            options: LogStoreOptions,
        ): JvmGardeLogStore {
            validateOptions(options)
            validateStoreName(name)

            val normalizedDirectory = directory.toAbsolutePath().normalize()
            if (!normalizedDirectory.exists()) {
                if (!options.createIfMissing || options.readOnly) {
                    throw NoSuchFileException(normalizedDirectory.toString())
                }
                Files.createDirectories(normalizedDirectory)
            }
            require(normalizedDirectory.isDirectory()) {
                "Store directory must be a directory: $normalizedDirectory."
            }

            val dataFile = normalizedDirectory.resolve("$name.glog").normalize()
            val indexFile = normalizedDirectory.resolve("$name.gidx").normalize()
            val lockFile = normalizedDirectory.resolve("$name.lock").normalize()
            require(dataFile.parent == normalizedDirectory && indexFile.parent == normalizedDirectory) {
                "Store name resolves outside the selected directory."
            }

            var lockChannel: FileChannel? = null
            var fileLock: FileLock? = null
            var dataChannel: FileChannel? = null
            var indexChannel: FileChannel? = null
            var store: JvmGardeLogStore? = null
            try {
                if (!options.readOnly) {
                    lockChannel = FileChannel.open(lockFile, StandardOpenOption.CREATE, StandardOpenOption.WRITE)
                    fileLock =
                        try {
                            lockChannel.tryLock()
                        } catch (exception: OverlappingFileLockException) {
                            throw LogStoreLockedException("Store '$name' is already open for writing.", exception)
                        }
                    if (fileLock == null) {
                        throw LogStoreLockedException("Store '$name' is already open for writing.")
                    }
                }

                val dataExisted = dataFile.exists()
                val indexExisted = indexFile.exists()
                if (!dataExisted && (!options.createIfMissing || options.readOnly)) {
                    throw NoSuchFileException(dataFile.toString())
                }
                if (options.readOnly && !indexExisted) {
                    throw NoSuchFileException(indexFile.toString())
                }
                if (!indexExisted && !options.rebuildIndexIfMissing) {
                    throw NoSuchFileException(indexFile.toString())
                }

                dataChannel = openDataChannel(dataFile, options.readOnly, options.createIfMissing)
                if (!dataExisted) {
                    BinaryLogFormat.writeLogHeader(dataChannel)
                    dataChannel.force(true)
                }
                BinaryLogFormat.validateLogHeader(dataChannel, dataFile)

                if (indexExisted) {
                    indexChannel = openIndexChannel(indexFile, options.readOnly)
                }
                store =
                    JvmGardeLogStore(
                        dataFile,
                        indexFile,
                        options,
                        dataChannel,
                        indexChannel,
                        lockChannel,
                        fileLock,
                    )

                if (!indexExisted) {
                    store.rebuildIndexAtomically()
                    store.refreshIndexState()
                } else {
                    try {
                        store.refreshIndexState()
                    } catch (exception: LogStoreException) {
                        if (options.readOnly || !options.rebuildIndexIfCorrupt) throw exception
                        store.rebuildIndexAtomically()
                        store.refreshIndexState()
                    }
                }

                if (options.verifyOnOpen || options.rebuildIndexIfOutOfSync) {
                    var verification = store.verifyLocked()
                    if (store.hasFatalLogIssue(verification)) {
                        throw CorruptedRecordException(
                            "Verification failed: ${verification.issues.joinToString("; ") { it.message }}",
                        )
                    }
                    val outOfSync = verification.issues.any { it.kind == LogVerifyIssueKind.INDEX_OUT_OF_SYNC }
                    if (outOfSync && options.rebuildIndexIfOutOfSync && !options.readOnly) {
                        store.rebuildIndexAtomically()
                        store.refreshIndexState()
                        verification = store.verifyLocked()
                    }
                    if (options.verifyOnOpen && !verification.isValid) {
                        throw CorruptedRecordException(
                            "Verification failed: ${verification.issues.joinToString("; ") { it.message }}",
                        )
                    }
                }
                return store
            } catch (exception: Exception) {
                if (store != null) {
                    try {
                        store.close()
                    } catch (closeFailure: Exception) {
                        exception.addSuppressed(closeFailure)
                    }
                } else {
                    closeOnFailure(indexChannel, dataChannel, fileLock, lockChannel, exception)
                }
                throw exception
            }
        }

        private fun validateOptions(options: LogStoreOptions) {
            require(options.maxPayloadBytes in 1..BinaryLogFormat.MAX_PAYLOAD_BYTES) {
                "maxPayloadBytes must be between 1 and ${BinaryLogFormat.MAX_PAYLOAD_BYTES}."
            }
            require(options.maxListRecords > 0) { "maxListRecords must be positive." }
        }

        private fun validateStoreName(name: String) {
            require(name.isNotBlank()) { "Store name must not be blank." }
            require(name != "." && name != "..") { "Store name must not be '.' or '..'." }
            require(name.none { it == '/' || it == '\\' || it == ':' || it.code < 0x20 || it == '\u0000' }) {
                "Store name contains a path separator, drive marker, or control character."
            }
            require(!Path.of(name).isAbsolute) { "Store name must not be an absolute path." }
        }

        private fun openDataChannel(
            file: Path,
            readOnly: Boolean,
            create: Boolean,
        ): FileChannel =
            if (readOnly) {
                FileChannel.open(file, StandardOpenOption.READ)
            } else {
                val openOptions = mutableSetOf(StandardOpenOption.READ, StandardOpenOption.WRITE)
                if (create) openOptions += StandardOpenOption.CREATE
                FileChannel.open(file, openOptions)
            }

        private fun openIndexChannel(
            file: Path,
            readOnly: Boolean,
        ): FileChannel =
            if (readOnly) {
                FileChannel.open(file, StandardOpenOption.READ)
            } else {
                FileChannel.open(file, StandardOpenOption.READ, StandardOpenOption.WRITE)
            }

        private fun closeOnFailure(
            index: FileChannel?,
            data: FileChannel?,
            fileLock: FileLock?,
            lockChannel: FileChannel?,
            original: Exception,
        ) {
            listOf<AutoCloseable?>(index, data, fileLock, lockChannel).forEach { resource ->
                try {
                    resource?.close()
                } catch (closeFailure: Exception) {
                    original.addSuppressed(closeFailure)
                }
            }
        }
    }
}
