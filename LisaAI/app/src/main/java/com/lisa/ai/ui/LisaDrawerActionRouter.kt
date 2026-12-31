package com.lisa.ai.ui

import android.content.Context
import android.content.Intent
import android.net.Uri

sealed interface LisaDrawerOutcome {
    data class Prompt(val text: String) : LisaDrawerOutcome
    data class Notice(val message: String) : LisaDrawerOutcome
    data class IntentLaunch(val intent: Intent) : LisaDrawerOutcome
    data object Handled : LisaDrawerOutcome
}

object LisaDrawerActionRouter {

    private val searchUrlFor: Map<LisaDrawerAction, String> = mapOf(
        LisaDrawerAction.MERI_PHOTOS to "https://www.google.com/search?q=photo+gallery+organizer+ideas",
        LisaDrawerAction.BROWSER to "https://www.google.com",
    )

    fun handleSecondaryAction(
        context: Context,
        action: LisaDrawerAction,
    ): LisaDrawerOutcome = when (action) {
        LisaDrawerAction.WEBSITE_CODING -> LisaDrawerOutcome.Prompt(
            "Mujhe short Kotlin/Compose ya Python helper likhne me madad karo.",
        )
        LisaDrawerAction.TERMINAL -> LisaDrawerOutcome.Prompt(
            "Terminal-style commands samjhao aur ek safe adb step batao.",
        )
        LisaDrawerAction.GAMES -> LisaDrawerOutcome.Prompt(
            "Ek quick 2-minute word ya chess puzzle shuru karo — Games with Lisa.",
        )
        LisaDrawerAction.STUDY_MODE -> LisaDrawerOutcome.Prompt(
            "Study Mode chalu karo: aaj ka 25-minute focus plan banao.",
        )
        LisaDrawerAction.MARKETS -> LisaDrawerOutcome.Prompt(
            "Markets ka quick summary do aur ek simple watchlist banao.",
        )
        LisaDrawerAction.DOCUMENTS -> LisaDrawerOutcome.Prompt(
            "Mere documents summarise karo aur ek PDF checklist banao.",
        )
        LisaDrawerAction.PERSONA -> LisaDrawerOutcome.Notice(
            "Persona sheet khuli hai — apni voice aur style chuno.",
        )
        LisaDrawerAction.PC_PHONE -> {
            val opened = runCatching {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/akashtyagi534-tech"))
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                true
            }.getOrDefault(false)
            if (opened) {
                LisaDrawerOutcome.Handled
            } else {
                LisaDrawerOutcome.Notice("PC ⇄ Phone page open nahi ho saka.")
            }
        }
        in searchUrlFor -> LisaDrawerOutcome.IntentLaunch(
            Intent(Intent.ACTION_VIEW, Uri.parse(searchUrlFor.getValue(action)))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        else -> LisaDrawerOutcome.Notice("${action.label} default flow se chalega.")
    }

    fun executeOutcome(
        context: Context,
        outcome: LisaDrawerOutcome,
    ): LisaDrawerOutcome {
        if (outcome is LisaDrawerOutcome.IntentLaunch) {
            return runCatching {
                context.startActivity(outcome.intent)
                LisaDrawerOutcome.Handled
            }.getOrElse {
                LisaDrawerOutcome.Notice("App open nahi ho saka.")
            }
        }
        return outcome
    }
}
