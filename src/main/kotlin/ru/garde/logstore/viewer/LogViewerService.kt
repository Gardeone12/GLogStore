package ru.garde.logstore.viewer

import ru.garde.logstore.GardeLogStore
import ru.garde.logstore.core.LogRecord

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
        var cursor = query.startId
        val batchSize = batchSize(query.limit)

        while (matches.size <= query.limit) {
            val records = store.readRange(cursor, batchSize)
            if (records.isEmpty()) {
                break
            }
            records.filterTo(matches) { it.matches(query) }
            val lastId = records.last().id
            if (lastId == Long.MAX_VALUE) {
                break
            }
            cursor = lastId + 1L
        }

        return toPage(query, matches) { lastKept ->
            if (lastKept.id == Long.MAX_VALUE) null else lastKept.id + 1L
        }
    }

    private fun pageBackward(query: LogViewerQuery): LogViewerPage {
        val matches = ArrayList<LogRecord>(query.limit + 1)
        var cursor = query.startId
        val batchSize = batchSize(query.limit)

        while (matches.size <= query.limit) {
            val records = store.readBefore(cursor, batchSize)
            if (records.isEmpty()) {
                break
            }
            records.asReversed().filterTo(matches) { it.matches(query) }
            cursor = records.first().id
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
        if (query.typeFilter.isNotEmpty() && type !in query.typeFilter) {
            return false
        }
        val needle = query.textContains
        if (needle != null && !payload.toString(Charsets.UTF_8).contains(needle)) {
            return false
        }
        return true
    }

    private fun batchSize(limit: Int): Int =
        (limit * 2).coerceAtLeast(100).coerceAtMost(10_000)
}