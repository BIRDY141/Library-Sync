package com.example.librarysync

import com.example.librarysync.data.EaRepository
import com.example.librarysync.domain.model.Game
import com.example.librarysync.domain.model.GamePlatform
import com.example.librarysync.ui.components.cardFailureLine
import com.example.librarysync.ui.components.noAchievementsLabel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** EA playtime, EA cover art, and the card line that used to blame Steam for everything. */
class EaPlaytimeAndCopyTest {

    @Test
    fun playtimeIsReadPerSlugFromTheBatchedCall() {
        val body = """
            {"data":{"me":{"recentGames":{"items":[
              {"gameSlug":"apex-legends","lastSessionEndDate":"2026-12-12T09:00:00Z","totalPlayTimeSeconds":7320},
              {"gameSlug":"a-way-out","lastSessionEndDate":null,"totalPlayTimeSeconds":0}
            ]}}}}
        """.trimIndent()
        val playtime = EaRepository.parsePlaytime(body)
        assertEquals(122, playtime["apex-legends"]?.minutes)
        assertEquals(true, (playtime["apex-legends"]?.lastPlayedEpochSeconds ?: 0L) > 0L)
        assertEquals(0, playtime["a-way-out"]?.minutes)
        assertNull(playtime["a-way-out"]?.lastPlayedEpochSeconds)
    }

    @Test
    fun anIsoTimestampBecomesEpochSeconds() {
        // 2026-12-12T09:00:00Z
        assertEquals(1797066000L, EaRepository.epochSeconds("2026-12-12T09:00:00Z"))
        assertEquals(1582979696L, EaRepository.epochSeconds("2020-02-29T12:34:56Z"))
        assertEquals(0L, EaRepository.epochSeconds("1970-01-01T00:00:00Z"))
        assertNull(EaRepository.epochSeconds(""))
        assertNull(EaRepository.epochSeconds("not a date"))
    }

    @Test
    fun theCoverIsThePagesOwnOgImage() {
        val html = """<meta content="https://drop-assets.ea.com/images/x/Apex_16x9.jpg?im=AspectCrop=(16,9)" property="og:image" data-next-head=""/>"""
        assertEquals(
            "https://drop-assets.ea.com/images/x/Apex_16x9.jpg?im=AspectCrop=(16,9)",
            EaRepository.parseCoverUrl(html),
        )
        assertNull(EaRepository.parseCoverUrl("<html><head></head></html>"))
    }

    @Test
    fun aGameCarriesItsPlaytimeAndCover() {
        val row = com.example.librarysync.data.EaOwnedGame("1", "Apex Legends", "apex-legends", "ACTIVE")
        val game = row.toGame(
            existingFavorites = emptySet(),
            playtime = com.example.librarysync.data.EaPlaytime(122, 1797066000L),
            coverUrl = "https://drop-assets.ea.com/x.jpg",
        )
        assertEquals(122, game?.playtimeMinutes)
        assertEquals(true, game?.playtimeKnown)
        assertEquals("https://drop-assets.ea.com/x.jpg", game?.coverUrl)
        assertEquals("Played recently", game?.lastPlayedLabel)
    }

    @Test
    fun aGameWithoutPlaytimeSaysWhatWeHoldRatherThanBlamingEa() {
        val row = com.example.librarysync.data.EaOwnedGame("1", "A Way Out", "a-way-out", "ACTIVE")
        val game = row.toGame(existingFavorites = emptySet())
        assertEquals(false, game?.playtimeKnown)
        assertEquals("No recent play reported", game?.lastPlayedLabel)
    }

