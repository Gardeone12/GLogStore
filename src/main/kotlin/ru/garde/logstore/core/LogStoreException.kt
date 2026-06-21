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

class CorruptedRecordException(
    message: String,
    val offset: Long? = null,
    cause: Throwable? = null,
) : LogStoreException(message, cause)

class LogStoreClosedException(
    message: String = "Log store is already closed.",
) : LogStoreException(message)
