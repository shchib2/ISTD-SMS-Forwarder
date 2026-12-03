package com.istd.smsforwarder.sms

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SmsLogicTest {

    @Test
    fun acceptsIstdInAnyCaseWithSurroundingSpaces() {
        assertTrue(SmsFilter.isTargetSender("ISTD"))
        assertTrue(SmsFilter.isTargetSender("istd"))
        assertTrue(SmsFilter.isTargetSender("Istd"))
        assertTrue(SmsFilter.isTargetSender("  ISTD  "))
        assertTrue(SmsFilter.isTargetSender("\tistd\n"))
    }

    @Test
    fun rejectsOtherSenders() {
        assertFalse(SmsFilter.isTargetSender(null))
        assertFalse(SmsFilter.isTargetSender(""))
        assertFalse(SmsFilter.isTargetSender("ISTD-JO"))
        assertFalse(SmsFilter.isTargetSender("IS TD"))
        assertFalse(SmsFilter.isTargetSender("ISTDX"))
        assertFalse(SmsFilter.isTargetSender("+962790000000"))
        assertFalse(SmsFilter.isTargetSender("Bank"))
    }

    @Test
    fun joinsMultipartSegmentsWithoutChangingText() {
        val p1 = "الرقم الضريبي 12345 تم استلام الإقرار بنجاح، "
        val p2 = "يرجى الاحتفاظ بهذه الرسالة. Ref: A-77  "
        val p3 = "\nشكراً"
        val parts = listOf(
            RawSmsPart("ISTD", p1, 1000L),
            RawSmsPart("ISTD", p2, 1000L),
            RawSmsPart("ISTD", p3, 1000L)
        )
        val result = SmsAssembler.assemble(parts)
        assertEquals(1, result.size)
        assertEquals(p1 + p2 + p3, result[0].body)
        assertEquals("ISTD", result[0].sender)
        assertEquals(1000L, result[0].sentAt)
    }

    @Test
    fun keepsMessagesFromDifferentSendersSeparate() {
        val parts = listOf(
            RawSmsPart("Bank", "a", 1L),
            RawSmsPart(" istd ", "b", 2L),
            RawSmsPart("Bank", "c", 1L)
        )
        val result = SmsAssembler.assemble(parts)
        assertEquals(2, result.size)
        assertEquals("ac", result.first { it.sender == "Bank" }.body)
        val istd = result.filter { SmsFilter.isTargetSender(it.sender) }
        assertEquals(1, istd.size)
        assertEquals(" istd ", istd[0].sender) // original sender preserved
        assertEquals("b", istd[0].body)
    }

    @Test
    fun nullBodyPartBecomesEmptyNotNullText() {
        val result = SmsAssembler.assemble(listOf(RawSmsPart("ISTD", null, 5L), RawSmsPart("ISTD", "x", 5L)))
        assertEquals("x", result[0].body)
    }

    @Test
    fun dedupKeyIsStableAndDistinguishesMessages() {
        val a = AssembledSms("ISTD", "hello", 10L)
        assertEquals(SmsAssembler.dedupKey(a), SmsAssembler.dedupKey(a.copy()))
        assertEquals(SmsAssembler.dedupKey(a), SmsAssembler.dedupKey(a.copy(sender = " istd ")))
        assertNotEquals(SmsAssembler.dedupKey(a), SmsAssembler.dedupKey(a.copy(body = "hello!")))
        assertNotEquals(SmsAssembler.dedupKey(a), SmsAssembler.dedupKey(a.copy(sentAt = 11L)))
        assertEquals(64, SmsAssembler.dedupKey(a).length)
    }
}
