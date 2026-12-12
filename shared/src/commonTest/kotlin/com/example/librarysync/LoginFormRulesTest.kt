package com.example.librarysync

import com.example.librarysync.ui.canSubmitCredentials
import com.example.librarysync.ui.canSubmitTwoFactorCode
import com.example.librarysync.ui.twoFactorCodeDigits
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The sign-in buttons on the Ubisoft and GOG sheets are only useful if they actually light up.
 * These hold the rule still so an empty field and a dead button never look the same again.
 */
class LoginFormRulesTest {

    @Test
    fun signInNeedsBothFields() {
        assertFalse(canSubmitCredentials("", ""))
        assertFalse(canSubmitCredentials("me@example.com", ""))
        assertFalse(canSubmitCredentials("", "hunter2"))
        assertFalse(canSubmitCredentials("   ", "   "))
        assertTrue(canSubmitCredentials("me@example.com", "hunter2"))
    }

    @Test
    fun twoFactorCodeNeedsFourDigits() {
        assertFalse(canSubmitTwoFactorCode(""))
        assertFalse(canSubmitTwoFactorCode("12"))
        assertFalse(canSubmitTwoFactorCode("   "))
        assertTrue(canSubmitTwoFactorCode("1234"))
        assertTrue(canSubmitTwoFactorCode("123456"))
    }

    @Test
    fun pastedCodesKeepOnlyDigits() {
        assertEquals("123456", twoFactorCodeDigits("123 456"))
        assertEquals("123456", twoFactorCodeDigits("123-456"))
        assertEquals("", twoFactorCodeDigits("abc"))
    }
}
