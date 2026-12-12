package com.example.librarysync

import com.example.librarysync.data.SteamArtLookup
import com.example.librarysync.data.SteamCandidate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Box art from Steam's store search, with a guard: a wrong match would put another game's art on
 * his card, which is worse than no art at all.
 */
class SteamArtLookupTest {

    @Test
    fun titlesNormalisePastTrademarkMarksAndPunctuation() {
        assertEquals("titanfall 2", SteamArtLookup.normaliseTitle("Titanfall® 2"))
        assertEquals("star wars jedi fallen order", SteamArtLookup.normaliseTitle("STAR WARS Jedi: Fallen Order™"))
        assertEquals("need for speed heat", SteamArtLookup.normaliseTitle("Need for Speed™ Heat"))
    }

    @Test
    fun editionWordsDoNotChangeWhichGameItIs() {
        assertEquals("mass effect", SteamArtLookup.coreTitle("Mass Effect™ Legendary Edition"))
        assertTrue(SteamArtLookup.isCloseMatch("Mass Effect Legendary Edition", "Mass Effect™ Legendary Edition"))
        assertTrue(SteamArtLookup.isCloseMatch("Battlefield 2042", "Battlefield™ 2042"))
        assertTrue(SteamArtLookup.isCloseMatch("A Way Out", "A Way Out"))
    }

    @Test
    fun aDifferentGameIsRefused() {
        // Same franchise, different game: must not take it.
        assertTrue(!SteamArtLookup.isCloseMatch("Titanfall 2", "Titanfall"))
        assertTrue(!SteamArtLookup.isCloseMatch("Battlefield 2042", "Battlefield V"))
        assertTrue(!SteamArtLookup.isCloseMatch("The Sims 4", "The Sims 3"))
    }

    @Test
    fun theSearchResultBecomesACapsuleUrlOnlyWhenTheNameMatches() {
        val body = """
            {"items":[{"id":1237970,"name":"Titanfall® 2","tiny_image":"https://x/t.jpg"},
                      {"id":999,"name":"Some Other Game","tiny_image":"https://x/o.jpg"}]}
        """.trimIndent()
        assertEquals(
            "https://cdn.cloudflare.steamstatic.com/steam/apps/1237970/header.jpg",
            SteamArtLookup.parseSearch(body, "Titanfall 2"),
        )
        assertNull(SteamArtLookup.parseSearch(body, "Titanfall 3"))
        assertNull(SteamArtLookup.parseSearch("{}", "Titanfall 2"))
    }

    @Test
    fun `a year in full and in short form is the same year`() {
        assertTrue(SteamArtLookup.isCloseMatch("Madden NFL 2022", "Madden NFL 22"))
        assertTrue(SteamArtLookup.isCloseMatch("Madden NFL 2022", "EA SPORTS™ Madden NFL 22"))
        assertTrue(!SteamArtLookup.isCloseMatch("Madden NFL 2022", "Madden NFL 23"))
    }

    @Test
    fun `a period is punctuation, not a different game`() {
        assertTrue(SteamArtLookup.isCloseMatch("Skate", "skate."))
        assertTrue(!SteamArtLookup.isCloseMatch("Skate", "Skate Story"))
        assertTrue(!SteamArtLookup.isCloseMatch("Skate", "Skate 3"))
    }

    @Test
    fun `an ambiguous title matches nothing rather than the first hit`() {
        val hits = listOf(
            SteamCandidate("2807960", "Battlefield™ 6"),
            SteamCandidate("1238840", "Battlefield™ 1"),
            SteamCandidate("1238810", "Battlefield™ V"),
            SteamCandidate("1517290", "Battlefield™ 2042"),
        )
        assertNull(SteamArtLookup.bestMatch("Battlefield", hits))
        // The slug says which Battlefield it is, so the same list resolves.
        assertEquals(
            "https://cdn.cloudflare.steamstatic.com/steam/apps/1238810/header.jpg",
            SteamArtLookup.bestMatch("Battlefield V", hits)?.url,
        )
    }

    @Test
    fun `the best scoring hit wins, not the first one`() {
        val hits = listOf(
            SteamCandidate("1", "Skate Story"),
            SteamCandidate("3354750", "skate."),
            SteamCandidate("861650", "Session: Skate Sim"),
        )
        assertEquals("3354750", SteamArtLookup.bestMatch("Skate", hits)?.appId)
    }

    @Test
    fun `the slug is a second search term only when it says something new`() {
        assertEquals(
            listOf("Battlefield"),
            SteamArtLookup.searchTerms("Battlefield", "battlefield"),
        )
        assertEquals(
            listOf("Battlefield", "battlefield 4"),
            SteamArtLookup.searchTerms("Battlefield", "battlefield-4"),
        )
        assertEquals(listOf("A Way Out"), SteamArtLookup.searchTerms("A Way Out", null))
    }

    @Test
    fun `community search answers a plain array`() {
        val body = """[{"appid":3354750,"name":"skate.","logo":"x"},{"appid":1,"name":"Skate Story"}]"""
        val hits = SteamArtLookup.parseCommunity(body)
        assertEquals(2, hits.size)
        assertEquals("skate.", hits.first().name)
        assertEquals("3354750", hits.first().appId)
        assertTrue(SteamArtLookup.parseCommunity("{}").isEmpty())
    }
}
