# GardeLogStore

GardeLogStore is an early-development `0.1.3-dev` Kotlin/JVM library for
structured append-only binary log storage. The implementation is intentionally
small: a platform-neutral core API plus a JVM file backend and safe export
helpers.

The project is not tied to Minecraft, Fabric, Paper, Bukkit, Adventure,
Android, JS, or web APIs. Those adapters are future work.

## Storage Files

Each store uses two files with the same base name:

- `.glog` is the append-only binary data file. It contains a header, length
  prefixed records, metadata fields, payload bytes, and a CRC32 checksum per
  record.
- `.gidx` is the binary index file. It stores record ids, timestamps, types,
  flags, offsets, and record lengths so reads can locate records without
  scanning the full log.

The `0.1.3-dev` API keeps the existing binary format and adds export utilities
for JSON Lines and plain text. Export writes separate files and does not change
`.glog` or `.gidx`.

## JVM Usage

```kotlin
import ru.garde.logstore.GardeLogStore
import ru.garde.logstore.LogRecordTypes
import java.nio.file.Path

fun main() {
    GardeLogStore.open(Path.of("logs"), name = "history").use { store ->
        val id = store.append(
            type = LogRecordTypes.INFO,
            payload = "hello".encodeToByteArray(),
        )

        val record = store.readById(id)
        println(record?.payload?.decodeToString())
    }
}
```

## Text Payload Helper

`appendText` stores text as normal payload bytes. It does not add JSON,
serialization metadata, encryption, or a text-only record format.

```kotlin
val id = store.appendText(
    type = LogRecordTypes.INFO,
    text = "server started",
)

val text = store.readById(id)?.payloadAsString()
```

`ByteArray` payload APIs remain the main low-level API. Do not assume every
record payload is text.

## Range Reads

Range reads use the in-memory metadata loaded from `.gidx` to select records,
then read payload bytes only for the selected records from `.glog`.

```kotlin
val firstPage = store.readRange(startId = 100, limit = 50)
val nextPage = store.readAfter(id = firstPage.last().id, limit = 50)
val previous = store.readBefore(id = 100, limit = 25)
```

Metadata ranges do not read payload bytes from `.glog`:

```kotlin
val meta = store.metadataRange(startId = 100, limit = 50)
val newerMeta = store.metadataAfter(id = 150, limit = 50)
val olderMeta = store.metadataBefore(id = 100, limit = 25)
```

All range limits must be non-negative. A limit of `0` returns an empty list, and
missing ids are skipped without failing the call.

## JSON Lines Export

`GardeLogExporter.exportJsonLines` writes one JSON object per record. It uses
only the JDK/Kotlin standard library and escapes JSON strings manually.

```kotlin
import ru.garde.logstore.export.GardeLogExporter
import ru.garde.logstore.export.LogExportOptions
import ru.garde.logstore.export.LogExportRange
import java.nio.file.Path

val result = GardeLogExporter.exportJsonLines(
    store = store,
    target = Path.of("exports/history.jsonl"),
    range = LogExportRange.All,
    options = LogExportOptions(overwrite = true),
)
```

Example JSONL record:

```json
{"id":1,"timestampMillis":1234567890,"type":1,"flags":0,"payloadSize":5,"payloadText":"hello","payloadBase64":"aGVsbG8="}
```

`payloadText` and `payloadBase64` can be disabled independently:

```kotlin
LogExportOptions(
    includePayloadText = false,
    includePayloadBase64 = true,
)
```

Base64 is not encryption. It is only a text encoding of the raw payload bytes.

## Plain Text Export

`GardeLogExporter.exportText` writes one readable line per record. Payload line
breaks are escaped so one record stays on one output line.

```kotlin
val result = GardeLogExporter.exportText(
    store = store,
    target = Path.of("exports/history.txt"),
    range = LogExportRange.Last(limit = 100),
    options = LogExportOptions(overwrite = true),
)
```

Default line shape:

```text
[id=1 timestampMillis=1234567890 type=1 flags=0 size=5] hello
```

If `includePayloadText = false`, text export writes a placeholder such as
`<payload: 5 bytes>`.

## Export Ranges

Export ranges reuse the indexed read APIs and avoid loading huge logs into
memory for unbounded ranges.

```kotlin
LogExportRange.All
LogExportRange.FromId(startId = 100)
LogExportRange.AfterId(id = 100)
LogExportRange.BeforeId(id = 100, limit = 25)
LogExportRange.Last(limit = 100)
```

For `All`, `FromId`, and `AfterId`, the exporter reads records in batches using
`LogExportOptions.batchSize`. For `BeforeId` and `Last`, the requested bounded
range is read at once.

Export is currently one-way only. Import is future work and is not implemented
yet.

## Record Type Constants

`LogRecordTypes` provides optional convenience constants:

- `DEFAULT = 0`
- `INFO = 1`
- `WARNING = 2`
- `ERROR = 3`
- `DEBUG = 4`
- `EVENT = 5`

These constants are not enforced by the store and are not part of the binary
format. Applications may use any custom `Int` type value.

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

`LogRecord` compares payload bytes by content, not by array reference. The
record constructor copies payload bytes, and appending a record copies them
again before writing.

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
separate storage-security strategy. JSONL Base64 export is still plain data, not
a security boundary.

## Manual Benchmark

A disabled `GardeLogStoreManualBenchmarkTest` skeleton is included for rough
local timing of appends, `readLast`, range reads, `readById`, and
`rebuildIndex()`. It is disabled by default and has no timing assertions.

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
- Import from export files later
- Optional compression later

## Not Included Yet

- Import
- Compression
- Encryption
- SQL
- Minecraft Text serialization
- Android backend
- JS backend
- Networking
- UI
- Log viewer