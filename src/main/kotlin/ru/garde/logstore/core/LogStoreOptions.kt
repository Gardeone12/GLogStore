package ru.garde.logstore.core

/**
 * Options used when opening a [ru.garde.logstore.GardeLogStore].
 *
 * These options control file creation, verification, index recovery, payload
 * size limits, and flushing. They do not enable compression, encryption, or any
 * security feature.
 */
data class LogStoreOptions(
    /** Create the store directory and files when they do not exist. */
    val createIfMissing: Boolean = true,
    /** Verify `.glog` and `.gidx` while opening the store. */
    val verifyOnOpen: Boolean = true,
    /** Rebuild `.gidx` from `.glog` if the index file is missing. */
    val rebuildIndexIfMissing: Boolean = true,
    /** Rebuild `.gidx` from `.glog` if the index file is corrupt. */
    val rebuildIndexIfCorrupt: Boolean = true,
    /** Rebuild `.gidx` if verification finds it out of sync with `.glog`. */
    val rebuildIndexIfOutOfSync: Boolean = true,
    /** Maximum accepted payload size in bytes for one record. */
    val maxPayloadBytes: Int = 1_048_576,
    /** Force both files to storage after each append. */
    val flushOnAppend: Boolean = false,
)