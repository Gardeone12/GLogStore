package ru.garde.logstore

import org.junit.jupiter.api.Disabled
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.system.measureNanoTime

@Disabled("Manual benchmark only")
class GardeLogStoreManualBenchmarkTest {
    @TempDir
    lateinit var tempDir: Path

    @Test
    fun manualBenchmark() {
        val recordCount = 10_000

        GardeLogStore.open(tempDir).use { store ->
            timed("append $recordCount records") {
                repeat(recordCount) { index ->
                    store.append(
                        type = LogRecordTypes.EVENT,
                        payload = "payload-$index".encodeToByteArray(),
                        timestampMillis = index.toLong(),
                    )
                }
                store.flush()
            }

            timed("readLast(100)") {
                store.readLast(100)
            }

            timed("readRange(..., 100)") {
                store.readRange(startId = (recordCount - 100).toLong(), limit = 100)
            }

            timed("readById(mid)") {
                store.readById((recordCount / 2).toLong())
            }

            timed("rebuildIndex()") {
                store.rebuildIndex()
            }
        }
    }

    private inline fun timed(label: String, block: () -> Unit) {
        val nanos = measureNanoTime(block)
        println("$label: ${nanos / 1_000_000.0} ms")
    }
}