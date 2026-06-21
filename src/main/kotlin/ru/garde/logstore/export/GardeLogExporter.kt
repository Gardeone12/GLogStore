package ru.garde.logstore.export

import ru.garde.logstore.GardeLogStore
import ru.garde.logstore.core.LogRecord
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.util.Base64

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
    ): LogExportResult = export(store, target, range, options) { record ->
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
    ): LogExportResult = export(store, target, range, options) { record ->
        TextLogFormatter.format(record, options)
    }

    private fun export(
        store: GardeLogStore,
        target: Path,
        range: LogExportRange,
        options: LogExportOptions,
        format: (LogRecord) -> String,
    ): LogExportResult {
        var count = 0
        Files.newBufferedWriter(target, options.charset, *openOptions(options).toTypedArray()).use { writer ->
            forEachRecord(store, range, options.batchSize) { record ->
                writer.write(format(record))
                writer.write('\n'.code)
                count += 1
            }
        }

        return LogExportResult(
            recordsExported = count,
            bytesWritten = Files.size(target),
            target = target,
        )
    }

    private fun openOptions(options: LogExportOptions): List<StandardOpenOption> =
        if (options.overwrite) {
            listOf(StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)
        } else {
            listOf(StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)
        }

    private fun forEachRecord(
        store: GardeLogStore,
        range: LogExportRange,
        batchSize: Int,
        block: (LogRecord) -> Unit,
    ) {
        when (range) {
            LogExportRange.All -> exportForwardBatches(startId = 1L, batchSize, store, block)
            is LogExportRange.FromId -> exportForwardBatches(range.startId, batchSize, store, block)
            is LogExportRange.AfterId -> exportAfterBatches(range.id, batchSize, store, block)
            is LogExportRange.BeforeId -> store.readBefore(range.id, range.limit).forEach(block)
            is LogExportRange.Last -> store.readLast(range.limit).forEach(block)
        }
    }

    private fun exportForwardBatches(
        startId: Long,
        batchSize: Int,
        store: GardeLogStore,
        block: (LogRecord) -> Unit,
    ) {
        var nextStartId = startId
        while (true) {
            val records = store.readRange(nextStartId, batchSize)
            if (records.isEmpty()) {
                return
            }
            records.forEach(block)
            val lastId = records.last().id
            if (lastId == Long.MAX_VALUE) {
                return
            }
            nextStartId = lastId + 1L
        }
    }

    private fun exportAfterBatches(
        id: Long,
        batchSize: Int,
        store: GardeLogStore,
        block: (LogRecord) -> Unit,
    ) {
        var afterId = id
        while (true) {
            val records = store.readAfter(afterId, batchSize)
            if (records.isEmpty()) {
                return
            }
            records.forEach(block)
            afterId = records.last().id
            if (afterId == Long.MAX_VALUE) {
                return
            }
        }
    }

    private fun LogRecord.toJsonLine(options: LogExportOptions): String = buildString {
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