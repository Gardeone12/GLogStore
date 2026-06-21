package ru.garde.logstore.jvm

import ru.garde.logstore.GardeLogStore
import ru.garde.logstore.core.CorruptedRecordException
import ru.garde.logstore.core.IndexFileIssue
import ru.garde.logstore.core.IndexMismatchIssue
import ru.garde.logstore.core.LogFileIssue
import ru.garde.logstore.core.LogRecord
import ru.garde.logstore.core.LogRecordMeta
import ru.garde.logstore.core.LogStoreClosedException
import ru.garde.logstore.core.LogStoreException
import ru.garde.logstore.core.LogStoreOptions
import ru.garde.logstore.core.LogVerifyIssue
import ru.garde.logstore.core.LogVerifyResult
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

    override fun metadataLast(limit: Int): List<LogRecordMeta> = synchronized(lock) {
        ensureOpen()
        require(limit >= 0) { "Limit must not be negative." }
        metadata.takeLast(limit)
    }

    override fun rebuildIndex(): Int = synchronized(lock) {
        ensureOpen()
        val rebuilt = ArrayList<LogRecordMeta>()
        BinaryLogFormat.scanLogRecords(dataChannel, dataFile, options.maxPayloadBytes) { decoded ->
            rebuilt += decoded.meta
        }

        indexChannel.truncate(0)
        BinaryLogFormat.writeIndexHeader(indexChannel)
        rebuilt.forEach { meta ->
            BinaryLogFormat.writeFully(indexChannel, BinaryLogFormat.encodeIndexEntry(meta))
        }
        indexChannel.force(true)

        replaceMetadata(rebuilt)
        rebuilt.size
    }

    override fun verify(): LogVerifyResult = synchronized(lock) {
        ensureOpen()

        val issues = ArrayList<LogVerifyIssue>()
        val scanned = ArrayList<LogRecordMeta>()
        try {
            BinaryLogFormat.scanLogRecords(dataChannel, dataFile, options.maxPayloadBytes) { decoded ->
                scanned += decoded.meta
            }
        } catch (exception: CorruptedRecordException) {
            issues += LogFileIssue(
                message = exception.message ?: "Corrupted record.",
                offset = exception.offset,
            )
        } catch (exception: LogStoreException) {
            issues += LogFileIssue(exception.message ?: "Invalid log file.")
        }

        val indexEntries = try {
            BinaryLogFormat.readIndexEntries(indexChannel, indexFile)
        } catch (exception: LogStoreException) {
            issues += IndexFileIssue(exception.message ?: "Invalid index file.")
            emptyList()
        }

        if (indexEntries.isNotEmpty() || scanned.isNotEmpty()) {
            val maxSize = maxOf(indexEntries.size, scanned.size)
            for (index in 0 until maxSize) {
                val expected = scanned.getOrNull(index)
                val actual = indexEntries.getOrNull(index)
                if (expected != actual) {
                    issues += IndexMismatchIssue(expected = expected, actual = actual)
                    break
                }
            }
        }

        if (issues.isEmpty()) {
            LogVerifyResult.valid(
                recordCount = scanned.size,
                indexEntryCount = indexEntries.size,
            )
        } else {
            LogVerifyResult.invalid(
                recordCount = scanned.size,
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

    private fun loadIndex() {
        replaceMetadata(BinaryLogFormat.readIndexEntries(indexChannel, indexFile))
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

    private fun ensureOpen() {
        if (closed) {
            throw LogStoreClosedException()
        }
    }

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

                if (!indexExisted || store.indexChannel.size() == 0L) {
                    if (!options.rebuildIndexIfMissing && store.dataChannel.size() > BinaryLogFormat.LOG_HEADER_BYTES) {
                        throw NoSuchFileException(indexFile.toString())
                    }
                    store.rebuildIndex()
                } else {
                    try {
                        store.loadIndex()
                    } catch (exception: LogStoreException) {
                        store.rebuildIndex()
                    }
                }

                if (options.verifyOnOpen) {
                    val result = store.verify()
                    if (!result.isValid) {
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
