package ru.garde.logstore.viewer

data class LogViewerQuery(
    val startId: Long = 1L,
    val limit: Int = 100,
    val direction: Direction = Direction.FORWARD,
    val typeFilter: Set<Int> = emptySet(),
    val textContains: String? = null,
    val maxId: Long? = null,
    val minTimestampMillis: Long? = null,
    val maxTimestampMillis: Long? = null,
    val requiredFlags: Int = 0,
    val excludedFlags: Int = 0,
    val textDecoder: LogTextDecoder = Utf8LogTextDecoder,
    val isCancelled: () -> Boolean = { false },
) {
    init {
        require(startId > 0L) { "startId must be positive." }
        require(limit in 0..100_000) { "limit must be between 0 and 100000." }
        require(maxId == null || maxId > 0) { "maxId must be positive." }
        require(
            minTimestampMillis == null || maxTimestampMillis == null ||
                minTimestampMillis <= maxTimestampMillis,
        ) { "minTimestampMillis must not exceed maxTimestampMillis." }
    }
}
