package com.taskmind.sync

import android.content.Context
import com.taskmind.data.settings.SecretBox

/**
 * The sync credentials, in encrypted storage ([SecretBox]).
 *
 * A refresh token, not a password. Signing in happens once; after that the app
 * holds a token that can be revoked from the Supabase dashboard without
 * changing the account password, and a stolen phone yields no password to try
 * anywhere else.
 */
class SyncSecrets(context: Context) {

    private val box = SecretBox(context, "taskmind_sync_secrets", "taskmind_sync_secrets_plain")

    /** True when this phone cannot keep the sign-in securely, so it lasts only until the app closes. */
    val memoryOnly: Boolean get() = box.memoryOnly

    /**
     * Supabase's anon key. Public by design - it ships in the browser bundle
     * of every Supabase web app - but there is no reason to leave it
     * somewhere a log dump would pick it up.
     */
    var anonKey: String
        get() = box["anon_key"]
        set(value) = box.put("anon_key", value)

    // Written at once, not later: Supabase rotates the token on every use, and
    // a write lost to the process being killed would leave the spent one
    // behind - the next refresh with it signs the phone out.
    var refreshToken: String
        get() = box["refresh_token"]
        set(value) = box.put("refresh_token", value, now = true)

    /**
     * Held in memory only. It expires within the hour, so persisting it buys
     * nothing and widens what a backup extraction would yield.
     *
     * Shared by every instance (v1.36.1). Each sync run and each look for web
     * questions makes its own SyncSecrets; with the token per instance, every
     * one of them signed in afresh - once a minute for the web Twin.
     */
    var accessToken: String
        get() = Memory.accessToken
        set(value) {
            Memory.accessToken = value
        }

    var accessTokenExpiresAt: Long
        get() = Memory.expiresAt
        set(value) {
            Memory.expiresAt = value
        }

    private object Memory {
        @Volatile var accessToken: String = ""
        @Volatile var expiresAt: Long = 0L
    }

    fun signedIn(): Boolean = refreshToken.isNotBlank()

    fun clear() {
        box.clear()
        accessToken = ""
        accessTokenExpiresAt = 0L
    }
}