    @Test
    fun theNoAchievementsLineNamesTheService() {
        fun game(platform: GamePlatform) = Game(
            id = "x",
            title = "T",
            platforms = listOf(platform),
            playtimeMinutes = 0,
            lastPlayedLabel = "",
            lastPlayedEpochOrder = 0L,
        )
        assertEquals("No EA achievements", noAchievementsLabel(game(GamePlatform.EA)))
        assertEquals("No Steam achievements", noAchievementsLabel(game(GamePlatform.STEAM)))
        assertEquals("No Ubisoft achievements", noAchievementsLabel(game(GamePlatform.UBISOFT)))
        assertEquals("No GOG achievements", noAchievementsLabel(game(GamePlatform.GOG)))
        assertTrue(
            noAchievementsLabel(
                Game(
                    id = "y",
                    title = "T",
                    platforms = emptyList(),
                    playtimeMinutes = 0,
                    lastPlayedLabel = "",
                    lastPlayedEpochOrder = 0L,
                ),
            ).contains("reported"),
        )
    }
}

/** The card shows a name and a count; a raw HTTP line is debugging detail behind a tap. */
class CardCopyTest {

    @Test
    fun aSuccessfulSyncShowsNoExtraLine() {
        kotlin.test.assertNull(
            com.example.librarysync.ui.components.cardFailureLine(
                "owned games HTTP 200, items 20, first: A Way Out, games 20",
            ),
        )
        kotlin.test.assertNull(com.example.librarysync.ui.components.cardFailureLine(null))
    }

    @Test
    fun aFailedSyncShowsOneShortLine() {
        for (line in listOf(
            "entitlements HTTP 404, items 0",
            "EA library read failed: timeout",
            "EA's gateway answered HTTP 503",
            "EA's backend did not answer: timeout",
            "Your EA session has expired.",
        )) {
            val shown = com.example.librarysync.ui.components.cardFailureLine(line)
            kotlin.test.assertEquals(
                "Last sync did not finish. Tap the status to see why.",
                shown,
                "for: $line",
            )
        }
    }

    @Test
    fun `art notes never make a card say the sync failed`() {
        assertEquals(
            null,
            cardFailureLine("owned games HTTP 200, items 12; art: checking; first: Skate -> no match [404 image/jpeg]"),
        )
        assertEquals(
            null,
            cardFailureLine("HTTP 200, items 12; art: EA said: Graphql validation error"),
        )
        assertEquals(
            "Last sync did not finish. Tap the status to see why.",
            cardFailureLine("owned games HTTP 401, errors present"),
        )
    }
}

/** A test server or beta client is not a game to look art up for. */
class TestBuildTitleTest {
    @Test
    fun aTestServerIsNotAGameToLookUp() {
        assertTrue(com.example.librarysync.data.SteamArtLookup.looksLikeTestBuild("Tom Clancy's Rainbow Six® Siege - Test Server"))
        assertTrue(com.example.librarysync.data.SteamArtLookup.looksLikeTestBuild("Some Game Public Test"))
        assertTrue(!com.example.librarysync.data.SteamArtLookup.looksLikeTestBuild("Tom Clancy's Rainbow Six® Siege"))
        assertTrue(!com.example.librarysync.data.SteamArtLookup.looksLikeTestBuild("Assassin's Creed® Chronicles: China"))
    }
}

/** An Integer stat can carry its number in lastModified while value is absent or zero. */
class UbisoftStatNumberTest {
    @Test
    fun theNumberIsTakenFromWhicheverFieldCarriesIt() {
        val zeroValue = com.example.librarysync.data.UbiStat(
            name = "Achievements Unlocked",
            value = "0",
            fields = mapOf(
                "displayName" to "Achievements Unlocked",
                "format" to "Integer",
                "value" to "0",
                "lastModified" to "2",
            ),
        )
        assertEquals(2, zeroValue.number())
        val plain = com.example.librarysync.data.UbiStat(
            name = "Headshots",
            value = "17",
            fields = mapOf("displayName" to "Headshots", "value" to "17"),
        )
        assertEquals(17, plain.number())
        val none = com.example.librarysync.data.UbiStat(name = "x", value = "", fields = emptyMap())
        assertEquals(null, none.number())
    }
}
