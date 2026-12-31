package com.lisa.ai.skills

import android.app.Activity
import android.content.Context
import com.lisa.ai.automation.LisaCommandResult
import com.lisa.ai.automation.OfflineCommandRouter

class LisaSkillExecutor(
    private val context: Context,
    private val hostActivity: Activity? = null,
    private val onCallAction: ((Boolean) -> Boolean)? = null,
    private val onAccessibilityAction: ((String) -> Boolean)? = null,
    private val onScreenKeepAwakeChange: ((Boolean) -> Unit)? = null,
) {

    data class SkillExecutionResult(
        val handled: Boolean,
        val success: Boolean,
        val reply: String,
        val requiresConfirmation: Boolean = false,
        val confirmationKey: String? = null,
    )

    fun execute(
        skillId: String,
        userInput: String,
    ): SkillExecutionResult {
        val normalizedId = skillId.trim().lowercase()
        if (normalizedId !in SUPPORTED_LOCAL_SKILLS) {
            return SkillExecutionResult(
                handled = false,
                success = false,
                reply = "यह skill अभी LISA में उपलब्ध नहीं है।",
            )
        }

        return when (
            val result = OfflineCommandRouter.route(
                context = context,
                rawInput = userInput,
                hostActivity = hostActivity,
                onCallAction = onCallAction,
                onAccessibilityAction = onAccessibilityAction,
                onScreenKeepAwakeChange = onScreenKeepAwakeChange,
            )
        ) {
            is LisaCommandResult.Handled -> SkillExecutionResult(
                handled = true,
                success = result.success,
                reply = result.spokenReply,
            )

            is LisaCommandResult.NeedsConfirmation -> SkillExecutionResult(
                handled = true,
                success = false,
                reply = result.prompt,
                requiresConfirmation = true,
                confirmationKey = result.actionKey,
            )

            LisaCommandResult.NotHandled -> SkillExecutionResult(
                handled = false,
                success = false,
                reply = "",
            )
        }
    }

    fun executeConfirmed(actionKey: String): SkillExecutionResult {
        val result = OfflineCommandRouter.executeConfirmed(
            context = context,
            actionKey = actionKey,
        )
        return SkillExecutionResult(
            handled = true,
            success = result.success,
            reply = result.spokenReply,
        )
    }

    companion object {
        private val SUPPORTED_LOCAL_SKILLS = setOf(
            "offline-call-control",
            "lisa-device-control",
            "lisa-phone-automation",
        )
    }
}
