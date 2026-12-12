package com.example.librarysync

import com.example.librarysync.data.GogGameStats
import com.example.librarysync.data.GogProductDto
import com.example.librarysync.data.GogRepository
import com.example.librarysync.data.GogWorksOnDto
import com.example.librarysync.domain.model.GamePlatform
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * GOG reports less than Steam does. These tests pin the mapping so a card never claims data GOG
 * never sent, and so the figures it does send (playtime, its own achievement percentage) land on
 * the row with the right shape.
 */
class GogLibraryMappingTest {

    private fun product(
        id: Long = 1207658924,
        title: String = "Cyberpunk 2077",
        image: String = "//images-2.gog.com/abc123",
        category: String? = "Role-playing",
        isMovie: Boolean = false,
    ) = GogProductDto(
        id = id,
        title = title,
        image = image,
        url = "/game/cyberpunk_2077",
        category = category,
        isMovie = isMovie,
        worksOn = GogWorksOnDto(windows = true),
    )

    @Test
    fun productBecomesAGogGameWithItsOwnId() {
        val game = with(GogRepository) { product().toGame(emptySet(), null, 0L) }
        assertEquals("gog-1207658924", game.id)
        assertEquals("Cyberpunk 2077", game.title)
        assertEquals(listOf(GamePlatform.GOG), game.platforms)
        assertEquals("https://images-2.gog.com/abc123", game.coverUrl)
        assertEquals(listOf("Role-playing"), game.genres)
    }

    @Test
    fun aGameWithNoProfileFiguresClaimsNone() {
        val game = with(GogRepository) { product().toGame(emptySet(), null, 0L) }
        assertFalse(game.playtimeKnown)
        assertEquals("\u2014", game.formattedPlaytime)
        assertEquals("", game.lastPlayedLabel)
        assertEquals(0, game.totalAchievementsCount)
        assertNull(game.achievementPercentOverride)
        assertFalse(game.hasAchievementFigure)
    }

    @Test
    fun profileFiguresLandAsPlaytimeAndGogsOwnPercentage() {
        val stats = GogGameStats(
            playtimeMinutes = 331,
            achievementsPercent = 20,
            lastSessionEpochSeconds = 1_713_581_521L,
            achievementSupport = true,
        )
        val now = 1_713_581_521L + 30L * 86_400L
        val game = with(GogRepository) { product().toGame(emptySet(), stats, now) }
        assertTrue(game.playtimeKnown)
        assertEquals(331, game.playtimeMinutes)
        assertEquals("5.5h", game.formattedPlaytime)
        assertEquals("Last month", game.lastPlayedLabel)
        // A percentage is not a count: no counts are invented from it.
        assertEquals(0, game.totalAchievementsCount)
        assertEquals(20, game.achievementPercentOverride)
        assertTrue(game.hasAchievementPercentOnly)
        assertEquals(20, game.achievementPercentInt)
        assertEquals(0.2f, game.achievementProgress)
        // GOG publishes no "recent" window, so the sheet must not print a 0m recent figure.
        assertFalse(game.recentPlaytimeKnown)
    }

    @Test
    fun aPercentageIsDroppedWhenTheGameHasNoAchievementSupport() {
        val stats = GogGameStats(
            playtimeMinutes = 0,
            achievementsPercent = 0,
            lastSessionEpochSeconds = null,
            achievementSupport = false,
        )
        val game = with(GogRepository) { product().toGame(emptySet(), stats, 0L) }
        assertNull(game.achievementPercentOverride)
        assertFalse(game.hasAchievementFigure)
    }

    @Test
    fun favoritesSurviveASync() {
        val game = with(GogRepository) { product().toGame(setOf("gog-1207658924"), null, 0L) }
        assertTrue(game.isFavorite)
    }

    @Test
    fun aBareImageHashBecomesTheCardImageGogActuallyServes() {
        // GOG sends "//images-2.gog.com/<hash>", and that host does not serve the hash alone.
        // The working shape is images.gog-statics.com/<hash>_product_card_v2_mobile_slider_639.jpg
        val hash = "06ec2f91e7f4a4b372c947307da3a6814b1c190be3fc1f4535ed9c2049c13dae"
        assertEquals(
            "https://images.gog-statics.com/" + hash + "_product_card_v2_mobile_slider_639.jpg",
            GogRepository.coverUrlFor("//images-2.gog.com/" + hash),
        )
        assertEquals(
            "https://images.gog-statics.com/" + hash + "_product_card_v2_mobile_slider_639.jpg",
            GogRepository.coverUrlFor("https://images-2.gog.com/" + hash + "_product_card_v2_thumbnail_180.jpg"),
        )
    }

