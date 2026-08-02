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

    override fun decompress(payload: ByteArray): ByteArray = decompress(payload, Int.MAX_VALUE)

    override fun decompress(
        payload: ByteArray,
        maxOutputBytes: Int,
    ): ByteArray =
        GZIPInputStream(ByteArrayInputStream(payload)).use { gzip ->
            val output = ByteArrayOutputStream(minOf(maxOutputBytes, 8_192))
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            var total = 0
            while (true) {
                val read = gzip.read(buffer)
                if (read < 0) break
                total =
                    try {
                        Math.addExact(total, read)
                    } catch (exception: ArithmeticException) {
                        throw PayloadCompressionException("Decoded payload size overflows Int.", exception)
                    }
                if (total > maxOutputBytes) {
                    throw PayloadCompressionException("Decoded payload exceeds maxOutputBytes=$maxOutputBytes.")
                }
                output.write(buffer, 0, read)
            }
            output.toByteArray()
        }
}
