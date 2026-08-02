package ru.garde.logstore.javaapi;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JavaApiCompilationTest {
    @TempDir
    Path tempDir;

    @Test
    void facadeIsUsableWithoutKotlinSyntax() {
        try (JavaGardeLogStore store = JavaGardeLogStore.open(tempDir, "history")) {
            store.appendText("Player joined");
            List<JavaLogRecord> records = store.readLast(100);

            assertEquals("Player joined", records.get(0).payloadAsString());
            assertTrue(store.verify().getValid());
        }
    }
}
