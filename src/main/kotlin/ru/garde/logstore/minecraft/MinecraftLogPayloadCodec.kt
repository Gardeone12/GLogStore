package ru.garde.logstore.minecraft

import ru.garde.logstore.json.FlatJsonObjectParser
import ru.garde.logstore.json.JsonScalar
import ru.garde.logstore.json.JsonStringEscaper

object MinecraftLogPayloadCodec {
    fun encode(payload: MinecraftLogPayload): ByteArray =
        buildString {
            append('{')
            append("\"schema\":")
            append(payload.schema)
            appendStringField("kind", payload.kind)
            appendStringField("direction", payload.direction)
            append(",\"timestampMillis\":")
            append(payload.timestampMillis)
            appendOptionalStringField("server", payload.server)
            appendOptionalStringField("world", payload.world)
            appendOptionalStringField("player", payload.player)
            appendStringField("plainText", payload.plainText)
            appendOptionalStringField("rawTextJson", payload.rawTextJson)
            appendOptionalStringField("readableLine", payload.readableLine)
            appendStringField("source", payload.source)
            append('}')
        }.toByteArray(Charsets.UTF_8)

    fun decode(bytes: ByteArray): MinecraftLogPayload? =
        runCatching {
            val values = FlatJsonObjectParser.parse(bytes.toString(Charsets.UTF_8))
            MinecraftLogPayload(
                schema = values.intOrDefault("schema", 1),
                kind = values.requiredString("kind"),
                direction = values.requiredString("direction"),
                timestampMillis = values.requiredLong("timestampMillis"),
                server = values.stringOrNull("server"),
                world = values.stringOrNull("world"),
                player = values.stringOrNull("player"),
                plainText = values.requiredString("plainText"),
                rawTextJson = values.stringOrNull("rawTextJson"),
                readableLine = values.stringOrNull("readableLine"),
                source = values.stringOrNull("source") ?: "minecraft",
            )
        }.getOrNull()

    private fun StringBuilder.appendStringField(name: String, value: String) {
        append(',')
        append('"')
        append(name)
        append("\":\"")
        append(JsonStringEscaper.escape(value))
        append('"')
    }

    private fun StringBuilder.appendOptionalStringField(name: String, value: String?) {
        if (value != null) {
            appendStringField(name, value)
        }
    }

    private fun Map<String, JsonScalar>.requiredString(name: String): String =
        stringOrNull(name) ?: throw IllegalArgumentException("Missing string field: $name.")

    private fun Map<String, JsonScalar>.requiredLong(name: String): Long =
        when (val value = this[name]) {
            is JsonScalar.NumberValue -> value.value
            else -> throw IllegalArgumentException("Missing integer field: $name.")
        }

    private fun Map<String, JsonScalar>.intOrDefault(name: String, default: Int): Int {
        val value = when (val scalar = this[name]) {
            is JsonScalar.NumberValue -> scalar.value
            null -> return default
            else -> throw IllegalArgumentException("Field $name is not an integer.")
        }
        require(value in Int.MIN_VALUE..Int.MAX_VALUE) { "Field $name is out of Int range." }
        return value.toInt()
    }

    private fun Map<String, JsonScalar>.stringOrNull(name: String): String? =
        when (val value = this[name]) {
            is JsonScalar.StringValue -> value.value
            JsonScalar.NullValue -> null
            else -> null
        }
}