# Minecraft layer

The Minecraft package is a schema/helper layer, not a Fabric, Forge, Paper,
Bukkit, Sponge or Adventure integration.

`MinecraftLogEntryBuilder` accepts plain text, JSON text, UUID strings, player
names, world ids and server ids. `MinecraftLogAdapter` appends the resulting
payload through the normal JVM store.

Mods and plugins must convert live game objects outside this library. Dedicated
platform adapters should become separate modules in the future.
