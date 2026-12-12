package com.example.librarysync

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
 * GOG gives us less than Steam does: no playtime, no last played, no achievements. These tests
 * pin the mapping so the card never claims data GOG never sent.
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
        val game = with(GogRepository) { product().toGame(emptySet()) }
        assertEquals("gog-1207658924", game.id)
        assertEquals("Cyberpunk 2077", game.title)
        assertEquals(listOf(GamePlatform.GOG), game.platforms)
        assertEquals("https://images-2.gog.com/abc123", game.coverUrl)
        assertEquals(listOf("Role-playing"), game.genres)
    }

    @Test
    fun playtimeAndLastPlayedAreMarkedUnknown() {
        val game = with(GogRepository) { product().toGame(emptySet()) }
        assertFalse(game.playtimeKnown)
        assertEquals("\u2014", game.formattedPlaytime)
        assertEquals("Not tracked by GOG", game.lastPlayedLabel)
        assertEquals(0, game.totalAchievementsCount)
    }

    @Test
    fun favoritesSurviveASync() {
        val game = with(GogRepository) { product().toGame(setOf("gog-1207658924")) }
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
            with(GogRepository) { fromHorizontal.toGame(emptySet()) }.coverUrl,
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
}
