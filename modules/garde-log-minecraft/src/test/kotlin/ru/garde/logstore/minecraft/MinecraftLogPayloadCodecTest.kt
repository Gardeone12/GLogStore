package ru.garde.logstore.minecraft

import org.junit.jupiter.api.io.TempDir
import ru.garde.logstore.GardeLogStore
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MinecraftLogPayloadCodecTest {
    @TempDir
    lateinit var tempDir: Path

    @Test
    fun decodesSchemaOnePayloads() {
        val text =
            """
            {"schema":1,"kind":"chat","direction":"server-to-client","timestampMillis":123,
            "server":"local","world":"world","player":"Alex","plainText":"hi",
            "rawTextJson":"{\"text\":\"hi\"}","readableLine":"[Alex] hi","source":"minecraft"}
            """.trimIndent().replace("\n", "")

        val decoded = assertNotNull(MinecraftLogPayloadCodec.decodeFromString(text))

        assertEquals(1, decoded.schema)
        assertEquals(MinecraftLogKinds.CHAT, decoded.kind)
        assertEquals("server-to-client", decoded.direction)
        assertEquals("local", decoded.server)
        assertEquals("world", decoded.world)
        assertEquals("Alex", decoded.player)
        assertEquals("hi", decoded.plainText)
        assertNull(decoded.sessionId)
        assertFalse(decoded.hasClickEvents)
    }

    @Test
    fun encodesAndDecodesSchemaTwoPayloadWithAllOptionalFields() {
        val payload =
            MinecraftLogPayload(
                kind = MinecraftLogKinds.CHAT,
                direction = MinecraftLogDirections.INCOMING,
                timestampMillis = 123L,
                server = "legacy-server",
                world = "legacy-world",
                player = "legacy-player",
                plainText = "[VIP] Alex: hello",
                rawTextJson = "{\"text\":\"hello\"}",
                readableLine = "Alex: hello",
                source = "custom-chat",
                sessionId = "session-1",
                serverAddress = "example.org",
                serverName = "Example",
                worldName = "Overworld",
                dimension = "minecraft:overworld",
                senderName = "Alex",
                senderUuid = "00000000-0000-0000-0000-000000000001",
                senderDisplayNamePlain = "Alex",
                senderDisplayNameJson = "{\"text\":\"Alex\"}",
                rankPrefixPlain = "[VIP]",
                rankPrefixJson = "{\"text\":\"[VIP]\"}",
                messagePlain = "Alex: hello",
                messageJson = "{\"text\":\"Alex: hello\"}",
                bodyPlain = "hello",
                bodyJson = "{\"text\":\"hello\"}",
                hasClickEvents = true,
                hasHoverEvents = true,
                clickEventKinds = "suggest_command,open_url",
                hoverEventKinds = "show_text",
                language = "en_us",
                channel = "global",
            )

        val encoded = MinecraftLogPayloadCodec.encodeToString(payload)
        val decoded = assertNotNull(MinecraftLogPayloadCodec.decodeFromString(encoded))

        assertTrue(encoded.contains("\"schema\":2"))
        assertTrue(encoded.contains("\"hasClickEvents\":true"))
        assertEquals(payload, decoded)
    }

    @Test
    fun escapesQuotesBackslashesNewlinesAndUnicode() {
        val payload =
            MinecraftLogPayload(
                kind = MinecraftLogKinds.SYSTEM,
                direction = MinecraftLogDirections.LOCAL,
                timestampMillis = 5L,
                plainText = "quote=\" slash=\\ line\n unicode=Привет",
            )

        val encoded = MinecraftLogPayloadCodec.encodeToString(payload)
        val decoded = assertNotNull(MinecraftLogPayloadCodec.decodeFromString(encoded))

        assertTrue(encoded.contains("quote=\\\" slash=\\\\ line\\n unicode=Привет"))
        assertEquals(payload.plainText, decoded.plainText)
    }

    @Test
    fun incomingChatHelperSetsFallbackFields() {
        val payload =
            MinecraftLogPayloads.incomingChat(
                timestampMillis = 10L,
                plainText = "[VIP] Alex: hello",
                rawTextJson = "{\"text\":\"hello\"}",
                serverAddress = "example.org",
                worldName = "world",
                senderName = "Alex",
                senderUuid = "uuid-1",
                bodyPlain = "hello",
                rankPrefixPlain = "[VIP]",
                hasClickEvents = true,
                clickEventKinds = "suggest_command",
            )

        assertEquals(2, payload.schema)
        assertEquals(MinecraftLogKinds.CHAT, payload.kind)
        assertEquals(MinecraftLogDirections.INCOMING, payload.direction)
        assertEquals("example.org", payload.server)
        assertEquals("world", payload.world)
        assertEquals("Alex", payload.player)
        assertEquals("Alex", payload.senderName)
        assertEquals("hello", payload.bodyPlain)
        assertEquals("[VIP] Alex: hello", payload.messagePlain)
        assertTrue(payload.hasClickEvents)
    }

    @Test
    fun outgoingCommandHelperSetsCommandFields() {
        val payload =
            MinecraftLogPayloads.outgoingCommand(
                timestampMillis = 20L,
                command = "/spawn",
                serverAddress = "example.org",
                worldName = "world",
                senderName = "Steve",
            )

        assertEquals(MinecraftLogKinds.COMMAND, payload.kind)
        assertEquals(MinecraftLogDirections.OUTGOING, payload.direction)
        assertEquals("/spawn", payload.plainText)
        assertEquals("/spawn", payload.bodyPlain)
        assertEquals("/spawn", payload.messagePlain)
    }

    @Test
    fun typeForMapsKnownPayloadKinds() {
        assertEquals(
            MinecraftLogRecordTypes.CHAT_INCOMING,
            MinecraftLogRecords.typeFor(MinecraftLogPayloads.incomingChat(1L, "hello")),
        )
        assertEquals(
            MinecraftLogRecordTypes.CHAT_OUTGOING,
            MinecraftLogRecords.typeFor(MinecraftLogPayloads.outgoingChat(1L, "hello")),
        )
        assertEquals(
            MinecraftLogRecordTypes.COMMAND_OUTGOING,
            MinecraftLogRecords.typeFor(MinecraftLogPayloads.outgoingCommand(1L, "/spawn")),
        )
        assertEquals(
            MinecraftLogRecordTypes.WHISPER_INCOMING,
            MinecraftLogRecords.typeFor(MinecraftLogPayloads.whisperIncoming(1L, "psst")),
        )
        assertEquals(
            MinecraftLogRecordTypes.WHISPER_OUTGOING,
            MinecraftLogRecords.typeFor(MinecraftLogPayloads.whisperOutgoing(1L, "psst")),
        )
        assertEquals(
            MinecraftLogRecordTypes.ACTION_BAR,
            MinecraftLogRecords.typeFor(
                MinecraftLogPayload(
                    kind = MinecraftLogKinds.ACTION_BAR,
                    direction = MinecraftLogDirections.LOCAL,
                    timestampMillis = 1L,
                    plainText = "action",
                ),
            ),
        )
        assertEquals(
            MinecraftLogRecordTypes.TITLE,
            MinecraftLogRecords.typeFor(
                MinecraftLogPayload(
                    kind = MinecraftLogKinds.TITLE,
                    direction = MinecraftLogDirections.LOCAL,
                    timestampMillis = 1L,
                    plainText = "title",
                ),
            ),
        )
        assertEquals(
            MinecraftLogRecordTypes.GAME_INFO,
            MinecraftLogRecords.typeFor(
                MinecraftLogPayload(
                    kind = MinecraftLogKinds.GAME_INFO,
                    direction = MinecraftLogDirections.LOCAL,
                    timestampMillis = 1L,
                    plainText = "info",
                ),
            ),
        )
        assertEquals(
            MinecraftLogRecordTypes.SYSTEM,
            MinecraftLogRecords.typeFor(MinecraftLogPayloads.system(1L, "system")),
        )
    }

    @Test
    fun payloadBytesAndAppendToUseMinecraftRecordType() {
        val payload = MinecraftLogPayloads.incomingChat(100L, "hello", senderName = "Alex")
        val bytes = MinecraftLogRecords.payloadBytes(payload)

        assertContentEquals(bytes, MinecraftLogPayloadCodec.encode(payload))

        GardeLogStore.open(tempDir).use { store ->
            val id = MinecraftLogRecords.appendTo(store, payload, flags = 3)
            val record = assertNotNull(store.readById(id))

            assertEquals(MinecraftLogRecordTypes.CHAT_INCOMING, record.type)
            assertEquals(100L, record.timestampMillis)
            assertEquals(3, record.flags)
            assertEquals(payload, MinecraftLogRecords.fromRecord(record))
        }
    }

    @Test
    fun toRecordAndFromRecordRoundTrip() {
        val payload = MinecraftLogPayloads.outgoingCommand(50L, "/home")
        val record = MinecraftLogRecords.toRecord(payload, id = 42L, flags = 9)

        assertEquals(42L, record.id)
        assertEquals(MinecraftLogRecordTypes.COMMAND_OUTGOING, record.type)
        assertEquals(50L, record.timestampMillis)
        assertEquals(9, record.flags)
        assertEquals(payload, MinecraftLogRecords.fromRecord(record))
    }

    @Test
    fun displayLinePrefersReadableLineThenSenderBodyThenPlainText() {
        val readable =
            MinecraftLogPayloads.incomingChat(
                timestampMillis = 1L,
                plainText = "plain",
                readableLine = "readable",
            )
        val senderBody =
            MinecraftLogPayloads.incomingChat(
                timestampMillis = 1L,
                plainText = "plain",
                senderName = "Alex",
                rankPrefixPlain = "[VIP]",
                bodyPlain = "hello",
            )
        val plain = MinecraftLogPayloads.system(timestampMillis = 1L, plainText = "system")

        assertEquals("readable", MinecraftLogPayloadView.displayLine(readable))
        assertEquals("[VIP] Alex: hello", MinecraftLogPayloadView.displayLine(senderBody))
        assertEquals("system", MinecraftLogPayloadView.displayLine(plain))
    }

    @Test
    fun searchableTextCombinesUsefulPlainFields() {
        val payload =
            MinecraftLogPayloads.incomingChat(
                timestampMillis = 1L,
                plainText = "[VIP] Alex: hello",
                serverAddress = "example.org",
                worldName = "world",
                senderName = "Alex",
                senderDisplayNamePlain = "AlexTheGreat",
                rankPrefixPlain = "[VIP]",
                bodyPlain = "hello",
                dimension = "minecraft:overworld",
                messageJson = "{\"text\":\"ignored when plain exists\"}",
            )

        val searchable = MinecraftLogPayloadView.searchableText(payload)

        assertTrue(searchable.contains("[VIP] Alex: hello"))
        assertTrue(searchable.contains("AlexTheGreat"))
        assertTrue(searchable.contains("example.org"))
        assertTrue(searchable.contains("minecraft:overworld"))
        assertFalse(searchable.contains("ignored when plain exists"))
    }

    @Test
    fun decodeReturnsNullForMalformedOrUnsupportedJson() {
        assertNull(MinecraftLogPayloadCodec.decode("not-json".encodeToByteArray()))
        assertNull(MinecraftLogPayloadCodec.decodeFromString("{\"schema\":99,\"kind\":\"chat\"}"))
        assertNull(MinecraftLogPayloadCodec.decodeFromString("{\"schema\":2,\"kind\":{}}"))
    }

    @Test
    fun minecraftPackageDoesNotImportPlatformDependencies() {
        val moduleRoot =
            listOf(
                Path.of("."),
                Path.of("modules", "garde-log-minecraft"),
            ).first { candidate ->
                Files.isDirectory(
                    candidate.resolve(Path.of("src", "main", "kotlin", "ru", "garde", "logstore", "minecraft")),
                )
            }
        val roots =
            listOf(
                moduleRoot.resolve(Path.of("src", "main", "kotlin", "ru", "garde", "logstore", "minecraft")),
                moduleRoot.resolve(Path.of("src", "test", "kotlin", "ru", "garde", "logstore", "minecraft")),
            )
        val banned =
            listOf(
                "net" + ".minecraft",
                "net" + ".fabricmc",
                "org" + ".bukkit",
                "io" + ".papermc",
                "net" + ".kyori",
            )

        val offendingImports =
            roots.flatMap { root ->
                Files.walk(root).use { stream ->
                    stream.filter { Files.isRegularFile(it) && it.extension == "kt" }
                        .flatMap { path ->
                            Files.readAllLines(path).stream()
                                .map { line -> path to line.trim() }
                        }
                        .filter { (_, line) -> banned.any { bannedImport -> line.startsWith("import $bannedImport") } }
                        .toList()
                }
            }

        assertTrue(offendingImports.isEmpty(), offendingImports.joinToString("\n") { (path, line) -> "$path: $line" })
    }
}
