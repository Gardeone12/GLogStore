package ru.garde.logstore.core

class LogRecord(
    val id: Long,
    val timestampMillis: Long,
    val type: Int,
    val flags: Int,
    payload: ByteArray,
) {
    val payload: ByteArray = payload.copyOf()

    fun copy(
        id: Long = this.id,
        timestampMillis: Long = this.timestampMillis,
        type: Int = this.type,
        flags: Int = this.flags,
        payload: ByteArray = this.payload,
    ): LogRecord = LogRecord(
        id = id,
        timestampMillis = timestampMillis,
        type = type,
        flags = flags,
        payload = payload,
    )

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