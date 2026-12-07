package com.eskimo.auto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CodeExtractorTest {

    @Test
    fun codeNearHintWord_isPreferred() {
        assertEquals(
            "482913",
            CodeExtractor.extractCode("Your verification code is 482913. It expires in 10 minutes."),
        )
    }

    @Test
    fun codeWithOtherNumbers_picksHintedOne() {
        assertEquals(
            "739201",
            CodeExtractor.extractCode(
                "You have 500MB free data. Your verification code is 739201. Offer ends 2026-12-31.",
            ),
        )
    }

    @Test
    fun fourDigitOtp_isFound() {
        assertEquals("1234", CodeExtractor.extractCode("Your OTP is 1234"))
    }

    @Test
    fun fiveDigitCode_isFound() {
        assertEquals("58392", CodeExtractor.extractCode("Code: 58392"))
    }

    @Test
    fun noCode_returnsNull() {
        assertNull(CodeExtractor.extractCode("Hello, welcome to Eskimo! Enjoy 500MB free."))
        assertNull(CodeExtractor.extractCode(""))
        assertNull(CodeExtractor.extractCode(null))
    }

    @Test
    fun plainSixDigitNumber_fallsBackToLongestRun() {
        assertEquals("987654", CodeExtractor.extractCode("Your number is 987654"))
    }
}
