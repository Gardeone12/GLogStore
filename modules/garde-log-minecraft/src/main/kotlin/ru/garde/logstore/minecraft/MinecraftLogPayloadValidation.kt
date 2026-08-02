package ru.garde.logstore.minecraft

import java.util.UUID

object MinecraftLogPayloadValidation {
    const val MAX_FIELD_CHARS: Int = 65_536

    fun validate(
        payload: MinecraftLogPayload,
        strictUuid: Boolean = true,
    ) {
        require(payload.schema == 1 || payload.schema == 2) { "Only Minecraft schemas 1 and 2 are supported." }
        require(payload.timestampMillis >= 0) { "timestampMillis must not be negative." }
        require(payload.kind.isNotBlank()) { "kind must not be blank." }
        require(payload.direction.isNotBlank()) { "direction must not be blank." }
        allStrings(payload).forEach { value ->
            require(value.length <= MAX_FIELD_CHARS) { "Minecraft payload string exceeds $MAX_FIELD_CHARS chars." }
        }
        if (strictUuid) {
            payload.senderUuid?.let { value ->
                require(runCatching { UUID.fromString(value) }.isSuccess) { "senderUuid is not a canonical UUID." }
            }
        }
    }

    private fun allStrings(payload: MinecraftLogPayload): List<String> =
        listOfNotNull(
            payload.kind,
            payload.direction,
            payload.server,
            payload.world,
            payload.player,
            payload.plainText,
            payload.rawTextJson,
            payload.readableLine,
            payload.source,
            payload.sessionId,
            payload.serverAddress,
            payload.serverName,
            payload.worldName,
            payload.dimension,
            payload.senderName,
            payload.senderUuid,
            payload.senderDisplayNamePlain,
            payload.senderDisplayNameJson,
            payload.rankPrefixPlain,
            payload.rankPrefixJson,
            payload.messagePlain,
            payload.messageJson,
            payload.bodyPlain,
            payload.bodyJson,
            payload.clickEventKinds,
            payload.hoverEventKinds,
            payload.language,
            payload.channel,
        )
}
