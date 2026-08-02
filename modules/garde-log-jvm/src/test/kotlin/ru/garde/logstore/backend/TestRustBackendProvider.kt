package ru.garde.logstore.backend

import ru.garde.logstore.core.LogStoreOptions
import java.nio.file.NoSuchFileException
import java.nio.file.Path

class TestRustBackendProvider : GardeLogBackendProvider {
    override val descriptor: GardeLogBackendDescriptor =
        GardeLogBackendDescriptor(
            mode = GardeLogBackendMode.RUST_NATIVE,
            info =
                GardeLogBackendInfo(
                    id = "test-rust-bridge",
                    displayName = "Test Rust bridge",
                    language = "Rust/JVM test",
                    platform = "Test",
                    experimental = true,
                    available = true,
                ),
            capabilities = setOf(GardeLogBackendCapability.READ, GardeLogBackendCapability.VERIFY),
        )

    override fun open(
        directory: Path,
        name: String,
        options: LogStoreOptions,
    ): GardeLogBackend =
        when (System.getProperty(FAILURE_PROPERTY)) {
            "unavailable" -> throw GardeLogBackendUnavailableException("Test Rust bridge is unavailable.")
            "io" -> throw NoSuchFileException(directory.resolve("native-bridge-missing").toString())
            else -> TestReadOnlyBackend(descriptor.info)
        }

    companion object {
        const val FAILURE_PROPERTY = "gardelogstore.test.rust.failure"
    }
}

class DuplicateRustBackendProvider : GardeLogBackendProvider {
    override val descriptor: GardeLogBackendDescriptor =
        GardeLogBackendDescriptor(
            mode = GardeLogBackendMode.RUST_NATIVE,
            info =
                GardeLogBackendInfo(
                    id = "duplicate-rust-bridge",
                    displayName = "Duplicate Rust bridge",
                    language = "Rust/JVM test",
                    platform = "Test",
                    experimental = true,
                    available = true,
                ),
            capabilities = setOf(GardeLogBackendCapability.READ, GardeLogBackendCapability.VERIFY),
        )

    override fun open(
        directory: Path,
        name: String,
        options: LogStoreOptions,
    ): GardeLogBackend = error("A conflicting provider must never be opened.")
}

class ThrowingBackendProvider : GardeLogBackendProvider {
    init {
        error("Provider constructor failed.")
    }

    override val descriptor: GardeLogBackendDescriptor
        get() = error("Unreachable.")

    override fun open(
        directory: Path,
        name: String,
        options: LogStoreOptions,
    ): GardeLogBackend = error("Unreachable.")
}

private class TestReadOnlyBackend(
    override val info: GardeLogBackendInfo,
) : GardeLogBackend {
    override fun append(record: BackendAppendRecord): Long = unsupported()

    override fun readLast(limit: Int): List<BackendLogRecord> = emptyList()

    override fun readById(id: Long): BackendLogRecord? = null

    override fun readRange(
        startId: Long,
        limit: Int,
    ): List<BackendLogRecord> = emptyList()

    override fun verify(): BackendVerifyResult = BackendVerifyResult(ok = true, recordCount = 0, indexEntryCount = 0)

    override fun rebuildIndex(): BackendRepairResult = unsupported()

    override fun repairPartialLastRecord(truncate: Boolean): BackendRepairResult = unsupported()

    override fun flush() = unsupported<Unit>()

    override fun close() = Unit

    private fun <T> unsupported(): T = throw UnsupportedOperationException("Test provider is read-only.")
}
