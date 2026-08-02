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

/** Canonical big-endian codec for the stable GardeLogStore format v1. */
object BinaryLogFormat {
    private val logMagic = byteArrayOf('G'.code.toByte(), 'L'.code.toByte(), 'O'.code.toByte(), 'G'.code.toByte())
    private val indexMagic = byteArrayOf('G'.code.toByte(), 'I'.code.toByte(), 'D'.code.toByte(), 'X'.code.toByte())

    const val VERSION: Int = 1
    const val LOG_HEADER_BYTES: Int = 8
    const val INDEX_HEADER_BYTES: Int = 8
    const val INDEX_ENTRY_BYTES: Int = 36

    /** Defensive upper bound for one payload allocation in the reference implementation. */
    const val MAX_PAYLOAD_BYTES: Int = 256 * 1024 * 1024

    private const val RECORD_BODY_WITHOUT_PAYLOAD_BYTES: Int = 28
    private const val CRC_BYTES: Int = 4
    private const val MIN_STORED_RECORD_BYTES: Int = RECORD_BODY_WITHOUT_PAYLOAD_BYTES + CRC_BYTES
    const val MIN_TOTAL_RECORD_BYTES: Int = Int.SIZE_BYTES + MIN_STORED_RECORD_BYTES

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

    fun validateLogHeader(
        channel: FileChannel,
        file: Path,
    ) {
        validateHeader(channel, file, logMagic, "log")
    }

    fun validateIndexHeader(
        channel: FileChannel,
        file: Path,
    ) {
        validateHeader(channel, file, indexMagic, "index")
    }

