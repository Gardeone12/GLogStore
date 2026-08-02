package ru.garde.logstore.payload

import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

object PayloadEnvelopeCodec {
    private val MAGIC = byteArrayOf('G'.code.toByte(), 'L'.code.toByte(), 'P'.code.toByte(), '1'.code.toByte())
    private const val HEADER_SIZE = 4 + 4 + 2 + 4 + 4

    fun encode(envelope: PayloadEnvelope): ByteArray {
        val codecBytes = envelope.codecId.toByteArray(Charsets.UTF_8)
        require(codecBytes.size in 1..UShort.MAX_VALUE.toInt()) {
            "codecId must be between 1 and ${UShort.MAX_VALUE} UTF-8 bytes."
        }

        val totalSize =
            try {
                Math.addExact(HEADER_SIZE, Math.addExact(codecBytes.size, envelope.payload.size))
            } catch (exception: ArithmeticException) {
                throw PayloadEnvelopeException("Payload envelope size overflows Int.", exception)
            }
        val buffer = ByteBuffer.allocate(totalSize)
        buffer.put(MAGIC)
        buffer.putInt(envelope.flags)
        buffer.putShort(codecBytes.size.toShort())
        buffer.putInt(envelope.originalSize)
        buffer.putInt(envelope.payload.size)
        buffer.put(codecBytes)
        buffer.put(envelope.payload)
        return buffer.array()
    }

    fun decode(
        bytes: ByteArray,
        maxPayloadBytes: Int = 256 * 1024 * 1024,
        maxOriginalBytes: Int = 256 * 1024 * 1024,
        allowedFlags: Int? = null,
    ): PayloadEnvelope? {
        if (!isEnvelope(bytes)) {
            return null
        }
        if (bytes.size < HEADER_SIZE) throw PayloadEnvelopeException("Payload envelope is truncated.")

        val buffer = ByteBuffer.wrap(bytes)
        buffer.position(MAGIC.size)
        val flags = buffer.int
        val codecSize = buffer.short.toInt() and 0xFFFF
        val originalSize = buffer.int
        val payloadSize = buffer.int

        if (codecSize <= 0 || codecSize > 1024) throw PayloadEnvelopeException("Invalid payload codec id length.")
        if (originalSize !in 0..maxOriginalBytes) {
            throw PayloadEnvelopeException("Payload envelope original size exceeds its configured limit.")
        }
        if (payloadSize !in 0..maxPayloadBytes) {
            throw PayloadEnvelopeException("Payload envelope payload size exceeds its configured limit.")
        }
        if (allowedFlags != null && flags and allowedFlags.inv() != 0) {
            throw PayloadEnvelopeException("Payload envelope contains unknown flags: $flags.")
        }
        val declaredRemaining =
            try {
                Math.addExact(codecSize, payloadSize)
            } catch (exception: ArithmeticException) {
                throw PayloadEnvelopeException("Payload envelope sizes overflow Int.", exception)
            }
        if (buffer.remaining() != declaredRemaining) {
            throw PayloadEnvelopeException("Payload envelope size fields do not match byte length.")
        }

        val codecBytes = ByteArray(codecSize)
        buffer.get(codecBytes)
        val payload = ByteArray(payloadSize)
        buffer.get(payload)

        val codecId =
            try {
                Charsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(codecBytes))
                    .toString()
            } catch (exception: Exception) {
                throw PayloadEnvelopeException("Payload codec id is not valid UTF-8.", exception)
            }

        return PayloadEnvelope(
            flags = flags,
            codecId = codecId,
            originalSize = originalSize,
            payload = payload,
        )
    }

    fun isEnvelope(bytes: ByteArray): Boolean = bytes.size >= MAGIC.size && MAGIC.indices.all { index -> bytes[index] == MAGIC[index] }
}

class PayloadEnvelopeException(message: String, cause: Throwable? = null) : IllegalArgumentException(message, cause)
