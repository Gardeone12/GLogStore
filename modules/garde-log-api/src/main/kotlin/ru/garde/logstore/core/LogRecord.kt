package ru.garde.logstore.core

import java.nio.charset.Charset

/**
 * A complete log record with metadata and payload bytes.
 *
 * Constructing a record copies the supplied payload array. Records returned by
 * the store contain payload bytes read from `.glog`; mutating the exposed array
 * changes only this in-memory object and does not modify stored files. The
 * payload is plain binary data and is not encrypted or treated as secure text.
 */
class LogRecord(
    /** Positive monotonically increasing record id. */
    val id: Long,
    /** Application timestamp in milliseconds, usually epoch milliseconds. */
    val timestampMillis: Long,
    /** Caller-defined record type. Any `Int` value is allowed. */
    val type: Int,
    /** Caller-defined bit flags. The store records but does not interpret them. */
    val flags: Int,
    payload: ByteArray,
) {
    /**
     * Payload bytes owned by this record instance.
     *
     * The constructor copied the caller-provided bytes. The returned array is
     * mutable, but changing it does not rewrite `.glog`; appending this record
     * copies the current bytes before writing.
     */
    val payload: ByteArray = payload.copyOf()

    /**
     * Creates a new record, copying the [payload] bytes into the new instance.
     */
    fun copy(
        id: Long = this.id,
        timestampMillis: Long = this.timestampMillis,
        type: Int = this.type,
        flags: Int = this.flags,
        payload: ByteArray = this.payload,
    ): LogRecord =
        LogRecord(
            id = id,
            timestampMillis = timestampMillis,
            type = type,
            flags = flags,
            payload = payload,
        )

    /**
     * Decodes the payload bytes as text with [charset].
     *
     * This helper does not imply that all records contain text and does not add
     * validation, serialization, encryption, or security behavior.
     */
    fun payloadAsString(charset: Charset = Charsets.UTF_8): String = payload.toString(charset)

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is LogRecord) return false

        return id == other.id &&
            timestampMillis == other.timestampMillis &&
            type == other.type &&
            flags == other.flags &&
            payload.contentEquals(other.payload)
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + timestampMillis.hashCode()
        result = 31 * result + type
        result = 31 * result + flags
        result = 31 * result + payload.contentHashCode()
        return result
    }

    override fun toString(): String =
        "LogRecord(id=$id, timestampMillis=$timestampMillis, type=$type, flags=$flags, payloadSize=${payload.size})"
}
