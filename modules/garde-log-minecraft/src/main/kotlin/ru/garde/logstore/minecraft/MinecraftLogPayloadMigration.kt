package ru.garde.logstore.minecraft

/** Explicit compatibility migration from schema 1 payloads to schema 2 fields. */
object MinecraftLogPayloadMigration {
    fun toSchema2(payload: MinecraftLogPayload): MinecraftLogPayload {
        MinecraftLogPayloadValidation.validate(payload, strictUuid = false)
        if (payload.schema == 2) return payload.copy()
        return payload.copy(
            schema = 2,
            serverName = payload.serverName ?: payload.server,
            worldName = payload.worldName ?: payload.world,
            senderName = payload.senderName ?: payload.player,
            messagePlain = payload.messagePlain ?: payload.plainText,
            messageJson = payload.messageJson ?: payload.rawTextJson,
        )
    }
}
