package com.istd.smsforwarder.auto

import java.util.Locale

/**
 * Pure text helpers (JVM-testable) for matching WhatsApp UI labels.
 * WhatsApp wraps names in invisible bidi/format characters (U+200E, U+200F,
 * U+202A..U+202E, U+2066..U+2069, U+FEFF...) and may use non-breaking spaces,
 * so labels are normalised before comparison.
 */
object TextMatch {

    fun normalize(s: CharSequence?): String {
        if (s == null) return ""
        val sb = StringBuilder(s.length)
        for (ch in s) {
            when {
                Character.getType(ch) == Character.FORMAT.toInt() -> Unit // invisible format chars
                Character.isWhitespace(ch) || ch == ' ' || ch == ' ' -> sb.append(' ')
                else -> sb.append(ch)
            }
        }
        return sb.toString().trim().replace(Regex(" +"), " ").lowercase(Locale.ROOT)
    }

    /**
     * True when [label] names the chat [target]: exact after normalisation, or the
     * label starts with the name followed by a separator (e.g. content descriptions
     * like "Group name, 3 unread messages").
     */
    fun isChatLabel(label: CharSequence?, target: String): Boolean {
        val l = normalize(label)
        val t = normalize(target)
        if (t.isEmpty() || l.isEmpty()) return false
        if (l == t) return true
        if (l.startsWith(t) && l.length > t.length) {
            val next = l[t.length]
            return next == ',' || next == '،' || next == ' ' && l.getOrNull(t.length + 1) in listOf('(', '-', '•')
        }
        return false
    }

    private val SEND_WORDS = listOf("send", "إرسال", "ارسال")
    private val VOICE_WORDS = listOf("voice", "audio", "record", "mic", "صوت", "صوتية", "تسجيل", "ميكروفون")

    /**
     * True only for a real Send button label: it must say "Send"/"إرسال" and must not
     * mention voice/recording (the voice-note microphone shares the same screen spot).
     */
    fun isSendLabel(label: CharSequence?): Boolean =
        containsAny(label, SEND_WORDS) && !containsAny(label, VOICE_WORDS)

    /** True when [label] contains any of [words] (normalised, case-insensitive). */
    fun containsAny(label: CharSequence?, words: List<String>): Boolean {
        val l = normalize(label)
        return l.isNotEmpty() && words.any { l.contains(normalize(it)) }
    }
}
