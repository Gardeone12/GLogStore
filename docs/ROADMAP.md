# Roadmap

## Near Term
- Stabilize JVM API.
- Add examples for import, compression, JDBC, viewer, CLI, and Minecraft schema usage.
- Add more corruption/recovery tests.
- Add CLI packaging notes.
- Improve import diagnostics.

## Later
- Richer import workflows and mapping options.
- Compression policy APIs on top of the payload helper.
- More SQL integration examples with caller-supplied JDBC drivers.
- Better benchmark suite.
- Maven publishing.

## Future / Optional
- Graphical log viewer built on `ru.garde.logstore.viewer`.
- Minecraft/Fabric/Paper/Bukkit adapters outside the core library for live text/component conversion.
- Android backend.
- JS backend.
- Kotlin Multiplatform split if the API is redesigned for non-JVM targets.