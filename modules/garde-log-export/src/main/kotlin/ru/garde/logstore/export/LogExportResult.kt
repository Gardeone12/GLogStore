package ru.garde.logstore.export

import java.nio.file.Path

/** Result of a completed export operation. */
data class LogExportResult(
    /** Number of records written to the target file. */
    val recordsExported: Int,
    /** Final byte size of the target file. */
    val bytesWritten: Long,
    /** Target file written by the exporter. */
    val target: Path,
)
