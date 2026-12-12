package com.example.librarysync

import com.example.librarysync.data.EaRepository
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The art probe is a throwaway query: its failure must cost art and nothing else, and its answer
 * must be readable both when EA names a field and when EA refuses to.
 */
class EaArtProbeTest {

    @Test
    fun introspectionFieldsAreRead() {
        val body = """{"data":{"__type":{"fields":[{"name":"id"},{"name":"name"},{"name":"tileImage"}]}}}"""
        assertEquals(listOf("id", "name", "tileImage"), EaRepository.parseTypeFields(body))
        assertTrue(EaRepository.parseTypeFields("{}").isEmpty())
        assertTrue(EaRepository.parseTypeFields("not json").isEmpty())
    }

    @Test
    fun easRefusalIsKeptVerbatim() {
        val body = """{"errors":[{"message":"Cannot query field \"image\" on type \"GameProduct\"."}],"data":null}"""
        assertEquals(
            "EA said: Cannot query field \"image\" on type \"GameProduct\".",
            EaRepository.extractGraphqlError(body),
        )
        assertNull(EaRepository.extractGraphqlError("{}"))
    }

    @Test
    fun theArtQueryAsksForTheFieldItWasGiven() {
        val query = EaRepository.artQuery("tileImage")
        assertTrue(query.contains("product{id name gameSlug tileImage}"))
        assertTrue(query.contains("ownedGameProducts"))
    }

    @Test
    fun artIsReadPerSlugWhateverShapeItArrivesIn() {
        val body = """
            {"data":{"me":{"ownedGameProducts":{"items":[
              {"id":"1","product":{"id":"1","name":"A","gameSlug":"apex-legends","tileImage":"https://drop-assets.ea.com/a.jpg"}},
              {"id":"2","product":{"id":"2","name":"B","gameSlug":"a-way-out","tileImage":{"path":"//cdn.example/b.jpg"}}}
            ]}}}}
        """.trimIndent()
        val art = EaRepository.parseArt(body, "tileImage")
        assertEquals("https://drop-assets.ea.com/a.jpg", art["apex-legends"])
        assertEquals("https://cdn.example/b.jpg", art["a-way-out"])
    }

    @Test
    fun artValuesAreNormalisedOrDropped() {
        assertEquals("https://x/y.jpg", EaRepository.artValueToUrl(
            kotlinx.serialization.json.JsonPrimitive("https://x/y.jpg"),
        ))
        assertEquals("https://x/y.jpg", EaRepository.artValueToUrl(
            kotlinx.serialization.json.JsonPrimitive("//x/y.jpg"),
        ))
        assertNull(EaRepository.artValueToUrl(kotlinx.serialization.json.JsonPrimitive("not a url")))
        assertNull(EaRepository.artValueToUrl(null))
    }
}

/** The EA identity row carries the player's avatar; the card shows it like Steam's. */
class EaAvatarTest {

    @Test
    fun theAvatarPathIsReadFromTheIdentityQuery() {
        val body = """
            {"data":{"me":{"player":{"pd":1006728660154,"psd":"abc","displayName":"BIRDY_S141",
              "avatar":{"large":{"path":"https://drop-assets.ea.com/avatars/birdy.png"}}}}}}
        """.trimIndent()
        val player = EaRepository.parsePlayer(body)
        assertEquals("BIRDY_S141", player?.displayName)
        assertEquals("https://drop-assets.ea.com/avatars/birdy.png", player?.avatarUrl)
    }

    @Test
    fun aPlayerWithoutAnAvatarStillParses() {
        val body = """{"data":{"me":{"player":{"pd":1,"psd":"a","displayName":"X"}}}}"""
        val player = EaRepository.parsePlayer(body)
        assertEquals("X", player?.displayName)
        kotlin.test.assertNull(player?.avatarUrl)
    }
}

/** EA's validation error names the field and suggests the right one; that hint is the answer. */
class EaGraphqlErrorTest {

    @Test
    fun theWholeErrorIsKeptNotJustTheTopLine() {
        val body = """
            {"errors":[{"message":"Graphql validation error","locations":[{"line":1,"column":7}],
              "extensions":{"code":"VALIDATION_ERROR"}},
              {"message":"Cannot query field \"image\" on type \"GameProduct\". Did you mean \"tileImage\"?",
              "locations":[{"line":1,"column":120}],"extensions":{"code":"GRAPHQL_VALIDATION_FAILED"}}]}
        """.trimIndent()
        val text = EaRepository.extractGraphqlError(body)
        kotlin.test.assertNotNull(text)
        assertTrue(text!!.contains("Graphql validation error"))
        assertTrue(text.contains("(line 1, column 7)"))
        assertTrue(text.contains("[VALIDATION_ERROR]"))
        assertTrue(text.contains("Did you mean"))
    }

    @Test
    fun theSuggestedFieldIsPulledOut() {
        val error = "EA said: Cannot query field \"image\" on type \"GameProduct\". Did you mean \"tileImage\" or \"heroImage\"?"
        assertEquals(listOf("tileImage", "heroImage"), EaRepository.suggestedFields(error))
        assertTrue(EaRepository.suggestedFields("no hint here").isEmpty())
    }
}
