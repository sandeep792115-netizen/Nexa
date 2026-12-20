package com.example.nexa.core.crypto

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.google.crypto.tink.Aead
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Wraps local E2EE private keysets and cached secrets using AES-256-GCM.
 * Production builds MUST use [AndroidKeystoreKeyWrapper].
 */
interface LocalKeyWrapper {
    @Throws(GeneralSecurityException::class)
    fun encrypt(alias: String, plaintext: ByteArray, associatedData: ByteArray = ByteArray(0)): ByteArray

    @Throws(GeneralSecurityException::class)
    fun decrypt(alias: String, ciphertext: ByteArray, associatedData: ByteArray = ByteArray(0)): ByteArray

    fun deleteKey(alias: String)

    fun asTinkAead(alias: String): Aead = object : Aead {
        override fun encrypt(plaintext: ByteArray, associatedData: ByteArray?): ByteArray =
            this@LocalKeyWrapper.encrypt(alias, plaintext, associatedData ?: ByteArray(0))

        override fun decrypt(ciphertext: ByteArray, associatedData: ByteArray?): ByteArray =
            this@LocalKeyWrapper.decrypt(alias, ciphertext, associatedData ?: ByteArray(0))
    }
}

/**
 * Hardware-backed (when supported by the device) Android Keystore AES-256-GCM wrapper.
 * Never falls back to an unencrypted or hardcoded key; fails closed if Keystore is unavailable.
 */
class AndroidKeystoreKeyWrapper : LocalKeyWrapper {
    companion object {
        private const val PROVIDER = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
        private const val EXPECTED_IV_BYTES = 12
        private const val ALIAS_PREFIX = "nexa_e2ee_mk_"

        fun safeAlias(rawAlias: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(rawAlias.toByteArray(Charsets.UTF_8))
            val hex = digest.joinToString("") { "%02x".format(it) }.take(32)
            return "$ALIAS_PREFIX$hex"
        }
    }

    private val lock = Any()

    override fun encrypt(alias: String, plaintext: ByteArray, associatedData: ByteArray): ByteArray {
        val key = getOrCreateKey(safeAlias(alias))
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        if (associatedData.isNotEmpty()) {
            cipher.updateAAD(associatedData)
        }
        val encrypted = cipher.doFinal(plaintext)
        val iv = cipher.iv ?: throw GeneralSecurityException("Keystore did not generate an IV.")
        if (iv.size != EXPECTED_IV_BYTES) {
            throw GeneralSecurityException("Unexpected GCM IV length: ${iv.size}")
        }
        val out = ByteArray(1 + iv.size + encrypted.size)
        out[0] = iv.size.toByte()
        System.arraycopy(iv, 0, out, 1, iv.size)
        System.arraycopy(encrypted, 0, out, 1 + iv.size, encrypted.size)
        return out
    }

    override fun decrypt(alias: String, ciphertext: ByteArray, associatedData: ByteArray): ByteArray {
        if (ciphertext.size < 1 + EXPECTED_IV_BYTES + 16) {
            throw GeneralSecurityException("Ciphertext is truncated.")
        }
        val ivLen = ciphertext[0].toInt() and 0xFF
        if (ivLen != EXPECTED_IV_BYTES) {
            throw GeneralSecurityException("Invalid GCM IV length: $ivLen")
        }
        val key = loadExistingKey(safeAlias(alias))
            ?: throw GeneralSecurityException("Local master key is missing for alias.")
        val cipher = Cipher.getInstance(TRANSFORMATION)
        val spec = GCMParameterSpec(GCM_TAG_BITS, ciphertext, 1, ivLen)
        cipher.init(Cipher.DECRYPT_MODE, key, spec)
        if (associatedData.isNotEmpty()) {
            cipher.updateAAD(associatedData)
        }
        return cipher.doFinal(ciphertext, 1 + ivLen, ciphertext.size - 1 - ivLen)
    }

    override fun deleteKey(alias: String) {
        synchronized(lock) {
            runCatching {
                val ks = KeyStore.getInstance(PROVIDER).apply { load(null) }
                val safe = safeAlias(alias)
                if (ks.containsAlias(safe)) {
                    ks.deleteEntry(safe)
                }
            }
        }
    }

    private fun loadExistingKey(safeAlias: String): SecretKey? = synchronized(lock) {
        val ks = KeyStore.getInstance(PROVIDER).apply { load(null) }
        val entry = ks.getEntry(safeAlias, null) as? KeyStore.SecretKeyEntry
        entry?.secretKey
    }

    private fun getOrCreateKey(safeAlias: String): SecretKey = synchronized(lock) {
        val ks = KeyStore.getInstance(PROVIDER).apply { load(null) }
        val existing = (ks.getEntry(safeAlias, null) as? KeyStore.SecretKeyEntry)?.secretKey
        if (existing != null) return existing
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            safeAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        generator.init(spec)
        generator.generateKey()
    }
}
