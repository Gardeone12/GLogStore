package ru.garde.logstore.export

import ru.garde.logstore.GardeLogStore
import ru.garde.logstore.core.LogRecord
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.util.Base64
import java.util.UUID

/**
 * Safe export utilities for `GardeLogStore` records.
 *
 * Export operations write JSON Lines or plain text files by reading records
 * through public store APIs. They never import data and never mutate `.glog` or
 * `.gidx`. Base64 output is plain encoding and is not encryption.
 */
object GardeLogExporter {
    /**
     * Exports records to JSON Lines, one JSON object per line.
     *
     * Existing targets are rejected unless [options.overwrite] is true. Large
     * unbounded ranges are read in batches using indexed range APIs.
     */
    fun exportJsonLines(
        store: GardeLogStore,
        target: Path,
        range: LogExportRange = LogExportRange.All,
        options: LogExportOptions = LogExportOptions(),
    ): LogExportResult =
        export(store, target, range, options) { record ->
            record.toJsonLine(options)
        }

    /**
     * Exports records to plain text, one record per line.
     *
     * Payload line breaks are escaped so each record remains one output line.
     */
    fun exportText(
        store: GardeLogStore,
        target: Path,
        range: LogExportRange = LogExportRange.All,
        options: LogExportOptions = LogExportOptions(),
    ): LogExportResult =
        export(store, target, range, options) { record ->
            TextLogFormatter.format(record, options)
        }

    private fun export(
        store: GardeLogStore,
        target: Path,
        range: LogExportRange,
        options: LogExportOptions,
        format: (LogRecord) -> String,
    ): LogExportResult {
        val normalizedTarget = target.toAbsolutePath().normalize()
        val parent =
            normalizedTarget.parent
                ?: throw IllegalArgumentException("Export target must have a parent directory.")
        if (!Files.exists(parent)) {
            if (!options.createParentDirectories) {
                throw java.nio.file.NoSuchFileException(parent.toString())
            }
            Files.createDirectories(parent)
        }
        if (!options.overwrite && Files.exists(normalizedTarget)) {
            throw java.nio.file.FileAlreadyExistsException(normalizedTarget.toString())
        }

        val temporary = parent.resolve(".${normalizedTarget.fileName}.part-${UUID.randomUUID()}")
        var count = 0
        try {
            Files.newBufferedWriter(
                temporary,
                options.charset,
                StandardOpenOption.CREATE_NEW,
                StandardOpenOption.WRITE,
            ).use { writer ->
                forEachRecord(store, range) { record ->
                    checkCancellation(options)
                    writer.write(format(record))
                    writer.write('\n'.code)
                    count = Math.addExact(count, 1)
                    options.progress?.invoke(count)
                }
            }
            FileChannel.open(temporary, StandardOpenOption.WRITE).use { it.force(true) }
            moveCompletedExport(temporary, normalizedTarget, options.overwrite)
        } catch (exception: Exception) {
            if (!options.keepPartialOnFailure) {
                try {
                    Files.deleteIfExists(temporary)
                } catch (cleanupFailure: Exception) {
                    exception.addSuppressed(cleanupFailure)
                }
            }
            throw exception
        }

        return LogExportResult(
            recordsExported = count,
            bytesWritten = Files.size(normalizedTarget),
            target = normalizedTarget,
        )
    }

    private fun moveCompletedExport(
        temporary: Path,
        target: Path,
        overwrite: Boolean,
    ) {
        try {
            if (overwrite) {
                Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } else {
                Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE)
            }
        } catch (_: AtomicMoveNotSupportedException) {
            if (overwrite) {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING)
            } else {
                Files.move(temporary, target)
            }
        }
    }

    private fun checkCancellation(options: LogExportOptions) {
        if (Thread.currentThread().isInterrupted || options.isCancelled()) {
            throw java.io.InterruptedIOException("Export was cancelled.")
        }
    }

    private fun forEachRecord(
        store: GardeLogStore,
        range: LogExportRange,
        block: (LogRecord) -> Unit,
    ) {
        val records =
            when (range) {
                LogExportRange.All -> store.records()
                is LogExportRange.FromId -> store.records(range.startId)
                is LogExportRange.AfterId ->
                    if (range.id == Long.MAX_VALUE) emptySequence() else store.records(range.id + 1L)
                is LogExportRange.BeforeId -> recordsBefore(store, range.id, range.limit)
                is LogExportRange.Last -> lastRecords(store, range.limit)
            }
        records.forEach(block)
    }

    private fun recordsBefore(
        store: GardeLogStore,
        exclusiveId: Long,
        limit: Int,
    ): Sequence<LogRecord> {
        if (limit == 0) return emptySequence()
        var cursor = exclusiveId
        var oldestId: Long? = null
        repeat(limit) {
            val meta = store.metadataBefore(cursor, 1).singleOrNull() ?: return@repeat
            oldestId = meta.id
            cursor = meta.id
        }
        val startId = oldestId ?: return emptySequence()
        return store.records(startId, limit.toLong()).takeWhile { it.id < exclusiveId }
    }

    private fun lastRecords(
        store: GardeLogStore,
        limit: Int,
    ): Sequence<LogRecord> {
        if (limit == 0) return emptySequence()
        val last = store.metadataLast(1).singleOrNull() ?: return emptySequence()
        var oldestId = last.id
        var cursor = last.id
        repeat(limit - 1) {
            val previous = store.metadataBefore(cursor, 1).singleOrNull() ?: return@repeat
            oldestId = previous.id
            cursor = previous.id
        }
        return store.records(oldestId, limit.toLong())
    }

    private fun LogRecord.toJsonLine(options: LogExportOptions): String =
        buildString {
            append('{')
            append("\"id\":")
            append(id)
            append(",\"timestampMillis\":")
            append(timestampMillis)
            append(",\"type\":")
            append(type)
            append(",\"flags\":")
            append(flags)
            append(",\"payloadSize\":")
            append(payload.size)

            if (options.includePayloadText) {
                decodePayloadText(options)?.let { text ->
                    append(",\"payloadText\":\"")
                    append(JsonLineEscaper.escape(text))
                    append('"')
                }
            }

            if (options.includePayloadBase64) {
                append(",\"payloadBase64\":\"")
                append(Base64.getEncoder().encodeToString(payload))
                append('"')
            }

            append('}')
        }

    private fun LogRecord.decodePayloadText(options: LogExportOptions): String? =
        try {
            options.charset.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(payload))
                .toString()
        } catch (_: CharacterCodingException) {
            null
        }
}
