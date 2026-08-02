package ru.garde.logstore.viewer

import ru.garde.logstore.core.LogRecord
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction

fun interface LogTextDecoder {
    fun decode(record: LogRecord): String?
}

/** Strict UTF-8 decoder that excludes malformed binary payloads from text search. */
object Utf8LogTextDecoder : LogTextDecoder {
    override fun decode(record: LogRecord): String? =
        try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(record.payload))
                .toString()
        } catch (_: CharacterCodingException) {
            null
        }
}
