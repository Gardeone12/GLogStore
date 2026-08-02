package ru.garde.logstore.viewer

import org.junit.jupiter.api.io.TempDir
import ru.garde.logstore.GardeLogStore
import ru.garde.logstore.core.LogStoreOptions
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LogViewerServiceTest {
    @TempDir
    lateinit var tempDir: Path

    @Test
    fun pagesForwardWithNextStartId() {
        GardeLogStore.open(tempDir).use { store ->
            repeat(4) { index ->
                store.appendText(type = 1, text = "record-${index + 1}", timestampMillis = index.toLong())
            }
            val service = LogViewerService(store)

            val first = service.page(LogViewerQuery(limit = 2))
            val second = service.page(LogViewerQuery(startId = first.nextStartId ?: error("Missing nextStartId"), limit = 2))

            assertEquals(listOf(1L, 2L), first.records.map { it.id })
            assertTrue(first.hasMore)
            assertEquals(3L, first.nextStartId)
            assertEquals(listOf(3L, 4L), second.records.map { it.id })
            assertFalse(second.hasMore)
        }
    }

    @Test
    fun filtersByTypeAndTextWithoutLoadingAllRecordsAtOnce() {
        GardeLogStore.open(tempDir).use { store ->
            store.appendText(type = 1, text = "alpha")
            store.appendText(type = 2, text = "beta match")
            store.appendText(type = 2, text = "gamma")
            store.appendText(type = 3, text = "match")
            val service = LogViewerService(store)

            val page =
                service.page(
                    LogViewerQuery(
                        limit = 10,
                        typeFilter = setOf(2),
                        textContains = "match",
                    ),
                )

            assertEquals(listOf(2L), page.records.map { it.id })
            assertFalse(page.hasMore)
        }
    }

    @Test
    fun pagesBackwardInDescendingOrder() {
        GardeLogStore.open(tempDir).use { store ->
            repeat(5) { index ->
                store.appendText(type = 1, text = "record-${index + 1}")
            }
            val service = LogViewerService(store)

            val page = service.page(LogViewerQuery(startId = 6L, limit = 2, direction = Direction.BACKWARD))

            assertEquals(listOf(5L, 4L), page.records.map { it.id })
            assertTrue(page.hasMore)
            assertEquals(4L, page.nextStartId)
        }
    }

    @Test
    fun viewerDoesNotUseListBatchesLargerThanStoreLimit() {
        GardeLogStore.open(
            tempDir,
            options = LogStoreOptions(maxListRecords = 10),
        ).use { store ->
            repeat(25) { index -> store.appendText(type = index % 2, text = "record-$index") }

            val page = LogViewerService(store).page(LogViewerQuery(limit = 20, typeFilter = setOf(1)))

            assertEquals(12, page.records.size)
            assertEquals((2L..24L step 2).toList(), page.records.map { it.id })
        }
    }
}
