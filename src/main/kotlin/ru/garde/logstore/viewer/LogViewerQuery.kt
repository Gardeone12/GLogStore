package ru.garde.logstore.viewer

data class LogViewerQuery(
    val startId: Long = 1L,
    val limit: Int = 100,
    val direction: Direction = Direction.FORWARD,
    val typeFilter: Set<Int> = emptySet(),
    val textContains: String? = null,
) {
    init {
        require(startId > 0L) { "startId must be positive." }
        require(limit >= 0) { "limit must not be negative." }
    }
}