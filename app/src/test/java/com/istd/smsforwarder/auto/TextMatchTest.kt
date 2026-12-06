package com.istd.smsforwarder.auto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TextMatchTest {

    @Test
    fun removesInvisibleBidiCharactersAndExtraSpaces() {
        assertEquals("مجموعة الضريبة", TextMatch.normalize("‏مجموعة  الضريبة‎ "))
        assertEquals("istd team", TextMatch.normalize("⁨ISTD  Team⁩"))
    }

    @Test
    fun matchesGroupNameDespiteHiddenCharacters() {
        assertTrue(TextMatch.isChatLabel("‫مجموعة الضريبة‬", "مجموعة الضريبة"))
        assertTrue(TextMatch.isChatLabel("مجموعة الضريبة", " مجموعة  الضريبة "))
        assertTrue(TextMatch.isChatLabel("ISTD Team", "istd team"))
    }

    @Test
    fun matchesContentDescriptionsThatStartWithTheName() {
        assertTrue(TextMatch.isChatLabel("مجموعة الضريبة، 3 رسائل غير مقروءة", "مجموعة الضريبة"))
        assertTrue(TextMatch.isChatLabel("ISTD Team, 2 unread messages", "ISTD Team"))
    }

    @Test
    fun doesNotMatchOtherChats() {
        assertFalse(TextMatch.isChatLabel("مجموعة الضريبة 2", "مجموعة الضريبة"))
        assertFalse(TextMatch.isChatLabel("الضريبة", "مجموعة الضريبة"))
        assertFalse(TextMatch.isChatLabel("ISTD Teams", "ISTD Team"))
        assertFalse(TextMatch.isChatLabel("", "ISTD"))
        assertFalse(TextMatch.isChatLabel("ISTD", ""))
    }

    @Test
    fun sendLabelNeverMatchesTheVoiceNoteMicrophone() {
        assertTrue(TextMatch.isSendLabel("‏إرسال"))
        assertTrue(TextMatch.isSendLabel("Send"))
        assertFalse(TextMatch.isSendLabel("رسالة صوتية"))
        assertFalse(TextMatch.isSendLabel("Voice message"))
        assertFalse(TextMatch.isSendLabel("إرسال رسالة صوتية"))
        assertFalse(TextMatch.isSendLabel("Send voice message"))
        assertFalse(TextMatch.isSendLabel("تسجيل"))
        assertFalse(TextMatch.isSendLabel(null))
        assertFalse(TextMatch.isSendLabel("‏إرسال إلى…".replace("إرسال", "بحث")))
    }

    @Test
    fun containsAnyFindsSendAndSearchLabels() {
        assertTrue(TextMatch.containsAny("إرسال", listOf("Send", "إرسال")))
        assertTrue(TextMatch.containsAny("Send message", listOf("send")))
        assertTrue(TextMatch.containsAny("‏بحث", listOf("بحث")))
        assertFalse(TextMatch.containsAny("Attach", listOf("send", "إرسال")))
    }
}
