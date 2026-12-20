package com.burock.doco.engine

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Keeps the Instagram session encrypted with a key that never leaves the Android Keystore. */
class CookieVault(context: Context) {
    private val file = File(context.noBackupFilesDir, "instagram.bin")

    fun save(cookies: Map<String, String>) {
        Redactor.setSecrets(cookies.values)
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, key()) }
        file.writeBytes(cipher.iv + cipher.doFinal(JSONObject(cookies).toString().toByteArray()))
    }

    /** Null if nobody is signed in, also when Android has lost the key: then the user has to sign in again. */
    fun load(): Map<String, String>? {
        if (!file.exists()) return null
        return runCatching(::decrypt).onFailure { AppLog.add("The Instagram session cannot be read: ${it.javaClass.name}") }.getOrNull()
    }

    private fun decrypt(): Map<String, String> {
        val bytes = file.readBytes()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, IV_SIZE))
        val json = JSONObject(String(cipher.doFinal(bytes, IV_SIZE, bytes.size - IV_SIZE)))
        return json.keys().asSequence().associateWith { json.getString(it) }
            .also { Redactor.setSecrets(it.values) }
    }

    fun clear() {
        file.delete()
        Redactor.setSecrets(emptyList())
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance(PROVIDER).apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER).run {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build(),
            )
            generateKey()
        }
    }

    private companion object {
        const val PROVIDER = "AndroidKeyStore"
        const val ALIAS = "instagram-session"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_SIZE = 12
    }
}

fun netscapeCookies(cookies: Map<String, String>, expires: Long): String =
    "# Netscape HTTP Cookie File\n" + cookies.entries.joinToString("") { (name, value) ->
        ".instagram.com\tTRUE\t/\tTRUE\t$expires\t$name\t$value\n"
    }
