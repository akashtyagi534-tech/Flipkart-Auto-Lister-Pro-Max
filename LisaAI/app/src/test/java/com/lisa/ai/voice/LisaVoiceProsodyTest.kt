package com.lisa.ai.voice

import com.lisa.ai.avatar.LisaAvatarEmotionEngine
import com.lisa.ai.avatar.LisaAvatarEmotionState
import com.lisa.ai.avatar.LisaAvatarExpression
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LisaVoiceProsodyTest {

    // ---------------------------------------------------------------------
    // Hinglish text normalization
    // ---------------------------------------------------------------------

    @Test
    fun normalizationStripsMarkdownEmojisAndUrls() {
        val raw = "**Namaste** 👋 _dost_ 😊 https://example.com/a?b=1 `code`\n#line"
        val out = LisaProsodyEngine.normalizeForHinglishTts(raw)
        assertFalse(out.contains("*"))
        assertFalse(out.contains("_"))
        assertFalse(out.contains("`"))
        assertFalse(out.contains("#"))
        assertFalse(out.contains("http"))
        assertFalse(out.contains("👋"))
        assertFalse(out.contains("😊"))
        assertFalse(out.contains("\n"))
        assertTrue(out.contains("Namaste"))
        assertTrue(out.contains("dost"))
    }

    @Test
    fun normalizationTurnsDramaticPunctuationIntoBreathPauses() {
        val out = LisaProsodyEngine.normalizeForHinglishTts("Ruko... main hoon na — tumhare saath - hamesha")
        assertFalse(out.contains("..."))
        assertFalse(out.contains("—"))
        assertFalse(out.contains(" - "))
        assertTrue(out.contains("Ruko, main hoon na"))
        assertTrue(out.contains("tumhare saath"))
        // Duplicate commas must not pile up.
        assertFalse(out.contains(", ,"))
        assertFalse(out.startsWith(","))
    }

    @Test
    fun normalizationExpandsCommonAcronymsAndKeepsDanda() {
        val out = LisaProsodyEngine.normalizeForHinglishTts("AI aur TTS OK BTW। अच्छा")
        assertTrue(out.contains("एआई"))
        assertTrue(out.contains("वॉइस"))
        assertTrue(out.contains("ओके"))
        assertTrue(out.contains("बाय द वे"))
        assertTrue(out.contains("।"))
    }

    @Test
    fun normalizationBlankInputReturnsBlank() {
        assertEquals("", LisaProsodyEngine.normalizeForHinglishTts("   \n  **  "))
    }

    // ---------------------------------------------------------------------
    // Emotion-aware style selection
    // ---------------------------------------------------------------------

    @Test
    fun sadEmotionSelectsCaringStyle() {
        val emotion = LisaAvatarEmotionEngine.stateFor(LisaAvatarExpression.SAD)
        assertEquals(
            LisaVoiceStyle.CARING_WARM,
            LisaProsodyEngine.selectStyle("Koi baat nahi, sab theek ho jayega.", emotion),
        )
    }

    @Test
    fun banterKeywordSelectsPlayfulStyle() {
        val neutral = LisaAvatarEmotionState()
        assertEquals(
            LisaVoiceStyle.PLAYFUL_BANTER,
            LisaProsodyEngine.selectStyle("Haww, itni nakhre? Mujhe jealous kar rahe ho?", neutral),
        )
        assertEquals(
            LisaVoiceStyle.PLAYFUL_BANTER,
            LisaProsodyEngine.selectStyle("Achha ji, attitude dikha rahe ho?", neutral),
        )
    }

    @Test
    fun guideEmotionAndRecipeCueSelectTutorStyle() {
        val explaining = LisaAvatarEmotionEngine.stateFor(LisaAvatarExpression.EXPLAINING)
        assertEquals(
            LisaVoiceStyle.TUTOR_CLEAR,
            LisaProsodyEngine.selectStyle("Main samjhati hoon.", explaining),
        )
        assertEquals(
            LisaVoiceStyle.TUTOR_CLEAR,
            LisaProsodyEngine.selectStyle("Chai recipe ka tarika: 1 cup paani.", LisaAvatarEmotionState()),
        )
    }

    @Test
    fun preferredStyleOverridesSelection() {
        val sad = LisaAvatarEmotionEngine.stateFor(LisaAvatarExpression.SAD)
        assertEquals(
            LisaVoiceStyle.PLAYFUL_BANTER,
            LisaProsodyEngine.selectStyle("sad news", sad, LisaVoiceStyle.PLAYFUL_BANTER),
        )
    }

    @Test
    fun detectExpressionRecognizesBanter() {
        assertEquals(
            LisaAvatarExpression.BANTER,
            LisaAvatarEmotionEngine.detectExpression("Uff, kya nakhre hain!"),
        )
        assertEquals(
            LisaAvatarExpression.BANTER,
            LisaAvatarEmotionEngine.detectExpression("हम्म, नाराज़ हो क्या?"),
        )
        assertEquals("Nakhre", LisaAvatarEmotionEngine.stateFor(LisaAvatarExpression.BANTER).label)
    }

    // ---------------------------------------------------------------------
    // Sentence / clause chunk planning
    // ---------------------------------------------------------------------

    @Test
    fun shortReplyStaysSingleChunkWithoutLeadCue() {
        val neutral = LisaAvatarEmotionState()
        val plan = LisaProsodyEngine.buildPlan("Namaste! Kaise ho?", neutral)
        assertEquals(1, plan.chunks.size)
        assertEquals("Namaste! Kaise ho?", plan.chunks.first())
        assertNull(plan.leadCue)
    }

    @Test
    fun longReplySplitsIntoBoundedSentenceChunks() {
        val sentence = "Yeh ek lamba sentence hai jo thoda detail me samjhata hai. "
        val raw = sentence.repeat(8)
        val plan = LisaProsodyEngine.buildPlan(raw, LisaAvatarEmotionState(), maxChunkChars = 90)
        assertTrue("Expected multiple chunks, got ${plan.chunks.size}", plan.chunks.size >= 3)
        plan.chunks.forEach { chunk ->
            assertTrue("Chunk too long: ${chunk.length}", chunk.length <= 90)
            assertFalse(chunk.isBlank())
        }
        plan.chunks.forEach { assertFalse(it.contains("  ")) }
    }

    @Test
    fun oversizedSingleSentenceSplitsOnWordBoundaries() {
        val raw = (1..30).joinToString(" ") { "shabd$it" }
        val plan = LisaProsodyEngine.buildPlan(raw, LisaAvatarEmotionState(), maxChunkChars = 40)
        assertTrue(plan.chunks.size > 1)
        plan.chunks.forEach { chunk ->
            assertTrue(chunk.length <= 40)
            assertFalse("Chunk must not cut a word: $chunk", chunk.startsWith(" ") || chunk.endsWith(" "))
        }
        assertEquals(raw, plan.chunks.joinToString(" "))
    }

    @Test
    fun maxChunkCharsIsClampedToSafeMinimum() {
        val raw = "Ek do teen char paanch chhe saat aath nau das gyarah barah"
        val plan = LisaProsodyEngine.buildPlan(raw, LisaAvatarEmotionState(), maxChunkChars = 5)
        plan.chunks.forEach { assertTrue(it.length <= 40) }
        assertTrue(plan.chunks.size > 1)
    }

    @Test
    fun blankReplyProducesEmptyPlanWithStyleDefaults() {
        val plan = LisaProsodyEngine.buildPlan("  ** ", LisaAvatarEmotionState())
        assertTrue(plan.chunks.isEmpty())
        assertNull(plan.leadCue)
        assertEquals(plan.style.basePitch, plan.pitch, 0.0001f)
        assertEquals(plan.style.baseRate, plan.speechRate, 0.0001f)
    }

    @Test
    fun laughStyleAddsShortLeadCueButNotWhenReplyAlreadyStartsWithCue() {
        val laugh = LisaAvatarEmotionEngine.stateFor(LisaAvatarExpression.LAUGH)
        val plan = LisaProsodyEngine.buildPlan("Haha bilkul sahi pakde!", laugh)
        assertEquals("हम्म, ", plan.leadCue)

        val withCue = LisaProsodyEngine.buildPlan("हम्म bilkul sahi pakde!", laugh)
        assertNull(withCue.leadCue)
    }

    @Test
    fun styleProfilesHaveDistinctPitchAndRateCharacters() {
        assertTrue(LisaVoiceStyle.CARING_WARM.baseRate < LisaVoiceStyle.PLAYFUL_BANTER.baseRate)
        assertTrue(LisaVoiceStyle.CARING_WARM.basePitch < LisaVoiceStyle.PLAYFUL_BANTER.basePitch)
        assertTrue(LisaVoiceStyle.TUTOR_CLEAR.basePitch > LisaVoiceStyle.CARING_WARM.basePitch)
    }

    // ---------------------------------------------------------------------
    // Pitch / rate clamping and mixing
    // ---------------------------------------------------------------------

    @Test
    fun planPitchAndRateStayWithinSafeLimits() {
        LisaAvatarExpression.entries.forEach { expression ->
            val plan = LisaProsodyEngine.buildPlan(
                rawReply = "Yeh ek test reply hai jo thoda lamba hai taaki style select ho sake.",
                emotion = LisaAvatarEmotionEngine.stateFor(expression),
            )
            assertTrue(plan.pitch in LisaProsodyEngine.MIN_PITCH..LisaProsodyEngine.MAX_PITCH)
            assertTrue(plan.speechRate in LisaProsodyEngine.MIN_RATE..LisaProsodyEngine.MAX_RATE)
        }
    }

    @Test
    fun mixPitchAndRateClampToUserSafeRange() {
        assertEquals(1.0f * 1.0f * 1.25f, LisaProsodyEngine.mixPitch(1f, 1f, 9f), 0.0001f)
        assertEquals(0.6f, LisaProsodyEngine.mixPitch(0.1f, 0.1f, 0.1f), 0.0001f)
        assertEquals(1.6f, LisaProsodyEngine.mixPitch(2f, 2f, 2f), 0.0001f)
        assertEquals(1.5f, LisaProsodyEngine.mixRate(2f, 2f, 2f), 0.0001f)
        assertEquals(0.6f, LisaProsodyEngine.mixRate(0.1f, 0.1f, 0.1f), 0.0001f)
    }

    // ---------------------------------------------------------------------
    // Indian female voice selection
    // ---------------------------------------------------------------------

    @Test
    fun nonIndianVoicesAreRejected() {
        assertNull(
            LisaProsodyEngine.scoreVoice(
                LisaVoiceCandidate("en-us-x-sfg", "en-US", isNetworkRequired = false, quality = 400),
            ),
        )
        assertNull(
            LisaProsodyEngine.scoreVoice(
                LisaVoiceCandidate("de-DE-local", "de-DE", isNetworkRequired = false, quality = 400),
            ),
        )
    }

    @Test
    fun offlineIndianFemaleVoiceBeatsNetworkVoice() {
        val online = LisaVoiceCandidate("hi-in-x-hif-network", "hi-IN", isNetworkRequired = true, quality = 500)
        val offline = LisaVoiceCandidate("hi-in-x-hie-local", "hi-IN", isNetworkRequired = false, quality = 300)
        val chosen = LisaProsodyEngine.selectBestVoice(listOf(online, offline), preferredLanguage = "hi")
        assertNotNull(chosen)
        assertEquals(offline, chosen)
    }

    @Test
    fun femaleCueAndLanguagePreferenceRankFirst() {
        val male = LisaVoiceCandidate("hi-in-x-him-local", "hi-IN", isNetworkRequired = false, quality = 300)
        val female = LisaVoiceCandidate("hi-in-x-hia-local", "hi-IN", isNetworkRequired = false, quality = 300)
        val enIndia = LisaVoiceCandidate("en-in-x-ene-local", "en-IN", isNetworkRequired = false, quality = 500)
        val chosen = LisaProsodyEngine.selectBestVoice(listOf(male, female, enIndia), preferredLanguage = "hi")
        assertEquals(female, chosen)
        val enChosen = LisaProsodyEngine.selectBestVoice(listOf(male, female, enIndia), preferredLanguage = "en")
        assertEquals(enIndia, enChosen)
    }

    @Test
    fun highQualityBreaksTieAmongEquivalentFemaleVoices() {
        val low = LisaVoiceCandidate("hi-in-x-hie-local", "hi-IN", isNetworkRequired = false, quality = 300)
        val high = LisaVoiceCandidate("hi-in-x-hif-local", "hi-IN", isNetworkRequired = false, quality = 450)
        assertEquals(
            high,
            LisaProsodyEngine.selectBestVoice(listOf(low, high), preferredLanguage = "hi"),
        )
    }

    @Test
    fun noCandidatesReturnsNull() {
        assertNull(LisaProsodyEngine.selectBestVoice(emptyList(), "hi"))
        assertNull(
            LisaProsodyEngine.selectBestVoice(
                listOf(LisaVoiceCandidate("en-us-x-sfg", "en-US", false, 400)),
                "hi",
            ),
        )
    }

    @Test
    fun hinLanguageVoiceIsTreatedAsIndian() {
        assertTrue(LisaProsodyEngine.isIndianVoice("hi-IN", "whatever"))
        assertTrue(LisaProsodyEngine.isIndianVoice("en-IN", "whatever"))
        assertTrue(LisaProsodyEngine.isIndianVoice("en-US", "en-in-x-ene-local"))
        assertFalse(LisaProsodyEngine.isIndianVoice("fr-FR", "fr-fr-local"))
    }
}
