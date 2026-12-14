package ru.glog

import ru.glog.core.LogStoreOptions
import java.nio.file.Path

/**
 * Runtime provider used by the compatibility [Glog.open] facade.
 *
 * Applications normally depend on `glog-jvm`, which registers the JVM
 * file implementation through [java.util.ServiceLoader]. The indirection keeps
 * the public API module independent from a concrete storage backend.
 */
interface GlogProvider {
    /** Opens a store using this provider. */
    fun open(
        directory: Path,
        name: String,
        options: LogStoreOptions,
    ): Glog
}
