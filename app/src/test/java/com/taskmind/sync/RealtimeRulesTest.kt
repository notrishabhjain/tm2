package com.taskmind.sync

import com.taskmind.core.Backoff
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RealtimeRulesTest {

    @Test
    fun `a project URL becomes a websocket URL`() {
        assertEquals(
            "wss://abc.supabase.co/realtime/v1/websocket?apikey=KEY&vsn=1.0.0",
            RealtimeRules.url("https://abc.supabase.co/", "KEY"),
        )
        assertEquals(
            "ws://localhost:54321/realtime/v1/websocket?apikey=K&vsn=1.0.0",
            RealtimeRules.url(" http://localhost:54321 ", "K"),
        )
    }

    @Test
    fun `a browser edit newer than the last applied one is worth a sync`() {
        val applied = "2026-12-17T08:00:00.5+00:00"
        assertTrue(RealtimeRules.isNewer("2026-12-17T08:00:01+00:00", applied))
        // Trailing zeros are trimmed by Postgres: .50 and .5 are the same instant.
        assertFalse(RealtimeRules.isNewer("2026-12-17T08:00:00.50+00:00", applied))
        assertFalse(RealtimeRules.isNewer("2026-12-17T07:59:59+00:00", applied))
    }

    @Test
    fun `nothing applied yet, or a stamp that cannot be read, counts as newer`() {
        assertTrue(RealtimeRules.isNewer("2026-12-17T08:00:00+00:00", ""))
        assertTrue(RealtimeRules.isNewer("not a time", "2026-12-17T08:00:00+00:00"))
        assertTrue(RealtimeRules.isNewer("2026-12-17T08:00:00+00:00", "not a time"))
    }

    @Test
    fun `a dropped connection is retried within minutes and the ladder is unchanged`() {
        assertEquals(2 * 60_000L, Backoff.NETWORK_RETRY_MILLIS)
        assertEquals(listOf(30_000L, 120_000L, 600_000L, 3_600_000L, 21_600_000L), Backoff.DELAYS_MILLIS)
        assertEquals(5, Backoff.MAX_ATTEMPTS)
    }
}
