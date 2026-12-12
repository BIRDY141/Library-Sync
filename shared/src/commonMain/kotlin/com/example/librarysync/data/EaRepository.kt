package com.example.librarysync.data

import com.example.librarysync.domain.model.Game
import com.example.librarysync.domain.model.GamePlatform
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class EaSessionExpiredException :
    Exception("Your EA session has expired. Sign in to EA again to refresh the library.")

data class EaIdentity(
    val pid: String,
    val personaId: String,
    val eaId: String,
    val avatarUrl: String? = null,
)

/** The player row EA returns: identity plus the avatar it carries. */
data class EaPlayer(
    val pid: String,
    val personaId: String,
    val displayName: String,
    val avatarUrl: String?,
)

/**
 * Reads an EA account's library.
 *
 * The endpoints the old Origin integrations used are gone: api1.origin.com answers every path with
 * 404 and the words "Origin has shut down." What EA serves now is one GraphQL endpoint, the same
 * one the current open-source EA integration speaks to:
 *
 *  - https://service-aggregation-layer.juno.ea.com/graphql
 *  - headers: Authorization: Bearer <token>, x-client-id: EAX-JUNO-CLIENT, referer: https://pc.ea.com/
 *  - identity: query{me{player{pd psd displayName}}}
 *  - library:  me.ownedGameProducts
 *
 * The token is the one EA's own page handed over after sign-in. No client secret is involved
 * anywhere in this class, and the token never appears in a diagnostics line.
 */
