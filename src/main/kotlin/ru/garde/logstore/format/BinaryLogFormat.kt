package ru.garde.logstore.format

import ru.garde.logstore.core.CorruptedRecordException
import ru.garde.logstore.core.InvalidLogFormatException
import ru.garde.logstore.core.LogRecord
import ru.garde.logstore.core.LogRecordMeta
import ru.garde.logstore.core.PartialRecordException
import ru.garde.logstore.core.UnsupportedLogVersionException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Path
import java.util.zip.CRC32

internal object BinaryLogFormat {
    private val logMagic = byteArrayOf('G'.code.toByte(), 'L'.code.toByte(), 'O'.code.toByte(), 'G'.code.toByte())
    private val indexMagic = byteArrayOf('G'.code.toByte(), 'I'.code.toByte(), 'D'.code.toByte(), 'X'.code.toByte())

    const val VERSION: Int = 1
    const val LOG_HEADER_BYTES: Int = 8
    const val INDEX_HEADER_BYTES: Int = 8
    const val INDEX_ENTRY_BYTES: Int = 36

    private const val RECORD_BODY_WITHOUT_PAYLOAD_BYTES: Int = 28
    private const val CRC_BYTES: Int = 4
    private const val MIN_STORED_RECORD_BYTES: Int = RECORD_BODY_WITHOUT_PAYLOAD_BYTES + CRC_BYTES
    private const val MIN_TOTAL_RECORD_BYTES: Int = Int.SIZE_BYTES + MIN_STORED_RECORD_BYTES

    data class DecodedRecord(
        val record: LogRecord,
        val meta: LogRecordMeta,
        val nextOffset: Long,
    )

    fun writeLogHeader(channel: FileChannel) {
        channel.position(0)
        writeFully(channel, headerBuffer(logMagic))
    }

    fun writeIndexHeader(channel: FileChannel) {
        channel.position(0)
        writeFully(channel, headerBuffer(indexMagic))
    }

    fun validateLogHeader(channel: FileChannel, file: Path) {
        validateHeader(channel, file, logMagic, "log")
    }

    fun validateIndexHeader(channel: FileChannel, file: Path) {
        validateHeader(channel, file, indexMagic, "index")
    }

    fun encodeRecord(record: LogRecord, maxPayloadBytes: Int): ByteBuffer {
        require(record.payload.size <= maxPayloadBytes) {
            "Payload size ${record.payload.size} exceeds maxPayloadBytes=$maxPayloadBytes."
        }

        val storedRecordLength = MIN_STORED_RECORD_BYTES + record.payload.size
        val buffer = ByteBuffer.allocate(Int.SIZE_BYTES + storedRecordLength)
        buffer.putInt(storedRecordLength)

        val bodyStart = buffer.position()
        buffer.putLong(record.id)
        buffer.putLong(record.timestampMillis)
        buffer.putInt(record.type)
        buffer.putInt(record.flags)
        buffer.putInt(record.payload.size)
        buffer.put(record.payload)

        val checksumOffset = buffer.position()
        val checksum = crc32(buffer.array(), bodyStart, checksumOffset - bodyStart)
        buffer.putInt(checksum.toInt())
        buffer.flip()
        return buffer
    }

    fun readRecord(
        channel: FileChannel,
        offset: Long,
        fileSize: Long,
        maxPayloadBytes: Int,
    ): DecodedRecord {
        val lengthBuffer = ByteBuffer.allocate(Int.SIZE_BYTES)
        if (!readFullyAt(channel, lengthBuffer, offset)) {
            val availableBytes = (fileSize - offset).coerceAtLeast(0)
            throw PartialRecordException(
                message = "Partial record length at offset $offset.",
                offset = offset,
                expectedBytes = Int.SIZE_BYTES.toLong(),
                availableBytes = availableBytes,
            )
        }

        val storedRecordLength = lengthBuffer.int
        if (storedRecordLength < MIN_STORED_RECORD_BYTES) {
            throw CorruptedRecordException("Invalid record length $storedRecordLength at offset $offset.", offset)
        }

        if (storedRecordLength > MIN_STORED_RECORD_BYTES + maxPayloadBytes) {
            throw CorruptedRecordException("Record at offset $offset exceeds max payload size.", offset)
        }

        val totalLength = Int.SIZE_BYTES + storedRecordLength
        val nextOffset = offset + totalLength
        if (nextOffset > fileSize) {
            throw PartialRecordException(
                message = "Partial last record at offset $offset.",
                offset = offset,
                expectedBytes = totalLength.toLong(),
                availableBytes = (fileSize - offset).coerceAtLeast(0),
            )
        }

        val recordBytes = ByteArray(totalLength)
        val recordBuffer = ByteBuffer.wrap(recordBytes)
        if (!readFullyAt(channel, recordBuffer, offset)) {
            throw PartialRecordException(
                message = "Could not read full record at offset $offset.",
                offset = offset,
                expectedBytes = totalLength.toLong(),
                availableBytes = (fileSize - offset).coerceAtLeast(0),
            )
        }

        val buffer = ByteBuffer.wrap(recordBytes)
        val repeatedLength = buffer.int
        if (repeatedLength != storedRecordLength) {
            throw CorruptedRecordException("Record length changed while reading offset $offset.", offset)
        }

        val bodyStart = buffer.position()
        val id = buffer.long
        val timestampMillis = buffer.long
        val type = buffer.int
        val flags = buffer.int
        val payloadLength = buffer.int

        if (payloadLength < 0 || payloadLength > maxPayloadBytes) {
            throw CorruptedRecordException("Invalid payload length $payloadLength at offset $offset.", offset)
        }

        val expectedStoredLength = MIN_STORED_RECORD_BYTES + payloadLength
        if (storedRecordLength != expectedStoredLength) {
            throw CorruptedRecordException("Payload length does not match record length at offset $offset.", offset)
        }

        val payload = ByteArray(payloadLength)
        buffer.get(payload)

        val storedChecksum = buffer.int
        val calculatedChecksum = crc32(recordBytes, bodyStart, storedRecordLength - CRC_BYTES).toInt()
        if (storedChecksum != calculatedChecksum) {
            throw CorruptedRecordException("CRC32 mismatch at offset $offset.", offset)
        }

        val record = LogRecord(
            id = id,
            timestampMillis = timestampMillis,
            type = type,
            flags = flags,
            payload = payload,
        )
        val meta = LogRecordMeta(
            id = id,
            timestampMillis = timestampMillis,
            type = type,
            flags = flags,
            offset = offset,
            length = totalLength,
        )
        return DecodedRecord(record = record, meta = meta, nextOffset = nextOffset)
    }

