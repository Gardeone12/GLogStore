package ru.garde.logstore.payload.compression

interface PayloadCompressionCodec {
    val id: String
    fun compress(payload: ByteArray): ByteArray
    fun decompress(payload: ByteArray): ByteArray
}