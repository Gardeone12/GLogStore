package ru.garde.logstore.viewer

import ru.garde.logstore.GardeLogStore
import ru.garde.logstore.core.LogRecord
import java.io.InterruptedIOException

class LogViewerService(private val store: GardeLogStore) {
    fun page(query: LogViewerQuery): LogViewerPage {
        if (query.limit == 0) {
            return LogViewerPage(query = query, records = emptyList(), hasMore = false, nextStartId = null)
        }

        return when (query.direction) {
            Direction.FORWARD -> pageForward(query)
            Direction.BACKWARD -> pageBackward(query)
        }
    }

    private fun pageForward(query: LogViewerQuery): LogViewerPage {
        val matches = ArrayList<LogRecord>(query.limit + 1)
        for (record in store.records(query.startId)) {
            checkCancellation(query)
            if (query.maxId != null && record.id > query.maxId) {
                break
            }
            if (record.matches(query)) {
                matches += record
            }
            if (matches.size > query.limit) {
                break
            }
        }

        return toPage(query, matches) { lastKept ->
            if (lastKept.id == Long.MAX_VALUE) null else lastKept.id + 1L
        }
    }

    private fun pageBackward(query: LogViewerQuery): LogViewerPage {
        val matches = ArrayList<LogRecord>(query.limit + 1)
        var cursor = query.startId

        while (matches.size <= query.limit) {
            checkCancellation(query)
            val record = store.readBefore(cursor, 1).singleOrNull() ?: break
            if (record.matches(query)) matches += record
            cursor = record.id
        }

        return toPage(query, matches) { lastKept -> lastKept.id }
    }

    private fun toPage(
        query: LogViewerQuery,
        matches: List<LogRecord>,
        nextStartId: (LogRecord) -> Long?,
    ): LogViewerPage {
        val hasMore = matches.size > query.limit
        val records = if (hasMore) matches.take(query.limit) else matches
        return LogViewerPage(
            query = query,
            records = records,
            hasMore = hasMore,
            nextStartId = if (hasMore && records.isNotEmpty()) nextStartId(records.last()) else null,
        )
    }

    private fun LogRecord.matches(query: LogViewerQuery): Boolean {
        if (query.maxId != null && id > query.maxId) return false
        if (query.minTimestampMillis != null && timestampMillis < query.minTimestampMillis) return false
        if (query.maxTimestampMillis != null && timestampMillis > query.maxTimestampMillis) return false
        if (query.typeFilter.isNotEmpty() && type !in query.typeFilter) {
            return false
        }
        if (flags and query.requiredFlags != query.requiredFlags) return false
        if (flags and query.excludedFlags != 0) return false
        val needle = query.textContains
        if (needle != null && query.textDecoder.decode(this)?.contains(needle) != true) {
            return false
        }
        return true
    }

    private fun checkCancellation(query: LogViewerQuery) {
        if (Thread.currentThread().isInterrupted || query.isCancelled()) {
            throw InterruptedIOException("Viewer query was cancelled.")
        }
    }
}
