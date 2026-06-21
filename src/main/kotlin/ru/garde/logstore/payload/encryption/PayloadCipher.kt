package ru.garde.logstore.payload.encryption

import javax.crypto.SecretKey

interface PayloadCipher {
    val id: String
    fun encrypt(payload: ByteArray, key: SecretKey): ByteArray
    fun decrypt(payload: ByteArray, key: SecretKey): ByteArray
}