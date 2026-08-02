package ru.garde.logstore.javaapi

import ru.garde.logstore.backend.GardeLogBackendMode
import ru.garde.logstore.core.DurabilityMode
import ru.garde.logstore.core.LogStoreOptions
import java.nio.file.Path

class JavaGardeLogStoreBuilder internal constructor(
    private val directory: Path,
    private val name: String,
) {
    private var mode: GardeLogBackendMode = GardeLogBackendMode.AUTO
    private var fallbackToJvm: Boolean = true
    private var options: LogStoreOptions = LogStoreOptions()

    fun backendMode(mode: GardeLogBackendMode): JavaGardeLogStoreBuilder =
        apply {
            this.mode = mode
        }

    fun fallbackToJvm(enabled: Boolean): JavaGardeLogStoreBuilder =
        apply {
            fallbackToJvm = enabled
        }

    fun createIfMissing(enabled: Boolean): JavaGardeLogStoreBuilder =
        apply {
            options = options.copy(createIfMissing = enabled)
        }

    fun verifyOnOpen(enabled: Boolean): JavaGardeLogStoreBuilder =
        apply {
            options = options.copy(verifyOnOpen = enabled)
        }

    fun flushOnAppend(enabled: Boolean): JavaGardeLogStoreBuilder =
        apply {
            options = options.copy(flushOnAppend = enabled)
        }

    fun maxPayloadBytes(bytes: Int): JavaGardeLogStoreBuilder =
        apply {
            options = options.copy(maxPayloadBytes = bytes)
        }

    fun durability(mode: DurabilityMode): JavaGardeLogStoreBuilder =
        apply {
            options = options.copy(durabilityMode = mode)
        }

    fun readOnly(enabled: Boolean): JavaGardeLogStoreBuilder =
        apply {
            options = options.copy(readOnly = enabled, createIfMissing = if (enabled) false else options.createIfMissing)
        }

    fun maxListRecords(records: Int): JavaGardeLogStoreBuilder =
        apply {
            options = options.copy(maxListRecords = records)
        }

    fun open(): JavaGardeLogStore = JavaGardeLogStore.create(directory, name, options, mode, fallbackToJvm)
}
