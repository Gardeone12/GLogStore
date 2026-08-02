package ru.garde.logstore.javaapi

import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class JavaGardeLogStoreTest {
    @TempDir
    lateinit var tempDir: Path

    @Test
    fun javaFacadeAppendsAndReadsText() {
        JavaGardeLogStore.open(tempDir, "history").use { store ->
            store.appendText("Player joined")
            assertEquals("Player joined", store.readLast(1).single().payloadAsString())
            assertTrue(store.verify().valid)
        }
    }
}
