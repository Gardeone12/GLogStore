package ru.garde.logstore.payload.encryption

import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Experimental AES-GCM payload cipher.
 *
 * This class does not store keys and is not an audited security product. The
 * caller is responsible for key creation, storage, rotation, and access policy.
 */
object AesGcmPayloadCipher : PayloadCipher {
    override val id: String = "aes-gcm"

    private val magic = byteArrayOf('A'.code.toByte(), 'G'.code.toByte(), 'C'.code.toByte(), '1'.code.toByte())
    private const val version: Byte = 1
    private const val ivSize = 12
    private const val tagBits = 128
    private val secureRandom = SecureRandom()

    override fun encrypt(payload: ByteArray, key: SecretKey): ByteArray {
        val iv = ByteArray(ivSize)
        secureRandom.nextBytes(iv)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(tagBits, iv))
        val encrypted = cipher.doFinal(payload)

        val buffer = ByteBuffer.allocate(magic.size + 1 + 1 + iv.size + encrypted.size)
        buffer.put(magic)
        buffer.put(version)
        buffer.put(iv.size.toByte())
        buffer.put(iv)
        buffer.put(encrypted)
        return buffer.array()
    }

    override fun decrypt(payload: ByteArray, key: SecretKey): ByteArray {
        require(payload.size >= magic.size + 1 + 1) { "Encrypted payload is truncated." }
        require(magic.indices.all { index -> payload[index] == magic[index] }) {
            "Encrypted payload magic is invalid."
        }

        val buffer = ByteBuffer.wrap(payload)
        buffer.position(magic.size)
        val payloadVersion = buffer.get()
        require(payloadVersion == version) { "Unsupported encrypted payload version: $payloadVersion." }

        val actualIvSize = buffer.get().toInt() and 0xFF
        require(actualIvSize > 0 && buffer.remaining() > actualIvSize) {
            "Encrypted payload IV or ciphertext is missing."
        }

        val iv = ByteArray(actualIvSize)
        buffer.get(iv)
        val encrypted = ByteArray(buffer.remaining())
        buffer.get(encrypted)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(tagBits, iv))
        return cipher.doFinal(encrypted)
    }
}