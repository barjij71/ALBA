package com.alba.assistant.data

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
 * ALBA's key vault: secrets encrypted with a device Keystore
 * key (AES/GCM) before they touch disk.
 *
 * This is the only way credentials enter ALBA — typed into her
 * own settings UI, encrypted at rest, decrypted only in memory
 * at the moment of a provider call, and never logged. A secret
 * that fails to decrypt (key rotated, data corrupted) reads as
 * absent rather than as garbage.
 */
class KeystoreVault(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun put(name: String, secret: String) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val encrypted = cipher.doFinal(secret.toByteArray(Charsets.UTF_8))
        val packed = Base64.encodeToString(cipher.iv, Base64.NO_WRAP) +
            ":" + Base64.encodeToString(encrypted, Base64.NO_WRAP)
        prefs.edit().putString(name, packed).apply()
    }

    fun get(name: String): String? {
        val packed = prefs.getString(name, null) ?: return null
        val decrypted = try {
            val parts = packed.split(":")
            if (parts.size != 2) {
                null
            } else {
                val cipher = Cipher.getInstance(TRANSFORMATION)
                cipher.init(
                    Cipher.DECRYPT_MODE,
                    key(),
                    GCMParameterSpec(GCM_TAG_BITS, Base64.decode(parts[0], Base64.NO_WRAP)),
                )
                String(cipher.doFinal(Base64.decode(parts[1], Base64.NO_WRAP)), Charsets.UTF_8)
            }
        } catch (e: Exception) {
            null
        }
        if (decrypted == null) {
            // The blob exists but can never be read again —
            // the AndroidKeyStore key that sealed it is gone
            // (a lock-screen/keystore reset does exactly this),
            // while OTHER entries sealed later still read fine.
            // Keeping the corpse made has() swear a key existed
            // while every engine read "not configured" — his
            // phone, 2026-12-09: Gemini "present" for every
            // guard, unreadable for every call, NVIDIA (sealed
            // later) answering everything. Clear it, say so in
            // the log, and let him re-enter the key once.
            prefs.edit().remove(name).apply()
            com.alba.assistant.diag.AlbaLog.warn(
                "Vault",
                "stored key '$name' was unreadable and has been cleared — it must be re-entered",
            )
        }
        return decrypted
    }

    /**
     * "Has" means a USABLE secret: one that decrypts to a
     * non-blank value right now. It used to mean "a blob
     * exists in prefs" — the lie behind the 2026-12-09 phone
     * failure above.
     */
    fun has(name: String): Boolean = !get(name).isNullOrBlank()

    fun remove(name: String) {
        prefs.edit().remove(name).apply()
    }

    private fun key(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let {
            return it.secretKey
        }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build(),
        )
        return generator.generateKey()
    }

    companion object {
        private const val PREFS = "alba_vault"
        private const val KEY_ALIAS = "alba_vault_key"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128

        const val KEY_OPENAI = "openai_api_key"
        const val KEY_GEMINI = "gemini_api_key"
        const val KEY_GROQ = "groq_api_key"
        const val KEY_NVIDIA = "nvidia_api_key"
        const val KEY_ANTHROPIC = "anthropic_api_key"
    }
}
