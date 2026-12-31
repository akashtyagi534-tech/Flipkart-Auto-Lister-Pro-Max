package com.lisa.ai.avatar

import com.lisa.ai.motion.LisaMotionCommand
import com.lisa.ai.motion.LisaMotionMode
import com.lisa.ai.motion.LisaMotionRouter
import com.lisa.ai.motion.LisaMotionState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot

class LisaAvatarEngineTest {

    // ---------------------------------------------------------------------
    // Lip-sync engine (Hindi Devanagari + English)
    // ---------------------------------------------------------------------

    @Test
    fun hindiAndEnglishVisemesAreMapped() {
        assertEquals(LisaViseme.AA, LisaLipSyncEngine.visemeForChar('आ'))
        assertEquals(LisaViseme.AA, LisaLipSyncEngine.visemeForChar('ा'))
        assertEquals(LisaViseme.EE, LisaLipSyncEngine.visemeForChar('ई'))
        assertEquals(LisaViseme.OO, LisaLipSyncEngine.visemeForChar('ओ'))
        assertEquals(LisaViseme.MM, LisaLipSyncEngine.visemeForChar('म'))
        assertEquals(LisaViseme.KK, LisaLipSyncEngine.visemeForChar('क'))
        assertEquals(LisaViseme.SS, LisaLipSyncEngine.visemeForChar('स'))
        assertEquals(LisaViseme.RR, LisaLipSyncEngine.visemeForChar('र'))
        assertEquals(LisaViseme.TH, LisaLipSyncEngine.visemeForChar('न'))
        assertEquals(LisaViseme.REST, LisaLipSyncEngine.visemeForChar(' '))
        // English / Hinglish (Latin) letters.
        assertEquals(LisaViseme.AA, LisaLipSyncEngine.visemeForChar('a'))
        assertEquals(LisaViseme.EE, LisaLipSyncEngine.visemeForChar('e'))
        assertEquals(LisaViseme.OO, LisaLipSyncEngine.visemeForChar('o'))
        assertEquals(LisaViseme.MM, LisaLipSyncEngine.visemeForChar('m'))
        assertEquals(LisaViseme.KK, LisaLipSyncEngine.visemeForChar('k'))
    }

    @Test
    fun mouthStaysClosedWhenNotSpeaking() {
        val silent = LisaLipSyncSource(text = "नमस्ते दोस्तों", isSpeaking = false)
        val frame = LisaLipSyncEngine.frameAt(silent, elapsedMs = 250L)
        assertEquals(LisaLipSyncFrame.Closed, frame)
        assertEquals(0f, frame.mouthOpen, 0f)
        assertEquals(LisaViseme.REST, frame.viseme)

        val blank = LisaLipSyncSource(text = "   ", isSpeaking = true)
        assertEquals(0f, LisaLipSyncEngine.frameAt(blank, elapsedMs = 120L).mouthOpen, 0f)
    }

    @Test
    fun hindiOpenVowelOpensMouthWide() {
        val speaking = LisaLipSyncSource(text = "आआआ", isSpeaking = true, speechRate = 1f)
        val frame = LisaLipSyncEngine.frameAt(speaking, elapsedMs = 10L)
        assertEquals(LisaViseme.AA, frame.viseme)
        assertTrue("AA vowel should open the mouth > 0.5, was ${frame.mouthOpen}", frame.mouthOpen > 0.5f)
        assertTrue(frame.jawDrop > 0.3f)
        assertTrue(frame.progress > 0f)
    }

    @Test
    fun roundedAndWideVowelsShapeLipsDifferently() {
        val oo = LisaLipSyncEngine.frameAt(LisaLipSyncSource(text = "ओ", isSpeaking = true), 0L)
        val ee = LisaLipSyncEngine.frameAt(LisaLipSyncSource(text = "ई", isSpeaking = true), 0L)
        assertTrue("OO should be rounded", oo.mouthRound > 0.9f)
        assertTrue("OO should be narrow", oo.mouthWide < 0.2f)
        assertTrue("EE should be wide", ee.mouthWide > 0.9f)
        assertTrue("EE should not be rounded", ee.mouthRound < 0.1f)
    }

