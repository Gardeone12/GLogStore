package ru.garde.logstore.minecraft

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MinecraftLogPayloadCodecTest {
    @Test
    fun encodesAndDecodesPayloadWithEscaping() {
        val payload = MinecraftLogPayload(
            kind = "chat",
            direction = "server-to-client",
            timestampMillis = 123L,
            server = "local",
            world = "world",
            player = "Alex",
            plainText = "hi \"Alex\"\nline",
            rawTextJson = "{\"text\":\"hi\"}",
            readableLine = "[Alex] hi",
        )

        val encoded = MinecraftLogPayloadCodec.encode(payload)
        val encodedText = encoded.toString(Charsets.UTF_8)
        val decoded = assertNotNull(MinecraftLogPayloadCodec.decode(encoded))

        assertTrue(encodedText.contains("hi \\\"Alex\\\"\\nline"))
        assertEquals(payload, decoded)
    }

    @Test
    fun decodeReturnsNullForNonMinecraftJson() {
        assertNull(MinecraftLogPayloadCodec.decode("not-json".encodeToByteArray()))
    }
}