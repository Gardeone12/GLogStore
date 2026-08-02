package ru.garde.logstore.javaapi

import java.nio.charset.Charset
import java.nio.charset.StandardCharsets

class JavaLogRecord internal constructor(
    val id: Long,
    val timestampMillis: Long,
    val type: Int,
    val flags: Int,
    payload: ByteArray,
) {
    private val payloadBytes: ByteArray = payload.copyOf()

    fun getPayload(): ByteArray = payloadBytes.copyOf()

    @JvmOverloads
    fun payloadAsString(charset: Charset = StandardCharsets.UTF_8): String = payloadBytes.toString(charset)
}
