package com.zlo.mobile.core.net

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.first
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Encrypts small secrets; `associatedData` binds a ciphertext to its slot. */
interface TokenCipher {
    fun encrypt(plaintext: String, associatedData: String): String
    fun decrypt(encoded: String, associatedData: String): String
}

/**
 * AES-256-GCM with a non-exportable key in the Android Keystore.
 * Stored form: base64(IV (12 bytes) || ciphertext+tag). No `EncryptedSharedPreferences`.
 */
class KeystoreTokenCipher(private val alias: String = "zlo_device_tokens_v1") : TokenCipher {
    private fun key(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getKey(alias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build(),
        )
        return generator.generateKey()
    }

    override fun encrypt(plaintext: String, associatedData: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        cipher.updateAAD(associatedData.toByteArray(Charsets.UTF_8))
        val iv = cipher.iv
        val sealed = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        return Base64.getEncoder().encodeToString(iv + sealed)
    }

    override fun decrypt(encoded: String, associatedData: String): String {
        val bytes = Base64.getDecoder().decode(encoded)
        require(bytes.size > IV_BYTES) { "ciphertext too short" }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, bytes, 0, IV_BYTES))
        cipher.updateAAD(associatedData.toByteArray(Charsets.UTF_8))
        val plain = cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES)
        return String(plain, Charsets.UTF_8)
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val TAG_BITS = 128
    }
}

/**
 * Device tokens per environment, encrypted at rest in DataStore Preferences.
 * Tokens are never logged; a token that no longer decrypts (key wiped by a
 * backup restore, OS reset) reads as absent so the app asks to re-pair.
 */
class SecureTokenStore(
    private val dataStore: DataStore<Preferences>,
    private val cipher: TokenCipher,
) {
    private fun keyFor(environmentId: String) = stringPreferencesKey("token_$environmentId")

    suspend fun put(environmentId: String, token: String) {
        val sealed = cipher.encrypt(token, environmentId)
        dataStore.edit { it[keyFor(environmentId)] = sealed }
    }

    suspend fun get(environmentId: String): String? {
        val sealed = dataStore.data.first()[keyFor(environmentId)] ?: return null
        return runCatching { cipher.decrypt(sealed, environmentId) }.getOrNull()
    }

    suspend fun remove(environmentId: String) {
        dataStore.edit { it.remove(keyFor(environmentId)) }
    }
}
