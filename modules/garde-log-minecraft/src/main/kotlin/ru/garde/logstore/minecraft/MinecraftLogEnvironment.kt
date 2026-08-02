package ru.garde.logstore.minecraft

data class MinecraftLogEnvironment(
    val platform: MinecraftLogPlatform = MinecraftLogPlatform.GENERIC,
    val serverId: String? = null,
    val serverName: String? = null,
    val worldId: String? = null,
    val worldName: String? = null,
    val dimension: String? = null,
)
