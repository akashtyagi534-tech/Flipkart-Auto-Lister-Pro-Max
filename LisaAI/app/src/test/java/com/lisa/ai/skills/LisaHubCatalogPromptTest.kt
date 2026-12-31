package com.lisa.ai.skills

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LisaHubCatalogPromptTest {

    private val skills = listOf(
        "offline-call-control",
        "hinglish-companion",
        "study-mode",
        "call-secretary",
        "chatgpt-image-gen",
        "daily-briefing",
        "music-dj",
        "phone-care",
        "photo-share",
        "study-focus",
        "whatsapp-pro",
        "currency_converter",
        "email_writing_pro",
        "excel_dashboard",
        "excel_live_edit",
        "internet_speed_check",
        "interview_prep_coach",
        "password_generator",
        "pdf_maker",
        "research_planner",
        "system_health_report",
        "video_story_studio",
    ).map { LisaHubCatalogEntry(id = it, name = it.replace("_", " ")) }

    private val plugins = listOf(
        "pack-call-guard",
        "pack-hinglish-voice",
        "pack-study-mentor",
        "dice_and_coin",
        "unit_converter",
        "password_generator",
        "text_toolkit",
        "emi_calculator",
        "dad_joke",
    ).map { LisaHubCatalogEntry(id = it, name = it.replace("_", " ")) }

    @Test
    fun `catalog query detects english and hindi skill questions`() {
        assertTrue(LisaHubCatalogPrompt.isCatalogQuery("कौन-कौन सी skill है"))
        assertTrue(LisaHubCatalogPrompt.isCatalogQuery("skills list dikhao"))
        assertTrue(LisaHubCatalogPrompt.isCatalogQuery("marketplace me kaun se plugins hain?"))
        assertTrue(LisaHubCatalogPrompt.isCatalogQuery("Lisa kya kya kar sakti hai"))
        assertFalse(LisaHubCatalogPrompt.isCatalogQuery("aaj mausam kaisa hai"))
        assertFalse(LisaHubCatalogPrompt.isCatalogQuery("   "))
    }

    @Test
    fun `context injects all 22 skill ids and 9 plugin ids without truncation`() {
        val context = LisaHubCatalogPrompt.buildContext(
            skills = skills,
            plugins = plugins,
            userInput = "कौन-कौन सी skill है",
        )

        assertTrue(context.contains("Skills Hub (22):"))
        assertTrue(context.contains("Plugin Market (9):"))
        skills.forEach { skill ->
            assertTrue("missing skill ${skill.id}", context.contains(skill.id))
        }
        plugins.forEach { plugin ->
            assertTrue("missing plugin ${plugin.id}", context.contains("${plugin.id} ("))
        }
        assertTrue("context should not be truncated", !context.endsWith("…"))
    }

    @Test
    fun `context is empty for unrelated queries or empty catalog`() {
        assertTrue(
            LisaHubCatalogPrompt.buildContext(
                skills = skills,
                plugins = plugins,
                userInput = "aaj mausam kaisa hai",
            ).isEmpty(),
        )
        assertTrue(
            LisaHubCatalogPrompt.buildContext(
                skills = emptyList(),
                plugins = emptyList(),
                userInput = "skills list",
            ).isEmpty(),
        )
    }
}
