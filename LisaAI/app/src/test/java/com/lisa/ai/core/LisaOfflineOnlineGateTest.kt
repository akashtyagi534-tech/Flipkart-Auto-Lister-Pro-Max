package com.lisa.ai.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LisaOfflineOnlineGateTest {

    @Test
    fun decide_routesCatalogOfflineEvenWhenOnline() {
        val mode = LisaOfflineOnlineGate.decide("कौन-कौन सी skill है", isOnline = true)
        assertEquals(LisaExecutionMode.OFFLINE_CATALOG, mode)
    }

    @Test
    fun decide_routesDeviceCommandOffline() {
        val mode = LisaOfflineOnlineGate.decide("टॉर्च चालू करो", isOnline = false)
        assertEquals(LisaExecutionMode.OFFLINE_DEVICE, mode)
    }

    @Test
    fun decide_fallsBackOfflineWhenNoInternet() {
        val mode = LisaOfflineOnlineGate.decide("Aaj news kya hai", isOnline = false)
        assertEquals(LisaExecutionMode.OFFLINE_NO_INTERNET_FALLBACK, mode)
    }

    @Test
    fun decide_routesNormalChatOnlineWhenConnected() {
        val mode = LisaOfflineOnlineGate.decide("Aaj news kya hai", isOnline = true)
        assertEquals(LisaExecutionMode.ONLINE_GEMINI, mode)
    }

    @Test
    fun buildOfflineCatalogReply_containsAllIds() {
        val reply = LisaOfflineOnlineGate.buildOfflineCatalogReply(
            skillIds = listOf("email_writing_pro", "excel_dashboard"),
            pluginIds = listOf("dice_and_coin", "unit_converter"),
        )
        assertTrue(reply.contains("email_writing_pro"))
        assertTrue(reply.contains("dice_and_coin"))
    }
}
