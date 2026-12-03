package com.istd.smsforwarder.sms

import java.security.MessageDigest
import java.util.Locale

/**
 * Pure Kotlin logic (no Android dependencies) so it can be unit-tested on the JVM.
 */

/** One PDU part as delivered by the system. */
data class RawSmsPart(
    val sender: String?,
    val body: String?,
    val timestampMillis: Long
)

/** A complete message after joining all its multipart segments. */
data class AssembledSms(
    val sender: String,
    val body: String,
    val sentAt: Long
)

object SmsFilter {
    private const val TARGET = "istd"

    /**
     * True only when the sender is "ISTD" / "istd" (any letter case),
     * ignoring surrounding whitespace. Everything else is rejected.
     */
    fun isTargetSender(sender: String?): Boolean {
        if (sender == null) return false
        return sender.trim().lowercase(Locale.ROOT) == TARGET
    }
}

object SmsAssembler {

    /**
     * Joins multipart SMS segments. The system delivers all segments of one long
     * message in a single broadcast, already ordered. Segments are grouped by
     * sender (original order preserved) and concatenated without adding or
     * removing a single character.
     */
    fun assemble(parts: List<RawSmsPart>): List<AssembledSms> {
        val groups = LinkedHashMap<String, MutableList<RawSmsPart>>()
        for (part in parts) {
            groups.getOrPut(part.sender ?: "") { mutableListOf() }.add(part)
        }
        return groups.map { (sender, segs) ->
            AssembledSms(
                sender = sender,
                body = segs.joinToString(separator = "") { it.body.orEmpty() },
                sentAt = segs.first().timestampMillis
            )
        }
    }

    /**
     * Stable key used by the database UNIQUE index to block duplicates
     * (e.g. the same broadcast being delivered twice).
     */
    fun dedupKey(sms: AssembledSms): String {
        val raw = "${sms.sender.trim().lowercase(Locale.ROOT)}|${sms.sentAt}|${sms.body}"
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}
