package com.example.librarysync

import com.example.librarysync.data.gogSessionCookiePresent
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Done in the GOG browser view reads the cookies the page left behind. Anything non-empty used to
 * count as a session, so a Cloudflare or consent cookie made Done look like it did nothing.
 */
class GogSessionCookieTest {

    @Test
    fun sessionCookieIsAccepted() {
        assertTrue(gogSessionCookiePresent("gog-al=abc123; __cf_bm=xyz"))
        assertTrue(gogSessionCookiePresent("__cf_bm=xyz; gog-al=abc123"))
    }

    @Test
    fun otherCookiesAreNotASession() {
        assertFalse(gogSessionCookiePresent(""))
        assertFalse(gogSessionCookiePresent("__cf_bm=xyz; gog_consent=1"))
        assertFalse(gogSessionCookiePresent("gog-al="))
        assertFalse(gogSessionCookiePresent("notgog-al=abc123"))
    }
}
