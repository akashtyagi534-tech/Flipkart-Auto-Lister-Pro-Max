package com.lisa.ai.offline

sealed interface OfflineCommandResult {
    data class Handled(val reply: String) : OfflineCommandResult
    data object PassToAi : OfflineCommandResult
}

class OfflineCommandRouter(
    private val callController: LisaCallController
) {
    fun handle(rawText: String): OfflineCommandResult {
        val text = rawText.trim().lowercase()
        if (text.isEmpty()) return OfflineCommandResult.PassToAi

        return when {
            isAnswerCall(text) -> {
                val ok = callController.answerCall()
                OfflineCommandResult.Handled(
                    if (ok) "Theek hai, call pick kar rahi hoon."
                    else "Call pick karne ke liye permission ya active ringing call nahi mili."
                )
            }

            isEndCall(text) -> {
                val ok = callController.endCall()
                OfflineCommandResult.Handled(
                    if (ok) "Call cut kar diya."
                    else "Abhi koi active call nahi mili ya permission missing hai."
                )
            }

            else -> OfflineCommandResult.PassToAi
        }
    }

    private fun isAnswerCall(t: String): Boolean {
        return t.contains("call pick") ||
            t.contains("call utha") ||
            t.contains("phone utha") ||
            t.contains("answer call") ||
            t.contains("receive call")
    }

    private fun isEndCall(t: String): Boolean {
        return t.contains("call cut") ||
            t.contains("call kaat") ||
            t.contains("phone kaat") ||
            t.contains("end call") ||
            t.contains("hang up") ||
            t.contains("disconnect call")
    }
}
