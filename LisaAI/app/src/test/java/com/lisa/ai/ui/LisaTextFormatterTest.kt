package com.lisa.ai.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class LisaTextFormatterTest {

    @Test
    fun `strips markdown wrappers and backticks`() {
        assertEquals(
            "Lisa ready hai",
            LisaTextFormatter.cleanBubbleText("**Lisa** ready `hai`"),
        )
        assertEquals(
            "Quick note",
            LisaTextFormatter.cleanBubbleText("__Quick__ note"),
        )
    }

    @Test
    fun `fixes gemiri typo to gemini`() {
        assertEquals(
            "Gemini API key chahiye",
            LisaTextFormatter.cleanBubbleText("Gemiri API key chahiye"),
        )
        assertEquals(
            "gemini key",
            LisaTextFormatter.cleanBubbleText("gemini key"),
        )
    }
}
