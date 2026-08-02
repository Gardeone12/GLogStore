package ru.garde.logstore.export

import org.junit.jupiter.api.io.TempDir
import ru.garde.logstore.GardeLogStore
import ru.garde.logstore.LogRecordTypes
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GardeLogExporterTest {
    @TempDir
    lateinit var tempDir: Path

    @Test
    fun exportsEmptyStoreAsEmptyJsonLinesFile() {
        GardeLogStore.open(tempDir).use { store ->
            val target = tempDir.resolve("empty.jsonl")

            val result = GardeLogExporter.exportJsonLines(store, target)

            assertEquals(0, result.recordsExported)
            assertEquals(0, result.bytesWritten)
            assertEquals(target, result.target)
            assertEquals("", Files.readString(target))
        }
    }

    @Test
    fun exportsOneTextRecordAsJsonLine() {
        GardeLogStore.open(tempDir).use { store ->
            store.appendText(
                type = LogRecordTypes.INFO,
                text = "hello",
                timestampMillis = 1234567890L,
                flags = 7,
            )

            val result = GardeLogExporter.exportJsonLines(store, tempDir.resolve("one.jsonl"))

            assertEquals(1, result.recordsExported)
            assertEquals(
                listOf(
                    "{\"id\":1,\"timestampMillis\":1234567890,\"type\":1,\"flags\":7," +
                        "\"payloadSize\":5,\"payloadText\":\"hello\",\"payloadBase64\":\"aGVsbG8=\"}",
                ),
                readLines(result.target),
            )
        }
    }

    @Test
    fun exportsMultipleRecordsAsJsonLines() {
        GardeLogStore.open(tempDir).use { store ->
            repeat(3) { index ->
                store.appendText(text = "record-$index", timestampMillis = index.toLong())
            }

            val result = GardeLogExporter.exportJsonLines(store, tempDir.resolve("many.jsonl"))
            val lines = readLines(result.target)

            assertEquals(3, result.recordsExported)
            assertEquals(3, lines.size)
            assertTrue(lines[0].contains("\"id\":1"))
            assertTrue(lines[1].contains("\"id\":2"))
            assertTrue(lines[2].contains("\"id\":3"))
        }
    }

    @Test
    fun jsonLinesEscapesSpecialTextCharacters() {
        GardeLogStore.open(tempDir).use { store ->
            store.appendText(text = "quote=\" slash=\\ newline=\n tab=\t carriage=\r")

            val result =
                GardeLogExporter.exportJsonLines(
                    store = store,
                    target = tempDir.resolve("escaped.jsonl"),
                    options = LogExportOptions(includePayloadBase64 = false),
                )

            assertEquals(
                "{\"id\":1,\"timestampMillis\":${readTimestamp(store)},\"type\":0,\"flags\":0," +
                    "\"payloadSize\":42,\"payloadText\":\"quote=\\\" slash=\\\\ newline=\\n tab=\\t carriage=\\r\"}",
                readLines(result.target).single(),
            )
        }
    }

    @Test
    fun jsonLinesExportsBase64ForBinaryPayload() {
        GardeLogStore.open(tempDir).use { store ->
            store.append(type = 9, payload = byteArrayOf(0, -1, 1), timestampMillis = 5L)

            val result = GardeLogExporter.exportJsonLines(store, tempDir.resolve("binary.jsonl"))
            val line = readLines(result.target).single()

            assertTrue(line.contains("\"payloadBase64\":\"AP8B\""))
            assertFalse(line.contains("\"payloadText\""))
        }
    }

    @Test
    fun jsonLinesCanDisablePayloadText() {
        GardeLogStore.open(tempDir).use { store ->
            store.appendText(text = "hidden", timestampMillis = 1L)

            val result =
                GardeLogExporter.exportJsonLines(
                    store = store,
                    target = tempDir.resolve("no-text.jsonl"),
                    options = LogExportOptions(includePayloadText = false),
                )

            val line = readLines(result.target).single()
            assertFalse(line.contains("payloadText"))
            assertTrue(line.contains("\"payloadBase64\":\"aGlkZGVu\""))
        }
    }

    @Test
    fun jsonLinesCanDisablePayloadBase64() {
        GardeLogStore.open(tempDir).use { store ->
            store.appendText(text = "plain", timestampMillis = 1L)

            val result =
                GardeLogExporter.exportJsonLines(
                    store = store,
                    target = tempDir.resolve("no-base64.jsonl"),
                    options = LogExportOptions(includePayloadBase64 = false),
                )

            val line = readLines(result.target).single()
            assertTrue(line.contains("\"payloadText\":\"plain\""))
            assertFalse(line.contains("payloadBase64"))
        }
    }

    @Test
    fun jsonLinesRejectsExistingTargetWithoutOverwrite() {
        GardeLogStore.open(tempDir).use { store ->
            val target = tempDir.resolve("exists.jsonl")
            Files.writeString(target, "existing")

            assertFailsWith<FileAlreadyExistsException> {
                GardeLogExporter.exportJsonLines(store, target)
            }
            assertEquals("existing", Files.readString(target))
        }
    }

    @Test
    fun jsonLinesOverwritesExistingTargetWhenEnabled() {
        GardeLogStore.open(tempDir).use { store ->
            store.appendText(text = "new", timestampMillis = 1L)
            val target = tempDir.resolve("overwrite.jsonl")
            Files.writeString(target, "existing")

            val result =
                GardeLogExporter.exportJsonLines(
                    store = store,
                    target = target,
                    options = LogExportOptions(overwrite = true),
                )

            assertEquals(1, result.recordsExported)
            assertFalse(Files.readString(target).contains("existing"))
        }
    }

    @Test
    fun jsonLinesExportsLastRange() {
        GardeLogStore.open(tempDir).use { store ->
            appendNumberedText(store, 5)

            val ids = exportJsonIds(store, LogExportRange.Last(limit = 2))

            assertEquals(listOf(4L, 5L), ids)
        }
    }

    @Test
    fun jsonLinesExportsFromIdRange() {
        GardeLogStore.open(tempDir).use { store ->
            appendNumberedText(store, 5)

            val ids = exportJsonIds(store, LogExportRange.FromId(startId = 3L))

            assertEquals(listOf(3L, 4L, 5L), ids)
        }
    }

    @Test
    fun jsonLinesExportsAfterIdRange() {
        GardeLogStore.open(tempDir).use { store ->
            appendNumberedText(store, 5)

            val ids = exportJsonIds(store, LogExportRange.AfterId(id = 3L))

            assertEquals(listOf(4L, 5L), ids)
        }
    }

    @Test
    fun jsonLinesExportsBeforeIdRange() {
        GardeLogStore.open(tempDir).use { store ->
            appendNumberedText(store, 5)

            val ids = exportJsonIds(store, LogExportRange.BeforeId(id = 4L, limit = 2))

            assertEquals(listOf(2L, 3L), ids)
        }
    }

    @Test
    fun zeroLimitRangesExportZeroRecords() {
        GardeLogStore.open(tempDir).use { store ->
            appendNumberedText(store, 3)

            val last =
                GardeLogExporter.exportJsonLines(
                    store = store,
                    target = tempDir.resolve("last-zero.jsonl"),
                    range = LogExportRange.Last(limit = 0),
                )
            val before =
                GardeLogExporter.exportJsonLines(
                    store = store,
                    target = tempDir.resolve("before-zero.jsonl"),
                    range = LogExportRange.BeforeId(id = 3L, limit = 0),
                )

            assertEquals(0, last.recordsExported)
            assertEquals(0, before.recordsExported)
        }
    }

    @Test
    fun exportOptionsRejectInvalidValues() {
        assertFailsWith<IllegalArgumentException> { LogExportOptions(batchSize = 0) }
        assertFailsWith<IllegalArgumentException> { LogExportRange.Last(limit = -1) }
        assertFailsWith<IllegalArgumentException> { LogExportRange.BeforeId(id = 1L, limit = -1) }
    }

    @Test
    fun exportBatchSizeMayExceedStoreMaterializationLimit() {
        GardeLogStore.open(
            tempDir,
            options = ru.garde.logstore.core.LogStoreOptions(maxListRecords = 1),
        ).use { store ->
            appendNumberedText(store, 20)

            val result =
                GardeLogExporter.exportJsonLines(
                    store,
                    tempDir.resolve("large-batch.jsonl"),
                    options = LogExportOptions(batchSize = 10_000),
                )

            assertEquals(20, result.recordsExported)
            assertEquals(
                (1L..20L).toList(),
                readLines(result.target).map { line ->
                    line.substringAfter("\"id\":").substringBefore(',').toLong()
                },
            )
        }
    }

    @Test
    fun exportsOneTextRecordAsPlainText() {
        GardeLogStore.open(tempDir).use { store ->
            store.appendText(type = 2, text = "hello", timestampMillis = 10L, flags = 1)

            val result = GardeLogExporter.exportText(store, tempDir.resolve("one.txt"))

            assertEquals(listOf("[id=1 timestampMillis=10 type=2 flags=1 size=5] hello"), readLines(result.target))
        }
    }

    @Test
    fun exportsMultipleRecordsAsPlainText() {
        GardeLogStore.open(tempDir).use { store ->
            appendNumberedText(store, 3)

            val result = GardeLogExporter.exportText(store, tempDir.resolve("many.txt"))
            val lines = readLines(result.target)

            assertEquals(3, lines.size)
            assertTrue(lines[0].endsWith("record-1"))
            assertTrue(lines[2].endsWith("record-3"))
        }
    }

    @Test
    fun plainTextEscapesPayloadNewlinesToKeepOneLinePerRecord() {
        GardeLogStore.open(tempDir).use { store ->
            store.appendText(text = "first\nsecond\rthird")
            store.appendText(text = "next")

            val result = GardeLogExporter.exportText(store, tempDir.resolve("escaped.txt"))
            val lines = readLines(result.target)

            assertEquals(2, lines.size)
            assertTrue(lines.first().endsWith("first\\nsecond\\rthird"))
        }
    }

    @Test
    fun plainTextCanDisablePayloadText() {
        GardeLogStore.open(tempDir).use { store ->
            store.appendText(text = "hidden")

            val result =
                GardeLogExporter.exportText(
                    store = store,
                    target = tempDir.resolve("placeholder.txt"),
                    options = LogExportOptions(includePayloadText = false),
                )

            assertTrue(readLines(result.target).single().endsWith("<payload: 6 bytes>"))
        }
    }

    @Test
    fun plainTextTargetOverwriteBehaviorMatchesOptions() {
        GardeLogStore.open(tempDir).use { store ->
            store.appendText(text = "new")
            val target = tempDir.resolve("exists.txt")
            Files.writeString(target, "existing")

            assertFailsWith<FileAlreadyExistsException> {
                GardeLogExporter.exportText(store, target)
            }

            val result =
                GardeLogExporter.exportText(
                    store = store,
                    target = target,
                    options = LogExportOptions(overwrite = true),
                )

            assertEquals(1, result.recordsExported)
            assertFalse(Files.readString(target).contains("existing"))
        }
    }

    private fun appendNumberedText(
        store: GardeLogStore,
        count: Int,
    ) {
        repeat(count) { index ->
            store.appendText(text = "record-${index + 1}", timestampMillis = (index + 1).toLong())
        }
    }

    private fun exportJsonIds(
        store: GardeLogStore,
        range: LogExportRange,
    ): List<Long> {
        val target = tempDir.resolve("range-${System.nanoTime()}.jsonl")
        val result =
            GardeLogExporter.exportJsonLines(
                store = store,
                target = target,
                range = range,
                options = LogExportOptions(batchSize = 2),
            )
        return readLines(result.target).map { line ->
            line.substringAfter("\"id\":").substringBefore(',').toLong()
        }
    }

    private fun readLines(path: Path): List<String> = Files.readAllLines(path)

    private fun readTimestamp(store: GardeLogStore): Long = store.readById(1L)?.timestampMillis ?: error("Missing record")
}
