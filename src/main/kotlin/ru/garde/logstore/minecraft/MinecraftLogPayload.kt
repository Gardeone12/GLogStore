package ru.garde.logstore.minecraft

data class MinecraftLogPayload(
    val schema: Int = 1,
    val kind: String,
    val direction: String,
    val timestampMillis: Long,
    val server: String? = null,
    val world: String? = null,
    val player: String? = null,
    val plainText: String,
    val rawTextJson: String? = null,
    val readableLine: String? = null,
    val source: String = "minecraft",
)