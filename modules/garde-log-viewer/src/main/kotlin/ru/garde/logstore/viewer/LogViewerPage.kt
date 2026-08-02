package ru.garde.logstore.viewer

import ru.garde.logstore.core.LogRecord

data class LogViewerPage(
    val query: LogViewerQuery,
    val records: List<LogRecord>,
    val hasMore: Boolean,
    val nextStartId: Long?,
)
