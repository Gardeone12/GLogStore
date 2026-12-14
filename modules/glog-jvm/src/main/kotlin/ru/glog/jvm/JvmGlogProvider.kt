package ru.glog.jvm

import ru.glog.Glog
import ru.glog.GlogProvider
import ru.glog.core.LogStoreOptions
import java.nio.file.Path

/** JVM file-backed provider for the compatibility facade. */
class JvmGlogProvider : GlogProvider {
    override fun open(
        directory: Path,
        name: String,
        options: LogStoreOptions,
    ): Glog = JvmGlog.open(directory, name, options)
}
