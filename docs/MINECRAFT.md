# Minecraft layer

The Minecraft package provides schema types and helpers for game adapters.
For dependency and packaging examples for Paper, Spigot, Velocity, BungeeCord,
Fabric, NeoForge and Forge, see [Minecraft installation](INSTALL.md#minecraft).

`GardeLogStore.open` discovers providers through the service interface's own
classloader and then the thread context classloader. When shading a plugin,
merge the service descriptors. To select the JVM file provider directly, call
`JvmGardeLogStoreProvider().open(directory, name, options)`.

`MinecraftLogEntryBuilder` accepts plain text, JSON text, UUID strings, player
names, world ids and server ids. `MinecraftLogAdapter` appends the resulting
payload through the normal JVM store.

Mods and plugins must convert live game objects outside this library. Dedicated
platform adapters should become separate modules in the future.
