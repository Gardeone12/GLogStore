package ru.garde.logstore.importer

import ru.garde.logstore.GardeLogStore
import java.nio.file.Files
import java.nio.file.Path

object GardeLogImporter {
    fun importJsonLines(
        store: GardeLogStore,
        source: Path,
        options: LogImportOptions = LogImportOptions(),
    ): LogImportResult {
        var recordsImported = 0
        var linesRead = 0
        var malformedLines = 0

        Files.newBufferedReader(source, options.charset).use { reader ->
            while (true) {
                val rawLine = reader.readLine() ?: break
                linesRead += 1
                val line = if (linesRead == 1) rawLine.removePrefix("\uFEFF") else rawLine
                if (line.isBlank()) {
                    malformedLines = handleMalformed(options, malformedLines, linesRead, "Blank line.")
                    continue
                }

                val record = try {
                    JsonLineRecordParser.parseRequired(line)
                } catch (exception: RuntimeException) {
                    malformedLines = handleMalformed(
                        options = options,
                        malformedLines = malformedLines,
                        lineNumber = linesRead,
                        reason = exception.message ?: "Malformed JSON line.",
                    )
                    continue
                }

                try {
                    if (options.preserveIds) {
                        store.append(record)
                    } else {
                        store.append(
                            type = record.type,
                            payload = record.payload,
                            timestampMillis = record.timestampMillis,
                            flags = record.flags,
                        )
                    }
                    recordsImported += 1
                    if (recordsImported % options.batchSize == 0) {
                        store.flush()
                    }
                } catch (exception: RuntimeException) {
                    malformedLines = handleMalformed(
                        options = options,
                        malformedLines = malformedLines,
                        lineNumber = linesRead,
                        reason = exception.message ?: "Record cannot be appended.",
                    )
                }
            }
        }

        if (recordsImported > 0) {
            store.flush()
        }

        return LogImportResult(
            recordsImported = recordsImported,
            linesRead = linesRead,
            malformedLines = malformedLines,
            source = source,
        )
    }

    private fun handleMalformed(
        options: LogImportOptions,
        malformedLines: Int,
        lineNumber: Int,
        reason: String,
    ): Int {
        if (!options.skipMalformedLines) {
            throw IllegalArgumentException("Malformed JSONL at line $lineNumber: $reason")
        }
        return malformedLines + 1
    }
}