package ru.garde.logstore.minecraft

import ru.garde.logstore.json.FlatJsonObjectParser
import ru.garde.logstore.json.JsonScalar
import ru.garde.logstore.json.JsonStringEscaper

object MinecraftLogPayloadCodec {
    private const val MAX_ENCODED_BYTES = 1024 * 1024

    fun encode(payload: MinecraftLogPayload): ByteArray {
        MinecraftLogPayloadValidation.validate(payload, strictUuid = false)
        val encoded = encodeToString(payload).toByteArray(Charsets.UTF_8)
        require(encoded.size <= MAX_ENCODED_BYTES) { "Minecraft payload exceeds $MAX_ENCODED_BYTES bytes." }
        return encoded
    }

    fun encodeToString(payload: MinecraftLogPayload): String =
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
            appendStringFieldIfNotDefault("source", payload.source, "minecraft")
            appendOptionalStringField("sessionId", payload.sessionId)
            appendOptionalStringField("serverAddress", payload.serverAddress)
            appendOptionalStringField("serverName", payload.serverName)
            appendOptionalStringField("worldName", payload.worldName)
            appendOptionalStringField("dimension", payload.dimension)
            appendOptionalStringField("senderName", payload.senderName)
            appendOptionalStringField("senderUuid", payload.senderUuid)
            appendOptionalStringField("senderDisplayNamePlain", payload.senderDisplayNamePlain)
            appendOptionalStringField("senderDisplayNameJson", payload.senderDisplayNameJson)
            appendOptionalStringField("rankPrefixPlain", payload.rankPrefixPlain)
            appendOptionalStringField("rankPrefixJson", payload.rankPrefixJson)
            appendOptionalStringField("messagePlain", payload.messagePlain)
            appendOptionalStringField("messageJson", payload.messageJson)
            appendOptionalStringField("bodyPlain", payload.bodyPlain)
            appendOptionalStringField("bodyJson", payload.bodyJson)
            appendBooleanFieldIfTrue("hasClickEvents", payload.hasClickEvents)
            appendBooleanFieldIfTrue("hasHoverEvents", payload.hasHoverEvents)
            appendOptionalStringField("clickEventKinds", payload.clickEventKinds)
            appendOptionalStringField("hoverEventKinds", payload.hoverEventKinds)
            appendOptionalStringField("language", payload.language)
            appendOptionalStringField("channel", payload.channel)
            append('}')
        }

    fun decode(bytes: ByteArray): MinecraftLogPayload? =
        bytes.takeIf { it.size <= MAX_ENCODED_BYTES }?.let { decodeFromString(it.toString(Charsets.UTF_8)) }

    fun decodeFromString(text: String): MinecraftLogPayload? =
        runCatching {
            val values = FlatJsonObjectParser.parse(text)
            val schema = values.intOrDefault("schema", 1)
            require(schema == 1 || schema == 2) { "Unsupported Minecraft log payload schema: $schema." }
            MinecraftLogPayload(
                schema = schema,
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
                sessionId = values.stringOrNull("sessionId"),
                serverAddress = values.stringOrNull("serverAddress"),
                serverName = values.stringOrNull("serverName"),
                worldName = values.stringOrNull("worldName"),
                dimension = values.stringOrNull("dimension"),
                senderName = values.stringOrNull("senderName"),
                senderUuid = values.stringOrNull("senderUuid"),
                senderDisplayNamePlain = values.stringOrNull("senderDisplayNamePlain"),
                senderDisplayNameJson = values.stringOrNull("senderDisplayNameJson"),
                rankPrefixPlain = values.stringOrNull("rankPrefixPlain"),
                rankPrefixJson = values.stringOrNull("rankPrefixJson"),
                messagePlain = values.stringOrNull("messagePlain"),
                messageJson = values.stringOrNull("messageJson"),
                bodyPlain = values.stringOrNull("bodyPlain"),
                bodyJson = values.stringOrNull("bodyJson"),
                hasClickEvents = values.booleanOrDefault("hasClickEvents", false),
                hasHoverEvents = values.booleanOrDefault("hasHoverEvents", false),
                clickEventKinds = values.stringOrNull("clickEventKinds"),
                hoverEventKinds = values.stringOrNull("hoverEventKinds"),
                language = values.stringOrNull("language"),
                channel = values.stringOrNull("channel"),
            ).also { MinecraftLogPayloadValidation.validate(it, strictUuid = false) }
        }.getOrNull()

    private fun StringBuilder.appendStringField(
        name: String,
        value: String,
    ) {
        append(',')
        append('"')
        append(name)
        append("\":\"")
        append(JsonStringEscaper.escape(value))
        append('"')
    }

    private fun StringBuilder.appendOptionalStringField(
        name: String,
        value: String?,
    ) {
        if (value != null) {
            appendStringField(name, value)
        }
    }

    private fun StringBuilder.appendStringFieldIfNotDefault(
        name: String,
        value: String,
        default: String,
    ) {
        if (value != default) {
            appendStringField(name, value)
        }
    }

    private fun StringBuilder.appendBooleanFieldIfTrue(
        name: String,
        value: Boolean,
    ) {
        if (value) {
            append(',')
            append('"')
            append(name)
            append("\":")
            append(value)
        }
    }

    private fun Map<String, JsonScalar>.requiredString(name: String): String =
        stringOrNull(name) ?: throw IllegalArgumentException("Missing string field: $name.")

    private fun Map<String, JsonScalar>.requiredLong(name: String): Long =
        when (val value = this[name]) {
            is JsonScalar.NumberValue -> value.value
            else -> throw IllegalArgumentException("Missing integer field: $name.")
        }

    private fun Map<String, JsonScalar>.intOrDefault(
        name: String,
        default: Int,
    ): Int {
        val value =
            when (val scalar = this[name]) {
                is JsonScalar.NumberValue -> scalar.value
                null -> return default
                else -> throw IllegalArgumentException("Field $name is not an integer.")
            }
        require(value in Int.MIN_VALUE..Int.MAX_VALUE) { "Field $name is out of Int range." }
        return value.toInt()
    }

    private fun Map<String, JsonScalar>.booleanOrDefault(
        name: String,
        default: Boolean,
    ): Boolean =
        when (val value = this[name]) {
            is JsonScalar.BooleanValue -> value.value
            null -> default
            else -> throw IllegalArgumentException("Field $name is not a boolean.")
        }

    private fun Map<String, JsonScalar>.stringOrNull(name: String): String? =
        when (val value = this[name]) {
            is JsonScalar.StringValue -> value.value
            JsonScalar.NullValue -> null
            else -> null
        }
}
