package ru.garde.logstore.payload.compression

interface PayloadCompressionCodec {
    val id: String

    fun compress(payload: ByteArray): ByteArray

    fun decompress(payload: ByteArray): ByteArray

    fun decompress(
        payload: ByteArray,
        maxOutputBytes: Int,
    ): ByteArray {
        val decoded = decompress(payload)
        if (decoded.size > maxOutputBytes) {
            throw PayloadCompressionException("Decoded payload exceeds maxOutputBytes=$maxOutputBytes.")
        }
        return decoded
    }
}

class PayloadCompressionException(message: String, cause: Throwable? = null) : IllegalArgumentException(message, cause)
