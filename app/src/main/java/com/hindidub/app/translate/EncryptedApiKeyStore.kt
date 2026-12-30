package com.hindidub.app.translate

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

enum class OnlineHinglishProvider(
    val id: String,
    val displayName: String,
    val keyUrl: String,
    val keyHint: String,
    val modelLabel: String
) {
    GROQ(
        id = "groq",
        displayName = "Groq",
        keyUrl = "https://console.groq.com/keys",
        keyHint = "gsk_...",
        modelLabel = "llama-3.3-70b-versatile"
    ),
    GEMINI(
        id = "gemini",
        displayName = "Google AI Studio (Gemini)",
        keyUrl = "https://aistudio.google.com/apikey",
        keyHint = "AIza...",
        modelLabel = "gemini-2.5-flash"
    );

    companion object {
        fun fromId(id: String?): OnlineHinglishProvider =
            entries.firstOrNull { it.id == id } ?: GROQ
    }
}

/**
 * Hardware-backed Android Keystore (AES-256-GCM) storage for user-provided free
 * API keys (Groq / Gemini). Keys are NEVER hardcoded, NEVER logged, and NEVER
 * written to disk in plaintext.
 */
class EncryptedApiKeyStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun saveApiKey(provider: OnlineHinglishProvider, apiKey: String) {
        val clean = apiKey.trim()
        if (clean.isEmpty()) {
            clearApiKey(provider)
            return
        }
        try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
            val iv = cipher.iv
            val ciphertext = cipher.doFinal(clean.toByteArray(Charsets.UTF_8))
            val payload = Base64.encodeToString(iv, Base64.NO_WRAP) +
                ":" +
                Base64.encodeToString(ciphertext, Base64.NO_WRAP)
            prefs.edit().putString(keyFor(provider), payload).apply()
        } catch (e: Exception) {
            Log.e(TAG, "Failed encrypting API key for ${provider.id}", e)
            throw IllegalStateException("Could not save API key securely on this device.")
        }
    }

    fun getApiKey(provider: OnlineHinglishProvider): String? {
        val payload = prefs.getString(keyFor(provider), null) ?: return null
        val parts = payload.split(':', limit = 2)
        if (parts.size != 2) return null
        return try {
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            val ciphertext = Base64.decode(parts[1], Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8).trim().ifEmpty { null }
        } catch (e: Exception) {
            Log.w(TAG, "Failed decrypting API key for ${provider.id}: ${e.message}")
            null
        }
    }

    fun hasApiKey(provider: OnlineHinglishProvider): Boolean = !getApiKey(provider).isNullOrEmpty()

    fun maskedKeyHint(provider: OnlineHinglishProvider): String? {
        val key = getApiKey(provider) ?: return null
        if (key.length <= 8) return "••••" + key.takeLast(2)
        return "${key.take(4)}••••${key.takeLast(4)}"
    }

    fun clearApiKey(provider: OnlineHinglishProvider) {
        prefs.edit().remove(keyFor(provider)).apply()
    }

    private fun keyFor(provider: OnlineHinglishProvider): String = "enc_key_${provider.id}"

    private fun getOrCreateSecretKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = ks.getKey(KEY_ALIAS, null)
        if (existing is SecretKey) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }

    companion object {
        private const val TAG = "EncryptedApiKeyStore"
        private const val PREFS_NAME = "hindidub_encrypted_keys"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "hindidub_api_key_master"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
