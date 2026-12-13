package ru.glog.jvm

import ru.glog.backend.GlogBackend
import ru.glog.backend.GlogBackendCapability
import ru.glog.backend.GlogBackendDescriptor
import ru.glog.backend.GlogBackendMode
import ru.glog.backend.GlogBackendProvider
import ru.glog.core.LogStoreOptions
import java.nio.file.Path

/** Built-in provider for the reference JVM storage backend. */
class JvmGlogBackendProvider : GlogBackendProvider {
    override val descriptor: GlogBackendDescriptor =
        GlogBackendDescriptor(
            mode = GlogBackendMode.JVM,
            info = JvmGlogBackend.info(),
            capabilities =
                setOf(
                    GlogBackendCapability.READ,
                    GlogBackendCapability.APPEND,
                    GlogBackendCapability.VERIFY,
                    GlogBackendCapability.REPAIR,
                ),
        )

    override fun open(
        directory: Path,
        name: String,
        options: LogStoreOptions,
    ): GlogBackend = JvmGlogBackend.open(directory, name, options)
}