    @Test
    fun ttsRangeCallbacksDriveTheActivePhoneme() {
        val source = LisaLipSyncSource(
            text = "कमल",
            rangeStart = 1,
            rangeEnd = 2,
            hasRange = true,
            isSpeaking = true,
            rangeAtMs = 0L,
        )
        val frame = LisaLipSyncEngine.frameAt(source, elapsedMs = 30L)
        assertEquals(LisaViseme.MM, frame.viseme)
        assertEquals(2f / 3f, frame.progress, 0.001f)
    }

    @Test
    fun fasterSpeechRateAdvancesProgressQuicker() {
        val text = "आआआआआआ"
        val normal = LisaLipSyncEngine.frameAt(
            LisaLipSyncSource(text = text, isSpeaking = true, speechRate = 1f),
            elapsedMs = 300L,
        )
        val fast = LisaLipSyncEngine.frameAt(
            LisaLipSyncSource(text = text, isSpeaking = true, speechRate = 1.5f),
            elapsedMs = 300L,
        )
        assertTrue("faster TTS should progress further", fast.progress > normal.progress)
    }

    @Test
    fun speakingElapsedBeyondTextEndStaysOnLastViseme() {
        val source = LisaLipSyncSource(text = "क", isSpeaking = true)
        val frame = LisaLipSyncEngine.frameAt(source, elapsedMs = 5000L)
        assertEquals(LisaViseme.KK, frame.viseme)
        assertEquals(1f, frame.progress, 0f)
        assertTrue(frame.mouthOpen >= 0f)
    }

    // ---------------------------------------------------------------------
    // Emotion engine
    // ---------------------------------------------------------------------

    @Test
    fun expressionsAreDetectedFromConversationText() {
        assertEquals(LisaAvatarExpression.GREETING, LisaAvatarEmotionEngine.detectExpression("Namaste Lisa!"))
        assertEquals(LisaAvatarExpression.LAUGH, LisaAvatarEmotionEngine.detectExpression("Hahaha kya joke tha"))
        assertEquals(LisaAvatarExpression.GOODBYE, LisaAvatarEmotionEngine.detectExpression("Goodbye dost"))
        assertEquals(LisaAvatarExpression.SAD, LisaAvatarEmotionEngine.detectExpression("Mujhe sad feel ho raha hai"))
        assertEquals(LisaAvatarExpression.SURPRISED, LisaAvatarEmotionEngine.detectExpression("Wow, kya baat hai!"))
        assertEquals(LisaAvatarExpression.MUSIC, LisaAvatarEmotionEngine.detectExpression("Music bajao"))
        assertEquals(LisaAvatarExpression.HAPPY, LisaAvatarEmotionEngine.detectExpression("Bahut khush hoon"))
        assertEquals(LisaAvatarExpression.THINK, LisaAvatarEmotionEngine.detectExpression("Hmm socho zara"))
        assertEquals(LisaAvatarExpression.NEUTRAL, LisaAvatarEmotionEngine.detectExpression(""))
    }

    @Test
    fun expressionWeightsMatchEmotion() {
        val sad = LisaAvatarEmotionEngine.stateFor(LisaAvatarExpression.SAD)
        assertTrue(sad.mouthSmile < 0f)
        assertTrue(sad.headDown > 0.2f)
        assertTrue(sad.bodyEnergy < 0.3f)

        val surprised = LisaAvatarEmotionEngine.stateFor(LisaAvatarExpression.SURPRISED)
        assertTrue(surprised.browRaise > 0.5f)
        assertTrue(surprised.eyeWide > 0.5f)
        assertTrue(surprised.mouthRound > 0.5f)

        val laugh = LisaAvatarEmotionEngine.stateFor(LisaAvatarExpression.LAUGH)
        assertTrue(laugh.mouthSmile > 0.8f)
        assertTrue(laugh.eyeSquint > 0.4f)
        assertNotEquals("", laugh.label)
    }

