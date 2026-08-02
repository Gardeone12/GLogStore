package ru.garde.logstore.jvm

import ru.garde.logstore.backend.GardeLogBackend
import ru.garde.logstore.backend.GardeLogBackendCapability
import ru.garde.logstore.backend.GardeLogBackendDescriptor
import ru.garde.logstore.backend.GardeLogBackendMode
import ru.garde.logstore.backend.GardeLogBackendProvider
import ru.garde.logstore.core.LogStoreOptions
import java.nio.file.Path

/** Built-in provider for the reference JVM storage backend. */
class JvmGardeLogBackendProvider : GardeLogBackendProvider {
    override val descriptor: GardeLogBackendDescriptor =
        GardeLogBackendDescriptor(
            mode = GardeLogBackendMode.JVM,
            info = JvmGardeLogBackend.info(),
            capabilities =
                setOf(
                    GardeLogBackendCapability.READ,
                    GardeLogBackendCapability.APPEND,
                    GardeLogBackendCapability.VERIFY,
                    GardeLogBackendCapability.REPAIR,
                ),
        )

    override fun open(
        directory: Path,
        name: String,
        options: LogStoreOptions,
    ): GardeLogBackend = JvmGardeLogBackend.open(directory, name, options)
}
