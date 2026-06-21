package ru.garde.logstore.core

import java.io.IOException

sealed class LogStoreException(
    message: String,
    cause: Throwable? = null,
) : IOException(message, cause)

class InvalidLogFormatException(
    message: String,
    cause: Throwable? = null,
) : LogStoreException(message, cause)

class UnsupportedLogVersionException(
    message: String,
    cause: Throwable? = null,
) : LogStoreException(message, cause)

open class CorruptedRecordException(
    message: String,
    val offset: Long? = null,
    cause: Throwable? = null,
) : LogStoreException(message, cause)

class PartialRecordException(
    message: String,
    offset: Long,
    val expectedBytes: Long? = null,
    val availableBytes: Long,
    cause: Throwable? = null,
) : CorruptedRecordException(message, offset, cause)

class LogStoreClosedException(
    message: String = "Log store is already closed.",
) : LogStoreException(message)