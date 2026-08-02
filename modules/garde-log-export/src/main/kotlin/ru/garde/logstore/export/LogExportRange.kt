package ru.garde.logstore.export

/**
 * Selects which records should be exported from a log store.
 *
 * Export ranges only control which records are read through the public
 * `GardeLogStore` APIs. They do not change `.glog` or `.gidx` files.
 */
sealed interface LogExportRange {
    /** Export all indexed records in ascending id order. */
    data object All : LogExportRange

    /** Export records with id greater than or equal to [startId]. */
    data class FromId(val startId: Long) : LogExportRange

    /** Export records with id greater than [id]. */
    data class AfterId(val id: Long) : LogExportRange

    /** Export the closest records with ids less than [id], up to [limit]. */
    data class BeforeId(val id: Long, val limit: Int) : LogExportRange {
        init {
            require(limit >= 0) { "Limit must not be negative." }
        }
    }

    /** Export the latest [limit] records in ascending id order. */
    data class Last(val limit: Int) : LogExportRange {
        init {
            require(limit >= 0) { "Limit must not be negative." }
        }
    }
}
