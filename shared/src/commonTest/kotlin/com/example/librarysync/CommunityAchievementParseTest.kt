package com.example.librarysync

import com.example.librarysync.data.SteamRepository
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The achievements page embeds its React Query cache as an escaped JS string. These tests use
 * payloads in the shape Steam actually serves: an empty one for an anonymous fetch, and a
 * populated one for a signed-in fetch.
 */
class CommunityAchievementParseTest {

    private fun page(innerJson: String): String = """
        <html><script>window.__DATA__ = "{\"state\":{\"data\":$innerJson,\"status\":\"success\"},\"queryKey\":[\"achievements\",620,\"user_achievements\",\"76561197960435530\"]}"</script></html>
    """.trimIndent()

    @Test
    fun anonymousPayloadWithNoStateReturnsNull() {
        val html = page("""{"appid":620,"steamid":"76561197960435530","achievements":{},"groups":{},"schema_hash":0}""")
        assertNull(SteamRepository.parseCommunityUserAchievements(html, 620))
    }

    @Test
    fun objectShapeMapsApiNamesToUnlockedState() {
        val html = page(
            """{"appid":620,"steamid":"76561197960435530","achievements":{"ACH.SURVIVE_CONTAINER_RIDE":{"earned":true,"earned_time":1700000000},"ACH.WAKE_UP":{"earned":false}},"groups":{},"schema_hash":0}""",
        )
        val parsed = SteamRepository.parseCommunityUserAchievements(html, 620)
        assertEquals(true, parsed?.get("ACH.SURVIVE_CONTAINER_RIDE"))
        assertEquals(false, parsed?.get("ACH.WAKE_UP"))
    }

    @Test
    fun arrayShapeAndNumericTimestampsAlsoWork() {
        val html = page(
            """{"appid":620,"achievements":[{"apiname":"ACH.LASER","earned_time":0},{"apiname":"ACH.TRIPLE_LASER","earned_time":1712000000}],"groups":{}}""",
        )
        val parsed = SteamRepository.parseCommunityUserAchievements(html, 620)
        assertEquals(false, parsed?.get("ACH.LASER"))
        assertEquals(true, parsed?.get("ACH.TRIPLE_LASER"))
    }

    @Test
    fun pageWithoutTheQueryKeyIsIgnored() {
        assertNull(SteamRepository.parseCommunityUserAchievements("<html>nothing here</html>", 620))
        assertNull(SteamRepository.parseCommunityUserAchievements("", 620))
    }

    @Test
    fun realPageShapeKeyedByInternalKeyIsParsed() {
        // This is the shape the page actually embeds: a map keyed by internal_key, with
        // unlocked / unlock_time / progress fields inside.
        val html = page(
            """{"appid":620,"steamid":"76561197960435530","achievements":{"1":{"internal_key":1,"unlocked":true,"unlock_time":1700000000,"progress":0},"2":{"internal_key":2,"unlocked":false,"unlock_time":0,"progress":0}},"groups":{},"schema_hash":123456}""",
        )
        val parsed = SteamRepository.parseCommunityUserAchievements(html, 620)
        assertEquals(true, parsed?.get("1"))
        assertEquals(false, parsed?.get("2"))
    }

    @Test
    fun entriesKeyedByNameStillCarryTheirInternalKey() {
        val html = page(
            """{"appid":620,"achievements":{"ACH.LASER":{"internal_key":3,"unlocked":true,"unlock_time":1712000000}},"groups":{}}""",
        )
        val parsed = SteamRepository.parseCommunityUserAchievements(html, 620)
        assertEquals(true, parsed?.get("ACH.LASER"))
        assertEquals(true, parsed?.get("3"))
    }

    @Test
    fun payloadWithNoRecognisableStateIsIgnored() {
        // Entries that are there but carry no state we can read must not become "all locked".
        val html = page(
            """{"appid":620,"achievements":{"ACH.LASER":{"internal_key":3,"groupid":2},"ACH.WAKE_UP":{"internal_key":2}},"groups":{}}""",
        )
        assertNull(SteamRepository.parseCommunityUserAchievements(html, 620))
    }

    @Test
    fun normalizedKeysAreAlsoPresentSoSchemaNamesCanMatch() {
        val html = page(
            """{"appid":620,"achievements":{"ACH.SURVIVE_CONTAINER_RIDE":{"earned":true}},"groups":{}}""",
        )
        val parsed = SteamRepository.parseCommunityUserAchievements(html, 620)
        assertTrue(parsed != null)
        assertEquals(true, parsed["achsurvivecontainerride"])
    }
}
