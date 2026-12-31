package com.lisa.ai.companion

import com.lisa.ai.ui.LisaSocialCompanionFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LisaSocialNotificationBridgeTest {

    // ---------------------------------------------------------------------
    // Channel mapping
    // ---------------------------------------------------------------------

    @Test
    fun fromPackageMapsAllSupportedChatApps() {
        assertEquals(SocialChannel.WHATSAPP, SocialChannel.fromPackage("com.whatsapp"))
        assertEquals(SocialChannel.WHATSAPP, SocialChannel.fromPackage("com.whatsapp.w4b"))
        assertEquals(SocialChannel.INSTAGRAM, SocialChannel.fromPackage("com.instagram.android"))
        assertEquals(SocialChannel.TELEGRAM, SocialChannel.fromPackage("org.telegram.messenger"))
        assertEquals(SocialChannel.TELEGRAM, SocialChannel.fromPackage("org.telegram.messenger.web"))
        assertEquals(SocialChannel.FACEBOOK, SocialChannel.fromPackage("com.facebook.orca"))
        assertEquals(SocialChannel.FACEBOOK, SocialChannel.fromPackage("com.facebook.katana"))
        assertEquals(
            SocialChannel.PHONE_SMS,
            SocialChannel.fromPackage("com.google.android.apps.messaging"),
        )
        assertEquals(SocialChannel.PHONE_SMS, SocialChannel.fromPackage("com.android.mms"))
        assertEquals(SocialChannel.PHONE_SMS, SocialChannel.fromPackage("com.android.dialer"))
    }

    @Test
    fun fromPackageRejectsNullBlankAndUnknownPackages() {
        assertEquals(SocialChannel.OTHER, SocialChannel.fromPackage(null))
        assertEquals(SocialChannel.OTHER, SocialChannel.fromPackage(""))
        assertEquals(SocialChannel.OTHER, SocialChannel.fromPackage("com.example.random"))
        assertEquals(SocialChannel.OTHER, SocialChannel.fromPackage("com.lisa.ai"))
    }

    @Test
    fun badgeChannelsAreTheFourMainChatApps() {
        assertEquals(
            listOf(
                SocialChannel.WHATSAPP,
                SocialChannel.INSTAGRAM,
                SocialChannel.TELEGRAM,
                SocialChannel.FACEBOOK,
            ),
            SocialChannel.badgeChannels(),
        )
    }

    @Test
    fun channelKeyNormalisesChannelAndSenderCase() {
        assertEquals(
            "whatsapp:riya sharma",
            LisaSocialNotificationBus.channelKey(SocialChannel.WHATSAPP, "  Riya Sharma "),
        )
        assertEquals(
            LisaSocialNotificationBus.channelKey(SocialChannel.TELEGRAM, "Riya Sharma"),
            LisaSocialNotificationBus.channelKey(SocialChannel.TELEGRAM, "riya sharma"),
        )
        assertFalse(
            LisaSocialNotificationBus.channelKey(SocialChannel.WHATSAPP, "Riya") ==
                LisaSocialNotificationBus.channelKey(SocialChannel.INSTAGRAM, "Riya"),
        )
    }

    // ---------------------------------------------------------------------
    // Sensitive-message guard
    // ---------------------------------------------------------------------

    @Test
    fun sensitiveMessagesNeverGetAnAutoDraft() {
        val sensitive = listOf(
            "Aapka OTP 482913 hai, share mat karo",
            "Mera PIN 1234 hai yaad rakhna",
            "Password bhej de jaldi",
            "Paise bhejo 5000 abhi",
            "UPI se pay kar do",
            "https://bit.ly/abc123 par click karo",
            "Mera bank account number update karo",
            "KYC karwana hai",
            "Mera CVV 123 hai",
            "Aap jeete hain lottery winner ho",
            "मेरा ओटीपी 482913 है",
            "अपना पासवर्ड बताओ",
            "seed phrase share karo",
            "private key bhej do",
        )
        sensitive.forEach { body ->
            assertTrue("Expected sensitive: $body", LisaSocialDraftEngine.looksSensitive(body))
            assertNull(
                "No draft should be generated for: $body",
                LisaSocialDraftEngine.buildSmartDraft(body, SocialChannel.WHATSAPP),
            )
        }
    }

    @Test
    fun normalChatMessagesAreNotTreatedAsSensitive() {
        val normal = listOf(
            "Shopping karne chalna hai?",
            "Typing khatam hui kya",
            "Reel bheja hai dekho",
            "Kaha ho tum abhi",
            "Call kar lena jab free ho",
        )
        normal.forEach { body ->
            assertFalse("Expected normal: $body", LisaSocialDraftEngine.looksSensitive(body))
        }
        assertFalse(LisaSocialDraftEngine.looksSensitive(""))
    }

    // ---------------------------------------------------------------------
    // Smart reply drafts
    // ---------------------------------------------------------------------

    @Test
    fun buildSmartDraftPicksContextualHinglishReplies() {
        assertEquals(
            "Nice! Abhi dekh rahi hoon, thodi der me reply karti hoon.",
            LisaSocialDraftEngine.buildSmartDraft("Ye reel bheja hai dekho", SocialChannel.WHATSAPP),
        )
        assertEquals(
            "Main abhi busy hoon, thodi der me update deti hoon.",
            LisaSocialDraftEngine.buildSmartDraft("Kaha ho tum?", SocialChannel.WHATSAPP),
        )
        assertEquals(
            "Abhi call nahi utha sakti, thodi der me call karti hoon.",
            LisaSocialDraftEngine.buildSmartDraft("Missed call thi", SocialChannel.WHATSAPP),
        )
        assertEquals(
            "Haan, check karke batati hoon.",
            LisaSocialDraftEngine.buildSmartDraft("Kal ka plan confirm hai?", SocialChannel.WHATSAPP),
        )
        assertEquals(
            "Message mil gaya, abhi dekhti hoon.",
            LisaSocialDraftEngine.buildSmartDraft("Notes bheje hain", SocialChannel.TELEGRAM),
        )
        assertEquals(
            "Message mil gaya, abhi dekhti hoon.",
            LisaSocialDraftEngine.buildSmartDraft("Ping kiya tha", SocialChannel.FACEBOOK),
        )
        assertEquals(
            "DM mil gaya, thodi der me reply karti hoon.",
            LisaSocialDraftEngine.buildSmartDraft("Post dekhi kya", SocialChannel.INSTAGRAM),
        )
        assertEquals(
            "Message mil gaya, thodi der me reply karti hoon.",
            LisaSocialDraftEngine.buildSmartDraft("Kal milte hain", SocialChannel.WHATSAPP),
        )
    }

    @Test
    fun buildSmartDraftReturnsNullForBlankAndOtherChannel() {
        assertNull(LisaSocialDraftEngine.buildSmartDraft("", SocialChannel.WHATSAPP))
        assertNull(LisaSocialDraftEngine.buildSmartDraft("   ", SocialChannel.WHATSAPP))
        assertNull(LisaSocialDraftEngine.buildSmartDraft("Hello", SocialChannel.OTHER))
    }

    // ---------------------------------------------------------------------
    // Draft model + sanitisation
    // ---------------------------------------------------------------------

    @Test
    fun createDraftSanitisesSenderBodyAndCapsLengths() {
        val body = "  Hello\n\t\tworld   " + "a".repeat(600)
        val draft = LisaSocialDraftEngine.createDraft(
            channel = SocialChannel.WHATSAPP,
            packageName = "com.whatsapp",
            rawSender = "  " + "S".repeat(120) + "  ",
            rawConversationTitle = "Family Group",
            rawBody = body,
            nowMs = 1_700_000_000_000L,
        )
        assertNotNull(draft)
        draft!!
        assertEquals(LisaSocialDraftEngine.MAX_SENDER_CHARS, draft.sender.length)
        assertEquals(LisaSocialDraftEngine.MAX_BODY_CHARS, draft.incomingBody.length)
        assertTrue(draft.incomingBody.startsWith("Hello world aaa"))
        assertFalse(draft.incomingBody.contains("\n"))
        assertTrue(draft.suggestedReply.length <= LisaSocialDraftEngine.MAX_REPLY_CHARS)
        assertEquals(SocialChannel.WHATSAPP, draft.channel)
        assertEquals("com.whatsapp", draft.packageName)
        assertEquals(1_700_000_000_000L, draft.receivedAtMs)
        assertTrue(draft.id.startsWith("whatsapp_"))
    }

    @Test
    fun createDraftFallsBackToConversationTitleOrGenericSender() {
        val conversation = LisaSocialDraftEngine.createDraft(
            channel = SocialChannel.TELEGRAM,
            packageName = "org.telegram.messenger",
            rawSender = "   ",
            rawConversationTitle = "College Group",
            rawBody = "Kal lecture hai",
            nowMs = 10L,
        )
        assertEquals("College Group", conversation?.sender)

        val generic = LisaSocialDraftEngine.createDraft(
            channel = SocialChannel.INSTAGRAM,
            packageName = "com.instagram.android",
            rawSender = null,
            rawConversationTitle = null,
            rawBody = "Yo",
            nowMs = 10L,
        )
        assertEquals(LisaSocialDraftEngine.FALLBACK_SENDER, generic?.sender)
    }

    @Test
    fun createDraftRejectsBlankBodyAndOtherChannel() {
        assertNull(
            LisaSocialDraftEngine.createDraft(
                channel = SocialChannel.WHATSAPP,
                packageName = "com.whatsapp",
                rawSender = "Riya",
                rawConversationTitle = null,
                rawBody = "   \n ",
            ),
        )
        assertNull(
            LisaSocialDraftEngine.createDraft(
                channel = SocialChannel.OTHER,
                packageName = "com.example.app",
                rawSender = "Someone",
                rawConversationTitle = null,
                rawBody = "Hello",
            ),
        )
        assertNull(
            LisaSocialDraftEngine.createDraft(
                channel = SocialChannel.OTHER,
                packageName = "com.example.app",
                rawSender = "Someone",
                rawConversationTitle = null,
                rawBody = "   ",
            ),
        )
    }

    @Test
    fun sensitiveDraftHasNoSuggestionAndCannotBeSentInline() {
        val draft = LisaSocialDraftEngine.createDraft(
            channel = SocialChannel.WHATSAPP,
            packageName = "com.whatsapp",
            rawSender = "Bank Alert",
            rawConversationTitle = null,
            rawBody = "Aapka OTP 482913 hai",
            nowMs = 1_700_000_000_000L,
        )
        assertNotNull(draft)
        draft!!
        assertFalse(draft.canSuggestReply)
        assertEquals("", draft.suggestedReply)
        assertTrue(draft.incomingBody.contains("OTP"))
        assertEquals("social_reply:${draft.id}", draft.confirmationKey)
        assertTrue(draft.confirmationKey.startsWith(LisaSocialNotificationBus.CONFIRMATION_PREFIX))
    }

    @Test
    fun safeDraftIsMarkedReadyForConfirmationWithPrefixedKey() {
        val draft = LisaSocialDraftEngine.createDraft(
            channel = SocialChannel.WHATSAPP,
            packageName = "com.whatsapp",
            rawSender = "Riya",
            rawConversationTitle = null,
            rawBody = "Kal milte hain",
            nowMs = 1_700_000_000_000L,
        )!!
        assertTrue(draft.canSuggestReply)
        assertTrue(draft.suggestedReply.isNotBlank())
        assertEquals(
            LisaSocialNotificationBus.confirmationKey(draft.id),
            draft.confirmationKey,
        )
        assertTrue(draft.confirmationKey.startsWith("social_reply:"))
    }

    @Test
    fun ageLabelFormatsFreshMinutesAndHoursSafely() {
        val now = 1_700_000_000_000L
        assertEquals("abhi", LisaSocialCompanionFormat.ageLabel(now - 10_000L, now))
        assertEquals("abhi", LisaSocialCompanionFormat.ageLabel(now + 5_000L, now))
        assertEquals("5m", LisaSocialCompanionFormat.ageLabel(now - 5 * 60_000L, now))
        assertEquals("2h", LisaSocialCompanionFormat.ageLabel(now - 2 * 3_600_000L, now))
    }
}
