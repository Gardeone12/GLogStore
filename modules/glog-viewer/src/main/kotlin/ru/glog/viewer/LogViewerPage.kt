package ru.glog.viewer

import ru.glog.core.LogRecord

data class LogViewerPage(
    val query: LogViewerQuery,
    val records: List<LogRecord>,
    val hasMore: Boolean,
    val nextStartId: Long?,
)