    @Test
    fun resolvePrioritisesMotionThenVoiceStateThenConversation() {
        val neutral = LisaAvatarEmotionState()
        val listening = LisaAvatarEmotionEngine.resolve(
            userInput = "kuch bolo",
            assistantReply = "",
            isListening = true,
            isSpeaking = false,
            isThinking = false,
            hasPendingConfirmation = false,
            activeMotion = LisaMotionMode.LISTENING,
        )
        assertEquals(LisaAvatarExpression.LISTENING, listening.expression)

        val confirm = LisaAvatarEmotionEngine.resolve(
            userInput = "delete karo",
            assistantReply = "",
            isListening = false,
            isSpeaking = false,
            isThinking = false,
            hasPendingConfirmation = true,
            activeMotion = LisaMotionMode.IDLE,
        )
        assertEquals(LisaAvatarExpression.SURPRISED, confirm.expression)

        val bye = LisaAvatarEmotionEngine.resolve(
            userInput = "bye",
            assistantReply = "Bye! Phir milte hain",
            isListening = false,
            isSpeaking = true,
            isThinking = false,
            hasPendingConfirmation = false,
            activeMotion = LisaMotionMode.WAVE,
        )
        assertEquals(LisaAvatarExpression.GOODBYE, bye.expression)

        val hello = LisaAvatarEmotionEngine.resolve(
            userInput = "hello Lisa",
            assistantReply = "Hello!",
            isListening = false,
            isSpeaking = false,
            isThinking = false,
            hasPendingConfirmation = false,
            activeMotion = LisaMotionMode.WAVE,
        )
        assertEquals(LisaAvatarExpression.GREETING, hello.expression)

        val dance = LisaAvatarEmotionEngine.resolve(
            userInput = "dance karo",
            assistantReply = "",
            isListening = false,
            isSpeaking = false,
            isThinking = false,
            hasPendingConfirmation = false,
            activeMotion = LisaMotionMode.DANCE,
        )
        assertEquals(LisaAvatarExpression.MUSIC, dance.expression)

        // Sitting does not force an expression; the reply decides.
        val seatedGreeting = LisaAvatarEmotionEngine.resolve(
            userInput = "baith jao",
            assistantReply = "Namaste! Main aa gayi.",
            isListening = false,
            isSpeaking = true,
            isThinking = false,
            hasPendingConfirmation = false,
            activeMotion = LisaMotionMode.SIT,
        )
        assertEquals(LisaAvatarExpression.GREETING, seatedGreeting.expression)
        assertEquals(LisaAvatarExpression.NEUTRAL, neutral.expression)
    }

    @Test
    fun voiceStyleIsEmotionAware() {
        assertTrue(LisaAvatarEmotionEngine.voiceStyle(LisaAvatarExpression.SAD).pitchScale < 1f)
        assertTrue(LisaAvatarEmotionEngine.voiceStyle(LisaAvatarExpression.HAPPY).pitchScale > 1f)
        assertTrue(LisaAvatarEmotionEngine.voiceStyle(LisaAvatarExpression.LAUGH).rateScale > 1f)
        assertEquals(1f, LisaAvatarEmotionEngine.voiceStyle(LisaAvatarExpression.NEUTRAL).rateScale, 0f)
    }

    // ---------------------------------------------------------------------
    // Motion router: all voice commands + one-shot auto return
    // ---------------------------------------------------------------------

