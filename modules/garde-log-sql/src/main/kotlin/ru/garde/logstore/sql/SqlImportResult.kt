package ru.garde.logstore.sql

import java.io.IOException

/** Progress and completion state of a JDBC-to-log import. */
data class SqlImportResult(
    val recordsRead: Int,
    val recordsImported: Int,
    val lastImportedDatabaseId: Long?,
    val completed: Boolean,
    val cancelled: Boolean,
    val partial: Boolean,
)

/**
 * Reports a failed or cancelled import together with records already appended
 * to the destination log. Appended records are not rolled back.
 */
class SqlImportException(
    message: String,
    val result: SqlImportResult,
    cause: Throwable,
) : IOException(message, cause)
