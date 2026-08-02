package ru.garde.logstore.jvm

import ru.garde.logstore.GardeLogStore
import ru.garde.logstore.GardeLogStoreProvider
import ru.garde.logstore.core.LogStoreOptions
import java.nio.file.Path

/** JVM file-backed provider for the compatibility facade. */
class JvmGardeLogStoreProvider : GardeLogStoreProvider {
    override fun open(
        directory: Path,
        name: String,
        options: LogStoreOptions,
    ): GardeLogStore = JvmGardeLogStore.open(directory, name, options)
}
