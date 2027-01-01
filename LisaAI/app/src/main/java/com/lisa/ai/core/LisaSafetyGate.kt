package com.lisa.ai.core

import com.lisa.ai.core.TextTools

/** Companion object for the approval gate. */
object LisaSafetyGateKt {

    /** Single-use approval gate for consequential phone actions (send, pay, delete, call...).
     * An approval is scoped to one tool + target summary and expires after [ttlMs].
     */
    data class PendingApproval(
        val id: String,
        val tool: String,
        val summary: String,
        val createdAtMs: Long,
        val expiresAtMs: Long,
        val argsJson: String = "{}"
    )

    /** Class that holds the gate state. */
    class LisaSafetyGate(
        private val ttlMs: Long = 60_000L,
    ) {
        private val pending = java.util.concurrent.atomic.AtomicReference<PendingApproval?>(null)

        fun classify(label: String?): RiskLevel =
            if (TextTools.isSensitiveLabel(label)) RiskLevel.SENSITIVE else RiskLevel.LOW

        fun requireApproval(tool: String, target: String, summary: String, argsJson: String = "{}"): PendingApproval {
            val id = java.util.UUID.randomUUID().toString()
            val approval = PendingApproval(
                id = id,
                tool = tool,
                summary = summary.ifBlank { target },
                createdAtMs = System.currentTimeMillis(),
                expiresAtMs = System.currentTimeMillis() + ttlMs,
                argsJson = argsJson
            )
            pending.set(approval)
            return approval
        }

        fun current(): PendingApproval? {
            val p = pending.get() ?: return null
            if (System.currentTimeMillis() > p.expiresAtMs) {
                pending.compareAndSet(p, null)
                return null
            }
            return p
        }

        fun cancel(): Boolean = pending.getAndSet(null) != null

        /** Consumes the pending approval when [approvalId] matches (or is null for "latest"). */
        fun consume(approvalId: String? = null): PendingApproval? {
            val p = pending.get() ?: return null
            if (approvalId != null && p.id != approvalId) return null
            if (System.currentTimeMillis() > p.expiresAtMs) {
                pending.compareAndSet(p, null)
                return null
            }
            return if (pending.compareAndSet(p, null)) p else null
        }

        fun isAffirmative(text: String): Boolean {
            val n = TextTools.normalize(text)
            return n in AFFIRMATIVE || n.startsWith("yes ") || n.startsWith("haan") || n == "हाँ" || n == "हां"
        }

        fun isNegative(text: String): Boolean {
            val n = TextTools.normalize(text)
            return n in NEGATIVE || n.startsWith("no ") || n.startsWith("nahi") || n == "नहीं"
        }

        companion object {
            private val AFFIRMATIVE = setOf(
                "yes", "y", "yeah", "yep", "ok", "okay", "sure", "confirm", "confirmed", "do it",
                "proceed", "go ahead", "haan", "han", "ha", "theek hai", "thik hai", "kar do",
                "हाँ", "हां", "ठीक है", "करो"
            )
            private val NEGATIVE = setOf(
                "no", "n", "nope", "cancel", "stop", "don't", "dont", "do not", "abort", "nahi",
                "nahin", "na", "mat karo", "रद्द", "नहीं", "मत करो"
            )
        }
    }
}

/** Risk level for actions. */
enum class RiskLevel { LOW, SENSITIVE }
