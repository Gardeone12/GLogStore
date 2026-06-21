package ru.garde.logstore.payload.compression

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertTrue

class PayloadCompressionTest {
    @Test
    fun gzipRoundTripsThroughEnvelope() {
        val payload = "repeat repeat repeat repeat repeat".encodeToByteArray()

        val encoded = PayloadCompression.encodeCompressed(payload, GzipCompressionCodec)
        val decoded = PayloadCompression.decodeCompressed(encoded)

        assertContentEquals(payload, decoded)
        assertTrue(encoded.size > 0)
    }

    @Test
    fun rawPayloadPassesThroughDecodeCompressed() {
        val payload = byteArrayOf(9, 8, 7)

        assertContentEquals(payload, PayloadCompression.decodeCompressed(payload))
    }
}