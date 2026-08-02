package ru.garde.logstore.importer

import org.junit.jupiter.api.io.TempDir
import ru.garde.logstore.GardeLogStore
import ru.garde.logstore.core.LogRecord
import ru.garde.logstore.export.GardeLogExporter
import ru.garde.logstore.export.LogExportOptions
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class GardeLogImporterTest {
    @TempDir
    lateinit var tempDir: Path

    @Test
    fun importsJsonLinesExportedByExporter() {
        val sourceDir = tempDir.resolve("source")
        val target = tempDir.resolve("records.jsonl")
        GardeLogStore.open(sourceDir).use { source ->
            source.append(type = 7, payload = byteArrayOf(0, -1, 1), timestampMillis = 10L, flags = 3)
            source.appendText(type = 8, text = "hello", timestampMillis = 11L, flags = 4)
            GardeLogExporter.exportJsonLines(source, target)
        }

        GardeLogStore.open(tempDir.resolve("dest")).use { dest ->
            val result = GardeLogImporter.importJsonLines(dest, target)
            val records = dest.readAll()

            assertEquals(2, result.recordsImported)
            assertEquals(2, result.linesRead)
            assertEquals(0, result.malformedLines)
            assertEquals(listOf(1L, 2L), records.map { it.id })
            assertContentEquals(byteArrayOf(0, -1, 1), records[0].payload)
            assertEquals("hello", records[1].payloadAsString())
            assertEquals(8, records[1].type)
            assertEquals(4, records[1].flags)
        }
    }

    @Test
    fun importsPayloadTextWhenBase64IsMissing() {
        val source = tempDir.resolve("text-only.jsonl")
        Files.writeString(
            source,
            """{"id":42,"timestampMillis":100,"type":2,"flags":1,"payloadSize":11,"payloadText":"hello\nworld"}""",
        )

        GardeLogStore.open(tempDir.resolve("dest")).use { store ->
            val result = GardeLogImporter.importJsonLines(store, source)
            val record = store.readAll().single()

            assertEquals(1, result.recordsImported)
            assertEquals("hello\nworld", record.payloadAsString())
            assertEquals(1L, record.id)
        }
    }

    @Test
    fun preservesIdsWhenEnabledAndIdsAreMonotonic() {
        val source = tempDir.resolve("preserve.jsonl")
        Files.writeString(
            source,
            listOf(
                """{"id":5,"timestampMillis":50,"type":1,"flags":0,"payloadSize":3,"payloadText":"one"}""",
                """{"id":6,"timestampMillis":60,"type":1,"flags":0,"payloadSize":3,"payloadText":"two"}""",
            ).joinToString("\n"),
        )

        GardeLogStore.open(tempDir.resolve("dest")).use { store ->
            val result =
                GardeLogImporter.importJsonLines(
                    store = store,
                    source = source,
                    options = LogImportOptions(preserveIds = true),
                )

            assertEquals(2, result.recordsImported)
            assertEquals(listOf(5L, 6L), store.readAll().map { it.id })
        }
    }

    @Test
    fun skipsMalformedLinesWhenEnabled() {
        val source = tempDir.resolve("malformed.jsonl")
        Files.writeString(
            source,
            listOf(
                """{"id":1,"timestampMillis":10,"type":1,"flags":0,"payloadSize":2,"payloadText":"ok"}""",
                "not-json",
                """{"id":2,"timestampMillis":20,"type":1,"flags":0}""",
            ).joinToString("\n"),
        )

        GardeLogStore.open(tempDir.resolve("dest")).use { store ->
            val result = GardeLogImporter.importJsonLines(store, source)

            assertEquals(1, result.recordsImported)
            assertEquals(3, result.linesRead)
            assertEquals(2, result.malformedLines)
            assertEquals("ok", store.readAll().single().payloadAsString())
        }
    }

    @Test
    fun failsOnMalformedLineWhenSkippingIsDisabled() {
        val source = tempDir.resolve("fail.jsonl")
        Files.writeString(source, "not-json")

        GardeLogStore.open(tempDir.resolve("dest")).use { store ->
            assertFailsWith<IllegalArgumentException> {
                GardeLogImporter.importJsonLines(
                    store = store,
                    source = source,
                    options = LogImportOptions(skipMalformedLines = false),
                )
            }
        }
    }

    @Test
    fun skipsNonMonotonicPreservedIdsAsMalformed() {
        val source = tempDir.resolve("bad-ids.jsonl")
        Files.writeString(
            source,
            listOf(
                """{"id":5,"timestampMillis":50,"type":1,"flags":0,"payloadSize":3,"payloadText":"one"}""",
                """{"id":4,"timestampMillis":60,"type":1,"flags":0,"payloadSize":3,"payloadText":"two"}""",
            ).joinToString("\n"),
        )

        GardeLogStore.open(tempDir.resolve("dest")).use { store ->
            val result =
                GardeLogImporter.importJsonLines(
                    store = store,
                    source = source,
                    options = LogImportOptions(preserveIds = true),
                )

            assertEquals(1, result.recordsImported)
            assertEquals(1, result.malformedLines)
            assertEquals(listOf(5L), store.readAll().map(LogRecord::id))
        }
    }

    @Test
    fun overlongLineIsDrainedAndReportedAsOneMalformedLine() {
        val source = tempDir.resolve("overlong.jsonl")
        Files.writeString(source, "12345678901\r\n{}")

        GardeLogStore.open(tempDir.resolve("overlong-dest")).use { store ->
            val result =
                GardeLogImporter.importJsonLines(
                    store,
                    source,
                    LogImportOptions(maxLineChars = 10, skipMalformedLines = true),
                )

            assertEquals(2, result.linesRead)
            assertEquals(2, result.malformedLines)
            assertEquals(listOf(1, 2), result.diagnostics.map { it.lineNumber })
            assertTrue(result.diagnostics.first().message.contains("maxLineChars=10"))
        }
    }

    @Test
    fun supportsBomCrlfAndFinalLineWithoutNewline() {
        val source = tempDir.resolve("bom-crlf.jsonl")
        val first = """{"id":1,"timestampMillis":1,"type":1,"flags":0,"payloadSize":12,"payloadText":"Привет"}"""
        val second = """{"id":2,"timestampMillis":2,"type":2,"flags":0,"payloadSize":0,"payloadText":""}"""
        Files.writeString(source, "\uFEFF$first\r\n$second")

        GardeLogStore.open(tempDir.resolve("bom-dest")).use { store ->
            val result = GardeLogImporter.importJsonLines(store, source)

            assertEquals(2, result.recordsImported)
            assertEquals("Привет", store.readById(1)?.payloadAsString())
            assertContentEquals(byteArrayOf(), store.readById(2)?.payload)
        }
    }

    @Test
    fun parsesEmojiSurrogatePairWithoutReplacementCharacter() {
        val record =
            JsonLineRecordParser.parseRequired(
                """{"id":1,"timestampMillis":1,"type":1,"flags":0,"payloadSize":4,"payloadText":"\uD83D\uDE00"}""",
            )

        assertEquals("😀", record.payload.toString(Charsets.UTF_8))
        assertContentEquals("😀".toByteArray(), record.payload)
    }

    @Test
    fun rejectsLeadingZeroOverflowAndInvalidSurrogates() {
        listOf("01", "00", "-01", "9223372036854775808", "-9223372036854775809").forEach { id ->
            assertFailsWith<IllegalArgumentException>(id) {
                JsonLineRecordParser.parseRequired(
                    """{"id":$id,"timestampMillis":1,"type":1,"flags":0,"payloadSize":0,"payloadText":""}""",
                )
            }
        }
        listOf("\\uD83D", "\\uDE00", "\\uD83D\\u0041").forEach { escaped ->
            assertFailsWith<IllegalArgumentException>(escaped) {
                JsonLineRecordParser.parseRequired(
                    """{"id":1,"timestampMillis":1,"type":1,"flags":0,"payloadText":"$escaped"}""",
                )
            }
        }
    }

    @Test
    fun payloadTextRoundTripsWithExplicitNonUtf8Charset() {
        val charset = Charsets.UTF_16LE
        val sourceDirectory = tempDir.resolve("utf16-source")
        val jsonl = tempDir.resolve("utf16.jsonl")
        GardeLogStore.open(sourceDirectory).use { store ->
            store.appendText(text = "Привет 😀", charset = charset)
            GardeLogExporter.exportJsonLines(
                store,
                jsonl,
                options =
                    LogExportOptions(
                        charset = charset,
                        includePayloadText = true,
                        includePayloadBase64 = false,
                    ),
            )
        }

        GardeLogStore.open(tempDir.resolve("utf16-dest")).use { store ->
            val result = GardeLogImporter.importJsonLines(store, jsonl, LogImportOptions(charset = charset))

            assertEquals(1, result.recordsImported)
            assertContentEquals("Привет 😀".toByteArray(charset), store.readById(1)?.payload)
        }
    }
}
