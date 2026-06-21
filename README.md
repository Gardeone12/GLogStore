# GardeLogStore

GardeLogStore is a Kotlin/JVM append-only binary log storage library with
indexed reads, recovery, repair, and JSONL/TXT export.

Status: early development. The API and binary format may still change before a
stable release, and compatibility is not guaranteed before 1.0.0.

## Features

- `.glog` append-only binary data file
- `.gidx` index file
- append and read APIs
- range reads
- metadata reads without loading payload bytes
- verification
- repair and index rebuild
- partial last record repair
- text helper APIs
- JSON Lines export
- TXT export
- automated tests

## Not Included Yet

- import
- compression
- encryption
- SQL
- UI
- log viewer
- Minecraft-specific serialization
- Android backend
- JS backend

## Quick Usage

```kotlin
import ru.garde.logstore.GardeLogStore
import ru.garde.logstore.LogRecordTypes
import ru.garde.logstore.export.GardeLogExporter
import ru.garde.logstore.export.LogExportOptions
import ru.garde.logstore.export.LogExportRange
import java.nio.file.Path

fun main() {
    GardeLogStore.open(Path.of("logs"), name = "history").use { store ->
        store.appendText(
            type = LogRecordTypes.INFO,
            text = "server started",
        )

        val latest = store.readLast(limit = 1)
        println(latest.firstOrNull()?.payloadAsString())

        val result = GardeLogExporter.exportJsonLines(
            store = store,
            target = Path.of("exports/history.jsonl"),
            range = LogExportRange.All,
            options = LogExportOptions(overwrite = true),
        )

        println("Exported ${result.recordsExported} records")
    }
}
```

## Storage Format

Each store uses two files with the same base name:

- `.glog` stores the binary records.
- `.gidx` stores index metadata for fast lookups and range reads.

Records contain an id, timestamp, type, flags, payload bytes, and CRC32. The
index stores ids, timestamps, types, flags, offsets, and record lengths. See
[`docs/FORMAT.md`](docs/FORMAT.md) for a compact format note.

## Public API

The main API is `GardeLogStore`:

- `append(type, payload, timestampMillis, flags)`
- `append(record)`
- `appendText(type, text, timestampMillis, flags, charset)`
- `readLast(limit)`
- `readAll(limit)`
- `readById(id)`
- `readRange(startId, limit)`
- `readAfter(id, limit)`
- `readBefore(id, limit)`
- `metadataLast(limit)`
- `metadataRange(startId, limit)`
- `metadataAfter(id, limit)`
- `metadataBefore(id, limit)`
- `rebuildIndex()` / `repairIndex()`
- `repairPartialLastRecord(truncate = false)`
- `verify()`
- `flush()`
- `close()`

The export API is in `ru.garde.logstore.export`:

- `GardeLogExporter.exportJsonLines(store, target, range, options)`
- `GardeLogExporter.exportText(store, target, range, options)`
- `LogExportRange`
- `LogExportOptions`
- `LogExportResult`

## Recovery

GardeLogStore validates magic bytes, format version, record length, payload
length, and CRC32 checksums. The JVM backend can rebuild `.gidx` from `.glog`,
verify data and index consistency, and optionally truncate an incomplete
trailing record through `repairPartialLastRecord(truncate = true)`.

`verify()` only inspects files and reports issues. It does not rewrite or
truncate files.

## Security Note

GardeLogStore is not encryption and is not a security layer. Payload bytes are
stored as plain binary data. Base64 in JSONL export is not encryption; it is
only a text encoding of raw bytes. Do not store secrets unless the application
handles security separately.

## Build

On Windows:

```powershell
.\gradlew.bat build
```

On Linux/macOS:

```sh
./gradlew build
```

The project uses Java 21 and the Gradle wrapper.

## Documentation

- [`docs/FORMAT.md`](docs/FORMAT.md)
- [`docs/ROADMAP.md`](docs/ROADMAP.md)
- [`docs/RELEASE_CHECKLIST.md`](docs/RELEASE_CHECKLIST.md)

## License

MIT License. See [`LICENSE`](LICENSE).
