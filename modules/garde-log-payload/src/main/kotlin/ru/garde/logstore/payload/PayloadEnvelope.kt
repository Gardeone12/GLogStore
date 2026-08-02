package ru.garde.logstore.payload

data class PayloadEnvelope(
    val flags: Int,
    val codecId: String,
    val originalSize: Int,
    val payload: ByteArray,
) {
    init {
        require(codecId.isNotBlank()) { "codecId must not be blank." }
        require(originalSize >= 0) { "originalSize must not be negative." }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is PayloadEnvelope) return false

        return flags == other.flags &&
            codecId == other.codecId &&
            originalSize == other.originalSize &&
            payload.contentEquals(other.payload)
    }

    override fun hashCode(): Int {
        var result = flags
        result = 31 * result + codecId.hashCode()
        result = 31 * result + originalSize
        result = 31 * result + payload.contentHashCode()
        return result
    }
}
