package com.lisa.ai.motion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LisaMotionRouterTest {
    @Test
    fun danceAndStopCommandsWork() {
        val start = LisaMotionState()
        val dancing = LisaMotionRouter.resolveCommand("lisa dance karo", start, false, false)
        assertTrue(dancing.danceEnabled)
        assertEquals(LisaMotionMode.DANCE, dancing.mode)

        val stopped = LisaMotionRouter.resolveCommand("stop dance", dancing, false, false)
        assertFalse(stopped.danceEnabled)
        assertEquals(LisaMotionMode.IDLE, stopped.mode)
    }

    @Test
    fun turnCommandsSetYaw() {
        val left = LisaMotionRouter.resolveCommand("turn left", LisaMotionState(), false, false)
        assertEquals(LisaMotionMode.TURN_LEFT, left.mode)
        assertTrue(left.yawDegrees < 0f)
    }
}
