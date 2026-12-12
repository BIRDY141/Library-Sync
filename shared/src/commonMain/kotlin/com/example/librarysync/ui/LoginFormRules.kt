package com.example.librarysync.ui

/**
 * The rules behind the buttons on the sign-in sheets.
 *
 * They live outside the composables so a test can hold them still: a green compile once shipped a
 * button that stayed dead, and the difference between "the field is empty" and "the button is
 * broken" has to be checkable without a phone.
 */

/** Sign in stays disabled until both fields hold something real. */
fun canSubmitCredentials(email: String, password: String): Boolean =
    email.isNotBlank() && password.isNotBlank()

/** A two-step code shorter than four digits is a mis-tap, not a code. */
fun canSubmitTwoFactorCode(code: String): Boolean = code.trim().length >= 4

/** Codes arrive as digits; a pasted code can carry spaces or dashes. */
fun twoFactorCodeDigits(raw: String): String = raw.filter { it.isDigit() }