    fun encodeRecord(
        record: LogRecord,
        maxPayloadBytes: Int,
    ): ByteBuffer {
        require(maxPayloadBytes in 1..MAX_PAYLOAD_BYTES) {
            "maxPayloadBytes must be between 1 and $MAX_PAYLOAD_BYTES."
        }
        require(record.id > 0) { "Record id must be positive." }
        require(record.payload.size <= maxPayloadBytes) {
            "Payload size ${record.payload.size} exceeds maxPayloadBytes=$maxPayloadBytes."
        }

        val storedRecordLength = Math.addExact(MIN_STORED_RECORD_BYTES, record.payload.size)
        val buffer = ByteBuffer.allocate(Math.addExact(Int.SIZE_BYTES, storedRecordLength))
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
        require(maxPayloadBytes in 1..MAX_PAYLOAD_BYTES) {
            "maxPayloadBytes must be between 1 and $MAX_PAYLOAD_BYTES."
        }
        if (offset < LOG_HEADER_BYTES || offset > fileSize) {
            throw CorruptedRecordException("Invalid record offset $offset.", offset)
        }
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

        val totalLength =
            try {
                Math.addExact(Int.SIZE_BYTES, storedRecordLength)
            } catch (exception: ArithmeticException) {
                throw CorruptedRecordException("Record length overflows at offset $offset.", offset, exception)
            }
        val nextOffset =
            try {
                Math.addExact(offset, totalLength.toLong())
            } catch (exception: ArithmeticException) {
                throw CorruptedRecordException("Record end offset overflows at offset $offset.", offset, exception)
            }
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
        if (id <= 0) {
            throw CorruptedRecordException("Invalid record id $id at offset $offset.", offset)
        }
        val timestampMillis = buffer.long
        val type = buffer.int
        val flags = buffer.int
        val payloadLength = buffer.int

        if (payloadLength < 0 || payloadLength > maxPayloadBytes) {
            throw CorruptedRecordException("Invalid payload length $payloadLength at offset $offset.", offset)
        }

        val expectedStoredLength = Math.addExact(MIN_STORED_RECORD_BYTES, payloadLength)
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

        val record =
            LogRecord(
                id = id,
                timestampMillis = timestampMillis,
                type = type,
                flags = flags,
                payload = payload,
            )
        val meta =
            LogRecordMeta(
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
            require(meta.id > 0) { "Index id must be positive." }
            require(meta.offset >= LOG_HEADER_BYTES) { "Index offset is before the log header." }
            require(meta.length >= MIN_TOTAL_RECORD_BYTES) { "Index record length is too small." }
            putLong(meta.id)
            putLong(meta.timestampMillis)
            putInt(meta.type)
            putInt(meta.flags)
            putLong(meta.offset)
            putInt(meta.length)
            flip()
        }

    fun indexEntryCount(
        channel: FileChannel,
        file: Path,
    ): Long {
        validateIndexHeader(channel, file)
        val entriesBytes = channel.size() - INDEX_HEADER_BYTES
        if (entriesBytes < 0 || entriesBytes % INDEX_ENTRY_BYTES != 0L) {
            throw InvalidLogFormatException("Index file $file has an invalid length or trailing bytes.")
        }
        return entriesBytes / INDEX_ENTRY_BYTES
    }

    fun readIndexEntry(
        channel: FileChannel,
        file: Path,
        ordinal: Long,
    ): LogRecordMeta {
        val count = indexEntryCount(channel, file)
        if (ordinal < 0 || ordinal >= count) {
            throw IndexOutOfBoundsException("Index ordinal $ordinal is outside 0 until $count.")
        }
        val position =
            try {
                Math.addExact(INDEX_HEADER_BYTES.toLong(), Math.multiplyExact(ordinal, INDEX_ENTRY_BYTES.toLong()))
            } catch (exception: ArithmeticException) {
                throw InvalidLogFormatException("Index ordinal $ordinal overflows the file position.", exception)
            }
        val buffer = ByteBuffer.allocate(INDEX_ENTRY_BYTES)
        if (!readFullyAt(channel, buffer, position)) {
            throw InvalidLogFormatException("Could not read index entry at offset $position.")
        }
        val meta =
            LogRecordMeta(
                id = buffer.long,
                timestampMillis = buffer.long,
                type = buffer.int,
                flags = buffer.int,
                offset = buffer.long,
                length = buffer.int,
            )
        if (meta.id <= 0 || meta.offset < LOG_HEADER_BYTES || meta.length < MIN_TOTAL_RECORD_BYTES) {
            throw InvalidLogFormatException("Index entry at offset $position points to an invalid record.")
        }
        return meta
    }

    fun readIndexEntries(
        channel: FileChannel,
        file: Path,
    ): List<LogRecordMeta> {
        val countLong = indexEntryCount(channel, file)
        if (countLong > Int.MAX_VALUE) {
            throw InvalidLogFormatException("Index file $file has too many entries to materialize.")
        }
        val count = countLong.toInt()
        val entries = ArrayList<LogRecordMeta>(count)
        var previousId = 0L
        var previousEnd = LOG_HEADER_BYTES.toLong()
        repeat(count) { ordinal ->
            val meta = readIndexEntry(channel, file, ordinal.toLong())
            if (meta.id <= previousId) {
                throw InvalidLogFormatException("Index ids must be strictly increasing at ordinal $ordinal.")
            }
            if (meta.offset != previousEnd) {
                throw InvalidLogFormatException(
                    "Index records must be contiguous at ordinal $ordinal: expected offset $previousEnd, found ${meta.offset}.",
                )
            }
            entries += meta
            previousId = meta.id
            previousEnd = checkedRecordEnd(meta)
        }
        return entries
    }

    fun scanLogRecords(
        channel: FileChannel,
        file: Path,
        maxPayloadBytes: Int,
        onRecord: (DecodedRecord) -> Unit,
    ): Long {
        validateLogHeader(channel, file)

        var offset = LOG_HEADER_BYTES.toLong()
        val fileSize = channel.size()
        var count = 0L
        while (offset < fileSize) {
            val decoded = readRecord(channel, offset, fileSize, maxPayloadBytes)
            onRecord(decoded)
            offset = decoded.nextOffset
            count += 1L
        }
        return count
    }

    /** Returns `offset + length` or reports a structurally invalid index entry. */
    fun checkedRecordEnd(meta: LogRecordMeta): Long =
        try {
            Math.addExact(meta.offset, meta.length.toLong())
        } catch (exception: ArithmeticException) {
            throw InvalidLogFormatException("Index entry for id ${meta.id} overflows its end offset.", exception)
        }

    fun writeFully(
        channel: FileChannel,
        buffer: ByteBuffer,
    ) {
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

    private fun readFullyAt(
        channel: FileChannel,
        buffer: ByteBuffer,
        position: Long,
    ): Boolean {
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

    private fun crc32(
        bytes: ByteArray,
        offset: Int,
        length: Int,
    ): Long {
        val crc = CRC32()
        crc.update(bytes, offset, length)
        return crc.value
    }
}
