package com.lisa.ai.ui

import android.content.Context
import android.content.Intent
import android.net.Uri

sealed interface LisaDrawerOutcome {
    data class Handled(val message: String) : LisaDrawerOutcome
    data class Failed(val message: String) : LisaDrawerOutcome
}

object LisaDrawerActionRouter {

    fun openGitHubRepo(context: Context): LisaDrawerOutcome = openUrl(
        context = context,
        url = "https://github.com/akashtyagi534-tech/Flipkart-Auto-Lister-Pro-Max",
        successMessage = "Repo browser me khol diya.",
        failureMessage = "Browser open nahi ho saka.",
    )

    fun openUrl(
        context: Context,
        url: String,
        successMessage: String,
        failureMessage: String = "Browser open nahi ho saka.",
    ): LisaDrawerOutcome {
        val opened = runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        }.getOrDefault(false)

        return if (opened) {
            LisaDrawerOutcome.Handled(successMessage)
        } else {
            LisaDrawerOutcome.Failed(failureMessage)
        }
    }
}
