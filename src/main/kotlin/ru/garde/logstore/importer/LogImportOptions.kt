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
) {
    init {
        require(batchSize > 0) { "batchSize must be positive." }
    }
}