package ru.garde.logstore.backend

import ru.garde.logstore.core.LogStoreOptions
import java.nio.file.Path

/**
 * Service-provider contract for optional backend bridge modules.
 *
 * Implementations are discovered with [java.util.ServiceLoader]. Provider construction and
 * [descriptor] access must not eagerly load optional native libraries; ordinary JVM startup must
 * remain safe when a native dependency is absent.
 */
interface GardeLogBackendProvider {
    val descriptor: GardeLogBackendDescriptor

    /**
     * Opens this exact backend. Implementations must never perform an implicit fallback.
     *
     * A provider may throw [GardeLogBackendUnavailableException] when runtime probing proves that
     * its bridge is unavailable. I/O, corruption, locking, permission, and configuration failures
     * must retain their original exception type and are never safe fallback signals.
     */
    fun open(
        directory: Path,
        name: String,
        options: LogStoreOptions,
    ): GardeLogBackend
}
