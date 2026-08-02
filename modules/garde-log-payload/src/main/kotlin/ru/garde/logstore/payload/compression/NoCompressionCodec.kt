package ru.garde.logstore.payload.compression

object NoCompressionCodec : PayloadCompressionCodec {
    override val id: String = "none"

    override fun compress(payload: ByteArray): ByteArray = payload.copyOf()

    override fun decompress(payload: ByteArray): ByteArray = payload.copyOf()

    override fun decompress(
        payload: ByteArray,
        maxOutputBytes: Int,
    ): ByteArray {
        if (payload.size > maxOutputBytes) {
            throw PayloadCompressionException("Decoded payload exceeds maxOutputBytes=$maxOutputBytes.")
        }
        return payload.copyOf()
    }
}
