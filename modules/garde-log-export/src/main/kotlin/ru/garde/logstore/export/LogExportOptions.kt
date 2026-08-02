package ru.garde.logstore.export

import java.nio.charset.Charset

/**
 * Options for JSON Lines and plain text exports.
 *
 * Export writes a separate target file and does not mutate the store files.
 * Base64 output is an encoding for transport and inspection, not encryption.
 */
data class LogExportOptions(
    /** Charset used for payload text decoding and for the target file. */
    val charset: Charset = Charsets.UTF_8,
    /** Number of records to read per batch for unbounded ranges. */
    val batchSize: Int = 1_000,
    /** Replace an existing target file when true; otherwise existing files fail. */
    val overwrite: Boolean = false,
    /** Include decoded payload text when possible. */
    val includePayloadText: Boolean = true,
    /** Include Base64 payload bytes in JSON Lines output. */
    val includePayloadBase64: Boolean = true,
    /** Create a missing target parent directory. */
    val createParentDirectories: Boolean = false,
    /** Keep the uniquely named partial file when export fails. */
    val keepPartialOnFailure: Boolean = false,
    /** Receives the number of records written so far. */
    val progress: ((recordsWritten: Int) -> Unit)? = null,
    /** Cooperative cancellation predicate checked between records. */
    val isCancelled: () -> Boolean = { false },
) {
    init {
        require(batchSize > 0) { "batchSize must be positive." }
    }
}
