package com.lisa.ai.core

import com.lisa.ai.core.TextTools

/** Central policy for actions whose target cannot be safely inferred or which may have side effects. */
object LisaActionSafetyPolicy {
    fun requiresApproval(name: String, args: Map<String, Any?>): Boolean = when (name) {
        // Coordinate and numbered taps are opaque: they may land on Send, Pay, Delete, etc.
        "tap_number", "tap_normalized" -> true
        "type_text" -> args["submit"] == true || args["submit"]?.toString() == "true"
        "tap_text" -> TextTools.isSensitiveLabel(args["target"]?.toString())
        else -> false
    }

    fun describe(name: String, args: Map<String, Any?>): String = when (name) {
        "tap_text" -> args["target"]?.toString()?.take(60).orEmpty()
        "tap_number" -> "tap numbered screen target ${args["number"] ?: "unknown"}"
        "tap_normalized" -> "tap screen coordinates (${args["x"] ?: "?"}, ${args["y"] ?: "?"})"
        "type_text" -> "type text and submit"
        else -> name
    }
}
