# GardeLogStore

GardeLogStore is an early-development `0.1.x` Kotlin/JVM library for structured
append-only binary log storage. The current implementation is intentionally
small: a platform-neutral core API plus a JVM file backend.

The project is not tied to Minecraft, Fabric, Paper, Bukkit, Adventure,
Android, JS, or web APIs. Those adapters are future work.

## Storage Files

Each store uses two files with the same base name:

- `.glog` is the append-only binary data file. It contains a header, length
  prefixed records, metadata fields, payload bytes, and a CRC32 checksum per
  record.
- `.gidx` is the binary index file. It stores record ids, timestamps, types,
  flags, offsets, and record lengths so recent reads can use the index instead
  of scanning the full log.

## JVM Usage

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

## Public API

The main API is `GardeLogStore`:

- `append(type, payload, timestampMillis, flags)`
- `append(record)`
- `readLast(limit)`
- `readAll(limit)`
- `readById(id)`
- `metadataLast(limit)`
- `rebuildIndex()` / `repairIndex()`
- `repairPartialLastRecord(truncate = false)`
- `verify()`
- `flush()`
- `close()`

`LogRecord` compares payload bytes by content, not by array reference.

## Safety and Recovery

GardeLogStore validates magic bytes, format version, record length, payload
length, and CRC32 checksums.

On open, the JVM backend can safely rebuild `.gidx` from `.glog` when:

- the index file is missing and `rebuildIndexIfMissing = true`
- the index file is corrupt and `rebuildIndexIfCorrupt = true`
- the index is out of sync with valid `.glog` records and
  `rebuildIndexIfOutOfSync = true`

`verify()` only inspects files and reports issues. It does not rewrite or
truncate anything.

If `.glog` is corrupted, the library reports the problem instead of hiding it.
If the last record is partially written, it is detected but not truncated during
normal open. Use `repairPartialLastRecord(truncate = true)` only when the caller
explicitly accepts removing the incomplete trailing bytes. Valid records are not
truncated.

## Security Note

GardeLogStore is not encryption and is not a security layer. Payload bytes are
stored as plain binary data. Do not store secrets unless your application has a
separate storage-security strategy.

## Example Future Uses

- Minecraft chat logs
- Fabric mod history storage
- Paper plugin event logs
- Kotlin/JVM application logs
- Local app history

Minecraft/Fabric/Paper adapters are intentionally not implemented yet. A mod or
plugin can later serialize its own domain objects into `ByteArray` and store them
through this API without bringing Minecraft dependencies into the core library.

## Roadmap

- JVM backend first
- Android backend later
- JS/web backend later
- Optional compression later
- Optional JSON export later

## Not Included Yet

- Compression
- Encryption
- SQL
- Minecraft Text serialization
- Android backend
- JS backend
- Networking
- UI
- Log viewer