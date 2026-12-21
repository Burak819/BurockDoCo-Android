package com.burock.doco.engine

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject
import java.io.File
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** A connected account as the settings show it. */
data class Account(
    val username: String? = null,
    /** From a cookies.txt instead of the login page. */
    val imported: Boolean = false,
    /** The site does not accept the session any more. */
    val expired: Boolean = false,
)

/** [cookies] is the text of a cookies.txt with only this site's cookies. */
data class Session(val cookies: String, val account: Account) {
    override fun toString() = "Session($account)"
}

/** Keeps the sessions of Instagram and Facebook encrypted with keys that never leave the Android Keystore. */
class CookieVault(context: Context) {
    private val folder = context.noBackupFilesDir
    private val state = MutableStateFlow(emptyMap<Platform, Account>())

    /** The connected accounts. */
    val accounts: StateFlow<Map<Platform, Account>> = state

    /** Reads what is saved; needs a moment, so not on the main thread. */
    fun open() = Platform.entries.filter { it.hasAccount }.forEach { load(it) }

    @Synchronized
    fun save(platform: Platform, session: Session) {
        Redactor.addSecrets(parseCookies(session.cookies).map { it.value })
        val json = JSONObject().put("cookies", session.cookies).put("username", session.account.username)
            .put("imported", session.account.imported).put("expired", session.account.expired)
        val encrypted = try {
            encrypt(platform, json.toString())
        } catch (e: GeneralSecurityException) {
            // Android has damaged the key. What it had encrypted is lost anyway, so a new one takes its place.
            AppLog.add("The key for $platform is replaced: ${e.javaClass.name}")
            store().deleteEntry(alias(platform))
            encrypt(platform, json.toString())
        }
        val fresh = File(folder, "${file(platform).name}.new")
        fresh.writeBytes(encrypted)
        check(fresh.renameTo(file(platform))) { "could not save the session" }
        state.value += platform to session.account
    }

    /** Null if nobody is signed in, also when Android has lost the key: then the user has to sign in again. */
    @Synchronized
    fun load(platform: Platform): Session? {
        val session = if (!file(platform).exists()) null
        else runCatching { decrypt(platform) }.onFailure { AppLog.add("The $platform session cannot be read: ${it.javaClass.name}") }.getOrNull()
        if (session != null) Redactor.addSecrets(parseCookies(session.cookies).map { it.value })
        state.value = if (session == null) state.value - platform else state.value + (platform to session.account)
        return session
    }

    /** Changes what is known about the account, if it is still connected. */
    @Synchronized
    fun update(platform: Platform, change: Account.() -> Account) {
        val old = load(platform) ?: return
        val new = old.account.change()
        if (new != old.account) save(platform, old.copy(account = new))
    }

    @Synchronized
    fun clear(platform: Platform) {
        file(platform).delete()
        store().deleteEntry(alias(platform))
        state.value -= platform
    }

    private fun encrypt(platform: Platform, text: String): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, key(platform)) }
        return cipher.iv + cipher.doFinal(text.toByteArray())
    }

    private fun decrypt(platform: Platform): Session {
        val bytes = file(platform).readBytes()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key(platform), GCMParameterSpec(128, bytes, 0, IV_SIZE))
        return readSession(String(cipher.doFinal(bytes, IV_SIZE, bytes.size - IV_SIZE)), platform, System.currentTimeMillis() / 1000)
    }

    private fun file(platform: Platform) = File(folder, "${platform.name.lowercase()}.bin")

    private fun alias(platform: Platform) = "${platform.name.lowercase()}-session"

    private fun store() = KeyStore.getInstance(PROVIDER).apply { load(null) }

    private fun key(platform: Platform): SecretKey {
        (store().getKey(alias(platform), null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER).run {
            init(
                KeyGenParameterSpec.Builder(alias(platform), KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build(),
            )
            generateKey()
        }
    }

    private companion object {
        const val PROVIDER = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_SIZE = 12
    }
}

internal fun readSession(text: String, platform: Platform, now: Long): Session {
    val json = JSONObject(text)
    val cookies = json.text("cookies")?.takeIf { it.startsWith("#") }
        // Versions before 0.2 kept only the names and values of Instagram's cookies.
        ?: return Session(netscape(json.keys().asSequence().associateWith { json.getString(it) }, platform, now), Account())
    val expired = json.optBoolean("expired") || !hasSession(parseCookies(cookies), platform, now)
    return Session(cookies, Account(json.text("username"), json.optBoolean("imported"), expired))
}
