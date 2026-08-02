package ru.garde.logstore.core

import java.io.IOException

/**
 * Base checked I/O-style exception for log store file and format failures.
 *
 * These exceptions describe invalid storage state or file access problems. They
 * are not security exceptions and do not imply payload confidentiality.
 */
sealed class LogStoreException(
    message: String,
    cause: Throwable? = null,
) : IOException(message, cause)

/** Thrown when a `.glog` or `.gidx` file has invalid magic bytes or structure. */
class InvalidLogFormatException(
    message: String,
    cause: Throwable? = null,
) : LogStoreException(message, cause)

/** Thrown when a file uses a binary format version this library cannot read. */
class UnsupportedLogVersionException(
    message: String,
    cause: Throwable? = null,
) : LogStoreException(message, cause)

/**
 * Thrown when an encoded record cannot be decoded or verified.
 *
 * [offset] points into `.glog` when the failing record location is known.
 */
open class CorruptedRecordException(
    message: String,
    val offset: Long? = null,
    cause: Throwable? = null,
) : LogStoreException(message, cause)

/**
 * Thrown when the trailing record in `.glog` is incomplete.
 *
 * Normal open and verify operations report this without truncating. Use
 * `repairPartialLastRecord(truncate = true)` when the caller explicitly accepts
 * removing incomplete trailing bytes.
 */
class PartialRecordException(
    message: String,
    offset: Long,
    val expectedBytes: Long? = null,
    val availableBytes: Long,
    cause: Throwable? = null,
) : CorruptedRecordException(message, offset, cause)

/** Thrown when an operation is attempted after the store has been closed. */
class LogStoreClosedException(
    message: String = "Log store is already closed.",
) : LogStoreException(message)

/** Thrown when another writable store instance owns the process/file lock. */
class LogStoreLockedException(
    message: String,
    cause: Throwable? = null,
) : LogStoreException(message, cause)

/** Thrown when a mutating operation is requested from a read-only store. */
class ReadOnlyLogStoreException(
    message: String = "Log store was opened in read-only mode.",
) : LogStoreException(message)
