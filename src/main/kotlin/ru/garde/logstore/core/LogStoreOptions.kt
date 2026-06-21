package ru.garde.logstore.core

data class LogStoreOptions(
    val createIfMissing: Boolean = true,
    val verifyOnOpen: Boolean = true,
    val rebuildIndexIfMissing: Boolean = true,
    val rebuildIndexIfCorrupt: Boolean = true,
    val rebuildIndexIfOutOfSync: Boolean = true,
    val maxPayloadBytes: Int = 1_048_576,
    val flushOnAppend: Boolean = false,
)