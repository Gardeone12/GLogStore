package ru.garde.logstore.minecraft

import ru.garde.logstore.GardeLogStore

/**
 * Dependency-free schema adapter. Fabric, Paper, Bukkit and other integrations
 * should translate their live objects to these plain values outside core.
 */
class MinecraftLogAdapter(
    private val store: GardeLogStore,
    val environment: MinecraftLogEnvironment = MinecraftLogEnvironment(),
) {
    fun append(
        builder: MinecraftLogEntryBuilder,
        flags: Int = 0,
    ): Long = append(builder.environment(environment).build(), flags)

    fun append(
        payload: MinecraftLogPayload,
        flags: Int = 0,
    ): Long = MinecraftLogRecords.appendTo(store, payload, flags)
}