    @Test
    fun everyConversationAnimationCommandResolves() {
        val cases = mapOf(
            "Lisa, dance karo" to LisaMotionMode.DANCE,
            "ghoom kar dikhao" to LisaMotionMode.ROTATE_360,
            "mere paas aao" to LisaMotionMode.WALK_FORWARD,
            "peeche jao" to LisaMotionMode.WALK_BACKWARD,
            "left chalo" to LisaMotionMode.WALK_LEFT,
            "right chalo" to LisaMotionMode.WALK_RIGHT,
            "haath hilao" to LisaMotionMode.WAVE,
            "bye" to LisaMotionMode.WAVE,
            "Namaste karo" to LisaMotionMode.NAMASTE,
            "smile karo" to LisaMotionMode.SMILE,
            "laugh" to LisaMotionMode.LAUGH,
            "socho zara" to LisaMotionMode.THINK,
            "samjhao" to LisaMotionMode.EXPLAIN,
            "baith jao" to LisaMotionMode.SIT,
            "khade ho jao" to LisaMotionMode.STAND,
            "idhar udhar dekho" to LisaMotionMode.LOOK_AROUND,
            "idhar dekho" to LisaMotionMode.LOOK_AT_USER,
            "happy" to LisaMotionMode.HAPPY,
            "sad" to LisaMotionMode.SAD,
            "surprised" to LisaMotionMode.SURPRISED,
            "turn right" to LisaMotionMode.TURN_RIGHT,
        )
        cases.forEach { (input, expected) ->
            val resolved = LisaMotionRouter.resolveCommand(input, LisaMotionState(), false, false)
            assertEquals("Command '$input'", expected, resolved.mode)
        }
        val state = LisaMotionRouter.resolveCommand("stop dance", LisaMotionState(), false, false)
        assertEquals(LisaMotionCommand.STOP, state.lastCommand)
        assertFalse(state.danceEnabled)
    }

    @Test
    fun actionSurvivesVoiceStateChangesUntilItCompletes() {
        val waving = LisaMotionRouter.resolveCommand("haath hilao", LisaMotionState(), false, false)
        assertEquals(LisaMotionMode.WAVE, waving.mode)

        // TTS starting must not cancel the wave animation.
        val whileSpeaking = LisaMotionRouter.resolveCommand("", waving, false, true)
        assertEquals(LisaMotionMode.WAVE, whileSpeaking.mode)

        // Once the one-shot finishes, the avatar returns to the live voice mode.
        val finished = LisaMotionRouter.completeAction(whileSpeaking, isListening = false, isSpeaking = true)
        assertEquals(LisaMotionMode.SPEAKING, finished.mode)
        assertEquals(0f, finished.yawDegrees, 0f)

        val idle = LisaMotionRouter.completeAction(whileSpeaking, isListening = false, isSpeaking = false)
        assertEquals(LisaMotionMode.IDLE, idle.mode)
    }

    @Test
    fun sitStaysUntilStandAndStandReturnsToIdle() {
        val sitting = LisaMotionRouter.resolveCommand("baith jao", LisaMotionState(), false, false)
        assertEquals(LisaMotionMode.SIT, sitting.mode)
        assertTrue(sitting.seated)

        val stillSittingVoice = LisaMotionRouter.resolveCommand("", sitting, true, false)
        assertEquals(LisaMotionMode.SIT, stillSittingVoice.mode)
        assertTrue(stillSittingVoice.seated)
        assertEquals(LisaMotionMode.SIT, LisaMotionRouter.completeAction(stillSittingVoice, false, false).mode)

        val standing = LisaMotionRouter.resolveCommand("khade ho jao", sitting, false, false)
        assertEquals(LisaMotionMode.STAND, standing.mode)
        assertFalse(standing.seated)
        val afterStand = LisaMotionRouter.completeAction(standing, false, true)
        assertEquals(LisaMotionMode.SPEAKING, afterStand.mode)
        assertFalse(afterStand.seated)
    }

