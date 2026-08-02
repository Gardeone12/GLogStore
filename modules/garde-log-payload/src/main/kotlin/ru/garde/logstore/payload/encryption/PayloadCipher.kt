package ru.garde.logstore.payload.encryption

import javax.crypto.SecretKey

interface PayloadCipher {
    val id: String

    fun encrypt(
        payload: ByteArray,
        key: SecretKey,
    ): ByteArray

    fun decrypt(
        payload: ByteArray,
        key: SecretKey,
    ): ByteArray

    fun encrypt(
        payload: ByteArray,
        key: SecretKey,
        aad: ByteArray,
    ): ByteArray = throw UnsupportedOperationException("Cipher $id does not support additional authenticated data.")

    fun decrypt(
        payload: ByteArray,
        key: SecretKey,
        aad: ByteArray,
    ): ByteArray = throw UnsupportedOperationException("Cipher $id does not support additional authenticated data.")
}
