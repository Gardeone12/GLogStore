package ru.garde.logstore.payload.compression

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

object GzipCompressionCodec : PayloadCompressionCodec {
    override val id: String = "gzip"

    override fun compress(payload: ByteArray): ByteArray {
        val output = ByteArrayOutputStream()
        GZIPOutputStream(output).use { gzip ->
            gzip.write(payload)
        }
        return output.toByteArray()
    }

    override fun decompress(payload: ByteArray): ByteArray =
        GZIPInputStream(ByteArrayInputStream(payload)).use { gzip ->
            gzip.readBytes()
        }
}