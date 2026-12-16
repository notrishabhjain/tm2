package com.taskmind.sync

import java.time.OffsetDateTime

/** The pure parts of [SyncRealtime], kept apart so they can be tested without a phone. */
object RealtimeRules {

    /** wss://host/realtime/v1/websocket for a project URL. */
    fun url(projectUrl: String, anonKey: String): String {
        val base = projectUrl.trim().trimEnd('/')
            .replaceFirst("https://", "wss://")
            .replaceFirst("http://", "ws://")
        return "$base/realtime/v1/websocket?apikey=$anonKey&vsn=1.0.0"
    }

    /**
     * Whether a change stamped [editedAt] is newer than the last browser edit
     * the phone applied. Compared as instants, because Postgres trims
     * trailing zeros from fractional seconds. A stamp that cannot be read
     * counts as newer: one extra sync costs nothing.
     */
    fun isNewer(editedAt: String, appliedThrough: String): Boolean {
        if (appliedThrough.isBlank()) return true
        val edited = runCatching { OffsetDateTime.parse(editedAt).toInstant() }.getOrNull() ?: return true
        val applied = runCatching { OffsetDateTime.parse(appliedThrough).toInstant() }.getOrNull() ?: return true
        return edited.isAfter(applied)
    }
}
