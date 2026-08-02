package ru.garde.logstore

/**
 * Optional convenience record type values for common application logs.
 *
 * These constants are not part of the binary format and are not enforced by the
 * store. Callers may use any custom `Int` value for record types.
 */
object LogRecordTypes {
    const val DEFAULT: Int = 0
    const val INFO: Int = 1
    const val WARNING: Int = 2
    const val ERROR: Int = 3
    const val DEBUG: Int = 4
    const val EVENT: Int = 5
}