    @Test
    fun danceContinuesWhileVoiceChangesAndStopsOnCommand() {
        val dancing = LisaMotionRouter.resolveCommand("lisa dance karo", LisaMotionState(), false, false)
        assertTrue(dancing.danceEnabled)
        val whileSpeaking = LisaMotionRouter.resolveCommand("", dancing, false, true)
        assertEquals(LisaMotionMode.DANCE, whileSpeaking.mode)
        assertTrue(whileSpeaking.danceEnabled)
        // completeAction must never stop an ongoing dance.
        assertEquals(LisaMotionMode.DANCE, LisaMotionRouter.completeAction(whileSpeaking, false, false).mode)

        val stopped = LisaMotionRouter.resolveCommand("stop", whileSpeaking, false, true)
        assertFalse(stopped.danceEnabled)
        assertEquals(LisaMotionMode.SPEAKING, stopped.mode)
    }

    @Test
    fun oneShotDurationsExistForEveryTransientAction() {
        val transient = listOf(
            LisaMotionMode.WAVE,
            LisaMotionMode.NAMASTE,
            LisaMotionMode.WALK_FORWARD,
            LisaMotionMode.WALK_BACKWARD,
            LisaMotionMode.WALK_LEFT,
            LisaMotionMode.WALK_RIGHT,
            LisaMotionMode.TURN_LEFT,
            LisaMotionMode.TURN_RIGHT,
            LisaMotionMode.ROTATE_360,
            LisaMotionMode.SMILE,
            LisaMotionMode.LAUGH,
            LisaMotionMode.THINK,
            LisaMotionMode.EXPLAIN,
            LisaMotionMode.STAND,
            LisaMotionMode.LOOK_AROUND,
            LisaMotionMode.LOOK_AT_USER,
            LisaMotionMode.HAPPY,
            LisaMotionMode.SAD,
            LisaMotionMode.SURPRISED,
            LisaMotionMode.NOD,
        )
        transient.forEach { mode ->
            assertTrue("$mode must be one-shot", LisaMotionRouter.isOneShot(mode))
            assertTrue("$mode must expose a duration", LisaMotionRouter.durationMs(mode) > 0L)
        }
        assertFalse(LisaMotionRouter.isOneShot(LisaMotionMode.DANCE))
        assertFalse(LisaMotionRouter.isOneShot(LisaMotionMode.SIT))
        assertFalse(LisaMotionRouter.isOneShot(LisaMotionMode.IDLE))
    }

    @Test
    fun waveReplyAdaptsToGoodbye() {
        assertEquals("Bye! Phir milte hain 👋", LisaMotionRouter.replyFor(LisaMotionCommand.WAVE, "bye"))
        assertEquals(LisaMotionCommand.WAVE.reply, LisaMotionRouter.replyFor(LisaMotionCommand.WAVE, "hello"))
        assertTrue(LisaMotionRouter.isDirectCommand("Lisa, dance karo"))
        assertFalse(LisaMotionRouter.isDirectCommand("mujhe kal ki lambi kahani sunao"))
    }

    // ---------------------------------------------------------------------
    // Animation rig (pose math, IK, blink, walking, sitting)
    // ---------------------------------------------------------------------

    private fun pose(
        mode: LisaMotionMode,
        elapsedMs: Long = 1000L,
        actionElapsedMs: Long = 0L,
        seated: Boolean = false,
        emotion: LisaAvatarEmotionState = LisaAvatarEmotionEngine.stateFor(LisaAvatarExpression.NEUTRAL),
        lipSync: LisaLipSyncFrame = LisaLipSyncFrame.Closed,
    ): LisaAvatarPose = LisaAvatarRig.compute(
        mode = mode,
        seated = seated,
        elapsedMs = elapsedMs,
        actionElapsedMs = actionElapsedMs,
        energy = 0.5f,
        emotion = emotion,
        lipSync = lipSync,
    )

    @Test
    fun blinkScheduleIsDoubleBlinkAndMostlyOpen() {
        assertEquals(0f, LisaAvatarRig.blinkAt(1000L), 0f)
        assertTrue(LisaAvatarRig.blinkAt(4035L) > 0.9f)
        assertTrue(LisaAvatarRig.blinkAt(4220L) > 0.3f)
        assertEquals(0f, LisaAvatarRig.blinkAt(5500L), 0f)
    }