    @Test
    fun coverFallsBackToWhicheverImageFieldArrives() {
        val fromHorizontal = GogProductDto(
            id = 1,
            title = "Game",
            image = "",
            coverHorizontal = "//images-3.gog.com/abcdefabcdefabcdefabcdefabcdefab",
        )
        assertEquals(
            "https://images.gog-statics.com/abcdefabcdefabcdefabcdefabcdefab_product_card_v2_mobile_slider_639.jpg",
            with(GogRepository) { fromHorizontal.toGame(emptySet(), null, 0L) }.coverUrl,
        )
    }

    @Test
    fun coverUrlsAreNormalisedFromTheShapesGogSends() {
        assertEquals("https://images-2.gog.com/abc", GogRepository.coverUrlFor("//images-2.gog.com/abc"))
        assertEquals("https://images.gog.com/abc", GogRepository.coverUrlFor("/abc"))
        assertEquals("https://images.gog.com/abc", GogRepository.coverUrlFor("abc"))
        assertEquals("https://cdn.example.com/x.jpg", GogRepository.coverUrlFor("https://cdn.example.com/x.jpg"))
        assertNull(GogRepository.coverUrlFor("  "))
    }

    @Test
    fun profileUrlsUseTheUsernameAndTheSiteOwnPaths() {
        assertEquals(
            "https://www.gog.com/u/some.user/games/stats?sort=title&order=asc&page=2",
            GogRepository.buildProfileStatsUrl("some.user", 2),
        )
        assertEquals(
            "https://www.gog.com/u/some.user/game/1454587428",
            GogRepository.buildProfileGameUrl("some.user", 1454587428L),
        )
    }

    @Test
    fun isoSessionDatesBecomeEpochSeconds() {
        // 2024-04-20T02:52:01+00:00 is what GOG's profile page carries.
        assertEquals(1_713_581_521L, GogRepository.parseIsoEpochSeconds("2024-04-20T02:52:01+00:00"))
        assertEquals(1_713_581_521L, GogRepository.parseIsoEpochSeconds("2024-04-20T02:52:01Z"))
        // The same instant written with an offset.
        assertEquals(1_713_581_521L, GogRepository.parseIsoEpochSeconds("2024-04-20T04:52:01+02:00"))
        assertNull(GogRepository.parseIsoEpochSeconds(null))
        assertNull(GogRepository.parseIsoEpochSeconds(""))
        assertNull(GogRepository.parseIsoEpochSeconds("not a date"))
    }

    @Test
    fun epochSecondsBecomeTheUnlockDateTheSheetShows() {
        assertEquals("2024-04-20", GogRepository.formatEpochDate(1_713_581_521L))
        assertEquals("1970-01-01", GogRepository.formatEpochDate(0L))
        assertEquals("2024-02-29", GogRepository.formatEpochDate(1_709_164_800L))
    }

    @Test
    fun theEmbeddedAchievementBlockIsReadAsJson() {
        val html = """
            <html><script>
            window.profilesData.achievements = [{"achievement":{"id":"1","name":"Pros Only","description":"Did a thing","visible":true,"rarity":0.5,"imageUrlLocked":"https://img/l.png","imageUrlUnlocked":"https://img/u.png"},"stats":{"46989084696121522":{"isUnlocked":true,"unlockDate":1713581521}}},{"achievement":{"id":"2","name":"Secret","description":"Hidden thing","visible":false},"stats":{"46989084696121522":{"isUnlocked":false,"unlockDate":null}}}];
            window.profilesData.matchedGameStats = {"46989084696121522":{"achievementsPercentage":20,"playtime":331,"lastSession":"2024-04-20T02:52:01+00:00"}};
            </script></html>
        """.trimIndent()
        val page = GogRepository.parseAchievementsPage(html, "46989084696121522")
        assertEquals(2, page.achievements.size)
        val first = page.achievements[0]
        assertEquals("Pros Only", first.title)
        assertTrue(first.unlocked)
        assertEquals("2024-04-20", first.unlockedAtLabel)
        assertEquals("https://img/u.png", first.iconUrl)
        // A secret achievement that is still locked keeps its name hidden, as the site does.
        val second = page.achievements[1]
        assertEquals("Hidden achievement", second.title)
        assertFalse(second.unlocked)
        assertNull(second.unlockedAtLabel)
    }

    @Test
    fun aPageWithoutTheBlockSaysSoInsteadOfInventingRows() {
        val page = GogRepository.parseAchievementsPage("<html>nothing here</html>", "1")
        assertTrue(page.achievements.isEmpty())
        assertTrue(page.note.isNotBlank())
    }
}
