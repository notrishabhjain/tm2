package com.taskmind.sync

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * One access token for everything that talks to Supabase (v1.36).
 *
 * Supabase rotates the refresh token on every use. Two callers refreshing at
 * once - the sync and the Twin's web bridge - would each spend the same
 * refresh token, and the second would sign the phone out. Both go through
 * this lock.
 */
object SyncAuth {
    val lock = Mutex()

    suspend fun token(api: SupabaseApi, secrets: SyncSecrets, projectUrl: String): String? = lock.withLock {
        val held = secrets.accessToken
        if (held.isNotBlank() && System.currentTimeMillis() < secrets.accessTokenExpiresAt) return@withLock held
        when (val out = api.refresh(projectUrl, secrets.anonKey, secrets.refreshToken)) {
            is SupabaseApi.Outcome.Ok -> {
                secrets.accessToken = out.value.accessToken
                secrets.accessTokenExpiresAt = out.value.expiresAt
                secrets.refreshToken = out.value.refreshToken
                out.value.accessToken
            }
            is SupabaseApi.Outcome.Failed -> {
                if (revoked(out)) forget(secrets)
                null
            }
        }
    }

    /**
     * The server no longer knows this phone's sign-in ("Invalid Refresh Token:
     * Refresh Token Not Found" / "Already Used"). It never comes back on its
     * own: the usual cause is a "Sign out" in the TaskMind web page or the PM
     * app, which by default ends the session on every device, this phone's too.
     */
    fun revoked(out: SupabaseApi.Outcome.Failed): Boolean =
        !out.retryable && out.message.contains("refresh token", ignoreCase = true)

    /** Drops the dead sign-in so Settings asks for the password again and sync stops retrying it. */
    fun forget(secrets: SyncSecrets) {
        secrets.refreshToken = ""
        secrets.accessToken = ""
        secrets.accessTokenExpiresAt = 0L
    }

    const val SIGNED_OUT =
        "Signed out by the server - usually a \"Sign out\" in the web page or the PM app, which ends every " +
            "device's session. Sign in again in Settings > Web access."
}
