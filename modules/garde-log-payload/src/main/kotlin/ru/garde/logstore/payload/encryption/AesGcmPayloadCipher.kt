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

    private val MAGIC = byteArrayOf('A'.code.toByte(), 'G'.code.toByte(), 'C'.code.toByte(), '1'.code.toByte())
    private const val VERSION: Byte = 1
    private const val IV_SIZE = 12
    private const val TAG_BITS = 128
    private val SECURE_RANDOM = SecureRandom()

    override fun encrypt(
        payload: ByteArray,
        key: SecretKey,
    ): ByteArray = encrypt(payload, key, byteArrayOf())

    override fun encrypt(
        payload: ByteArray,
        key: SecretKey,
        aad: ByteArray,
    ): ByteArray {
        validateKey(key)
        val iv = ByteArray(IV_SIZE)
        SECURE_RANDOM.nextBytes(iv)
        var encrypted: ByteArray? = null
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
            if (aad.isNotEmpty()) cipher.updateAAD(aad)
            encrypted = cipher.doFinal(payload)
            val totalSize = Math.addExact(MAGIC.size + 2 + iv.size, encrypted.size)
            return ByteBuffer.allocate(totalSize)
                .put(MAGIC)
                .put(VERSION)
                .put(iv.size.toByte())
                .put(iv)
                .put(encrypted)
                .array()
        } finally {
            iv.fill(0)
            encrypted?.fill(0)
        }
    }

    override fun decrypt(
        payload: ByteArray,
        key: SecretKey,
    ): ByteArray = decrypt(payload, key, byteArrayOf())

    override fun decrypt(
        payload: ByteArray,
        key: SecretKey,
        aad: ByteArray,
    ): ByteArray {
        validateKey(key)
        if (payload.size < MAGIC.size + 2 + IV_SIZE + TAG_BITS / Byte.SIZE_BITS) {
            throw EncryptedPayloadFormatException("Encrypted payload is truncated.")
        }
        if (!MAGIC.indices.all { index -> payload[index] == MAGIC[index] }) {
            throw EncryptedPayloadFormatException("Encrypted payload magic is invalid.")
        }

        val buffer = ByteBuffer.wrap(payload)
        buffer.position(MAGIC.size)
        val payloadVersion = buffer.get()
        if (payloadVersion != VERSION) {
            throw EncryptedPayloadFormatException("Unsupported encrypted payload version: $payloadVersion.")
        }

        val actualIvSize = buffer.get().toInt() and 0xFF
        if (actualIvSize != IV_SIZE || buffer.remaining() < actualIvSize + TAG_BITS / Byte.SIZE_BITS) {
            throw EncryptedPayloadFormatException("Encrypted payload IV or authentication tag is invalid.")
        }

        val iv = ByteArray(actualIvSize)
        buffer.get(iv)
        val encrypted = ByteArray(buffer.remaining())
        buffer.get(encrypted)

        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
            if (aad.isNotEmpty()) cipher.updateAAD(aad)
            return cipher.doFinal(encrypted)
        } finally {
            iv.fill(0)
            encrypted.fill(0)
        }
    }

    private fun validateKey(key: SecretKey) {
        if (!key.algorithm.equals("AES", ignoreCase = true)) {
            throw EncryptedPayloadFormatException("AES-GCM requires a key with algorithm AES.")
        }
        key.encoded?.let { encoded ->
            if (encoded.size !in setOf(16, 24, 32)) {
                throw EncryptedPayloadFormatException("AES key must contain 128, 192, or 256 bits.")
            }
        }
    }
}

class EncryptedPayloadFormatException(message: String, cause: Throwable? = null) :
    IllegalArgumentException(message, cause)
