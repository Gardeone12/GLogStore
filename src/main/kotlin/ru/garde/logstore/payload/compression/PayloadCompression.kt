package ru.garde.logstore.payload.compression

import ru.garde.logstore.payload.PayloadEnvelope
import ru.garde.logstore.payload.PayloadEnvelopeCodec

object PayloadCompression {
    const val FLAG_COMPRESSED: Int = 1

    val defaultCodecs: List<PayloadCompressionCodec> = listOf(
        NoCompressionCodec,
        GzipCompressionCodec,
    )

    fun encodeCompressed(payload: ByteArray, codec: PayloadCompressionCodec): ByteArray {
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
    ): ByteArray {
        val envelope = PayloadEnvelopeCodec.decode(payload) ?: return payload.copyOf()
        val codec = codecs.firstOrNull { it.id == envelope.codecId }
            ?: throw IllegalArgumentException("Unknown payload compression codec: ${envelope.codecId}.")
        val decoded = codec.decompress(envelope.payload)
        require(decoded.size == envelope.originalSize) {
            "Decoded payload size ${decoded.size} does not match envelope originalSize=${envelope.originalSize}."
        }
        return decoded
    }
}