package ru.garde.logstore.payload.compression

import ru.garde.logstore.payload.PayloadEnvelope
import ru.garde.logstore.payload.PayloadEnvelopeCodec

object PayloadCompression {
    const val FLAG_COMPRESSED: Int = 1

    val defaultCodecs: List<PayloadCompressionCodec> =
        listOf(
            NoCompressionCodec,
            GzipCompressionCodec,
        )

    fun encodeCompressed(
        payload: ByteArray,
        codec: PayloadCompressionCodec,
    ): ByteArray {
        val compressed = codec.compress(payload)
        return PayloadEnvelopeCodec.encode(
            PayloadEnvelope(
                flags = if (codec == NoCompressionCodec) 0 else FLAG_COMPRESSED,
                codecId = codec.id,
                originalSize = payload.size,
                payload = compressed,
            ),
        )
    }

    fun decodeCompressed(
        payload: ByteArray,
        codecs: List<PayloadCompressionCodec> = defaultCodecs,
        maxOutputBytes: Int = 16 * 1024 * 1024,
    ): ByteArray {
        require(maxOutputBytes >= 0) { "maxOutputBytes must not be negative." }
        val ids = codecs.map { it.id }
        if (ids.any { it.isBlank() } || ids.toSet().size != ids.size) {
            throw PayloadCompressionException("Compression codec ids must be non-blank and unique.")
        }
        val envelope =
            PayloadEnvelopeCodec.decode(
                bytes = payload,
                maxPayloadBytes = maxOutputBytes,
                maxOriginalBytes = maxOutputBytes,
                allowedFlags = FLAG_COMPRESSED,
            ) ?: return payload.copyOf()
        val codec =
            codecs.firstOrNull { it.id == envelope.codecId }
                ?: throw PayloadCompressionException("Unknown payload compression codec: ${envelope.codecId}.")
        val compressedFlag = envelope.flags and FLAG_COMPRESSED != 0
        if ((codec === NoCompressionCodec) == compressedFlag) {
            throw PayloadCompressionException("Compression flag does not match codec ${codec.id}.")
        }
        val decoded = codec.decompress(envelope.payload, maxOutputBytes)
        if (decoded.size != envelope.originalSize) {
            throw PayloadCompressionException(
                "Decoded payload size ${decoded.size} does not match envelope originalSize=${envelope.originalSize}.",
            )
        }
        return decoded
    }
}
