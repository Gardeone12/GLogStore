package ru.garde.logstore.sql

import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class GardeLogSqlTest {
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
}