package ru.garde.logstore

import ru.garde.logstore.core.LogRecord
import ru.garde.logstore.core.LogRecordMeta
import ru.garde.logstore.core.LogRepairResult
import ru.garde.logstore.core.LogStoreOptions
import ru.garde.logstore.core.LogVerifyResult
import java.nio.charset.Charset
import java.nio.file.Path
import java.util.ServiceLoader

/**
 * Append-only binary log store API.
 *
 * The core API stores caller-provided bytes without compression, encryption, or
 * security guarantees. JVM implementations keep a `.glog` data file and a
 * `.gidx` index file; reads that return payloads read from the data file, while
 * metadata-only methods use index metadata and do not decode payload bytes.
 */
abstract class GardeLogStore : AutoCloseable {
    /**
     * Appends one binary record and returns its assigned id.
     *
     * This mutates both the `.glog` data file and `.gidx` index file. The
     * payload array is copied before it is retained or written, so later caller
     * mutations do not alter stored bytes. Implementations may throw
     * [LogStoreException][ru.garde.logstore.core.LogStoreException],
     * [IllegalArgumentException], or I/O failures when the store cannot accept
     * the record.
     */
    abstract fun append(
        type: Int,
        payload: ByteArray,
        timestampMillis: Long = System.currentTimeMillis(),
        flags: Int = 0,
    ): Long

    /**
     * Appends a caller-created record and returns its id.
     *
     * This mutates the data and index files. The record id must be greater than
     * the last indexed id, and the payload bytes are copied before writing.
     */
    abstract fun append(record: LogRecord): Long

    /**
     * Encodes [text] with [charset], appends it as payload bytes, and returns
     * the assigned record id.
     *
     * This is only a UTF text convenience helper over [append]; it does not add
     * JSON, serialization, encryption, or any text marker to the binary format.
     */
    fun appendText(
        type: Int = LogRecordTypes.DEFAULT,
        text: String,
        timestampMillis: Long = System.currentTimeMillis(),
        flags: Int = 0,
        charset: Charset = Charsets.UTF_8,
    ): Long =
        append(
            type = type,
            payload = text.toByteArray(charset),
            timestampMillis = timestampMillis,
            flags = flags,
        )

    /**
     * Reads up to [limit] latest records in ascending append order.
     *
     * The implementation selects records from index metadata, then reads the
     * selected payload bytes from `.glog`. [limit] must not be negative.
     */
    abstract fun readLast(limit: Int): List<LogRecord>

    /**
     * Reads up to [limit] records from the beginning in ascending append order.
     *
     * The implementation uses index metadata to locate records, then reads the
     * selected payload bytes from `.glog`. [limit] must not be negative.
     */
    abstract fun readAll(limit: Int = Int.MAX_VALUE): List<LogRecord>

    /**
     * Reads one record by id, or returns null when the id is not indexed.
     *
     * This uses the index to find the record and reads only that record payload
     * from `.glog`.
     */
    abstract fun readById(id: Long): LogRecord?

    /**
     * Reads records with ids greater than or equal to [startId], ordered
     * ascending, up to [limit] records.
     *
     * Missing ids are skipped. The range is chosen from index metadata, then the
     * selected payload bytes are read from `.glog`. [limit] must not be negative.
     */
    abstract fun readRange(
        startId: Long,
        limit: Int,
    ): List<LogRecord>

    /**
     * Reads records with ids greater than [id], ordered ascending, up to [limit]
     * records.
     *
     * Missing ids are skipped. The range is chosen from index metadata before
     * selected payload bytes are read from `.glog`. [limit] must not be negative.
     */
    abstract fun readAfter(
        id: Long,
        limit: Int,
    ): List<LogRecord>

    /**
     * Reads the closest records with ids less than [id], ordered ascending, up
     * to [limit] records.
     *
     * Missing ids are skipped. The range is chosen from index metadata before
     * selected payload bytes are read from `.glog`. [limit] must not be negative.
     */
    abstract fun readBefore(
        id: Long,
        limit: Int,
    ): List<LogRecord>

    /**
     * Returns up to [limit] latest metadata entries without reading payload
     * bytes from `.glog`.
     *
     * [limit] must not be negative. The returned metadata describes indexed
     * records and does not provide encryption or integrity beyond verification.
     */
    abstract fun metadataLast(limit: Int): List<LogRecordMeta>

    /**
     * Returns metadata for ids greater than or equal to [startId], ordered
     * ascending, without reading payload bytes from `.glog`.
     */
    abstract fun metadataRange(
        startId: Long,
        limit: Int,
    ): List<LogRecordMeta>

    /**
     * Returns metadata for ids greater than [id], ordered ascending, without
     * reading payload bytes from `.glog`.
     */
    abstract fun metadataAfter(
        id: Long,
        limit: Int,
    ): List<LogRecordMeta>

