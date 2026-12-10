package ru.garde.logstore.javaapi

import ru.garde.logstore.LogRecordTypes
import ru.garde.logstore.backend.BackendAppendRecord
import ru.garde.logstore.backend.GardeLogBackend
import ru.garde.logstore.backend.GardeLogBackendMode
import ru.garde.logstore.core.LogStoreOptions
import ru.garde.logstore.jvm.backend.GardeLogBackendSelector
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.nio.file.Path
import java.util.Optional

/**
 * Java-oriented facade that avoids Kotlin default-argument and collection
 * details in normal use.
 */
class JavaGardeLogStore private constructor(
    private val backend: GardeLogBackend,
) : AutoCloseable {
    val backendId: String
        get() = backend.info.id

    @JvmOverloads
    fun append(
        type: Int,
        payload: ByteArray,
        timestampMillis: Long = System.currentTimeMillis(),
        flags: Int = 0,
    ): Long =
        backend.append(
            BackendAppendRecord(
                type = type,
                payload = payload,
                timestampMillis = timestampMillis,
                flags = flags,
            ),
        )

    @JvmOverloads
    fun appendText(
        text: String,
        type: Int = LogRecordTypes.DEFAULT,
        timestampMillis: Long = System.currentTimeMillis(),
        flags: Int = 0,
        charset: Charset = StandardCharsets.UTF_8,
    ): Long = append(type, text.toByteArray(charset), timestampMillis, flags)

    fun readLast(limit: Int): List<JavaLogRecord> =
        backend.readLast(limit).map { record ->
            JavaLogRecord(
                id = record.id,
                timestampMillis = record.timestampMillis,
                type = record.type,
                flags = record.flags,
                payload = record.payload,
            )
        }

    fun readById(id: Long): JavaLogRecord? =
        backend.readById(id)?.let { record ->
            JavaLogRecord(
                id = record.id,
                timestampMillis = record.timestampMillis,
                type = record.type,
                flags = record.flags,
                payload = record.payload,
            )
        }

    /** Java-friendly optional lookup that never exposes a Kotlin nullable type. */
    fun findById(id: Long): Optional<JavaLogRecord> = Optional.ofNullable(readById(id))

    fun readRange(
        startId: Long,
        limit: Int,
    ): List<JavaLogRecord> =
        backend.readRange(startId, limit).map { record ->
            JavaLogRecord(record.id, record.timestampMillis, record.type, record.flags, record.payload)
        }

    fun verify(): JavaVerifyResult {
        val result = backend.verify()
        return JavaVerifyResult(
            valid = result.ok,
            recordCount = result.recordCount,
            indexEntryCount = result.indexEntryCount,
            issues = result.issues.map { "${it.code}: ${it.message}" },
        )
    }

    fun flush() = backend.flush()

    override fun close() = backend.close()

    companion object {
        @JvmStatic
        fun open(
            directory: String,
            name: String,
        ): JavaGardeLogStore = builder(directory, name).open()

        @JvmStatic
        fun open(
            directory: Path,
            name: String,
        ): JavaGardeLogStore = builder(directory, name).open()

        @JvmStatic
        fun builder(
            directory: String,
            name: String,
        ): JavaGardeLogStoreBuilder = JavaGardeLogStoreBuilder(Path.of(directory), name)

        @JvmStatic
        fun builder(
            directory: Path,
            name: String,
        ): JavaGardeLogStoreBuilder = JavaGardeLogStoreBuilder(directory, name)

        internal fun create(
            directory: Path,
            name: String,
            options: LogStoreOptions,
            mode: GardeLogBackendMode,
            fallbackToJvm: Boolean,
        ): JavaGardeLogStore =
            JavaGardeLogStore(
                GardeLogBackendSelector.open(
                    directory = directory,
                    name = name,
                    options = options,
                    mode = mode,
                    fallbackToJvm = fallbackToJvm,
                ),
            )
    }
}
