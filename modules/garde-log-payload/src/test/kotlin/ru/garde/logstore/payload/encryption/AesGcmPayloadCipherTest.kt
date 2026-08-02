package ru.garde.logstore.payload.encryption

import javax.crypto.AEADBadTagException
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class AesGcmPayloadCipherTest {
    @Test
    fun aesGcmRoundTripsWithGeneratedKey() {
        val key = generatedKey()
        val payload = "sensitive test payload".encodeToByteArray()

        val encrypted = AesGcmPayloadCipher.encrypt(payload, key)
        val decrypted = AesGcmPayloadCipher.decrypt(encrypted, key)

        assertFalse(payload.contentEquals(encrypted))
        assertContentEquals(payload, decrypted)
    }

    @Test
    fun aesGcmFailsWithWrongKey() {
        val encrypted = AesGcmPayloadCipher.encrypt("payload".encodeToByteArray(), generatedKey())

        assertFailsWith<AEADBadTagException> {
            AesGcmPayloadCipher.decrypt(encrypted, generatedKey())
        }
    }

    @Test
    fun aesGcmAuthenticatesAssociatedData() {
        val key = generatedKey()
        val encrypted = AesGcmPayloadCipher.encrypt("payload".encodeToByteArray(), key, "record-1".encodeToByteArray())

        assertContentEquals(
            "payload".encodeToByteArray(),
            AesGcmPayloadCipher.decrypt(encrypted, key, "record-1".encodeToByteArray()),
        )
        assertFailsWith<AEADBadTagException> {
            AesGcmPayloadCipher.decrypt(encrypted, key, "record-2".encodeToByteArray())
        }
    }

    @Test
    fun aesGcmRejectsInvalidKeyLengthBeforeCipherAllocation() {
        val key = SecretKeySpec(ByteArray(15), "AES")

        assertFailsWith<EncryptedPayloadFormatException> {
            AesGcmPayloadCipher.encrypt(byteArrayOf(1), key)
        }
    }

    private fun generatedKey(): SecretKey {
        val generator = KeyGenerator.getInstance("AES")
        generator.init(128)
        return generator.generateKey()
    }
}