    /**
     * Returns metadata for the closest ids less than [id], ordered ascending,
     * without reading payload bytes from `.glog`.
     */
    abstract fun metadataBefore(
        id: Long,
        limit: Int,
    ): List<LogRecordMeta>

    /**
     * Lazily reads records in ascending id order without materializing the whole
     * journal. Each page is fetched independently, so closing the store stops
     * subsequent iteration with [ru.garde.logstore.core.LogStoreClosedException].
     */
    fun records(
        startId: Long = 1L,
        limit: Long = Long.MAX_VALUE,
    ): Sequence<LogRecord> {
        require(startId > 0) { "startId must be positive." }
        require(limit >= 0) { "limit must not be negative." }
        return if (limit == 0L) emptySequence() else streamRecords(startId, limit)
    }

    /** Lazily reads record metadata without loading payload bytes. */
    fun metadata(
        startId: Long = 1L,
        limit: Long = Long.MAX_VALUE,
    ): Sequence<LogRecordMeta> {
        require(startId > 0) { "startId must be positive." }
        require(limit >= 0) { "limit must not be negative." }
        return if (limit == 0L) emptySequence() else streamMetadata(startId, limit)
    }

    /**
     * Streaming fallback for implementations that do not expose an ordinal
     * cursor. It deliberately requests one item at a time so it remains
     * independent from implementation-specific list materialization limits.
     */
    protected open fun streamRecords(
        startId: Long,
        limit: Long,
    ): Sequence<LogRecord> =
        sequence {
            var cursor = startId
            var remaining = limit
            while (remaining > 0) {
                val record = readRange(cursor, 1).firstOrNull() ?: break
                yield(record)
                remaining--
                if (record.id == Long.MAX_VALUE) break
                cursor = record.id + 1L
            }
        }

    /** Metadata-only counterpart of [streamRecords]. */
    protected open fun streamMetadata(
        startId: Long,
        limit: Long,
    ): Sequence<LogRecordMeta> =
        sequence {
            var cursor = startId
            var remaining = limit
            while (remaining > 0) {
                val meta = metadataRange(cursor, 1).firstOrNull() ?: break
                yield(meta)
                remaining--
                if (meta.id == Long.MAX_VALUE) break
                cursor = meta.id + 1L
            }
        }

    /**
     * Rebuilds the `.gidx` index from the `.glog` data file and returns the
     * number of recovered records.
     *
     * This mutates the index file but does not rewrite payload bytes.
     */
    abstract fun rebuildIndex(): Int

    /**
     * Rebuilds the `.gidx` index from valid `.glog` records and returns the
     * number of indexed records.
     *
     * This mutates the index file and may throw when the data file contains a
     * corrupt or partial record.
     */
    abstract fun repairIndex(): Int

    /**
     * Detects and optionally truncates a partial trailing record.
     *
     * With [truncate] set to false this only reports issues. With [truncate]
     * true it may shorten `.glog` and rewrite `.gidx` to the recovered metadata.
     */
    abstract fun repairPartialLastRecord(truncate: Boolean = false): LogRepairResult

    /**
     * Verifies the data and index files and returns a report without mutating
     * either file.
     *
     * Verification reads records from `.glog`, including payload bytes, to check
     * lengths, ordering, and checksums.
     */
    abstract fun verify(): LogVerifyResult

    /**
     * Forces pending data and index changes to storage.
     *
     * This mutates no logical records, but it may throw I/O failures from the
     * underlying filesystem.
     */
    abstract fun flush()

    /**
     * Flushes and closes the store resources. Closed stores reject further API
     * calls with [ru.garde.logstore.core.LogStoreClosedException].
     */
    abstract override fun close()

    companion object {
        /**
         * Opens a JVM file-backed store in [directory] with the given base
         * [name].
         *
         * The store uses `$name.glog` for data and `$name.gidx` for index
         * metadata. Depending on [options], opening may create files, verify
         * them, or rebuild the index file.
         */
        @JvmStatic
        fun open(
            directory: Path,
            name: String = "history",
            options: LogStoreOptions = LogStoreOptions(),
        ): GardeLogStore {
            val service = GardeLogStoreProvider::class.java
            val providers =
                listOfNotNull(service.classLoader, Thread.currentThread().contextClassLoader)
                    .distinct()
                    .flatMap { ServiceLoader.load(service, it).stream().toList() }
                    .distinctBy { it.type().name }
                    .map { it.get() }
            val provider =
                when (providers.size) {
                    0 -> throw IllegalStateException(
                        "No GardeLogStore file provider is installed. " +
                            "Add the io.github.gardeone12:garde-log-jvm module to the runtime classpath.",
                    )
                    1 -> providers.single()
                    else -> throw IllegalStateException(
                        "Multiple GardeLogStore file providers are installed: " +
                            providers.joinToString { it::class.java.name },
                    )
                }
            return provider.open(directory, name, options)
        }
    }
}
