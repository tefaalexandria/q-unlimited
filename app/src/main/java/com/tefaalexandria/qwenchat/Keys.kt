package com.tefaalexandria.qwenchat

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
 * API keys for the providers that need one (Inferaft, Inferway, FreeModel).
 *
 * The key is typed by the user inside the app. It is stored encrypted with a
 * key that lives in the Android keystore, so the preferences file alone does not
 * expose it, and it is only ever sent to the provider it belongs to.
 */
object ProviderKeys {
    const val INFERAFT = "inferaft"
    const val INFERWAY = "inferway"
    const val FREEMODEL = "freemodel"

    val all = listOf(INFERAFT, INFERWAY, FREEMODEL)

    fun label(provider: String): String = when (provider) {
        INFERAFT -> "Inferaft"
        INFERWAY -> "Inferway"
        else -> "FreeModel"
    }

    fun hint(provider: String): String = when (provider) {
        INFERAFT -> "مفتاح من inferaft.com"
        INFERWAY -> "مفتاح من api.inferway.ai"
        else -> "مفتاح بيبدأ بـ fm_"
    }

    private const val PREFS = "qwenchat"
    private const val ALIAS = "q-unlimited-provider-keys"
    private const val IV_BYTES = 12

    /** Set from the activity and the service so the network layer can read keys. */
    @Volatile private var app: Context? = null

    fun attach(context: Context) {
        app = context.applicationContext
    }

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun secret(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build()
        )
        return generator.generateKey()
    }

    fun get(c: Context, provider: String): String? {
        val stored = prefs(c).getString("key_$provider", null) ?: return null
        return try {
            val packed = Base64.decode(stored, Base64.NO_WRAP)
            if (packed.size <= IV_BYTES) return null
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE,
                secret(),
                GCMParameterSpec(128, packed.copyOfRange(0, IV_BYTES))
            )
            String(cipher.doFinal(packed.copyOfRange(IV_BYTES, packed.size)), Charsets.UTF_8)
                .takeIf { it.isNotBlank() }
        } catch (e: Exception) {
            null
        }
    }

    fun set(c: Context, provider: String, value: String) {
        val clean = value.trim()
        if (clean.isEmpty()) {
            prefs(c).edit().remove("key_$provider").apply()
            return
        }
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, secret())
            val body = cipher.doFinal(clean.toByteArray(Charsets.UTF_8))
            prefs(c).edit()
                .putString("key_$provider", Base64.encodeToString(cipher.iv + body, Base64.NO_WRAP))
                .apply()
        } catch (e: Exception) {
            // Never keep a key in the clear as a fallback.
        }
    }

    /** Key for a provider from the network layer, which has no Context. */
    fun key(provider: String?): String? {
        if (provider == null) return null
        val context = app ?: return null
        return get(context, provider)
    }

    fun has(provider: String?): Boolean = key(provider) != null
}
