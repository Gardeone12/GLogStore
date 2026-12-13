package ru.glog.backend

import ru.glog.core.LogStoreOptions
import java.nio.file.NoSuchFileException
import java.nio.file.Path

class TestRustBackendProvider : GlogBackendProvider {
    override val descriptor: GlogBackendDescriptor =
        GlogBackendDescriptor(
            mode = GlogBackendMode.RUST_NATIVE,
            info =
                GlogBackendInfo(
                    id = "test-rust-bridge",
                    displayName = "Test Rust bridge",
                    language = "Rust/JVM test",
                    platform = "Test",
                    experimental = true,
                    available = true,
                ),
            capabilities = setOf(GlogBackendCapability.READ, GlogBackendCapability.VERIFY),
        )

    override fun open(
        directory: Path,
        name: String,
        options: LogStoreOptions,
    ): GlogBackend =
        when (System.getProperty(FAILURE_PROPERTY)) {
            "unavailable" -> throw GlogBackendUnavailableException("Test Rust bridge is unavailable.")
            "io" -> throw NoSuchFileException(directory.resolve("native-bridge-missing").toString())
            else -> TestReadOnlyBackend(descriptor.info)
        }

    companion object {
        const val FAILURE_PROPERTY = "glog.test.rust.failure"
    }
}

class DuplicateRustBackendProvider : GlogBackendProvider {
    override val descriptor: GlogBackendDescriptor =
        GlogBackendDescriptor(
            mode = GlogBackendMode.RUST_NATIVE,
            info =
                GlogBackendInfo(
                    id = "duplicate-rust-bridge",
                    displayName = "Duplicate Rust bridge",
                    language = "Rust/JVM test",
                    platform = "Test",
                    experimental = true,
                    available = true,
                ),
            capabilities = setOf(GlogBackendCapability.READ, GlogBackendCapability.VERIFY),
        )

    override fun open(
        directory: Path,
        name: String,
        options: LogStoreOptions,
    ): GlogBackend = error("A conflicting provider must never be opened.")
}

class ThrowingBackendProvider : GlogBackendProvider {
    init {
        error("Provider constructor failed.")
    }

    override val descriptor: GlogBackendDescriptor
        get() = error("Unreachable.")

    override fun open(
        directory: Path,
        name: String,
        options: LogStoreOptions,
    ): GlogBackend = error("Unreachable.")
}

private class TestReadOnlyBackend(
    override val info: GlogBackendInfo,
) : GlogBackend {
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
