package com.example.git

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
 * Remote address of each project, author, and the access token. The token is encrypted with a key
 * that stays in the Android Keystore and is only used with the host it was typed for.
 */
class GitSettings(context: Context) {
    private val prefs = context.getSharedPreferences("git_secure", Context.MODE_PRIVATE)

    fun url(projectId: Long): String = prefs.getString("url_$projectId", "").orEmpty()
    fun setUrl(projectId: Long, url: String) = prefs.edit().putString("url_$projectId", url).apply()

    var name: String
        get() = prefs.getString("name", "").orEmpty()
        set(value) = prefs.edit().putString("name", value).apply()

    var email: String
        get() = prefs.getString("email", "").orEmpty()
        set(value) = prefs.edit().putString("email", value).apply()

    fun hasToken(host: String): Boolean = prefs.contains("token_${host.lowercase()}")

    fun token(host: String): String = runCatching {
        val stored = prefs.getString("token_${host.lowercase()}", null) ?: return ""
        val (iv, data) = stored.split(':', limit = 2).map { Base64.decode(it, Base64.NO_WRAP) }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
        String(cipher.doFinal(data), Charsets.UTF_8)
    }.getOrDefault("")

    /** False if the device could not encrypt it; the token is then not kept. */
    fun saveToken(host: String, token: String): Boolean = runCatching {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val data = cipher.doFinal(token.toByteArray(Charsets.UTF_8))
        val stored = listOf(cipher.iv, data).joinToString(":") { Base64.encodeToString(it, Base64.NO_WRAP) }
        prefs.edit().putString("token_${host.lowercase()}", stored).apply()
    }.isSuccess

    fun forgetToken(host: String) = prefs.edit().remove("token_${host.lowercase()}").apply()

    private fun key(): SecretKey {
        val store = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build()
        )
        return generator.generateKey()
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "git_token"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
