package com.lisa.ai.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Secure encrypted storage for Lisa credentials.
 * AES-256-GCM backed by Android Keystore.
 */
class LisaSecureStorage(context: Context) {

    private val appContext = context.applicationContext

    private val preferences = appContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    @Synchronized
    fun save(key: String, value: String): Boolean {
        if (key.isBlank()) return false

        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())

            val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))

            val stored = Base64.encodeToString(
                cipher.iv + encrypted,
                Base64.NO_WRAP
            )

            preferences.edit().putString(key, stored).commit()
        } catch (_: Exception) {
            false
        }
    }

    @Synchronized
    fun get(key: String): String? {
        if (key.isBlank()) return null

        return try {
            val stored = preferences.getString(key, null) ?: return null
            val payload = Base64.decode(stored, Base64.NO_WRAP)

            if (payload.size <= IV_LENGTH) return null

            val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply {
                load(null)
            }

            val secretKey = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
                ?: return null

            val iv = payload.copyOfRange(0, IV_LENGTH)
            val encrypted = payload.copyOfRange(IV_LENGTH, payload.size)

            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE,
                secretKey,
                GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv)
            )

            String(cipher.doFinal(encrypted), Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    @Synchronized
    fun delete(key: String): Boolean {
        return preferences.edit().remove(key).commit()
    }

    fun contains(key: String): Boolean {
        return preferences.contains(key)
    }

    @Synchronized
    fun clearAll(): Boolean {
        return preferences.edit().clear().commit()
    }

    private fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply {
            load(null)
        }

        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            KEYSTORE_PROVIDER
        )

        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or
                    KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build()
        )

        return generator.generateKey()
    }

    private companion object {
        const val PREFS_NAME = "lisa_secure_credentials"
        const val KEY_ALIAS = "lisa.credentials.aes.v1"
        const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_LENGTH = 12
        const val GCM_TAG_LENGTH_BITS = 128
    }
}
