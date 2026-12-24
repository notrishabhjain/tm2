package com.taskmind.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EntryRouteTest {

    @Test
    fun `every link the app makes is let through`() {
        for (route in listOf(
            "tasks", "status", "review", "new", "dump", "twin", "twin|plan", "twin|week", "missed",
            "twin|nudge:6f1c2a34-0b1d-4e7f-9a55-1234567890ab", "task/6f1c2a34-0b1d-4e7f-9a55-1234567890ab",
            "dump|From \"Vendor sync\": ", "person/Asha%20Rao",
        )) assertEquals(route, EntryRoute.clean(route))
    }

    @Test
    fun `anything else is refused`() {
        for (route in listOf(
            null, "", "settings", "settings?page=PRIVACY", "log", "diagnostics", "task/", "task/a/b", "task/{taskId}",
            "person/a/b", "twin|nudge:../x", "chats?chat=x", "dump|" + "x".repeat(400),
        )) assertNull(route, EntryRoute.clean(route))
    }
}
