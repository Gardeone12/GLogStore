package ru.garde.logstore.importer

import java.nio.charset.Charset

/**
 * Options for importing JSON Lines created by GardeLogExporter.exportJsonLines.
 */
data class LogImportOptions(
    val charset: Charset = Charsets.UTF_8,
    val batchSize: Int = 1_000,
    val preserveIds: Boolean = false,
    val skipMalformedLines: Boolean = true,
    val mode: LogImportMode = LogImportMode.STRICT,
    val maxLineChars: Int = 4 * 1024 * 1024,
    val maxPayloadBytes: Int = 1024 * 1024,
    val maxDiagnostics: Int = 100,
    val onDiagnostic: ((LogImportDiagnostic) -> Unit)? = null,
    val progress: ((linesRead: Int, recordsImported: Int) -> Unit)? = null,
    val isCancelled: () -> Boolean = { false },
) {
    init {
        require(batchSize > 0) { "batchSize must be positive." }
        require(maxLineChars > 0) { "maxLineChars must be positive." }
        require(maxPayloadBytes >= 0) { "maxPayloadBytes must not be negative." }
        require(maxDiagnostics >= 0) { "maxDiagnostics must not be negative." }
    }
}

enum class LogImportMode {
    STRICT,
    COMPATIBLE,
}
