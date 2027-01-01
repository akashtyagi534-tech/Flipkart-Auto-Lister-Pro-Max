package com.lisa.ai.core

import java.security.MessageDigest
import java.util.Locale

/** Pure text helpers shared by screen matching, safety checks and the skills registry. */
object TextTools {

    private val ROLE_SUFFIXES = listOf(
        "button", "tab", "icon", "menu item",
        "बटन", "टैब", "आइकन"
    )

    private val SENSITIVE_WORDS = listOf(
        "send", "pay", "payment", "buy", "purchase", "checkout", "order", "transfer",
        "delete", "remove", "uninstall", "erase", "wipe", "reset", "format", "call",
        "dial", "submit", "publish", "tweet", "post", "reply", "confirm", "approve",
        "allow", "grant", "book", "subscribe",
        "भेजें", "डिलीट", "पेमेंट", "कॉल", "खरीदें",
        "हटाएं", "सबमिट", "पोस्ट"
    )

    private val SENSITIVE_FIELD_WORDS = listOf(
        "password", "passwd", "pin", "otp", "cvv", "cvc", "card number", "secret",
        "पासवर्ड", "पिन", "ओटीपी"
    )

    private val SECRET_KEY_REGEX = Regex(
        "(?i)(password|passwd|passcode|\\bpin\\b|otp|one[ _-]?time|cvv|cvc|api[ _-]?key|" +
            "access[ _-]?token|refresh[ _-]?token|bearer|secret|private[ _-]?key|seed phrase|" +
            "card[ _-]?number|account[ _-]?number|ifsc|upi[ _-]?pin|पासवर्ड|ओटीपी)"
    )

    private val SECRET_VALUE_PATTERN = Regex(
        "(?i)(AIza[0-9A-Za-z_\\-]{20,}|sk_car_[A-Za-z0-9_\\-]{12,}|sk-[A-Za-z0-9_\\-]{20,}|" +
            "gh[pousr]_[A-Za-z0-9]{20,}|xox[baprs]-[A-Za-z0-9\\-]{10,}|-----BEGIN [A-Z ]*PRIVATE KEY-----|\\b(?:\\d[ -]?){13,19}\\b)"
    )

    fun normalize(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        var s = raw.lowercase(Locale.ROOT)
            .replace('\u00A0', ' ')
            .replace(Regex("[\\u200B-\\u200D\\uFEFF]"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
        // strip common punctuation around labels
        s = s.trim(' ', '.', '.', ',', ':', ';', '!', '?', '"', '\'', '(', ')', '[', ']', '|', '-', '–')
        return s
    }

    fun stripRole(label: String): String {
        var s = normalize(label)
        for (suffix in ROLE_SUFFIXES) {
            if (s.endsWith(" $suffix")) s = s.removeSuffix(" $suffix").trim()
            if (s == suffix) return ""
        }
        return s
    }

    fun isSensitiveLabel(label: String?): Boolean {
        val n = normalize(label)
        if (n.isEmpty()) return false
        return SENSITIVE_WORDS.any { w ->
            val word = w.lowercase(Locale.ROOT)
            if (word.any { it.code > 127 }) n.contains(word)
            else Regex("(?<![a-z0-9])${Regex.escape(word)}(?![a-z0-9])").containsMatchIn(n)
        }
    }

    fun isSensitiveField(label: String?): Boolean {
        val n = normalize(label)
        if (n.isEmpty()) return false
        return SENSITIVE_FIELD_WORDS.any { n.contains(it) }
    }

    fun looksLikeSecret(key: String?, value: String?): Boolean {
        if (key.isNullOrBlank() && value.isNullOrBlank()) return false
        // Check key patterns
        if (key != null) {
            if (SECRET_KEY_REGEX.containsMatchIn(key)) return true
        }
        // Check value patterns
        if (value != null) {
            if (SECRET_VALUE_PATTERN.matches(value)) return true
        }
        return false
    }

    fun compareVersions(v1: String, v2: String): Int {
        val p1 = v1.split(".").map { i -> try { i.toInt() } catch (e: NumberFormatException) { 0 } }
        val p2 = v2.split(".").map { i -> try { i.toInt() } catch (e: NumberFormatException) { 0 } }
        val len = maxOf(p1.size, p2.size)
        for (i in 0 until len) {
            val a = if (i < p1.size) p1[i] else 0
            val b = if (i < p2.size) p2[i] else 0
            when {
                a > b -> return 1
                a < b -> return -1
            }
        }
        return 0
    }
}
