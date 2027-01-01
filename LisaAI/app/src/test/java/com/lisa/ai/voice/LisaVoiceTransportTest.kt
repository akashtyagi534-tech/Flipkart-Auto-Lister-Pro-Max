package com.lisa.ai.voice

import com.lisa.ai.avatar.LisaAvatarEmotionState
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class LisaVoiceTransportTest {

    private fun pcmBytes(size: Int = 12): ByteArray = ByteArray(size) { (it % 127).toByte() }

    // ---------------------------------------------------------------------
    // Gemini Live protocol (pure JVM helpers)
    // ---------------------------------------------------------------------

    @Test
    fun setupPayloadCarriesModelPersonaAudioAndTranscription() {
        val payload = JSONObject(
            LisaLiveProtocol.buildSetupPayload(
                LisaLiveVoiceConfig(
                    apiKey = "test-key-should-never-appear",
                    model = "gemini-2.5-flash-native-audio-preview",
                    personalityPrompt = "Caring Dost, Hinglish",
                    languageCode = "hi-IN",
                    voiceName = "Aoede",
                ),
            ),
        )
        assertFalse("API key must never be embedded in the setup payload", payload.toString().contains("test-key"))
        val setup = payload.getJSONObject("setup")
        assertEquals("models/gemini-2.5-flash-native-audio-preview", setup.getString("model"))
        val instruction = setup.getJSONObject("systemInstruction")
            .getJSONArray("parts")
            .getJSONObject(0)
            .getString("text")
        assertEquals("Caring Dost, Hinglish", instruction)
        val generationConfig = setup.getJSONObject("generationConfig")
        val modalities = generationConfig.getJSONArray("responseModalities")
        assertEquals(1, modalities.length())
        assertEquals("AUDIO", modalities.getString(0))
        val speech = generationConfig.getJSONObject("speechConfig")
        assertEquals("hi-IN", speech.getString("languageCode"))
        assertEquals(
            "Aoede",
            speech.getJSONObject("voiceConfig")
                .getJSONObject("prebuiltVoiceConfig")
                .getString("voiceName"),
        )
        assertTrue(setup.has("outputAudioTranscription"))
        assertTrue(setup.has("inputAudioTranscription"))
    }

    @Test
    fun setupPayloadNormalisesModelPrefixAndBlanks() {
        val payload = JSONObject(
            LisaLiveProtocol.buildSetupPayload(
                LisaLiveVoiceConfig(
                    apiKey = "k",
                    model = "models/gemini-test",
                    personalityPrompt = "   ",
                    languageCode = " ",
                    voiceName = " ",
                ),
            ),
        )
        val setup = payload.getJSONObject("setup")
        assertEquals("models/gemini-test", setup.getString("model"))
        val instruction = setup.getJSONObject("systemInstruction")
            .getJSONArray("parts")
            .getJSONObject(0)
            .getString("text")
        assertEquals(LisaLiveVoiceConfig.DEFAULT_PERSONALITY_PROMPT, instruction)
        val speech = setup.getJSONObject("generationConfig").getJSONObject("speechConfig")
        assertEquals("hi-IN", speech.getString("languageCode"))
        assertEquals(
            LisaLiveVoiceConfig.DEFAULT_VOICE_NAME,
            speech.getJSONObject("voiceConfig")
                .getJSONObject("prebuiltVoiceConfig")
                .getString("voiceName"),
        )
    }

    @Test
    fun clientContentPayloadSendsSingleUserTurn() {
        val payload = JSONObject(LisaLiveProtocol.buildClientContentPayload("wifi kholo"))
        val content = payload.getJSONObject("clientContent")
        assertTrue(content.getBoolean("turnComplete"))
        val turns = content.getJSONArray("turns")
        assertEquals(1, turns.length())
        val turn = turns.getJSONObject(0)
        assertEquals("user", turn.getString("role"))
        assertEquals("wifi kholo", turn.getJSONArray("parts").getJSONObject(0).getString("text"))
    }

    @Test
    fun sampleRateParsesFromMimeAndFallsBackSafely() {
        assertEquals(24000, LisaLiveProtocol.sampleRateFromMime("audio/pcm;rate=24000"))
        assertEquals(16000, LisaLiveProtocol.sampleRateFromMime("audio/pcm;rate=16000;channels=1"))
        assertEquals(24000, LisaLiveProtocol.sampleRateFromMime("audio/pcm"))
        assertEquals(24000, LisaLiveProtocol.sampleRateFromMime("audio/pcm;rate=999999"))
        assertEquals(24000, LisaLiveProtocol.sampleRateFromMime("audio/pcm;rate=abc"))
        assertEquals(24000, LisaLiveProtocol.sampleRateFromMime(""))
    }

    @Test
    fun parseSetupCompleteSignalsHandshake() {
        val events = LisaLiveProtocol.parseServerMessage("""{"setupComplete":{}}""")
        assertEquals(listOf(LisaLiveServerEvent.SetupComplete), events)
    }

    @Test
    fun parseAudioChunkDecodesBase64PcmAndRate() {
        val pcm = pcmBytes(16)
        val encoded = Base64.getEncoder().encodeToString(pcm)
        val raw = JSONObject().put(
            "serverContent",
            JSONObject().put(
                "modelTurn",
                JSONObject().put(
                    "parts",
                    JSONArray().put(
                        JSONObject().put(
                            "inlineData",
                            JSONObject()
                                .put("mimeType", "audio/pcm;rate=16000")
                                .put("data", encoded),
                        ),
                    ),
                ),
            ),
        ).toString()
        val events = LisaLiveProtocol.parseServerMessage(raw)
        assertEquals(1, events.size)
        val chunk = events.first() as LisaLiveServerEvent.AudioChunk
        assertArrayEquals(pcm, chunk.pcm)
        assertEquals(16000, chunk.sampleRate)
    }

    @Test
    fun parseAudioChunkIgnoresInvalidBase64AndNonPcmInlineData() {
        val bad = JSONObject().put(
            "serverContent",
            JSONObject().put(
                "modelTurn",
                JSONObject().put(
                    "parts",
                    JSONArray()
                        .put(
                            JSONObject().put(
                                "inlineData",
                                JSONObject()
                                    .put("mimeType", "audio/pcm;rate=24000")
                                    .put("data", "%%%not-base64%%%"),
                            ),
                        )
                        .put(
                            JSONObject().put(
                                "inlineData",
                                JSONObject()
                                    .put("mimeType", "image/png")
                                    .put("data", "AAAA"),
                            ),
                        ),
                ),
            ),
        ).toString()
        assertTrue(LisaLiveProtocol.parseServerMessage(bad).isEmpty())
    }

    @Test
    fun parseTranscriptPrefersOutputTranscriptionOverTextParts() {
        val raw = JSONObject().put(
            "serverContent",
            JSONObject()
                .put(
                    "modelTurn",
                    JSONObject().put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", "duplicate text")),
                    ),
                )
                .put("outputTranscription", JSONObject().put("text", "नमस्ते दोस्त"))
                .put("turnComplete", true),
        ).toString()
        val events = LisaLiveProtocol.parseServerMessage(raw)
        val transcriptDeltas = events.filterIsInstance<LisaLiveServerEvent.TranscriptDelta>()
        assertEquals(1, transcriptDeltas.size)
        assertEquals("नमस्ते दोस्त", transcriptDeltas.first().text)
        assertEquals(LisaLiveServerEvent.TurnComplete, events.last())
    }

    @Test
    fun parseTranscriptFallsBackToTextPartsWhenTranscriptionAbsent() {
        val raw = JSONObject().put(
            "serverContent",
            JSONObject().put(
                "modelTurn",
                JSONObject().put(
                    "parts",
                    JSONArray()
                        .put(JSONObject().put("text", "Hello "))
                        .put(JSONObject().put("text", "dost"))
                        .put(
                            JSONObject().put(
                                "inlineData",
                                JSONObject()
                                    .put("mimeType", "audio/pcm;rate=24000")
                                    .put("data", Base64.getEncoder().encodeToString(pcmBytes(4))),
                            ),
                        ),
                ),
            ),
        ).toString()
        val events = LisaLiveProtocol.parseServerMessage(raw)
        val delta = events.filterIsInstance<LisaLiveServerEvent.TranscriptDelta>().single()
        assertEquals("Hello dost", delta.text)
        assertEquals(1, events.count { it is LisaLiveServerEvent.AudioChunk })
    }

    @Test
    fun parseInterruptedAndErrorEvents() {
        val interrupted = JSONObject().put(
            "serverContent",
            JSONObject().put("interrupted", true),
        ).toString()
        assertEquals(
            listOf(LisaLiveServerEvent.Interrupted),
            LisaLiveProtocol.parseServerMessage(interrupted),
        )

        val error = JSONObject().put(
            "error",
            JSONObject().put("message", "quota exceeded"),
        ).toString()
        val events = LisaLiveProtocol.parseServerMessage(error)
        assertEquals(1, events.size)
        assertEquals("quota exceeded", (events.first() as LisaLiveServerEvent.ErrorEvent).message)
    }

    @Test
    fun parseMalformedOrUnknownJsonIsIgnored() {
        assertTrue(LisaLiveProtocol.parseServerMessage("not-json").isEmpty())
        assertTrue(LisaLiveProtocol.parseServerMessage("{}").isEmpty())
        assertTrue(LisaLiveProtocol.parseServerMessage("""{"serverContent":{}}""").isEmpty())
    }

    // ---------------------------------------------------------------------
    // 10 personalities + language switching
    // ---------------------------------------------------------------------

    @Test
    fun tenUniqueSafePersonalitiesAreExposed() {
        val presets = LisaPersonaVoicePresets.allPresets()
        // Updated count: 3 original + 4 GF/romantic presets + other tone presets = 14 total
        assertEquals(14, presets.size)
        assertEquals(14, presets.map { it.id }.toSet().size)
        assertEquals(14, presets.map { it.label }.toSet().size)
        presets.forEach { preset ->
            assertTrue(preset.id.isNotBlank())
            assertTrue(preset.label.isNotBlank())
            assertTrue(preset.tone.isNotBlank())
            assertTrue(preset.promptStyleHint.isNotBlank())
            assertTrue("pitch out of safe range for ${preset.id}", preset.pitch in 0.6f..1.6f)
            assertTrue("rate out of safe range for ${preset.id}", preset.speechRate in 0.6f..1.5f)
        }
        // Legacy ids stay stable so saved selections and hub presets keep working.
        assertNotNull(LisaPersonaVoicePresets.findById("lisa-base"))
        assertNotNull(LisaPersonaVoicePresets.findById("hinglish-companion"))
        assertNotNull(LisaPersonaVoicePresets.findById("calm-study"))
        assertNotNull(LisaPersonaVoicePresets.findById("caring-dost"))
        assertNotNull(LisaPersonaVoicePresets.findById("playful-banter"))
        assertNotNull(LisaPersonaVoicePresets.findById("tutor-clear"))
        // New romantic modes
        assertNotNull(LisaPersonaVoicePresets.findById("gf-romantic"))
        assertNotNull(LisaPersonaVoicePresets.findById("gf-nakhre"))
        assertNotNull(LisaPersonaVoicePresets.findById("gf-gussa"))
        assertNotNull(LisaPersonaVoicePresets.findById("babu-sona"))
        assertNull(LisaPersonaVoicePresets.findById("does-not-exist"))
    }

    @Test
    fun resolveForStateKeepsLegacyFallbacksAndHonoursSelection() {
        assertEquals(
            "hinglish-companion",
            LisaPersonaVoicePresets.resolveForState(emptySet(), setOf("pack-hinglish-voice")).id,
        )
        assertEquals(
            "calm-study",
            LisaPersonaVoicePresets.resolveForState(setOf("study-mode"), emptySet()).id,
        )
        assertEquals(
            "lisa-base",
            LisaPersonaVoicePresets.resolveForState(emptySet(), emptySet()).id,
        )
        assertEquals(
            "sassy-queen",
            LisaPersonaVoicePresets.resolveForState(
                activeSkillIds = emptySet(),
                installedPluginIds = setOf("pack-hinglish-voice"),
                selectedPresetId = "sassy-queen",
            ).id,
        )
        assertEquals(
            "hinglish-companion",
            LisaPersonaVoicePresets.resolveForState(
                emptySet(),
                setOf("pack-hinglish-voice"),
                selectedPresetId = "deleted-preset",
            ).id,
        )
    }

    @Test
    fun languageSwitchingParsesCodesAndDefaultsToHinglish() {
        assertEquals(LisaVoiceLanguage.HINGLISH, LisaVoiceLanguage.fromCode(null))
        assertEquals(LisaVoiceLanguage.HINGLISH, LisaVoiceLanguage.fromCode(""))
        assertEquals(LisaVoiceLanguage.HINGLISH, LisaVoiceLanguage.fromCode("klingon"))
        assertEquals(LisaVoiceLanguage.HINDI, LisaVoiceLanguage.fromCode("hindi"))
        assertEquals(LisaVoiceLanguage.HINDI, LisaVoiceLanguage.fromCode("HINDI"))
        assertEquals(LisaVoiceLanguage.ENGLISH, LisaVoiceLanguage.fromCode("English"))
        assertEquals(LisaVoiceLanguage.HINGLISH, LisaVoiceLanguage.fromCode("hinglish"))
        // Hindi/Hinglish use hi-IN; English uses Indian English voice ranking.
        assertEquals("hi-IN", LisaVoiceLanguage.HINGLISH.ttsLocaleTag)
        assertEquals("hi-IN", LisaVoiceLanguage.HINDI.ttsLocaleTag)
        assertEquals("en-IN", LisaVoiceLanguage.ENGLISH.ttsLocaleTag)
    }

    @Test
    fun personaPromptCombinesToneAndLanguageForLiveAndTextEngines() {
        val preset = LisaPersonaVoicePresets.findById("playful-banter")!!
        val hinglish = LisaPersonaVoicePresets.buildPersonaPrompt(preset, LisaVoiceLanguage.HINGLISH)
        assertTrue(hinglish.contains("Lisa"))
        assertTrue(hinglish.contains("Playful Banter"))
        assertTrue(hinglish.contains("Banter"))
        assertTrue(hinglish.contains(preset.promptStyleHint))
        assertTrue(hinglish.contains("Hinglish"))

        val english = LisaPersonaVoicePresets.buildPersonaPrompt(preset, LisaVoiceLanguage.ENGLISH)
        assertTrue(english.contains("English"))
        assertTrue(english.contains("Indian English"))
        assertFalse(english.contains("Devanagari"))

        val hindi = LisaPersonaVoicePresets.buildPersonaPrompt(
            LisaPersonaVoicePresets.findById("caring-dost")!!,
            LisaVoiceLanguage.HINDI,
        )
        assertTrue(hindi.contains("Caring Dost"))
        assertTrue(hindi.contains("Devanagari"))
    }

    @Test
    fun personalityStyleHintsOverrideProsodyStyleButKeepSafePitchAndRate() {
        val neutral = LisaAvatarEmotionState()
        val banter = LisaPersonaVoicePresets.findById("playful-banter")!!
        val banterPlan = LisaProsodyEngine.buildPlan(
            rawReply = "Chalo shuru karte hain aaj ka kaam.",
            emotion = neutral,
            preferredStyle = banter.styleHint,
        )
        assertEquals(LisaVoiceStyle.PLAYFUL_BANTER, banterPlan.style)
        assertTrue(banterPlan.pitch in LisaProsodyEngine.MIN_PITCH..LisaProsodyEngine.MAX_PITCH)
        assertTrue(banterPlan.speechRate in LisaProsodyEngine.MIN_RATE..LisaProsodyEngine.MAX_RATE)

        val caring = LisaPersonaVoicePresets.findById("caring-dost")!!
        val caringPlan = LisaProsodyEngine.buildPlan(
            rawReply = "Koi baat nahi, main hoon na.",
            emotion = neutral,
            preferredStyle = caring.styleHint,
        )
        assertEquals(LisaVoiceStyle.CARING_WARM, caringPlan.style)

        // Presets without an explicit hint keep emotion/cue based selection.
        assertNull(LisaPersonaVoicePresets.findById("lisa-base")!!.styleHint)
        assertEquals(
            LisaVoiceStyle.PLAYFUL_BANTER,
            LisaProsodyEngine.buildPlan("Haww, itni nakhre?", neutral).style,
        )
    }
}
