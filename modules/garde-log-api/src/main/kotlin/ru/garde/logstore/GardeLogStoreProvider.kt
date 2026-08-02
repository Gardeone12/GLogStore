package ru.garde.logstore

import ru.garde.logstore.core.LogStoreOptions
import java.nio.file.Path

/**
 * Runtime provider used by the compatibility [GardeLogStore.open] facade.
 *
 * Applications normally depend on `garde-log-jvm`, which registers the JVM
 * file implementation through [java.util.ServiceLoader]. The indirection keeps
 * the public API module independent from a concrete storage backend.
 */
interface GardeLogStoreProvider {
    /** Opens a store using this provider. */
    fun open(
        directory: Path,
        name: String,
        options: LogStoreOptions,
    ): GardeLogStore
}
