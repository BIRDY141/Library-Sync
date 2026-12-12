package com.example.librarysync

import com.example.librarysync.data.EaTokenProbe
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The EA experiment lives or dies on what the browser view can read back, so the readers are
 * pinned here: the token in the address, the token in page storage, and the cookie names.
 */
class EaTokenProbeTest {

    @Test
    fun tokenIsReadFromTheFragmentEaRedirectsTo() {
        val url = "https://www.ea.com/nucleus:rest#access_token=ABC123&expires_in=3600&token_type=Bearer"
        assertEquals("ABC123", EaTokenProbe.tokenFromUrl(url))
    }

    @Test
    fun tokenIsReadFromAQueryStringToo() {
        assertEquals("XYZ", EaTokenProbe.tokenFromUrl("https://www.ea.com/landing?access_token=XYZ&a=1"))
    }

    @Test
    fun anAddressWithoutATokenIsNull() {
        assertNull(EaTokenProbe.tokenFromUrl("https://www.ea.com/login"))
        assertNull(EaTokenProbe.tokenFromUrl("https://www.ea.com/nucleus:rest#expires_in=60"))
        assertNull(EaTokenProbe.tokenFromUrl(""))
    }

    @Test
    fun storageKeepsOnlyValuesThatLookLikeTokens() {
        val json = """{"ea.token":"eyJhbGciOiJIUzI1NiJ9.body.sig","theme":"dark","blob":"{\"access_token\":\"Q1\"}"}"""
        val found = EaTokenProbe.tokensFromStorage(json)
        assertTrue(found.containsKey("ea.token"))
        assertTrue(found.containsKey("blob"))
        assertEquals(false, found.containsKey("theme"))
    }

    @Test
    fun emptyStorageIsEmpty() {
        assertTrue(EaTokenProbe.tokensFromStorage("").isEmpty())
        assertTrue(EaTokenProbe.tokensFromStorage("{}").isEmpty())
        assertTrue(EaTokenProbe.tokensFromStorage("not json").isEmpty())
    }

    @Test
    fun cookieNamesAreListedOnce() {
        val names = EaTokenProbe.cookieNames("remid=1; sid=2; remid=3; ;")
        assertEquals(listOf("remid", "sid"), names)
    }
}

/** The token request this app makes is EA's own: their client, their redirect, implicit flow. */
class EaAuthUrlTest {

    @Test
    fun theAuthUrlAsksForATokenInTheFragment() {
        val url = com.example.librarysync.data.EaTokenProbe.AUTH_URL
        assertTrue(url.startsWith("https://accounts.ea.com/connect/auth?"))
        assertTrue(url.contains("client_id=DX_DROP_JS_WEB_APP"))
        assertTrue(url.contains("response_type=token"))
        assertTrue(url.contains("prompt=none"))
        assertTrue(url.contains("redirect_uri=https%3A%2F%2Fwww.ea.com%2Fstatic-pages%2Fauth.html"))
    }

    @Test
    fun theTokenIsReadFromTheAddressEaRedirectsTo() {
        val landed = "https://www.ea.com/static-pages/auth.html#access_token=EA_TOKEN&expires_in=3600"
        assertEquals("EA_TOKEN", com.example.librarysync.data.EaTokenProbe.tokenFromUrl(landed))
    }

    @Test
    fun aSignedOutAnswerIsRecognised() {
        val refused = "https://www.ea.com/static-pages/auth.html#error_code=login_required&error=login_required&error_number=102100"
        assertTrue(com.example.librarysync.data.EaTokenProbe.loginRequired(refused))
        assertEquals(false, com.example.librarysync.data.EaTokenProbe.loginRequired(
            "https://www.ea.com/static-pages/auth.html#access_token=EA_TOKEN",
        ))
    }
}
