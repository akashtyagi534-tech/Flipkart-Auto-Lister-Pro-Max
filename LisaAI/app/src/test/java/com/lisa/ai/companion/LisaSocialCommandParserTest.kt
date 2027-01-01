package com.lisa.ai.companion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Test

class LisaSocialCommandParserTest {

    @Test
    fun parseWhatsAppSendPlanWithChannelKeyword() {
        val plan = LisaSocialCommandParser.parseSendPlan("whatsapp open karo aur amit big basket ko hi send karo")
        assertNotNull(plan)
        assertEquals("com.whatsapp", plan!!.packageName)
        assertEquals("WhatsApp", plan.channelLabel)
        assertEquals("amit big basket", plan.recipient)
        assertEquals("hi", plan.message)
    }

    @Test
    fun parseInstagramSendPlan() {
        val plan = LisaSocialCommandParser.parseSendPlan("insta par rahul ko kal milte hain bhejo")
        assertNotNull(plan)
        assertEquals("com.instagram.android", plan!!.packageName)
        assertEquals("Instagram", plan.channelLabel)
        assertEquals("rahul", plan.recipient)
        assertEquals("kal milte hain", plan.message)
    }

    @Test
    fun parseFacebookSendPlanWithFbAlias() {
        val plan = LisaSocialCommandParser.parseSendPlan("fb se sara ko hello likh do")
        assertNotNull(plan)
        assertEquals("com.facebook.orca", plan!!.packageName)
        assertEquals("Facebook", plan.channelLabel)
        assertEquals("sara", plan.recipient)
        assertEquals("hello", plan.message)
    }

    @Test
    fun parseTelegramSendPlan() {
        val plan = LisaSocialCommandParser.parseSendPlan("telegram neha ko hello bhejo")
        assertNotNull(plan)
        assertEquals("org.telegram.messenger", plan!!.packageName)
        assertEquals("Telegram", plan.channelLabel)
        assertEquals("neha", plan.recipient)
        assertEquals("hello", plan.message)
    }

    @Test
    fun parseDefaultsToWhatsAppWhenChannelOmittedButKeywordPresent() {
        val plan = LisaSocialCommandParser.parseSendPlan("kajal ko dinner plan send karo")
        assertNotNull(plan)
        assertEquals("com.whatsapp", plan!!.packageName)
        assertEquals("WhatsApp", plan.channelLabel)
        assertEquals("kajal", plan.recipient)
        assertEquals("dinner plan", plan.message)
    }

    @Test
    fun parseReturnsNullForNonSendCommands() {
        assertNull(LisaSocialCommandParser.parseSendPlan("whatsapp open karo"))
        assertNull(LisaSocialCommandParser.parseSendPlan("open whatsapp"))
        assertNull(LisaSocialCommandParser.parseSendPlan("kya haal hai"))
        assertNull(LisaSocialCommandParser.parseSendPlan(""))
        assertNull(LisaSocialCommandParser.parseSendPlan("   "))
        assertNull(LisaSocialCommandParser.parseSendPlan("hey lisa"))
    }

    @Test
    fun parseRequiresRecipientAndMessage() {
        assertNull(LisaSocialCommandParser.parseSendPlan("whatsapp ko send karo"))
        assertNull(LisaSocialCommandParser.parseSendPlan("amit ko bhejo"))
        assertNull(LisaSocialCommandParser.parseSendPlan("amit ko hello"))
    }

    @Test
    fun parseIsCaseInsensitive() {
        val lower = LisaSocialCommandParser.parseSendPlan("whatsapp open karo amit ko hi send karo")!!
        val upper = LisaSocialCommandParser.parseSendPlan("WHATSAPP OPEN KARO AMIT KO HI SEND KARO")!!
        assertEquals(lower.packageName, upper.packageName)
        assertEquals(lower.recipient, upper.recipient)
        assertEquals(lower.message, upper.message)
    }

    @Test
    fun parseHandlesDevanagariKo() {
        val plan = LisaSocialCommandParser.parseSendPlan("whatsapp par amit को hello bhejo")
        assertNotNull(plan)
        assertEquals("com.whatsapp", plan!!.packageName)
        assertEquals("amit", plan.recipient)
    }
}
