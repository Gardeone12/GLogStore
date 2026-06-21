package ru.garde.logstore.payload.encryption

import javax.crypto.AEADBadTagException
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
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

    private fun generatedKey(): SecretKey {
        val generator = KeyGenerator.getInstance("AES")
        generator.init(128)
        return generator.generateKey()
    }
}