    @Test
    fun rigIsDeterministicForSameFrame() {
        val a = pose(LisaMotionMode.SPEAKING, elapsedMs = 1500L, actionElapsedMs = 200L)
        val b = pose(LisaMotionMode.SPEAKING, elapsedMs = 1500L, actionElapsedMs = 200L)
        assertEquals(a, b)
    }

    @Test
    fun armsReachTargetsAndRespectArmLengths() {
        val shoulder = LisaPoint(36.2f, 57.6f)
        val target = LisaPoint(50f, 70f)
        val left = LisaAvatarRig.solveArm(shoulder, target, outwardSign = -1f)
        val right = LisaAvatarRig.solveArm(shoulder, target, outwardSign = 1f)
        assertEquals(target.x, left.hand.x, 0.01f)
        assertEquals(target.y, left.hand.y, 0.01f)
        assertEquals(LisaAvatarRig.UPPER_ARM_LEN, hypot(left.elbow.x - shoulder.x, left.elbow.y - shoulder.y), 0.05f)
        assertEquals(LisaAvatarRig.FOREARM_LEN, hypot(left.hand.x - left.elbow.x, left.hand.y - left.elbow.y), 0.05f)
        // Outward sign picks a different (mirrored) elbow solution.
        assertTrue(left.elbow.x < right.elbow.x)

        // Unreachable target is clamped to the maximum arm reach instead of snapping.
        val far = LisaAvatarRig.solveArm(shoulder, LisaPoint(140f, 10f), outwardSign = 1f)
        val reach = hypot(far.hand.x - shoulder.x, far.hand.y - shoulder.y)
        assertTrue(reach <= LisaAvatarRig.UPPER_ARM_LEN + LisaAvatarRig.FOREARM_LEN)
        assertTrue(reach > 25f)
    }

    @Test
    fun waveLiftsHandNearTheHeadAndNamasteJoinsBothHands() {
        val waveDuration = LisaMotionRouter.durationMs(LisaMotionMode.WAVE)
        val wave = pose(LisaMotionMode.WAVE, elapsedMs = 500L, actionElapsedMs = waveDuration / 2)
        val idle = pose(LisaMotionMode.IDLE, elapsedMs = 500L)
        assertTrue("wave hand should be raised", wave.rightArm.handY < 55f)
        assertTrue("idle hand stays down", idle.rightArm.handY > 80f)

        val namasteDuration = LisaMotionRouter.durationMs(LisaMotionMode.NAMASTE)
        val namaste = pose(LisaMotionMode.NAMASTE, elapsedMs = 500L, actionElapsedMs = namasteDuration / 2)
        assertEquals(47.5f, namaste.leftArm.handX, 0.01f)
        assertEquals(52.5f, namaste.rightArm.handX, 0.01f)
        assertEquals(63f, namaste.leftArm.handY, 0.01f)
    }

    @Test
    fun rotate360SweepsYawThroughBackToFront() {
        val duration = LisaMotionRouter.durationMs(LisaMotionMode.ROTATE_360)
        val start = pose(LisaMotionMode.ROTATE_360, actionElapsedMs = 0L)
        val mid = pose(LisaMotionMode.ROTATE_360, actionElapsedMs = duration / 2)
        val end = pose(LisaMotionMode.ROTATE_360, actionElapsedMs = duration)
        assertEquals(0f, start.yawDegrees, 0.01f)
        assertEquals(180f, mid.yawDegrees, 1f)
        assertEquals(360f, end.yawDegrees, 0.01f)
    }

    @Test
    fun walkCommandsMoveInTheRightDirection() {
        val dur = LisaMotionRouter.durationMs(LisaMotionMode.WALK_LEFT)
        val left = pose(LisaMotionMode.WALK_LEFT, actionElapsedMs = dur / 2)
        val right = pose(LisaMotionMode.WALK_RIGHT, actionElapsedMs = dur / 2)
        assertTrue(left.offsetX < -20f)
        assertTrue(right.offsetX > 20f)
        assertTrue(left.yawDegrees < 0f)
        assertTrue(abs(left.legStride) > 0f)

        val forward = pose(
            LisaMotionMode.WALK_FORWARD,
            actionElapsedMs = LisaMotionRouter.durationMs(LisaMotionMode.WALK_FORWARD) / 2,
        )
        assertTrue("walking forward should scale the figure up", forward.scale > 1.0f)
    }

