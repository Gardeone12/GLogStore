package ru.garde.logstore.core

data class LogRecord(
    val id: Long,
    val timestampMillis: Long,
    val type: Int,
    val flags: Int,
    val payload: ByteArray,
)
