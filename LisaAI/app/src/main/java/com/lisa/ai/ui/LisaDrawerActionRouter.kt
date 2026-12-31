package com.lisa.ai.ui

import android.content.Context
import android.content.Intent
import android.net.Uri

sealed interface LisaDrawerOutcome {
    data class Prompt(val text: String) : LisaDrawerOutcome
    data class Notice(val message: String) : LisaDrawerOutcome
    data object Handled : LisaDrawerOutcome
}

object LisaDrawerActionRouter {

    fun handleSecondaryAction(
        context: Context,
        action: LisaDrawerAction,
    ): LisaDrawerOutcome = when (action) {
        LisaDrawerAction.CODING -> LisaDrawerOutcome.Prompt(
            "Mujhe short Kotlin/Compose ya Python helper likhne me madad karo.",
        )
        LisaDrawerAction.GAMES -> LisaDrawerOutcome.Prompt(
            "Ek quick 2-minute word ya chess puzzle shuru karo.",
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
                LisaDrawerOutcome.Notice("PC/Phone bridge browser open nahi ho saka.")
            }
        }
        else -> LisaDrawerOutcome.Notice("${action.label} default flow se chalega.")
    }
}
