package ru.garde.logstore.minecraft

class MinecraftLogEntryBuilder private constructor(
    private val eventType: MinecraftLogEventType,
) {
    private var timestampMillis: Long = System.currentTimeMillis()
    private var direction: String = MinecraftLogDirections.LOCAL
    private var playerName: String? = null
    private var playerUuid: String? = null
    private var plainText: String = ""
    private var jsonText: String? = null
    private var source: String = "minecraft"
    private var environment: MinecraftLogEnvironment = MinecraftLogEnvironment()

    fun timestampMillis(value: Long) = apply { timestampMillis = value }

    fun direction(value: String) = apply { direction = value }

    fun playerName(value: String?) = apply { playerName = value }

    fun playerUuid(value: String?) = apply { playerUuid = value }

    fun plainText(value: String) = apply { plainText = value }

    fun jsonText(value: String?) = apply { jsonText = value }

    fun source(value: String) = apply { source = value }

    fun environment(value: MinecraftLogEnvironment) = apply { environment = value }

    fun serverId(value: String?) = apply { environment = environment.copy(serverId = value) }

    fun worldId(value: String?) = apply { environment = environment.copy(worldId = value) }

    fun build(): MinecraftLogPayload =
        MinecraftLogPayload(
            kind = eventType.wireName,
            direction = direction,
            timestampMillis = timestampMillis,
            server = environment.serverId,
            world = environment.worldId,
            player = playerName,
            plainText = plainText,
            rawTextJson = jsonText,
            source = source,
            serverName = environment.serverName,
            worldName = environment.worldName,
            dimension = environment.dimension,
            senderName = playerName,
            senderUuid = playerUuid,
            messagePlain = plainText,
            messageJson = jsonText,
        ).also { MinecraftLogPayloadValidation.validate(it, strictUuid = true) }

    companion object {
        @JvmStatic fun chat(): MinecraftLogEntryBuilder =
            MinecraftLogEntryBuilder(MinecraftLogEventType.CHAT)
                .direction(MinecraftLogDirections.INCOMING)

        @JvmStatic fun command(): MinecraftLogEntryBuilder =
            MinecraftLogEntryBuilder(MinecraftLogEventType.COMMAND)
                .direction(MinecraftLogDirections.OUTGOING)

        @JvmStatic fun join(): MinecraftLogEntryBuilder = MinecraftLogEntryBuilder(MinecraftLogEventType.JOIN)

        @JvmStatic fun leave(): MinecraftLogEntryBuilder = MinecraftLogEntryBuilder(MinecraftLogEventType.LEAVE)

        @JvmStatic fun death(): MinecraftLogEntryBuilder = MinecraftLogEntryBuilder(MinecraftLogEventType.DEATH)

        @JvmStatic fun custom(): MinecraftLogEntryBuilder = MinecraftLogEntryBuilder(MinecraftLogEventType.CUSTOM)
    }
}
