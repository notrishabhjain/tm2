package com.taskmind.data.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.util.concurrent.ConcurrentHashMap

/**
 * One encrypted file of small secrets, locked to the phone's keystore.
 *
 * After a restore to a new phone the master key is gone and the old file
 * cannot be read. It is wiped and made again rather than crashing on every
 * launch; the user enters the key or signs in once more.
 *
 * If the keystore cannot be used at all, secrets are held in memory only and
 * are gone when Android closes the app. They are never written to an ordinary
 * file: until v1.49 they were, in [plainFile]. One left from then is moved into
 * the encrypted file and removed.
 */
class SecretBox(context: Context, private val file: String, private val plainFile: String) {

    private val appContext = context.applicationContext

    private val prefs: SharedPreferences? by lazy { open()?.also(::adoptPlain) ?: null.also { appContext.deleteSharedPreferences(plainFile) } }

    /** Shared by every instance on the same file, so a second one sees the same secrets. */
    private val memory = held.getOrPut(file) { ConcurrentHashMap() }

    /** True when nothing can be kept past this run of the app. Settings says so. */
    val memoryOnly: Boolean get() = prefs == null

    operator fun get(key: String): String = (prefs?.getString(key, "") ?: memory[key]).orEmpty()

    /** [now] waits for the write to reach the disk. */
    fun put(key: String, value: String, now: Boolean = false) {
        val store = prefs
        if (store == null) {
            memory[key] = value.trim()
            return
        }
        val edit = store.edit().putString(key, value.trim())
        if (now) edit.commit() else edit.apply()
    }

    fun clear() {
        memory.clear()
        prefs?.edit()?.clear()?.apply()
    }

    private fun open(): SharedPreferences? = runCatching { create() }.getOrElse {
        appContext.deleteSharedPreferences(file)
        runCatching { create() }.getOrNull()
    }

    private fun create(): SharedPreferences = EncryptedSharedPreferences.create(
        appContext,
        file,
        MasterKey.Builder(appContext).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
    )

    private fun adoptPlain(into: SharedPreferences) {
        val old = appContext.getSharedPreferences(plainFile, Context.MODE_PRIVATE).all
        if (old.isNotEmpty()) {
            val edit = into.edit()
            for ((key, value) in old) {
                if (value is String && into.getString(key, "").isNullOrBlank()) edit.putString(key, value)
            }
            // Only once they are safely across.
            if (!edit.commit()) return
        }
        appContext.deleteSharedPreferences(plainFile)
    }

    private companion object {
        val held = ConcurrentHashMap<String, ConcurrentHashMap<String, String>>()
    }
}
