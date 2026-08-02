package ru.garde.logstore.core

/**
 * Index metadata for one record, without payload bytes.
 *
 * Metadata is loaded from or written to `.gidx` and can be used to locate a
 * record in `.glog`. Reading metadata does not decode the payload and does not
 * provide encryption or security guarantees.
 */
data class LogRecordMeta(
    /** Positive record id. */
    val id: Long,
    /** Application timestamp in milliseconds, usually epoch milliseconds. */
    val timestampMillis: Long,
    /** Caller-defined record type. */
    val type: Int,
    /** Caller-defined bit flags. */
    val flags: Int,
    /** Byte offset of the encoded record inside `.glog`. */
    val offset: Long,
    /** Total encoded record length in bytes, including the length prefix. */
    val length: Int,
)
