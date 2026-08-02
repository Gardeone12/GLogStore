package ru.garde.logstore.minecraft

import kotlin.test.Test
import kotlin.test.assertEquals

class MinecraftLogEntryBuilderTest {
    @Test
    fun buildsPlainDependencyFreeChatPayload() {
        val payload =
            MinecraftLogEntryBuilder.chat()
                .playerName("Garde1")
                .playerUuid("00000000-0000-0000-0000-000000000001")
                .plainText("hello")
                .jsonText("""{"text":"hello"}""")
                .serverId("main")
                .build()

        assertEquals("Garde1", payload.senderName)
        assertEquals("main", payload.server)
        assertEquals("hello", payload.plainText)
    }
}
