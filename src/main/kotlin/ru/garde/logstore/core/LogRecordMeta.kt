package ru.garde.logstore.core

data class LogRecordMeta(
    val id: Long,
    val timestampMillis: Long,
    val type: Int,
    val flags: Int,
    val offset: Long,
    val length: Int,
)
