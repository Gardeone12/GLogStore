package ru.garde.logstore

import org.junit.jupiter.api.io.TempDir
import ru.garde.logstore.core.CorruptedRecordException
import ru.garde.logstore.core.InvalidLogFormatException
import ru.garde.logstore.core.LogRecord
import ru.garde.logstore.core.LogStoreClosedException
import ru.garde.logstore.core.LogStoreLockedException
import ru.garde.logstore.core.LogStoreOptions
import ru.garde.logstore.core.LogVerifyIssueKind
import ru.garde.logstore.core.ReadOnlyLogStoreException
import ru.garde.logstore.format.BinaryLogFormat
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GardeLogStoreTest {
    @TempDir
    lateinit var tempDir: Path

    @Test
    fun opensEmptyStore() {
        GardeLogStore.open(tempDir).use { store ->
            assertTrue(store.readAll().isEmpty())
            val verify = store.verify()
            assertTrue(verify.isValid)
            assertEquals(0, verify.recordCount)
            assertEquals(0, verify.indexEntryCount)
        }
    }

    @Test
    fun appendsOneRecordAndReadsItBack() {
        val payload = byteArrayOf(1, 2, 3, 4)

        GardeLogStore.open(tempDir).use { store ->
            val id = store.append(type = 42, payload = payload, timestampMillis = 1000L, flags = 7)
            val record = assertNotNull(store.readById(id))

            assertEquals(1L, record.id)
            assertEquals(1000L, record.timestampMillis)
            assertEquals(42, record.type)
            assertEquals(7, record.flags)
            assertContentEquals(payload, record.payload)
        }
    }

    @Test
    fun appendsManyRecordsAndReadsLastTen() {
        GardeLogStore.open(tempDir).use { store ->
            repeat(100) { index ->
                store.append(type = index, payload = byteArrayOf(index.toByte()), timestampMillis = index.toLong())
            }

            val records = store.readLast(10)

            assertEquals((91L..100L).toList(), records.map { it.id })
            assertEquals((90..99).toList(), records.map { it.type })
        }
    }

    @Test
    fun readsById() {
        GardeLogStore.open(tempDir).use { store ->
            store.append(type = 1, payload = byteArrayOf(1))
            val targetId = store.append(type = 2, payload = byteArrayOf(2))
            store.append(type = 3, payload = byteArrayOf(3))

            val record = assertNotNull(store.readById(targetId))
            assertEquals(2, record.type)
            assertContentEquals(byteArrayOf(2), record.payload)
            assertNull(store.readById(999L))
        }
    }

    @Test
    fun rebuildsDeletedIndexFromLogFile() {
        writeRecords(5)
        Files.delete(indexFile())

        GardeLogStore.open(tempDir).use { store ->
            assertEquals(5, store.metadataLast(10).size)
            assertEquals((1L..5L).toList(), store.readAll().map { it.id })
            assertTrue(store.verify().isValid)
        }
    }

    @Test
    fun rebuildsCorruptedIndexFromLogFile() {
        writeRecords(4)
        val invalidHeader =
            ByteBuffer.allocate(8)
                .put(byteArrayOf('B'.code.toByte(), 'A'.code.toByte(), 'D'.code.toByte(), '!'.code.toByte()))
                .putInt(1)
                .array()
        Files.write(indexFile(), invalidHeader)

        GardeLogStore.open(tempDir).use { store ->
            assertEquals((1L..4L).toList(), store.readAll().map { it.id })
            assertTrue(store.verify().isValid)
        }
    }

    @Test
    fun rebuildsOutOfSyncIndexFromLogFile() {
        writeRecords(3)
        RandomAccessFile(indexFile().toFile(), "rw").use { file ->
            file.setLength(8)
        }

        GardeLogStore.open(tempDir).use { store ->
            assertEquals((1L..3L).toList(), store.readAll().map { it.id })
            val verify = store.verify()
            assertTrue(verify.isValid)
            assertEquals(3, verify.indexEntryCount)
        }
    }

    @Test
    fun rebuildsGappedIndexWhenFullOpenVerificationIsDisabled() {
        writeRecords(2)
        shortenFirstIndexEntryToCreateGap()

        GardeLogStore.open(tempDir, options = noOpenVerifyOptions()).use { store ->
            assertEquals(listOf(1L, 2L), store.readAll().map { it.id })
            assertTrue(store.verify().isValid)
        }
    }

    @Test
    fun rejectsGappedIndexWhenCorruptIndexRebuildIsDisabled() {
        writeRecords(2)
        shortenFirstIndexEntryToCreateGap()

        assertFailsWith<InvalidLogFormatException> {
            GardeLogStore.open(
                tempDir,
                options =
                    LogStoreOptions(
                        verifyOnOpen = false,
                        rebuildIndexIfCorrupt = false,
                        rebuildIndexIfOutOfSync = false,
                    ),
            )
        }
    }

    @Test
    fun detectsInvalidLogMagic() {
        val invalidHeader =
            ByteBuffer.allocate(8)
                .put(byteArrayOf('B'.code.toByte(), 'A'.code.toByte(), 'D'.code.toByte(), '!'.code.toByte()))
                .putInt(1)
                .array()
        Files.write(logFile(), invalidHeader)

        assertFailsWith<InvalidLogFormatException> {
            GardeLogStore.open(tempDir)
        }
    }

    @Test
    fun detectsCorruptedLogRecord() {
        writeRecords(1)
        RandomAccessFile(logFile().toFile(), "rw").use { file ->
            file.seek(40)
            val value = file.readByte()
            file.seek(40)
            file.writeByte(value.toInt() xor 0x7F)
        }

        assertFailsWith<CorruptedRecordException> {
            GardeLogStore.open(tempDir)
        }
    }

    @Test
    fun reportsCanonicalCrcMismatchIssueWhenOpenVerificationIsDisabled() {
        writeRecords(1)
        RandomAccessFile(logFile().toFile(), "rw").use { file ->
            file.seek(40)
            val value = file.readByte()
            file.seek(40)
            file.writeByte(value.toInt() xor 0x7F)
        }

        GardeLogStore.open(tempDir, options = noOpenVerifyOptions()).use { store ->
            val result = store.verify()

            assertFalse(result.isValid)
            assertEquals(LogVerifyIssueKind.CRC_MISMATCH, result.issues.single().kind)
        }
    }

    @Test
    fun detectsPartialLastRecordOnOpen() {
        writeRecords(2)
        truncateLogBy(3)

        val exception =
            assertFailsWith<CorruptedRecordException> {
                GardeLogStore.open(tempDir)
            }
        assertTrue(exception.message.orEmpty().contains("Partial", ignoreCase = true))
    }

    @Test
    fun reportsPartialLastRecordWithoutTruncating() {
        writeRecords(2)
        val sizeBefore = Files.size(logFile())
        truncateLogBy(5)

        GardeLogStore.open(tempDir, options = noOpenVerifyOptions()).use { store ->
            val result = store.repairPartialLastRecord(truncate = false)

            assertFalse(result.changed)
            assertEquals(1, result.recordsRecovered)
            assertEquals(0, result.truncatedBytes)
            assertEquals(LogVerifyIssueKind.PARTIAL_LAST_RECORD, result.issues.single().kind)
            assertEquals(sizeBefore - 5, Files.size(logFile()))
        }
    }

    @Test
    fun repairsPartialLastRecordWhenTruncateIsExplicit() {
        writeRecords(2)
        truncateLogBy(7)

        GardeLogStore.open(tempDir, options = noOpenVerifyOptions()).use { store ->
            val result = store.repairPartialLastRecord(truncate = true)

            assertTrue(result.changed)
            assertEquals(1, result.recordsRecovered)
            assertEquals(LogVerifyIssueKind.PARTIAL_LAST_RECORD, result.issues.single().kind)
            assertTrue(result.truncatedBytes > 0)
            assertEquals(listOf(1L), store.readAll().map { it.id })
            assertTrue(store.verify().isValid)
        }

        GardeLogStore.open(tempDir).use { reopened ->
            assertEquals(listOf(1L), reopened.readAll().map { it.id })
            assertTrue(reopened.verify().isValid)
        }
    }

    @Test
    fun readLastReturnsRecordsInAppendOrder() {
        GardeLogStore.open(tempDir).use { store ->
            repeat(5) { index ->
                store.append(type = index + 1, payload = byteArrayOf())
            }

            val records = store.readLast(3)

            assertEquals(listOf(3L, 4L, 5L), records.map { it.id })
        }
    }

    @Test
    fun payloadBytesRemainUnchanged() {
        val payload = byteArrayOf(0, 1, 2, 127, -128, -1)

        GardeLogStore.open(tempDir).use { store ->
            val id = store.append(type = 1, payload = payload)
            payload.fill(9)

            val record = assertNotNull(store.readById(id))
            assertContentEquals(byteArrayOf(0, 1, 2, 127, -128, -1), record.payload)
        }
    }

    @Test
    fun logRecordComparesPayloadByContent() {
        val left =
            LogRecord(
                id = 1,
                timestampMillis = 2,
                type = 3,
                flags = 4,
                payload = byteArrayOf(1, 2, 3),
            )
        val right =
            LogRecord(
                id = 1,
                timestampMillis = 2,
                type = 3,
                flags = 4,
                payload = byteArrayOf(1, 2, 3),
            )
        val differentPayload = right.copy(payload = byteArrayOf(1, 2, 4))

        assertEquals(left, right)
        assertEquals(left.hashCode(), right.hashCode())
        assertNotEquals(left, differentPayload)
    }

    @Test
    fun closesAndReopensStore() {
        GardeLogStore.open(tempDir).use { store ->
            store.append(type = 1, payload = "one".encodeToByteArray())
            store.append(type = 2, payload = "two".encodeToByteArray())
            store.flush()
        }

        GardeLogStore.open(tempDir).use { reopened ->
            val records = reopened.readAll()
            assertEquals(listOf(1L, 2L), records.map { it.id })
            assertContentEquals("two".encodeToByteArray(), records.last().payload)
        }
    }

    @Test
    fun appendTextWritesUtf8TextAndPayloadAsStringReturnsOriginalText() {
        val text = "hello \u041f\u0440\u0438\u0432\u0435\u0442"

        GardeLogStore.open(tempDir).use { store ->
            val id =
                store.appendText(
                    type = LogRecordTypes.INFO,
                    text = text,
                    timestampMillis = 1234L,
                    flags = 5,
                )

            val record = assertNotNull(store.readById(id))
            assertEquals(LogRecordTypes.INFO, record.type)
            assertEquals(1234L, record.timestampMillis)
            assertEquals(5, record.flags)
            assertEquals(text, record.payloadAsString())
            assertContentEquals(text.encodeToByteArray(), record.payload)
        }
    }

    @Test
    fun readRangeReturnsRecordsFromStartId() {
        GardeLogStore.open(tempDir).use { store ->
            repeat(5) { index ->
                store.append(type = index + 1, payload = byteArrayOf(index.toByte()))
            }

            val records = store.readRange(startId = 3L, limit = 2)

            assertEquals(listOf(3L, 4L), records.map { it.id })
            assertEquals(listOf(3, 4), records.map { it.type })
        }
    }

    @Test
    fun readAfterReturnsRecordsAfterId() {
        GardeLogStore.open(tempDir).use { store ->
            repeat(5) { index ->
                store.append(type = index + 1, payload = byteArrayOf(index.toByte()))
            }

            val records = store.readAfter(id = 2L, limit = 3)

            assertEquals(listOf(3L, 4L, 5L), records.map { it.id })
        }
    }

    @Test
    fun readBeforeReturnsClosestPreviousRecordsInAscendingOrder() {
        GardeLogStore.open(tempDir).use { store ->
            repeat(6) { index ->
                store.append(type = index + 1, payload = byteArrayOf(index.toByte()))
            }

            val records = store.readBefore(id = 6L, limit = 3)

            assertEquals(listOf(3L, 4L, 5L), records.map { it.id })
        }
    }

    @Test
    fun metadataRangeDoesNotRequireReadingPayloadBytes() {
        GardeLogStore.open(tempDir).use { store ->
            val id = store.append(type = 9, payload = "payload".encodeToByteArray())
            val meta = store.metadataLast(1).single()

            RandomAccessFile(logFile().toFile(), "rw").use { file ->
                val payloadOffset = meta.offset + 32L
                file.seek(payloadOffset)
                val original = file.readByte()
                file.seek(payloadOffset)
                file.writeByte(original.toInt() xor 0x7F)
            }

            val metadata = store.metadataRange(startId = id, limit = 1)

            assertEquals(id, metadata.single().id)
            assertEquals(9, metadata.single().type)
        }
    }

    @Test
    fun rangeApisReturnEmptyListForZeroLimit() {
        GardeLogStore.open(tempDir).use { store ->
            repeat(3) { index ->
                store.append(type = index + 1, payload = byteArrayOf(index.toByte()))
            }

            assertTrue(store.readRange(startId = 1L, limit = 0).isEmpty())
            assertTrue(store.readAfter(id = 1L, limit = 0).isEmpty())
            assertTrue(store.readBefore(id = 3L, limit = 0).isEmpty())
            assertTrue(store.metadataRange(startId = 1L, limit = 0).isEmpty())
            assertTrue(store.metadataAfter(id = 1L, limit = 0).isEmpty())
            assertTrue(store.metadataBefore(id = 3L, limit = 0).isEmpty())
        }
    }

    @Test
    fun rangeApisRejectNegativeLimit() {
        GardeLogStore.open(tempDir).use { store ->
            assertFailsWith<IllegalArgumentException> { store.readRange(startId = 1L, limit = -1) }
            assertFailsWith<IllegalArgumentException> { store.readAfter(id = 1L, limit = -1) }
            assertFailsWith<IllegalArgumentException> { store.readBefore(id = 1L, limit = -1) }
            assertFailsWith<IllegalArgumentException> { store.metadataRange(startId = 1L, limit = -1) }
            assertFailsWith<IllegalArgumentException> { store.metadataAfter(id = 1L, limit = -1) }
            assertFailsWith<IllegalArgumentException> { store.metadataBefore(id = 1L, limit = -1) }
        }
    }

    @Test
    fun missingIdsDoNotCrashRangeApis() {
        GardeLogStore.open(tempDir).use { store ->
            store.append(
                LogRecord(
                    id = 1L,
                    timestampMillis = 100L,
                    type = 1,
                    flags = 0,
                    payload = byteArrayOf(1),
                ),
            )
            store.append(
                LogRecord(
                    id = 10L,
                    timestampMillis = 200L,
                    type = 10,
                    flags = 0,
                    payload = byteArrayOf(10),
                ),
            )

            assertEquals(listOf(10L), store.readRange(startId = 2L, limit = 10).map { it.id })
            assertEquals(listOf(10L), store.readAfter(id = 5L, limit = 10).map { it.id })
            assertEquals(listOf(1L), store.readBefore(id = 5L, limit = 10).map { it.id })
            assertEquals(listOf(10L), store.metadataRange(startId = 2L, limit = 10).map { it.id })
            assertEquals(listOf(10L), store.metadataAfter(id = 5L, limit = 10).map { it.id })
            assertEquals(listOf(1L), store.metadataBefore(id = 5L, limit = 10).map { it.id })
        }
    }

    @Test
    fun streamingApisIgnoreMaterializedListLimit() {
        listOf(1, 10).forEach { maxListRecords ->
            val directory = tempDir.resolve("max-list-$maxListRecords")
            GardeLogStore.open(
                directory,
                options = LogStoreOptions(maxListRecords = maxListRecords),
            ).use { store ->
                repeat(20) { index ->
                    store.appendText(text = "record-$index", timestampMillis = index.toLong())
                }

                assertEquals((1L..20L).toList(), store.records().map { it.id }.toList())
                assertEquals((1L..20L).toList(), store.metadata().map { it.id }.toList())
                assertTrue(store.records(limit = 0).none())
                assertTrue(store.metadata(limit = 0).none())
                assertEquals(20, store.records(limit = Long.MAX_VALUE).count())
                assertEquals(20, store.metadata(limit = Long.MAX_VALUE).count())
            }
        }
    }

    @Test
    fun streamingApisHandleSparseAndLongMaxIds() {
        GardeLogStore.open(
            tempDir,
            options = LogStoreOptions(maxListRecords = 1),
        ).use { store ->
            listOf(1L, 10L, Long.MAX_VALUE).forEach { id ->
                store.append(LogRecord(id, id, id.toInt(), id.toInt(), byteArrayOf(id.toByte())))
            }

            val expected = listOf(1L, 10L, Long.MAX_VALUE)
            assertEquals(expected, store.records(limit = Long.MAX_VALUE).map { it.id }.toList())
            assertEquals(expected, store.metadata(limit = Long.MAX_VALUE).map { it.id }.toList())
            assertEquals(listOf(10L, Long.MAX_VALUE), store.records(startId = 2L).map { it.id }.toList())
        }
    }

    @Test
    fun closingStoreDuringStreamingFailsClearly() {
        val store = GardeLogStore.open(tempDir, options = LogStoreOptions(maxListRecords = 1))
        repeat(3) { store.appendText(text = "record-$it") }
        val iterator = store.records().iterator()
        assertEquals(1L, iterator.next().id)

        store.close()

        assertFailsWith<LogStoreClosedException> { iterator.hasNext() }
    }

    @Test
    fun rejectsSecondWriterAndReleasesLockAfterClose() {
        val first = GardeLogStore.open(tempDir)
        try {
            assertFailsWith<LogStoreLockedException> {
                GardeLogStore.open(tempDir)
            }
        } finally {
            first.close()
        }

        GardeLogStore.open(tempDir).use { reopened ->
            assertEquals(1L, reopened.append(type = 1, payload = byteArrayOf(1)))
        }
    }

    @Test
    fun readOnlyStoreCanCoexistWithWriterAndRejectsMutations() {
        GardeLogStore.open(tempDir).use { writer ->
            writer.append(type = 7, payload = "visible".encodeToByteArray())
            GardeLogStore.open(
                tempDir,
                options = LogStoreOptions(createIfMissing = false, readOnly = true),
            ).use { reader ->
                assertEquals(7, reader.readLast(1).single().type)
                assertFailsWith<ReadOnlyLogStoreException> {
                    reader.append(type = 8, payload = byteArrayOf())
                }
                assertFailsWith<ReadOnlyLogStoreException> { reader.repairIndex() }
            }
        }
    }

    @Test
    fun closeIsIdempotentAndClosedOperationsFailClearly() {
        val store = GardeLogStore.open(tempDir)
        store.close()
        store.close()
        assertFailsWith<LogStoreClosedException> { store.readLast(1) }
    }

    @Test
    fun rejectsNamesThatCanEscapeOrConfuseTheStoreDirectory() {
        listOf(".", "..", "../escape", "sub/name", "sub\\name", "C:drive", "bad\u0000name").forEach { name ->
            assertFailsWith<IllegalArgumentException>(name) {
                GardeLogStore.open(tempDir, name)
            }
        }
    }

    @Test
    fun longMaxIdCanBeReadButExhaustsAutomaticIdsWithoutOverflow() {
        GardeLogStore.open(tempDir).use { store ->
            store.append(
                LogRecord(
                    id = Long.MAX_VALUE,
                    timestampMillis = 1,
                    type = 1,
                    flags = 0,
                    payload = byteArrayOf(),
                ),
            )
            assertEquals(Long.MAX_VALUE, store.readLast(1).single().id)
            assertFailsWith<IllegalStateException> {
                store.append(type = 2, payload = byteArrayOf())
            }
        }
    }

    @Test
    fun recoversValidLogRecordMissingFromIndex() {
        writeRecords(3)
        RandomAccessFile(indexFile().toFile(), "rw").use { file ->
            file.setLength(8L + 2L * 36L)
        }

        GardeLogStore.open(tempDir).use { store ->
            assertEquals(listOf(1L, 2L, 3L), store.records().map { it.id }.toList())
            assertTrue(store.verify().isValid)
        }
    }

    @Test
    fun doesNotCreateIndexWhenCreationAndRecoveryAreDisabled() {
        Files.createDirectories(tempDir)
        Files.write(logFile(), ByteBuffer.allocate(8).put("GLOG".encodeToByteArray()).putInt(1).array())

        assertFailsWith<NoSuchFileException> {
            GardeLogStore.open(
                tempDir,
                options =
                    LogStoreOptions(
                        createIfMissing = false,
                        rebuildIndexIfMissing = false,
                    ),
            )
        }
        assertFalse(Files.exists(indexFile()))
    }

    @Test
    fun concurrentReadersRemainConsistentWhileOneThreadAppends() {
        GardeLogStore.open(tempDir).use { store ->
            val executor = Executors.newFixedThreadPool(5)
            val start = CountDownLatch(1)
            try {
                val writer =
                    executor.submit {
                        start.await()
                        repeat(200) { index ->
                            store.append(index, byteArrayOf(index.toByte()), index.toLong())
                        }
                    }
                val readers =
                    (1..4).map {
                        executor.submit {
                            start.await()
                            repeat(200) {
                                val records = store.readLast(20)
                                assertTrue(records.zipWithNext().all { (left, right) -> left.id < right.id })
                                store.readById(records.lastOrNull()?.id ?: 1)
                            }
                        }
                    }
                start.countDown()
                writer.get(30, TimeUnit.SECONDS)
                readers.forEach { it.get(30, TimeUnit.SECONDS) }
                assertEquals(200, store.readAll().size)
                assertTrue(store.verify().isValid)
            } finally {
                executor.shutdownNow()
            }
        }
    }

    private fun writeRecords(count: Int) {
        GardeLogStore.open(tempDir).use { store ->
            repeat(count) { index ->
                store.append(
                    type = index + 1,
                    payload = "payload-$index".encodeToByteArray(),
                    timestampMillis = 1000L + index,
                )
            }
        }
    }

    private fun truncateLogBy(bytes: Long) {
        RandomAccessFile(logFile().toFile(), "rw").use { file ->
            file.setLength(file.length() - bytes)
        }
    }

    private fun shortenFirstIndexEntryToCreateGap() {
        val lengthPosition = BinaryLogFormat.INDEX_HEADER_BYTES.toLong() + 32L
        RandomAccessFile(indexFile().toFile(), "rw").use { file ->
            file.seek(lengthPosition)
            val originalLength = file.readInt()
            assertTrue(originalLength > BinaryLogFormat.MIN_TOTAL_RECORD_BYTES)
            file.seek(lengthPosition)
            file.writeInt(originalLength - 1)
        }
    }

    private fun noOpenVerifyOptions(): LogStoreOptions =
        LogStoreOptions(
            verifyOnOpen = false,
            rebuildIndexIfOutOfSync = false,
        )

    private fun logFile(): Path = tempDir.resolve("history.glog")

    private fun indexFile(): Path = tempDir.resolve("history.gidx")
}
