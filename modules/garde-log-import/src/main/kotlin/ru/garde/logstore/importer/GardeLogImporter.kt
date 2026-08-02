package ru.garde.logstore.importer

import ru.garde.logstore.GardeLogStore
import java.io.BufferedReader
import java.io.InterruptedIOException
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
        val diagnostics = ArrayList<LogImportDiagnostic>(minOf(options.maxDiagnostics, 100))
        var diagnosticsTruncated = false

        Files.newBufferedReader(source, options.charset).use { reader ->
            while (true) {
                checkCancellation(options)
                val boundedLine = readBoundedLine(reader, options.maxLineChars) ?: break
                linesRead = Math.addExact(linesRead, 1)
                if (boundedLine.overlong) {
                    malformedLines =
                        reportMalformed(
                            options,
                            diagnostics,
                            malformedLines,
                            linesRead,
                            "JSONL line exceeds maxLineChars=${options.maxLineChars}.",
                        )
                    diagnosticsTruncated = diagnosticsTruncated || malformedLines > diagnostics.size
                    continue
                }
                val line = if (linesRead == 1) boundedLine.value.removePrefix("\uFEFF") else boundedLine.value
                if (line.isBlank()) {
                    malformedLines =
                        reportMalformed(
                            options,
                            diagnostics,
                            malformedLines,
                            linesRead,
                            "Blank line.",
                        )
                    diagnosticsTruncated = diagnosticsTruncated || malformedLines > diagnostics.size
                    continue
                }

                val record =
                    try {
                        JsonLineRecordParser.parseRequired(
                            line = line,
                            maxPayloadBytes = options.maxPayloadBytes,
                            strictFields = options.mode == LogImportMode.STRICT,
                            payloadCharset = options.charset,
                        )
                    } catch (exception: RuntimeException) {
                        malformedLines =
                            reportMalformed(
                                options,
                                diagnostics,
                                malformedLines,
                                linesRead,
                                exception.message ?: "Malformed JSON line.",
                            )
                        diagnosticsTruncated = diagnosticsTruncated || malformedLines > diagnostics.size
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
                    recordsImported = Math.addExact(recordsImported, 1)
                    if (recordsImported % options.batchSize == 0) store.flush()
                    options.progress?.invoke(linesRead, recordsImported)
                } catch (exception: RuntimeException) {
                    malformedLines =
                        reportMalformed(
                            options,
                            diagnostics,
                            malformedLines,
                            linesRead,
                            exception.message ?: "Record cannot be appended.",
                        )
                    diagnosticsTruncated = diagnosticsTruncated || malformedLines > diagnostics.size
                }
            }
        }

        if (recordsImported > 0) store.flush()
        return LogImportResult(
            recordsImported = recordsImported,
            linesRead = linesRead,
            malformedLines = malformedLines,
            source = source,
            diagnostics = diagnostics.toList(),
            diagnosticsTruncated = diagnosticsTruncated,
        )
    }

    private fun reportMalformed(
        options: LogImportOptions,
        diagnostics: MutableList<LogImportDiagnostic>,
        malformedLines: Int,
        lineNumber: Int,
        reason: String,
    ): Int {
        val diagnostic = LogImportDiagnostic(lineNumber, reason)
        options.onDiagnostic?.invoke(diagnostic)
        if (diagnostics.size < options.maxDiagnostics) diagnostics += diagnostic
        if (!options.skipMalformedLines) {
            throw IllegalArgumentException("Malformed JSONL at line $lineNumber: $reason")
        }
        return Math.addExact(malformedLines, 1)
    }

    private fun readBoundedLine(
        reader: BufferedReader,
        maxChars: Int,
    ): BoundedLine? {
        val value = StringBuilder(minOf(maxChars, 8_192))
        var overlong = false
        var readAny = false
        while (true) {
            val next = reader.read()
            if (next == -1) {
                if (!readAny) return null
                return BoundedLine(value.toString().removeSuffix("\r"), overlong)
            }
            readAny = true
            if (next == '\n'.code) return BoundedLine(value.toString().removeSuffix("\r"), overlong)
            if (!overlong) {
                if (value.length < maxChars) {
                    value.append(next.toChar())
                } else {
                    overlong = true
                }
            }
        }
    }

    private data class BoundedLine(val value: String, val overlong: Boolean)

    private fun checkCancellation(options: LogImportOptions) {
        if (Thread.currentThread().isInterrupted || options.isCancelled()) {
            throw InterruptedIOException("Import was cancelled.")
        }
    }
}
