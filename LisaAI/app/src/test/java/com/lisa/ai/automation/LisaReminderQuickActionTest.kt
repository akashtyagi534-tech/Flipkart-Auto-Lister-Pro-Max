package com.lisa.ai.automation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LisaReminderQuickActionTest {

    @Test
    fun parseDelayMs_supportsEnglishAndHindiUnits() {
        assertEquals(30_000L, LisaReminderQuickAction.parseDelayMs("30 sec baad"))
        assertEquals(600_000L, LisaReminderQuickAction.parseDelayMs("10 मिनट बाद"))
        assertEquals(3_600_000L, LisaReminderQuickAction.parseDelayMs("1 hour reminder"))
        assertNull(LisaReminderQuickAction.parseDelayMs("kuch bhi nahi"))
    }

    @Test
    fun parseRequest_extractsMessageAndDelay() {
        val req = LisaReminderQuickAction.parseRequest("reminder 5 min call amit")
        assertNotNull(req)
        assertEquals(300_000L, req!!.delayMs)
        assertTrue(req.message.lowercase().contains("call amit"))
    }
}
