package ru.garde.logstore.payload

import java.nio.ByteBuffer

object PayloadEnvelopeCodec {
    private val magic = byteArrayOf('G'.code.toByte(), 'L'.code.toByte(), 'P'.code.toByte(), '1'.code.toByte())
    private const val headerSize = 4 + 4 + 2 + 4 + 4

    fun encode(envelope: PayloadEnvelope): ByteArray {
        val codecBytes = envelope.codecId.toByteArray(Charsets.UTF_8)
        require(codecBytes.size in 1..UShort.MAX_VALUE.toInt()) {
            "codecId must be between 1 and ${UShort.MAX_VALUE} UTF-8 bytes."
        }

        val buffer = ByteBuffer.allocate(headerSize + codecBytes.size + envelope.payload.size)
        buffer.put(magic)
        buffer.putInt(envelope.flags)
        buffer.putShort(codecBytes.size.toShort())
        buffer.putInt(envelope.originalSize)
        buffer.putInt(envelope.payload.size)
        buffer.put(codecBytes)
        buffer.put(envelope.payload)
        return buffer.array()
    }

    fun decode(bytes: ByteArray): PayloadEnvelope? {
        if (!isEnvelope(bytes)) {
            return null
        }
        require(bytes.size >= headerSize) { "Payload envelope is truncated." }

        val buffer = ByteBuffer.wrap(bytes)
        buffer.position(magic.size)
        val flags = buffer.int
        val codecSize = buffer.short.toInt() and 0xFFFF
        val originalSize = buffer.int
        val payloadSize = buffer.int

        require(codecSize > 0) { "Payload envelope codec id is empty." }
        require(originalSize >= 0) { "Payload envelope original size is negative." }
        require(payloadSize >= 0) { "Payload envelope payload size is negative." }
        require(buffer.remaining() == codecSize + payloadSize) {
            "Payload envelope size fields do not match byte length."
        }

        val codecBytes = ByteArray(codecSize)
        buffer.get(codecBytes)
        val payload = ByteArray(payloadSize)
        buffer.get(payload)

        return PayloadEnvelope(
            flags = flags,
            codecId = codecBytes.toString(Charsets.UTF_8),
            originalSize = originalSize,
            payload = payload,
        )
    }

    fun isEnvelope(bytes: ByteArray): Boolean =
        bytes.size >= magic.size && magic.indices.all { index -> bytes[index] == magic[index] }
}