class EaRepository(
    private val client: HttpClient = createPlatformHttpClient(),
) {
    /** What the last library fetch actually saw, for the settings card to show. */
    var lastSyncDiagnostics: String? = null
        private set

    data class Probe(val status: Int, val verdict: String)

    /** One call that answers whether a token is worth anything, for the card's verdict line. */
    suspend fun probeToken(token: String): Probe {
        if (token.isBlank()) return Probe(0, "no token to check")
        val response = runCatching { graphql(token, IDENTITY_QUERY) }.getOrElse { error ->
            return Probe(0, "EA's backend did not answer: " + (error.message ?: "unknown error"))
        }
        val body = response.bodyAsText()
        val status = response.status.value
        val verdict = when {
            status == 401 || status == 403 -> "EA refused the token (HTTP " + status + ")"
            status !in 200..299 -> "EA's backend answered HTTP " + status
            body.contains("\"player\"") -> "EA accepted the token"
            else -> "EA answered HTTP " + status + " without a player"
        }
        return Probe(status, verdict)
    }

    suspend fun fetchIdentity(token: String): Result<EaIdentity> = runCatching {
        val response = graphql(token, IDENTITY_QUERY)
        val body = response.bodyAsText()
        if (response.status.value == 401 || response.status.value == 403) throw EaSessionExpiredException()
        if (response.status.value !in 200..299) {
            throw Exception("EA answered HTTP " + response.status.value + " for the account")
        }
        val player = parsePlayer(body) ?: throw Exception("EA did not send a player back.")
        EaIdentity(
            pid = player.pid,
            personaId = player.personaId,
            eaId = player.displayName,
            avatarUrl = player.avatarUrl,
        )
    }

    suspend fun syncLibrary(
        session: com.example.librarysync.domain.model.EaSession,
        existingFavorites: Set<String>,
    ): Result<List<Game>> = runCatching {
        val token = session.accessToken.takeIf { it.isNotBlank() } ?: throw EaSessionExpiredException()
        val response = graphql(token, OWNED_GAMES_QUERY)
        val body = response.bodyAsText()
        if (response.status.value == 401 || response.status.value == 403) throw EaSessionExpiredException()
        if (response.status.value !in 200..299) {
            throw Exception("EA answered HTTP " + response.status.value + " for the library")
        }
        val items = parseOwnedGames(body)
        lastSyncDiagnostics = describeLibrary(response.status.value, items, body)
        // One batched call for every game's playtime. Art is deliberately NOT fetched here: it is a
        // page per game, and it used to hold the whole sync hostage for seconds before anything
        // appeared on screen. coversFor() fills it afterwards, from the cache when it can.
        val slugs = items.map { it.slug }.filter { it.isNotBlank() }.distinct()
        val playtime = runCatching { fetchPlaytime(token, slugs) }.getOrDefault(emptyMap())
        slugByGameId.clear()
        items.mapNotNull { row ->
            val game = row.toGame(existingFavorites, playtime[row.slug], coverCache[row.slug])
            if (game != null && row.slug.isNotBlank()) slugByGameId[game.id] = row.slug
            game
        }
    }

    /** game id -> slug for the last library read, so art can be fetched after the games show. */
    private val slugByGameId = mutableMapOf<String, String>()

    /** The slug EA reported for a game, which is the only thing that tells two same-named games apart. */
    fun slugFor(gameId: String): String? = slugByGameId[gameId]

    /** Art already found, so a re-sync does not fetch the same page twice. */
    private val coverCache = mutableMapOf<String, String>()

    data class ArtProbe(val fieldName: String?, val note: String)

    private var artField: String? = null
    private var artNote: String? = null

    /**
     * Asks EA's own schema which product field carries art.
     *
     * This is a throwaway probe on purpose: it is a separate query, so a wrong field name costs the
     * art and nothing else. Introspection first (one call, exact answer); if the schema refuses
     * introspection, the candidates are tried one at a time and the first that answers wins. Either
     * way the outcome, including EA's own error text, is kept for the card's tap-to-see line.
     */
    suspend fun findArtField(token: String): ArtProbe {
        artField?.let { return ArtProbe(it, artNote ?: "known from an earlier sync") }
        val notes = mutableListOf<String>()
        for (typeName in ART_TYPE_CANDIDATES) {
            val response = runCatching {
                graphql(token, "query{__type(name:\"" + typeName + "\"){fields{name}}}")
            }.getOrNull() ?: continue
            if (response.status.value !in 200..299) continue
            val body = response.bodyAsText()
            val fields = parseTypeFields(body)
            if (fields.isEmpty()) {
                extractGraphqlError(body)?.let { notes += it }
                continue
            }
            val pick = fields.firstOrNull { name ->
                name.contains("image", true) || name.contains("art", true) ||
                    name.contains("tile", true) || name.contains("media", true)
            }
            if (pick != null) {
                artField = pick
                artNote = "art field from " + typeName + ": " + pick
                return ArtProbe(pick, artNote!!)
            }
            notes += typeName + " has no art field; fields: " + fields.take(12).joinToString(",")
        }
        // Introspection refused or unhelpful: probe one field at a time, and follow EA's own
        // "Did you mean" hint when it offers one instead of guessing again.
        val queue = ART_FIELD_CANDIDATES.toMutableList()
        val tried = mutableSetOf<String>()
        while (queue.isNotEmpty()) {
            val candidate = queue.removeAt(0)
            if (!tried.add(candidate)) continue
            val response = runCatching { graphql(token, artQuery(candidate)) }.getOrNull() ?: continue
            val body = response.bodyAsText()
            if (response.status.value in 200..299 && !body.contains("\"errors\"")) {
                artField = candidate
                artNote = "art field found by probing: " + candidate
                return ArtProbe(candidate, artNote!!)
            }
            val error = extractGraphqlError(body)
            if (error != null) {
                notes += error
                for (suggestion in suggestedFields(error)) {
                    if (suggestion !in tried) queue.add(0, suggestion)
                }
            }
        }
        val summary = notes.takeLast(3).joinToString(" | ").ifBlank { "EA did not name an art field" }
        artNote = summary
        return ArtProbe(null, summary)
    }

    /** One call for the whole library: slug -> art URL, using whatever field the probe found. */
    suspend fun fetchArt(token: String, probe: ArtProbe): Map<String, String> {
        val field = probe.fieldName ?: return emptyMap()
        val response = runCatching { graphql(token, artQuery(field)) }.getOrNull() ?: return emptyMap()
        if (response.status.value !in 200..299) return emptyMap()
        return parseArt(response.bodyAsText(), field)
    }

    /** Translates slug-keyed art into game-id-keyed art for the library just read. */
    fun artByGameId(art: Map<String, String>): Map<String, String> {
        val out = mutableMapOf<String, String>()
        for ((gameId, slug) in slugByGameId) art[slug]?.let { out[gameId] = it }
        return out
    }

    /** Fills covers for games that still have none. Cached slugs cost nothing. */
    suspend fun coversFor(games: List<Game>): Map<String, String> {
        val wanted = games.filter { it.coverUrl.isNullOrBlank() }
            .mapNotNull { game -> slugByGameId[game.id]?.let { slug -> game.id to slug } }
            .filter { (_, slug) -> slug !in coverCache }
            .distinctBy { it.second }
        if (wanted.isEmpty()) return emptyMap()
        val found = mutableMapOf<String, String>()
        for (batch in wanted.take(MAX_COVERS).chunked(6)) {
            val results = coroutineScope {
                batch.map { (gameId, slug) ->
                    async { Triple(gameId, slug, runCatching { fetchCover(slug) }.getOrNull()) }
                }.awaitAll()
            }
            for ((gameId, slug, url) in results) {
                if (url != null) {
                    coverCache[slug] = url
                    found[gameId] = url
                }
            }
        }
        return found
    }

    /** One call for every game: me.recentGames(gameSlugs:[...]). */
    suspend fun fetchPlaytime(token: String, slugs: List<String>): Map<String, EaPlaytime> {
        if (slugs.isEmpty()) return emptyMap()
        val list = slugs.joinToString(",", "[", "]") { "\"" + it.replace("\"", "") + "\"" }
        val query = "query{me{recentGames(gameSlugs:" + list +
            "){items{gameSlug lastSessionEndDate totalPlayTimeSeconds}}}}"
        val response = graphql(token, query)
        if (response.status.value !in 200..299) return emptyMap()
        return parsePlaytime(response.bodyAsText())
    }

    /**
     * EA's game pages live at /games/<slug>, and for many titles at /games/<franchise>/<slug>. The
     * franchise segment is not in the payload, so both shapes are tried and the first page that
     * advertises an og:image wins.
     */
    suspend fun fetchCover(slug: String): String? {
        for (url in listOf(
            "https://www.ea.com/games/" + slug,
            "https://www.ea.com/games/" + slug + "/" + slug,
        )) {
            // A page that hangs must not hang the app: two and a half seconds, then move on.
            val response = runCatching {
                withTimeoutOrNull(2_500L) {
                    client.get(url) {
                        header("User-Agent", USER_AGENT)
                        header("Accept", "text/html")
                    }
                }
            }.getOrNull() ?: continue
            if (response.status.value !in 200..299) continue
            val cover = parseCoverUrl(response.bodyAsText())
            if (cover != null) return cover
        }
        return null
    }

    private suspend fun graphql(token: String, query: String): HttpResponse =
        client.get(GRAPHQL_URL + "?query=" + encode(query)) {
            header("Authorization", "Bearer " + token)
            header("x-client-id", CLIENT_ID)
            header("referer", "https://pc.ea.com/")
            header("Accept", "application/json")
            header("User-Agent", USER_AGENT)
        }

    companion object {
        const val GRAPHQL_URL = "https://service-aggregation-layer.juno.ea.com/graphql"
        const val CLIENT_ID = "EAX-JUNO-CLIENT"
        const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/131.0.0.0 Mobile Safari/537.36"

        const val IDENTITY_QUERY = "query{me{player{pd psd displayName avatar{large{path}}}}}"

        /** The owned-games query the current EA integration uses, trimmed to the fields we render. */
        const val OWNED_GAMES_QUERY =
            "query{me{ownedGameProducts(storefronts:[EA,STEAM,EPIC],locale:\"DEFAULT\"," +
                "paging:{limit:9999,next:null},productFound:true,orderBy:{field:NAME,direction:ASC}," +
                "downloadableOnly:false,entitlementEnabled:true,platforms:[PC]){items{" +
                "id:originOfferId status product{id name gameSlug " +
                "baseItem(availabilities:[VISIBLE]){title gameType}}}}}}"

        /** Percent-encodes a query for the URL, which is how this endpoint is called. */
        fun encode(value: String): String {
            val out = StringBuilder()
            for (ch in value) {
                when {
                    ch.isLetterOrDigit() || ch == '-' || ch == '_' || ch == '.' || ch == '~' -> out.append(ch)
                    ch == ' ' -> out.append("%20")
                    else -> {
                        for (byte in ch.toString().encodeToByteArray()) {
                            out.append('%').append(HEX[(byte.toInt() shr 4) and 0xF])
                                .append(HEX[byte.toInt() and 0xF])
                        }
                    }
                }
            }
            return out.toString()
        }

        private const val HEX = "0123456789ABCDEF"

        /** pd, psd, displayName and the avatar path out of query{me{player{...}}}. */
        fun parsePlayer(body: String): EaPlayer? {
            val root = runCatching {
                Json { ignoreUnknownKeys = true; isLenient = true }.parseToJsonElement(body).jsonObject
            }.getOrNull() ?: return null
            val data = root["data"] as? JsonObject ?: return null
            val player = (data["me"] as? JsonObject)?.get("player") as? JsonObject ?: return null
            val pid = player.string("pd")
            val psd = player.string("psd")
            val name = player.string("displayName")
            if (pid.isBlank()) return null
            val avatar = ((player["avatar"] as? JsonObject)?.get("large") as? JsonObject)
                ?.string("path")
                ?.let { artValueToUrl(kotlinx.serialization.json.JsonPrimitive(it)) }
            return EaPlayer(
                pid = pid,
                personaId = psd,
                displayName = name.ifBlank { "EA player" },
                avatarUrl = avatar,
            )
        }

        /** One row per owned game, from me.ownedGameProducts.items. */
        fun parseOwnedGames(body: String): List<EaOwnedGame> {
            val root = runCatching {
                Json { ignoreUnknownKeys = true; isLenient = true }.parseToJsonElement(body).jsonObject
            }.getOrNull() ?: return emptyList()
            val data = root["data"] as? JsonObject ?: return emptyList()
            val me = data["me"] as? JsonObject ?: return emptyList()
            val owned = me["ownedGameProducts"] as? JsonObject ?: return emptyList()
            val items = owned["items"] as? JsonArray ?: return emptyList()
            // One game can arrive as several entitlements (a base game and its editions), which is
            // how "Titanfall 2" showed up twice. Deduplicate by slug, keeping the first titled row.
            val deduped = LinkedHashMap<String, EaOwnedGame>()
            for (game in items.mapNotNull { element ->
                val row = element as? JsonObject ?: return@mapNotNull null
                val product = row["product"] as? JsonObject
                val base = product?.get("baseItem") as? JsonObject
                val title = base?.string("title")?.takeIf { it.isNotBlank() }
                    ?: product?.string("name").orEmpty()
                val id = row.string("id").ifBlank { product?.string("id").orEmpty() }
                if (id.isBlank() && title.isBlank()) return@mapNotNull null
                EaOwnedGame(
                    id = id,
                    title = title.ifBlank { "EA game " + id },
                    slug = product?.string("gameSlug").orEmpty(),
                    status = row.string("status"),
                )
            }) {
                val key = game.slug.ifBlank { game.id }
                val existing = deduped[key]
                if (existing == null || existing.title.startsWith("EA game ")) deduped[key] = game
            }
            return deduped.values.toList()
        }

        const val MAX_COVERS = 60

        /** Types that could own a product's art, most specific first. */
        val ART_TYPE_CANDIDATES = listOf("GameProduct", "OwnedGameProduct", "Product", "Game")

        /** Field names tried one at a time when introspection is refused. */
        val ART_FIELD_CANDIDATES = listOf(
            "image", "tile", "packArt", "keyArt", "backgroundImage", "productImage", "media",
        )

        /** The same owned-games call, but asking for one art field on the product. */
        fun artQuery(field: String): String =
            "query{me{ownedGameProducts(storefronts:[EA,STEAM,EPIC],locale:\"DEFAULT\"," +
                "paging:{limit:9999,next:null},productFound:true,downloadableOnly:false," +
                "entitlementEnabled:true,platforms:[PC]){items{id:originOfferId " +
                "product{id name gameSlug " + field + "}}}}}"

        /** Field names out of query{__type(name){fields{name}}}. */
        fun parseTypeFields(body: String): List<String> {
            val root = runCatching {
                Json { ignoreUnknownKeys = true; isLenient = true }.parseToJsonElement(body).jsonObject
            }.getOrNull() ?: return emptyList()
            val type = (root["data"] as? JsonObject)?.get("__type") as? JsonObject ?: return emptyList()
            val fields = type["fields"] as? JsonArray ?: return emptyList()
            return fields.mapNotNull { element ->
                ((element as? JsonObject)?.get("name"))?.jsonPrimitive?.contentOrNull
            }
        }

        /**
         * EA's own words when a query fails, kept whole: message, location and extension code for
         * every error. A GraphQL validation error names the field and often suggests the right one
         * ("Did you mean ...?"), and that suggestion is the whole point of asking.
         */
        fun extractGraphqlError(body: String): String? {
            val root = runCatching {
                Json { ignoreUnknownKeys = true; isLenient = true }.parseToJsonElement(body).jsonObject
            }.getOrNull() ?: return null
            val errors = root["errors"] as? JsonArray ?: return null
            val parts = errors.mapNotNull { element ->
                val error = element as? JsonObject ?: return@mapNotNull null
                val message = error["message"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                val location = (error["locations"] as? JsonArray)?.firstOrNull() as? JsonObject
                val line = location?.string("line")
                val column = location?.string("column")
                val code = (error["extensions"] as? JsonObject)?.string("code")
                buildString {
                    append(message)
                    if (!line.isNullOrBlank() && !column.isNullOrBlank()) {
                        append(" (line ").append(line).append(", column ").append(column).append(")")
                    }
                    if (!code.isNullOrBlank()) append(" [").append(code).append("]")
                }
            }
            if (parts.isEmpty()) return null
            return "EA said: " + parts.joinToString("; ").take(400)
        }

        /** Field names GraphQL suggests in a "Did you mean ...?" hint. */
        fun suggestedFields(error: String): List<String> {
            val hint = error.substringAfter("Did you mean", "")
            if (hint.isBlank()) return emptyList()
            return Regex("\"([A-Za-z0-9_]+)\"").findAll(hint).map { it.groupValues[1] }.toList()
        }

        /** slug -> art URL out of the art query, whatever shape the field came back in. */
        fun parseArt(body: String, field: String): Map<String, String> {
            val root = runCatching {
                Json { ignoreUnknownKeys = true; isLenient = true }.parseToJsonElement(body).jsonObject
            }.getOrNull() ?: return emptyMap()
            val data = root["data"] as? JsonObject ?: return emptyMap()
            val me = data["me"] as? JsonObject ?: return emptyMap()
            val owned = me["ownedGameProducts"] as? JsonObject ?: return emptyMap()
            val items = owned["items"] as? JsonArray ?: return emptyMap()
            val out = LinkedHashMap<String, String>()
            for (element in items) {
                val row = element as? JsonObject ?: continue
                val product = row["product"] as? JsonObject ?: continue
                val slug = product.string("gameSlug")
                val url = artValueToUrl(product[field]) ?: continue
                if (slug.isNotBlank()) out[slug] = url
            }
            return out
        }

        /** The field may be a string, or an object carrying a path/url. */
        fun artValueToUrl(element: kotlinx.serialization.json.JsonElement?): String? {
            val raw = when (element) {
                is kotlinx.serialization.json.JsonPrimitive -> element.contentOrNull
                is JsonObject -> element.string("url").ifBlank { element.string("path") }
                    .ifBlank { element.string("src") }
                else -> null
            }?.trim().orEmpty()
            if (raw.isEmpty()) return null
            return when {
                raw.startsWith("https://") -> raw
                raw.startsWith("//") -> "https:" + raw
                raw.startsWith("/") -> "https://www.ea.com" + raw
                raw.startsWith("http://") -> raw.replaceFirst("http://", "https://")
                else -> null
            }
        }

        /** slug -> playtime minutes and last session, from me.recentGames.items. */
        fun parsePlaytime(body: String): Map<String, EaPlaytime> {
            val root = runCatching {
                Json { ignoreUnknownKeys = true; isLenient = true }.parseToJsonElement(body).jsonObject
            }.getOrNull() ?: return emptyMap()
            val data = root["data"] as? JsonObject ?: return emptyMap()
            val me = data["me"] as? JsonObject ?: return emptyMap()
            val recent = me["recentGames"] as? JsonObject ?: return emptyMap()
            val items = recent["items"] as? JsonArray ?: return emptyMap()
            val out = LinkedHashMap<String, EaPlaytime>()
            for (element in items) {
                val row = element as? JsonObject ?: continue
                val slug = row.string("gameSlug")
                if (slug.isBlank()) continue
                val seconds = row.string("totalPlayTimeSeconds").toLongOrNull() ?: continue
                out[slug] = EaPlaytime(
                    minutes = (seconds / 60).toInt(),
                    lastPlayedEpochSeconds = epochSeconds(row.string("lastSessionEndDate")),
                )
            }
            return out
        }

        /** The og:image the game's own page advertises. */
        fun parseCoverUrl(html: String): String? {
            val match = Regex("<meta[^>]*content=\"(https://[^\"]+)\"[^>]*property=\"og:image\"")
                .find(html) ?: return null
            return match.groupValues.getOrNull(1)?.takeIf { it.isNotBlank() }
        }

        /** "2026-12-12T09:00:00Z" to epoch seconds, without pulling in a date library. */
        fun epochSeconds(iso: String): Long? {
            val trimmed = iso.trim()
            if (trimmed.length < 19) return null
            val year = trimmed.substring(0, 4).toIntOrNull() ?: return null
            val month = trimmed.substring(5, 7).toIntOrNull() ?: return null
            val day = trimmed.substring(8, 10).toIntOrNull() ?: return null
            val hour = trimmed.substring(11, 13).toIntOrNull() ?: return null
            val minute = trimmed.substring(14, 16).toIntOrNull() ?: return null
            val second = trimmed.substring(17, 19).toIntOrNull() ?: return null
            if (month !in 1..12 || day !in 1..31) return null
            val y = if (month <= 2) year - 1 else year
            val era = (if (y >= 0) y else y - 399) / 400
            val yoe = y - era * 400
            val mp = (month + 9) % 12
            val doy = (153 * mp + 2) / 5 + day - 1
            val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
            val days = era.toLong() * 146097L + doe - 719468L
            return days * 86400L + hour * 3600L + minute * 60L + second
        }

        /** Counts and field names only: never the token, never the whole payload. */
        fun describeLibrary(status: Int, items: List<EaOwnedGame>, body: String): String =
            "owned games HTTP " + status + ", items " + items.size +
                ", first: " + (items.firstOrNull()?.title ?: "none") +
                (if (body.contains("\"errors\"")) ", errors present" else "")

        private fun JsonObject.string(key: String): String =
            runCatching { this[key]?.jsonPrimitive?.contentOrNull }.getOrNull().orEmpty()
    }
}

data class EaPlaytime(
    val minutes: Int,
    val lastPlayedEpochSeconds: Long?,
)

data class EaOwnedGame(
    val id: String,
    val title: String,
    val slug: String,
    val status: String,
) {
    fun toGame(
        existingFavorites: Set<String>,
        playtime: EaPlaytime? = null,
        coverUrl: String? = null,
    ): Game? {
        if (title.isBlank()) return null
        val gameId = "ea-" + id
        return Game(
            id = gameId,
            title = title,
            platforms = listOf(GamePlatform.EA),
            playtimeMinutes = playtime?.minutes ?: 0,
            playtimeKnown = playtime != null,
            recentPlaytimeMinutes = 0,
            // A fact either way: EA reported it, or EA does not report it.
            lastPlayedLabel = if (playtime?.lastPlayedEpochSeconds != null) {
                "Played recently"
            } else {
                "Not reported by EA"
            },
            lastPlayedEpochOrder = playtime?.lastPlayedEpochSeconds ?: 0L,
            coverUrl = coverUrl,
            isFavorite = gameId in existingFavorites,
        )
    }
}
