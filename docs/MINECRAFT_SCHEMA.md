# Minecraft Schema

`ru.garde.logstore.minecraft` is a schema-only package for Minecraft-oriented log
payloads. It is still part of a general Kotlin/JVM library.

The package has no Minecraft, Fabric, Paper, Bukkit, Adventure, or Sponge
runtime dependency. It does not receive or convert live game `Text` objects.
A mod, plugin, or application should convert game components externally into
plain text and JSON strings, then pass those values to GardeLogStore.

## Schema Versions

Schema 1 is the original compact payload shape:

- `schema`
- `kind`
- `direction`
- `timestampMillis`
- `server`
- `world`
- `player`
- `plainText`
- `rawTextJson`
- `readableLine`
- `source`

Schema 2 keeps all schema 1 fields and adds optional fields for richer chat and
system-message indexing:

- `sessionId`
- `serverAddress`, `serverName`
- `worldName`, `dimension`
- `senderName`, `senderUuid`
- `senderDisplayNamePlain`, `senderDisplayNameJson`
- `rankPrefixPlain`, `rankPrefixJson`
- `messagePlain`, `messageJson`
- `bodyPlain`, `bodyJson`
- `hasClickEvents`, `hasHoverEvents`
- `clickEventKinds`, `hoverEventKinds`
- `language`
- `channel`

`MinecraftLogPayloadCodec` encodes schema 2 by default and decodes schema 1 and
schema 2. Missing optional fields decode as null or false.

## Field Meaning

`plainText` is the full plain text fallback and should be available for search
and display even when richer fields are missing.

`rawTextJson` is the full raw component JSON fallback when the caller can provide
it. The codec stores it as a JSON string, not as a nested object.

`messagePlain` and `messageJson` represent the full message area when available.
For chat, that may include display name and prefix depending on the caller's
parser.

`bodyPlain` and `bodyJson` represent the actual translatable or user-written body
after nickname and rank/prefix separation.

`rankPrefixPlain` and `rankPrefixJson` are optional rank or prefix summaries.

`senderDisplayNameJson` can store a sender display component as JSON text when
the caller can provide it.

`clickEventKinds` and `hoverEventKinds` are comma-separated summaries, not full
event payloads. Full click and hover data should remain inside `rawTextJson` or
`messageJson` if the caller can provide them.

## Constants

Record type constants live in `MinecraftLogRecordTypes`:

- `CHAT_INCOMING`
- `CHAT_OUTGOING`
- `SYSTEM`
- `COMMAND_OUTGOING`
- `WHISPER_INCOMING`
- `WHISPER_OUTGOING`
- `ACTION_BAR`
- `TITLE`
- `GAME_INFO`

Kind constants live in `MinecraftLogKinds`, and direction constants live in
`MinecraftLogDirections`. Applications may still define their own record types
when these constants do not match their storage model.

## Examples

Incoming chat:

```kotlin
val payload = MinecraftLogPayloads.incomingChat(
    timestampMillis = System.currentTimeMillis(),
    plainText = "[VIP] Alex: hello",
    rawTextJson = fullComponentJson,
    serverAddress = "example.org",
    worldName = "world",
    senderName = "Alex",
    bodyPlain = "hello",
    rankPrefixPlain = "[VIP]",
    hasHoverEvents = true,
    hoverEventKinds = "show_text",
)
val id = MinecraftLogRecords.appendTo(store, payload)
```

Outgoing command:

```kotlin
val payload = MinecraftLogPayloads.outgoingCommand(
    timestampMillis = System.currentTimeMillis(),
    command = "/spawn",
    serverAddress = "example.org",
    worldName = "world",
)
```

System message:

```kotlin
val payload = MinecraftLogPayloads.system(
    timestampMillis = System.currentTimeMillis(),
    plainText = "Server restart in 5 minutes",
    channel = "system",
)
```

Separating a translated body:

```kotlin
val payload = MinecraftLogPayloads.incomingChat(
    timestampMillis = now,
    plainText = "[Admin] Sam: joined the game",
    senderName = "Sam",
    rankPrefixPlain = "[Admin]",
    messagePlain = "Sam: joined the game",
    bodyPlain = "joined the game",
)
```

Preserving style and event data:

```kotlin
val payload = MinecraftLogPayloads.incomingChat(
    timestampMillis = now,
    plainText = "Alex: click here",
    rawTextJson = fullComponentJson,
    messageJson = messageAreaJson,
    hasClickEvents = true,
    clickEventKinds = "open_url",
)
```

The examples assume `fullComponentJson` and `messageAreaJson` are produced by the
calling mod or plugin. GardeLogStore stores those strings but does not know how
to extract them from live game objects.