    fun encodeIndexEntry(meta: LogRecordMeta): ByteBuffer =
        ByteBuffer.allocate(INDEX_ENTRY_BYTES).apply {
            putLong(meta.id)
            putLong(meta.timestampMillis)
            putInt(meta.type)
            putInt(meta.flags)
            putLong(meta.offset)
            putInt(meta.length)
            flip()
        }

    fun readIndexEntries(channel: FileChannel, file: Path): List<LogRecordMeta> {
        validateIndexHeader(channel, file)

        val size = channel.size()
        val entriesBytes = size - INDEX_HEADER_BYTES
        if (entriesBytes < 0 || entriesBytes % INDEX_ENTRY_BYTES != 0L) {
            throw InvalidLogFormatException("Index file $file has an invalid length.")
        }

        val count = (entriesBytes / INDEX_ENTRY_BYTES).toInt()
        val entries = ArrayList<LogRecordMeta>(count)
        var position = INDEX_HEADER_BYTES.toLong()
        repeat(count) {
            val buffer = ByteBuffer.allocate(INDEX_ENTRY_BYTES)
            if (!readFullyAt(channel, buffer, position)) {
                throw InvalidLogFormatException("Could not read index entry at offset $position.")
            }
            val meta = LogRecordMeta(
                id = buffer.long,
                timestampMillis = buffer.long,
                type = buffer.int,
                flags = buffer.int,
                offset = buffer.long,
                length = buffer.int,
            )
            if (meta.offset < LOG_HEADER_BYTES || meta.length < MIN_TOTAL_RECORD_BYTES) {
                throw InvalidLogFormatException("Index entry at offset $position points to an invalid record.")
            }
            entries += meta
            position += INDEX_ENTRY_BYTES
        }
        return entries
    }

    fun scanLogRecords(
        channel: FileChannel,
        file: Path,
        maxPayloadBytes: Int,
        onRecord: (DecodedRecord) -> Unit,
    ): Int {
        validateLogHeader(channel, file)

        var offset = LOG_HEADER_BYTES.toLong()
        val fileSize = channel.size()
        var count = 0
        while (offset < fileSize) {
            val decoded = readRecord(channel, offset, fileSize, maxPayloadBytes)
            onRecord(decoded)
            offset = decoded.nextOffset
            count += 1
        }
        return count
    }

    fun writeFully(channel: FileChannel, buffer: ByteBuffer) {
        while (buffer.hasRemaining()) {
            channel.write(buffer)
        }
    }

    private fun validateHeader(
        channel: FileChannel,
        file: Path,
        expectedMagic: ByteArray,
        label: String,
    ) {
        if (channel.size() < LOG_HEADER_BYTES) {
            throw InvalidLogFormatException("$label file $file is too short.")
        }

        val buffer = ByteBuffer.allocate(LOG_HEADER_BYTES)
        if (!readFullyAt(channel, buffer, 0)) {
            throw InvalidLogFormatException("Could not read $label file header from $file.")
        }

        val actualMagic = ByteArray(expectedMagic.size)
        buffer.get(actualMagic)
        if (!actualMagic.contentEquals(expectedMagic)) {
            throw InvalidLogFormatException("Invalid $label file magic in $file.")
        }

        val version = buffer.int
        if (version != VERSION) {
            throw UnsupportedLogVersionException("Unsupported $label file version $version in $file.")
        }
    }

    private fun headerBuffer(magic: ByteArray): ByteBuffer =
        ByteBuffer.allocate(LOG_HEADER_BYTES).apply {
            put(magic)
            putInt(VERSION)
            flip()
        }

    private fun readFullyAt(channel: FileChannel, buffer: ByteBuffer, position: Long): Boolean {
        var currentPosition = position
        while (buffer.hasRemaining()) {
            val read = channel.read(buffer, currentPosition)
            if (read <= 0) {
                return false
            }
            currentPosition += read
        }
        buffer.flip()
        return true
    }

    private fun crc32(bytes: ByteArray, offset: Int, length: Int): Long {
        val crc = CRC32()
        crc.update(bytes, offset, length)
        return crc.value
    }
}