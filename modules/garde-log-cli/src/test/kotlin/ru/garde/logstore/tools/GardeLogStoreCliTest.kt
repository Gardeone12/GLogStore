package ru.garde.logstore.tools

import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.nio.file.Files
import kotlin.io.path.createTempDirectory
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GardeLogStoreCliTest {
    @Test
    fun `unknown command has usage exit code`() {
        val out = ByteArrayOutputStream()
        val err = ByteArrayOutputStream()

        val code =
            GardeLogStoreCli.execute(
                arrayOf("does-not-exist"),
                PrintStream(out),
                PrintStream(err),
            )

        assertEquals(2, code)
        assertTrue(err.toString().contains("Unknown command"))
    }

    @Test
    fun `vector generation requires explicit confirmation`() {
        val directory = createTempDirectory("garde-cli-vectors-")
        val out = ByteArrayOutputStream()
        val err = ByteArrayOutputStream()

        val rejected =
            GardeLogStoreCli.execute(
                arrayOf("generate-vectors", directory.toString()),
                PrintStream(out),
                PrintStream(err),
            )

        assertEquals(1, rejected)
        assertTrue(err.toString().contains("--yes"))
    }

    @Test
    fun `vector generation does not leave store lock files`() {
        val directory = createTempDirectory("garde-cli-vectors-")
        val out = ByteArrayOutputStream()
        val err = ByteArrayOutputStream()

        val code =
            GardeLogStoreCli.execute(
                arrayOf("generate-vectors", directory.toString(), "--yes"),
                PrintStream(out),
                PrintStream(err),
            )

        assertEquals(0, code, err.toString())
        Files.walk(directory).use { files ->
            assertFalse(files.anyMatch { path -> path.fileName.toString().endsWith(".lock") })
        }
    }
}