    @Test
    fun danceAndEmotionDriveBodyMotion() {
        val energy = LisaAvatarEmotionEngine.stateFor(LisaAvatarExpression.MUSIC)
        val dance = pose(LisaMotionMode.DANCE, elapsedMs = 300L, actionElapsedMs = 300L, emotion = energy)
        assertTrue(abs(dance.offsetX) > 2f)
        assertTrue(abs(dance.skirtSway) > 0.2f)
        assertEquals(LisaAvatarExpression.MUSIC, dance.emotion.expression)

        val happy = pose(
            LisaMotionMode.IDLE,
            elapsedMs = 500L,
            emotion = LisaAvatarEmotionEngine.stateFor(LisaAvatarExpression.HAPPY),
        )
        val sad = pose(
            LisaMotionMode.IDLE,
            elapsedMs = 500L,
            emotion = LisaAvatarEmotionEngine.stateFor(LisaAvatarExpression.SAD),
        )
        assertTrue(happy.headTiltDeg > sad.headTiltDeg)
        assertEquals(0f, happy.lipSync.mouthOpen, 0f)
    }

    @Test
    fun sitAndStandControlSeatedOffset() {
        val sitting = pose(LisaMotionMode.SIT, seated = true)
        assertEquals(1f, sitting.sitAmount, 0.001f)
        assertEquals(43f, sitting.leftArm.handX, 0.01f)

        val halfStand = pose(
            LisaMotionMode.STAND,
            actionElapsedMs = LisaMotionRouter.durationMs(LisaMotionMode.STAND) / 2,
            seated = false,
        )
        assertEquals(0.5f, halfStand.sitAmount, 0.01f)
        val standing = pose(
            LisaMotionMode.STAND,
            actionElapsedMs = LisaMotionRouter.durationMs(LisaMotionMode.STAND),
        )
        assertEquals(0f, standing.sitAmount, 0.001f)
    }

    @Test
    fun lipSyncFrameFlowsIntoPoseOnlyWhenSpeaking() {
        val speakingSource = LisaLipSyncSource(text = "आआआ", isSpeaking = true)
        val speakingFrame = LisaLipSyncEngine.frameAt(speakingSource, elapsedMs = 10L)
        val speakingPose = pose(LisaMotionMode.SPEAKING, lipSync = speakingFrame)
        assertTrue(speakingPose.lipSync.mouthOpen > 0.5f)

        val silentPose = pose(LisaMotionMode.IDLE, lipSync = LisaLipSyncFrame.Closed)
        assertEquals(0f, silentPose.lipSync.mouthOpen, 0f)
        assertEquals(LisaViseme.REST, silentPose.lipSync.viseme)
    }

    @Test
    fun lookAroundAndThinkingUseHeadAndGaze() {
        val durLook = LisaMotionRouter.durationMs(LisaMotionMode.LOOK_AROUND)
        val quarter = pose(LisaMotionMode.LOOK_AROUND, actionElapsedMs = durLook / 4)
        assertTrue(abs(quarter.gazeX) > 0.3f)
        assertTrue(abs(quarter.headYaw) > 0.2f)

        val durThink = LisaMotionRouter.durationMs(LisaMotionMode.THINK)
        val think = pose(
            LisaMotionMode.THINK,
            actionElapsedMs = durThink / 2,
            emotion = LisaAvatarEmotionEngine.stateFor(LisaAvatarExpression.THINK),
        )
        assertTrue("thinking hand should lift toward the chin", think.rightArm.handY < 60f)
        assertTrue("thinking gaze should move off-centre", think.gazeX < -0.2f)
    }
}
