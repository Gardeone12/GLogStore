package ru.garde.logstore.importer

import java.nio.file.Path

data class LogImportResult(
    val recordsImported: Int,
    val linesRead: Int,
    val malformedLines: Int,
    val source: Path,
)