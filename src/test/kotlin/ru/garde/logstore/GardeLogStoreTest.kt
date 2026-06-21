package ru.garde.logstore

import org.junit.jupiter.api.io.TempDir
import ru.garde.logstore.core.CorruptedRecordException
import ru.garde.logstore.core.InvalidLogFormatException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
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
    fun rebuildsIndexFromLogFile() {
        GardeLogStore.open(tempDir).use { store ->
            repeat(5) { index ->
                store.append(type = index, payload = byteArrayOf(index.toByte()))
            }
        }

        Files.delete(tempDir.resolve("history.gidx"))

        GardeLogStore.open(tempDir).use { store ->
            assertEquals(5, store.metadataLast(10).size)
            assertEquals(5, store.rebuildIndex())
            assertEquals((1L..5L).toList(), store.readAll().map { it.id })
        }
    }

    @Test
    fun detectsInvalidMagic() {
        val invalidHeader = ByteBuffer.allocate(8)
            .put(byteArrayOf('B'.code.toByte(), 'A'.code.toByte(), 'D'.code.toByte(), '!'.code.toByte()))
            .putInt(1)
            .array()
        Files.write(tempDir.resolve("history.glog"), invalidHeader)

        assertFailsWith<InvalidLogFormatException> {
            GardeLogStore.open(tempDir)
        }
    }

    @Test
    fun detectsCorruptedPartialRecord() {
        GardeLogStore.open(tempDir).use { store ->
            store.append(type = 1, payload = "partial".encodeToByteArray())
        }

        val logFile = tempDir.resolve("history.glog").toFile()
        RandomAccessFile(logFile, "rw").use { file ->
            file.setLength(file.length() - 3)
        }

        assertFailsWith<CorruptedRecordException> {
            GardeLogStore.open(tempDir)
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
}
