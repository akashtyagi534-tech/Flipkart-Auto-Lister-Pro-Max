package com.lisa.ai.voice

import android.content.Context
import android.content.ContextWrapper
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LisaWakeWordEngineTest {

    @After
    fun tearDown() {
        LisaWakeWordEngine.release()
    }

    @Test
    fun attachDetector_whenNotReady_returnsFalseAndDoesNotStart() {
        var started = false
        var triggered = false
        val detector = object : LisaWakeWordDetector {
            override val engineName: String = "mock-wake"
            override fun isReady(context: Context): Boolean = false
            override fun startListening(onWakeDetected: (keyword: String, confidence: Float) -> Unit) {
                started = true
            }
            override fun stopListening() = Unit
            override fun release() = Unit
        }

        val attached = LisaWakeWordEngine.attachDetector(
            context = stubContext(),
            detector = detector,
            onWakeTrigger = { triggered = true },
        )

        assertFalse(attached)
        assertFalse(started)
        assertFalse(triggered)
    }

    @Test
    fun attachDetector_whenConfidenceMeetsSensitivity_firesOnWakeTrigger() {
        var callback: ((String, Float) -> Unit)? = null
        var triggerCount = 0
        val detector = object : LisaWakeWordDetector {
            override val engineName: String = "mock-wake"
            override fun isReady(context: Context): Boolean = true
            override fun startListening(onWakeDetected: (keyword: String, confidence: Float) -> Unit) {
                callback = onWakeDetected
            }
            override fun stopListening() = Unit
            override fun release() = Unit
        }

        val attached = LisaWakeWordEngine.attachDetector(
            context = stubContext(),
            detector = detector,
            config = LisaWakeWordEngine.Config(sensitivity = 0.65f),
            onWakeTrigger = { triggerCount++ },
        )

        assertTrue(attached)
        callback?.invoke("Hey Lisa", 0.40f)
        assertEquals(0, triggerCount)

        callback?.invoke("Hey Lisa", 0.65f)
        assertEquals(1, triggerCount)

        callback?.invoke("Hey Lisa", 0.92f)
        assertEquals(2, triggerCount)
    }

    private fun stubContext(): Context {
        val unsafeField = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe")
        unsafeField.isAccessible = true
        val unsafe = unsafeField.get(null)
        val allocate = unsafe.javaClass.getMethod("allocateInstance", Class::class.java)
        return allocate.invoke(unsafe, ContextWrapper::class.java) as Context
    }
}
