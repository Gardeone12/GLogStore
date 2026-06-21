# GardeLogStore

GardeLogStore is a small Kotlin/JVM library for structured append-only log
storage. It is designed as a general-purpose log store that can later be used
from Minecraft mods, Minecraft server plugins, regular Kotlin/JVM apps, and
future Android or web backends.

The first backend stores records in local JVM files. The core API does not
depend on Minecraft, Bukkit, Fabric, Paper, Adventure, Android, or web APIs.

## Files

Each store uses two binary files with the same base name:

- `.glog` contains append-only binary record data.
- `.gidx` contains an index of record ids, timestamps, types, flags, offsets,
  and lengths.

The index lets `readLast(N)` read recent records without scanning the whole log
file. If the index is missing or corrupt, it can be rebuilt from the `.glog`
file.

## Usage

```kotlin
import ru.garde.logstore.GardeLogStore
import java.nio.file.Path

fun main() {
    GardeLogStore.open(Path.of("logs"), name = "history").use { store ->
        val id = store.append(
            type = 1,
            payload = "hello".encodeToByteArray(),
        )

        val record = store.readById(id)
        println(record?.payload?.decodeToString())
    }
}
```

## Security note

GardeLogStore is not encryption and is not a security boundary. Payload bytes
are stored as plain binary data. Do not put secrets into logs unless your
application already handles storage security separately.

## Example use cases

- Minecraft chat logs
- Plugin event logs
- Kotlin application logs
- Local app history

## Roadmap

- JVM backend first
- Android backend later
- JS/web backend later
- Optional compression later
- Optional JSON export later

## Not included in this version

- Compression
- Encryption
- SQL
- Minecraft Text serialization
- Android backend
- JS backend
- Networking
- UI
- Log viewer
