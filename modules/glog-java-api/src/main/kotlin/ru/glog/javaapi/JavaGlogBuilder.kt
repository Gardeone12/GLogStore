package ru.glog.javaapi

import ru.glog.backend.GlogBackendMode
import ru.glog.core.DurabilityMode
import ru.glog.core.LogStoreOptions
import java.nio.file.Path

class JavaGlogBuilder internal constructor(
    private val directory: Path,
    private val name: String,
) {
    private var mode: GlogBackendMode = GlogBackendMode.AUTO
    private var fallbackToJvm: Boolean = true
    private var options: LogStoreOptions = LogStoreOptions()

    fun backendMode(mode: GlogBackendMode): JavaGlogBuilder =
        apply {
            this.mode = mode
        }

    fun fallbackToJvm(enabled: Boolean): JavaGlogBuilder =
        apply {
            fallbackToJvm = enabled
        }

    fun createIfMissing(enabled: Boolean): JavaGlogBuilder =
        apply {
            options = options.copy(createIfMissing = enabled)
        }

    fun verifyOnOpen(enabled: Boolean): JavaGlogBuilder =
        apply {
            options = options.copy(verifyOnOpen = enabled)
        }

    fun flushOnAppend(enabled: Boolean): JavaGlogBuilder =
        apply {
            options = options.copy(flushOnAppend = enabled)
        }

    fun maxPayloadBytes(bytes: Int): JavaGlogBuilder =
        apply {
            options = options.copy(maxPayloadBytes = bytes)
        }

    fun durability(mode: DurabilityMode): JavaGlogBuilder =
        apply {
            options = options.copy(durabilityMode = mode)
        }

    fun readOnly(enabled: Boolean): JavaGlogBuilder =
        apply {
            options = options.copy(readOnly = enabled, createIfMissing = if (enabled) false else options.createIfMissing)
        }

    fun maxListRecords(records: Int): JavaGlogBuilder =
        apply {
            options = options.copy(maxListRecords = records)
        }

    fun open(): JavaGlog = JavaGlog.create(directory, name, options, mode, fallbackToJvm)
}
