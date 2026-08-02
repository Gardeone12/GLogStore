package ru.garde.logstore.importer

import ru.garde.logstore.core.LogRecord
import ru.garde.logstore.json.FlatJsonObjectParser
import ru.garde.logstore.json.JsonScalar
import java.nio.charset.Charset
import java.util.Base64

object JsonLineRecordParser {
    fun parse(line: String): LogRecord? = runCatching { parseRequired(line) }.getOrNull()

    internal fun parseRequired(
        line: String,
        maxPayloadBytes: Int = Int.MAX_VALUE,
        strictFields: Boolean = false,
        payloadCharset: Charset = Charsets.UTF_8,
    ): LogRecord {
        val values = FlatJsonObjectParser.parse(line)
        if (strictFields) {
            val unknown = values.keys - allowedFields
            require(unknown.isEmpty()) { "Unknown JSON fields: ${unknown.sorted().joinToString()}" }
        }
        val payload = payload(values, maxPayloadBytes, payloadCharset)
        val declaredSize = values.longOrNull("payloadSize")
        if (declaredSize != null && declaredSize != payload.size.toLong()) {
            throw IllegalArgumentException("payloadSize does not match decoded payload size.")
        }

        return LogRecord(
            id =
                values.requiredLong("id").also {
                    require(it > 0L) { "Record id must be positive." }
                },
            timestampMillis = values.requiredLong("timestampMillis"),
            type = values.requiredInt("type"),
            flags = values.requiredInt("flags"),
            payload = payload,
        )
    }

    private fun payload(
        values: Map<String, JsonScalar>,
        maxPayloadBytes: Int,
        payloadCharset: Charset,
    ): ByteArray {
        val payloadBase64 = values.stringOrNull("payloadBase64")
        if (payloadBase64 != null) {
            val maximumEncodedLength = ((maxPayloadBytes.toLong() + 2L) / 3L) * 4L
            require(payloadBase64.length.toLong() <= maximumEncodedLength) {
                "Base64 payload exceeds maxPayloadBytes=$maxPayloadBytes."
            }
            val decoded =
                try {
                    Base64.getDecoder().decode(payloadBase64)
                } catch (exception: IllegalArgumentException) {
                    throw IllegalArgumentException("payloadBase64 is not strict RFC 4648 Base64.", exception)
                }
            require(decoded.size <= maxPayloadBytes) { "Payload exceeds maxPayloadBytes=$maxPayloadBytes." }
            return decoded
        }

        val payloadText = values.stringOrNull("payloadText")
        if (payloadText != null) {
            val decoded = payloadText.toByteArray(payloadCharset)
            require(decoded.size <= maxPayloadBytes) { "Payload exceeds maxPayloadBytes=$maxPayloadBytes." }
            return decoded
        }

        throw IllegalArgumentException("Missing payloadBase64 and payloadText.")
    }

    private fun Map<String, JsonScalar>.requiredLong(name: String): Long =
        longOrNull(name) ?: throw IllegalArgumentException("Missing integer field: $name.")

    private fun Map<String, JsonScalar>.requiredInt(name: String): Int {
        val value = requiredLong(name)
        require(value in Int.MIN_VALUE..Int.MAX_VALUE) { "Integer field $name is out of Int range." }
        return value.toInt()
    }

    private fun Map<String, JsonScalar>.longOrNull(name: String): Long? =
        when (val value = this[name]) {
            is JsonScalar.NumberValue -> value.value
            else -> null
        }

    private fun Map<String, JsonScalar>.stringOrNull(name: String): String? =
        when (val value = this[name]) {
            is JsonScalar.StringValue -> value.value
            else -> null
        }

    private val allowedFields =
        setOf(
            "id",
            "timestampMillis",
            "type",
            "flags",
            "payloadSize",
            "payloadText",
            "payloadBase64",
        )
}
