package fr.plumier.notes.ai

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Clé d'API chiffrée en AES-GCM par une clé du Keystore ; le fichier « ai » est exclu de la sauvegarde Android. */
object AiKey {
    private const val ALIAS = "plumier_ai"
    private const val PREFS = "ai"
    private const val ITEM = "k"

    /** Toute clé non vide sans espace : aucun format imposé. */
    fun valid(key: String) = key.isNotEmpty() && key.none { it.isWhitespace() }

    fun has(c: Context): Boolean = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).contains(ITEM)

    /** [key] est rognée ; lève IllegalArgumentException si elle n'est pas [valid]. */
    fun save(c: Context, key: String) {
        val k = key.trim()
        require(valid(k)) { "Clé invalide" }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, secret()) }
        val data = cipher.doFinal(k.toByteArray(Charsets.UTF_8))
        val packed = Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(data, Base64.NO_WRAP)
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(ITEM, packed).commit()
    }

    /** null s'il n'y a pas de clé, ou si elle est illisible (clé du Keystore perdue) : elle est alors oubliée. */
    fun load(c: Context): String? {
        val packed = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(ITEM, null) ?: return null
        return try {
            val (iv, data) = packed.split(":").map { Base64.decode(it, Base64.NO_WRAP) }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, secret(), GCMParameterSpec(128, iv)) }
            String(cipher.doFinal(data), Charsets.UTF_8)
        } catch (e: Exception) {
            clear(c)
            null
        }
    }

    fun clear(c: Context) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(ITEM).commit()
        try { KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(ALIAS) } catch (_: Exception) {}
    }

    private fun secret(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }
}
