package ru.garde.logstore.sql

import org.junit.jupiter.api.io.TempDir
import ru.garde.logstore.GardeLogStore
import ru.garde.logstore.core.LogStoreOptions
import java.io.InterruptedIOException
import java.nio.file.Path
import java.sql.DriverManager
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class GardeLogSqlTest {
    @TempDir
    lateinit var tempDir: Path

    @Test
    fun createsTableSqlForValidTableName() {
        val sql = GardeLogSql.createTableSql("garde_log_records_1")

        assertTrue(sql.contains("CREATE TABLE IF NOT EXISTS garde_log_records_1"))
        assertTrue(sql.contains("payload BLOB NOT NULL"))
    }

    @Test
    fun rejectsUnsafeTableNames() {
        assertFailsWith<IllegalArgumentException> { GardeLogSql.createTableSql("") }
        assertFailsWith<IllegalArgumentException> { GardeLogSql.createTableSql("bad-name") }
        assertFailsWith<IllegalArgumentException> { GardeLogSql.createTableSql("records;drop") }
        assertFailsWith<IllegalArgumentException> { GardeLogSql.createTableSql("records name") }
    }

    @Test
    fun `exports and imports with a real transactional database`() {
        DriverManager.getConnection("jdbc:h2:mem:garde_roundtrip;DB_CLOSE_DELAY=-1").use { connection ->
            connection.createStatement().use { it.execute(GardeLogSql.createTableSql("records")) }
            GardeLogStore.open(tempDir.resolve("source"), "store").use { source ->
                source.append(7, "first".encodeToByteArray(), 10, 1)
                source.append(8, byteArrayOf(0, 1, 2), 20, 2)

                assertEquals(
                    2,
                    GardeLogSql.exportToJdbc(
                        source,
                        connection,
                        "records",
                        ru.garde.logstore.export.LogExportRange.All,
                        SqlTransferOptions(batchSize = 1),
                    ),
                )
                assertTrue(connection.autoCommit)
            }

            GardeLogStore.open(tempDir.resolve("target"), "store").use { target ->
                assertEquals(
                    2,
                    GardeLogSql.importFromJdbc(
                        target,
                        connection,
                        "records",
                        SqlTransferOptions(preserveIds = true, fetchSize = 1),
                    ),
                )
                assertEquals("first", target.readById(1)?.payloadAsString())
                assertEquals(listOf(1L, 2L), target.readAll().map { it.id })
            }
        }
    }

    @Test
    fun `cancellation rolls back the managed transaction`() {
        DriverManager.getConnection("jdbc:h2:mem:garde_rollback;DB_CLOSE_DELAY=-1").use { connection ->
            connection.createStatement().use { it.execute(GardeLogSql.createTableSql("records")) }
            GardeLogStore.open(tempDir.resolve("cancel-source"), "store").use { source ->
                source.append(1, byteArrayOf(1))
                source.append(1, byteArrayOf(2))
                var processed = 0

                assertFailsWith<InterruptedIOException> {
                    GardeLogSql.exportToJdbc(
                        source,
                        connection,
                        "records",
                        ru.garde.logstore.export.LogExportRange.All,
                        SqlTransferOptions(
                            batchSize = 1,
                            progress = { processed = it },
                            isCancelled = { processed == 1 },
                        ),
                    )
                }
                assertTrue(connection.autoCommit)
                connection.createStatement().use { statement ->
                    statement.executeQuery("SELECT COUNT(*) FROM records").use { result ->
                        assertTrue(result.next())
                        assertEquals(0, result.getInt(1))
                    }
                }
            }
        }
    }

    @Test
    fun `SQL export batch may exceed store materialization limit`() {
        DriverManager.getConnection("jdbc:h2:mem:garde_large_batch;DB_CLOSE_DELAY=-1").use { connection ->
            connection.createStatement().use { it.execute(GardeLogSql.createTableSql("records")) }
            GardeLogStore.open(
                tempDir.resolve("limited-source"),
                "store",
                LogStoreOptions(maxListRecords = 1),
            ).use { source ->
                repeat(20) { source.appendText(text = "record-$it") }

                val count =
                    GardeLogSql.exportToJdbc(
                        source,
                        connection,
                        "records",
                        ru.garde.logstore.export.LogExportRange.All,
                        SqlTransferOptions(batchSize = 10_000),
                    )

                assertEquals(20, count)
            }
        }
    }

    @Test
    fun `mid-import failure reports exact partial progress`() {
        DriverManager.getConnection("jdbc:h2:mem:garde_partial_import;DB_CLOSE_DELAY=-1").use { connection ->
            connection.createStatement().use { it.execute(GardeLogSql.createTableSql("records")) }
            connection.prepareStatement(
                "INSERT INTO records (id, timestamp_millis, type, flags, payload) VALUES (?, ?, ?, ?, ?)",
            ).use { statement ->
                statement.setLong(1, 1)
                statement.setLong(2, 10)
                statement.setInt(3, 1)
                statement.setInt(4, 0)
                statement.setBytes(5, byteArrayOf(1))
                statement.executeUpdate()
                statement.setLong(1, 2)
                statement.setLong(2, 20)
                statement.setInt(3, 2)
                statement.setInt(4, 0)
                statement.setBytes(5, byteArrayOf(1, 2, 3, 4))
                statement.executeUpdate()
            }

            GardeLogStore.open(tempDir.resolve("partial-target"), "store").use { target ->
                val failure =
                    assertFailsWith<SqlImportException> {
                        GardeLogSql.importFromJdbcResult(
                            target,
                            connection,
                            "records",
                            SqlTransferOptions(maxPayloadBytes = 1, preserveIds = true),
                        )
                    }

                assertEquals(2, failure.result.recordsRead)
                assertEquals(1, failure.result.recordsImported)
                assertEquals(1L, failure.result.lastImportedDatabaseId)
                assertTrue(!failure.result.completed)
                assertTrue(!failure.result.cancelled)
                assertTrue(failure.result.partial)
                assertEquals(listOf(1L), target.records().map { it.id }.toList())
            }
        }
    }
}
