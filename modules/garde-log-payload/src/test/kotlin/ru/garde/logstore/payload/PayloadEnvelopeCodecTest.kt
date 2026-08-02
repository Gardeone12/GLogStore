package ru.garde.logstore.payload

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PayloadEnvelopeCodecTest {
    @Test
    fun encodesAndDecodesEnvelope() {
        val envelope =
            PayloadEnvelope(
                flags = 7,
                codecId = "test-codec",
                originalSize = 5,
                payload = byteArrayOf(1, 2, 3),
            )

        val encoded = PayloadEnvelopeCodec.encode(envelope)
        val decoded = PayloadEnvelopeCodec.decode(encoded)

        assertTrue(PayloadEnvelopeCodec.isEnvelope(encoded))
        assertEquals(7, decoded?.flags)
        assertEquals("test-codec", decoded?.codecId)
        assertEquals(5, decoded?.originalSize)
        assertContentEquals(byteArrayOf(1, 2, 3), decoded?.payload)
    }

    @Test
    fun nonEnvelopePayloadReturnsNull() {
        val payload = "plain payload".encodeToByteArray()

        assertFalse(PayloadEnvelopeCodec.isEnvelope(payload))
        assertNull(PayloadEnvelopeCodec.decode(payload))
    }

    @Test
    fun rejectsUnknownFlagsAndMalformedUtf8CodecId() {
        val encoded =
            PayloadEnvelopeCodec.encode(
                PayloadEnvelope(flags = 2, codecId = "codec", originalSize = 1, payload = byteArrayOf(1)),
            )

        assertFailsWith<PayloadEnvelopeException> {
            PayloadEnvelopeCodec.decode(encoded, allowedFlags = 1)
        }

        val malformed = encoded.copyOf()
        malformed[18] = 0xC3.toByte()
        assertFailsWith<PayloadEnvelopeException> {
            PayloadEnvelopeCodec.decode(malformed)
        }
    }
}
