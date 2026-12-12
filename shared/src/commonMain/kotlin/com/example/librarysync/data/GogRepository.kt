package com.example.librarysync.data

import com.example.librarysync.domain.model.Achievement
import com.example.librarysync.domain.model.Game
import com.example.librarysync.domain.model.GamePlatform
import com.example.librarysync.domain.model.GogSession
import com.example.librarysync.domain.model.formatRelativeEpochSeconds
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull

/** The parser the mapping helpers use; the repository keeps its own copy for its requests. */
private val gogJsonParser = Json {
    ignoreUnknownKeys = true
    isLenient = true
    coerceInputValues = true
}

/** Reads a JSON string field without failing on a null literal. */
private fun JsonPrimitive.contentOrNullValue(): String? =
    runCatching { content }.getOrNull()?.takeIf { it != "null" }

/** The GOG session we keep is the web session itself: cookies from the in-app sign-in. */
class GogSessionExpiredException : Exception(
    "Your GOG session has expired. Sign in to GOG again to refresh the library.",
)

@Serializable
data class GogUserDataDto(
    @SerialName("isLoggedIn") val isLoggedIn: Boolean = false,
    @SerialName("userId") val userId: String = "",
    @SerialName("username") val username: String = "",
)

@Serializable
data class GogFilteredProductsDto(
    val page: Int = 1,
    @SerialName("totalPages") val totalPages: Int = 1,
    @SerialName("totalProducts") val totalProducts: Int = 0,
    val products: List<GogProductDto> = emptyList(),
) {
    // Not part of GOG's payload: filled in by the repository for the diagnostics line.
    var diagnostics: String = ""
}

@Serializable
data class GogProductDto(
    val id: Long = 0,
    val title: String = "",
    val image: String = "",
    val url: String = "",
    val category: String? = null,
    @SerialName("isMovie") val isMovie: Boolean = false,
    val worksOn: GogWorksOnDto = GogWorksOnDto(),
    // GOG has shipped the cover under a few names; take whichever one arrives.
    @SerialName("coverHorizontal") val coverHorizontal: String = "",
    @SerialName("coverVertical") val coverVertical: String = "",
    @SerialName("boxart") val boxart: String = "",
    val images: GogImagesDto? = null,
) {
    /** The best cover string this product carries, whichever field it came in. */
    val coverSource: String
        get() = listOf(
            image,
            coverHorizontal,
            coverVertical,
            boxart,
            images?.background.orEmpty(),
            images?.logo.orEmpty(),
        ).firstOrNull { it.isNotBlank() }.orEmpty()
}

@Serializable
data class GogImagesDto(
    val background: String = "",
    val logo: String = "",
)

@Serializable
data class GogWorksOnDto(
    @SerialName("Windows") val windows: Boolean = false,
    @SerialName("Mac") val mac: Boolean = false,
    @SerialName("Linux") val linux: Boolean = false,
)

data class GogAccount(
    val userId: String,
    val username: String,
)

/** One game's figures from the profile page: playtime, GOG's percentage, last session. */
data class GogGameStats(
    val playtimeMinutes: Int,
    val achievementsPercent: Int?,
    val lastSessionEpochSeconds: Long?,
    val achievementSupport: Boolean = false,
)

/** Everything the profile stats route gave back, with what it answered for the status line. */
data class GogProfileStats(
    val byId: Map<Long, GogGameStats>,
    val status: Int,
    val reason: String,
) {
    fun describe(): String {
        if (byId.isEmpty()) {
            // Said in words he can act on: a private profile is a setting on his side, not a bug.
            val why = when {
                status == 404 || status == 403 || reason == "answered HTML" ->
                    "GOG profile is not public, so no playtime or achievements are shown"
                status in 200..299 -> "GOG profile has no figures for these games"
                status == 0 -> "GOG profile could not be reached"
                else -> "GOG answered HTTP " + status
            }
            return "profile stats: " + why
        }
        val withPlaytime = byId.values.count { it.playtimeMinutes > 0 }
        val withAchievements = byId.values.count { it.achievementSupport && it.achievementsPercent != null }
        return "profile stats HTTP " + status + ": playtime on " + withPlaytime +
            " of " + byId.size + ", achievements on " + withAchievements
    }
}

/** The achievement rows for one game, and why there are none when there are none. */
data class GogAchievementPage(
    val achievements: List<Achievement>,
    val note: String,
)

/**
 * Reads the signed-in user's GOG library.
 *
 * GOG has no public API for a third-party app to read an account's library (see the branch notes),
 * so this uses the same web endpoints the GOG site itself uses, authorized by the session cookies
 * captured during the in-app sign-in. No client id, secret, or borrowed Galaxy credentials.
 *
 * What GOG gives us here: the owned products with title, cover, store url, category and platform
 * support. Playtime, last played and achievements are not in these responses.
 */
private const val USER_AGENT_STRING =
    "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) " +
        "Chrome/131.0.0.0 Mobile Safari/537.36"

class GogRepository(
    private val client: HttpClient = createPlatformHttpClient(),
) {
    /** What the last library fetch actually saw, for the settings card to show. */
    var lastSyncDiagnostics: String? = null
        private set

    private val gogJson = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    suspend fun fetchAccount(cookies: String): Result<GogAccount> = runCatching {
        val response = get("https://embed.gog.com/userData.json", cookies)
        val body = requireJson(response)
        val parsed = runCatching { gogJson.decodeFromString<GogUserDataDto>(body) }.getOrNull()
            ?: throw GogSessionExpiredException()
        if (!parsed.isLoggedIn || parsed.userId.isBlank()) throw GogSessionExpiredException()
        GogAccount(userId = parsed.userId, username = parsed.username.ifBlank { "GOG user" })
    }

    suspend fun syncGogLibrary(
        session: GogSession,
        existingFavorites: Set<String>,
    ): Result<List<Game>> = runCatching {
        val cookies = session.cookies?.takeIf { it.isNotBlank() } ?: throw GogSessionExpiredException()

        val first = fetchProductPage(cookies, page = 1)
        val products = buildList {
            addAll(first.products)
            // GOG serves 100 per page; ask for the rest only when there is more to ask for.
            for (page in 2..first.totalPages.coerceAtMost(MAX_PAGES)) {
                addAll(fetchProductPage(cookies, page).products)
            }
        }
        val playable = products
            .filterNot { it.isMovie || it.id <= 0L }
            .distinctBy { it.id }

        // Playtime and achievement progress live on the public profile the site itself renders
        // (/u/<user>/games/stats), which the web session authorizes. A failure here never fails
        // the library: no figure is shown rather than a made-up one.
        val profileStats = fetchProfileStats(cookies, session.username, playable)

        lastSyncDiagnostics = first.diagnostics +
            ", items " + products.size +
            "; " + profileStats.describe()

        val nowEpochSeconds = currentEpochSeconds()
        playable.map { product ->
            product.toGame(existingFavorites, profileStats.byId[product.id], nowEpochSeconds)
        }
    }

    /**
     * The signed-in account's own per-game figures, from the page the site renders for a profile:
     * playtime in minutes, GOG's own achievement percentage, and the last session.
     */
    suspend fun fetchProfileStats(
        cookies: String,
        username: String,
        games: List<GogProductDto>,
    ): GogProfileStats {
        val byId = mutableMapOf<Long, GogGameStats>()
        var status = 0
        var reason = ""
        var page = 1
        var pages = 1
        while (page <= pages && page <= MAX_STATS_PAGES) {
            val url = buildProfileStatsUrl(username, page)
            val response = try {
                get(url, cookies)
            } catch (error: Throwable) {
                return GogProfileStats(byId, status, "request failed: " + (error.message ?: "unknown"))
            }
            status = response.status.value
            val body = response.bodyAsText()
            if (status !in 200..299 || body.trimStart().startsWith("<")) {
                // A private or missing profile answers with the login page or a 404. Nothing is
                // guessed from it: the games keep no playtime and no achievement figure.
                reason = if (status in 200..299) "answered HTML" else "HTTP $status"
                return GogProfileStats(byId, status, reason)
            }
            val parsed = parseProfileStatsPage(body)
                ?: return GogProfileStats(byId, status, "unparsable body")
            pages = parsed.pages
            byId.putAll(parsed.stats)
            page++
        }
        return GogProfileStats(byId, status, reason)
    }

    /**
     * The achievement rows for one game, from the profile page the site serves for it. The page
     * embeds them as JSON in `window.profilesData.achievements`, which is what its own script
     * renders, so the rows are GOG's and not a reconstruction.
     */
    suspend fun fetchGameAchievements(
        session: GogSession,
        productId: Long,
    ): Result<GogAchievementPage> = runCatching {
        val cookies = session.cookies?.takeIf { it.isNotBlank() } ?: throw GogSessionExpiredException()
        val url = buildProfileGameUrl(session.username, productId)
        val response = get(url, cookies, accept = "text/html")
        if (response.status.value !in 200..299) {
            if (response.status.value in 300..399) throw GogSessionExpiredException()
            throw Exception("GOG answered HTTP " + response.status.value + " for this game.")
        }
        val html = response.bodyAsText()
        if (html.trimStart().startsWith("{")) throw GogSessionExpiredException()
        parseAchievementsPage(html, session.accountId)
    }

    /** One page of the profile stats payload: how many pages there are, and the figures on it. */
    data class GogStatsPage(val pages: Int, val stats: Map<Long, GogGameStats>)

    /** Reads one page of `/u/<user>/games/stats`. Null when the body is not that payload. */
    fun parseProfileStatsPage(body: String): GogStatsPage? {
        val root = runCatching { gogJsonParser.parseToJsonElement(body) as? JsonObject }.getOrNull()
            ?: return null
        val pages = (root["pages"] as? JsonPrimitive)?.intOrNull ?: 1
        val items = ((root["_embedded"] as? JsonObject)?.get("items") as? JsonArray).orEmpty()
        val stats = mutableMapOf<Long, GogGameStats>()
        for (element in items) {
            val item = element as? JsonObject ?: continue
            val game = item["game"] as? JsonObject ?: continue
            val gameId = (game["id"] as? JsonPrimitive)?.contentOrNullValue()?.toLongOrNull() ?: continue
            val supportsAchievements =
                (game["achievementSupport"] as? JsonPrimitive)?.booleanOrNull == true
            val figures = parseGameStats(item["stats"]) ?: continue
            stats[gameId] = figures.copy(achievementSupport = supportsAchievements)
        }
        return GogStatsPage(pages, stats)
    }

    private fun parseGameStats(element: JsonElement?): GogGameStats? {
        val entry = when (element) {
            // Keyed by user id when the profile carries figures.
            is JsonObject -> element.values.firstOrNull { it is JsonObject } as? JsonObject
            // An empty list is how "nothing recorded for this game" arrives.
            is JsonArray -> element.firstOrNull() as? JsonObject
            else -> null
        } ?: return null
        val playtime = (entry["playtime"] as? JsonPrimitive)?.intOrNull
        val percent = (entry["achievementsPercentage"] as? JsonPrimitive)?.intOrNull
        val lastSession = (entry["lastSession"] as? JsonPrimitive)?.contentOrNullValue()
        if (playtime == null && percent == null && lastSession.isNullOrBlank()) return null
        return GogGameStats(
            playtimeMinutes = playtime ?: 0,
            achievementsPercent = percent,
            lastSessionEpochSeconds = parseIsoEpochSeconds(lastSession),
        )
    }

    private suspend fun fetchProductPage(cookies: String, page: Int): GogFilteredProductsDto {
        val response = get(
            "https://embed.gog.com/account/getFilteredProducts?mediaType=1&page=$page&sortBy=title",
            cookies,
        )
        val body = requireJson(response)
        val parsed = runCatching { gogJson.decodeFromString<GogFilteredProductsDto>(body) }.getOrNull()
            ?: throw GogSessionExpiredException()
        if (page == 1) parsed.diagnostics = describeFirstProduct(response.status.value, body)
        return parsed
    }

    /**
     * Names the fields of the first product, so a screenshot can say why a cover or a title did
     * not arrive instead of us guessing at GOG's payload again.
     */
    private fun describeFirstProduct(status: Int, body: String): String {
        val keys = runCatching {
            val root = gogJson.parseToJsonElement(body).jsonObject
            val products = root["products"]?.jsonArray
            val first = products?.firstOrNull()?.jsonObject
            first?.keys?.joinToString(",") ?: "no products"
        }.getOrDefault("unparsable")
        return "HTTP $status, first item fields: $keys"
    }

    private suspend fun get(
        url: String,
        cookies: String,
        accept: String = "application/json",
    ): HttpResponse =
        client.get(url) {
            header("Cookie", cookies)
            header("Accept", accept)
            header(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/125.0 Mobile Safari/537.36",
            )
        }

    /**
     * Without a session both endpoints answer with a redirect to the login page, which the client
     * follows into HTML. That is an expired session, not a broken response.
     */
    private suspend fun requireJson(response: HttpResponse): String {
        if (response.status.value !in 200..299) {
            if (response.status.value in 300..399) throw GogSessionExpiredException()
            throw Exception("GOG answered HTTP ${response.status.value}.")
        }
        val body = response.bodyAsText()
        if (body.trimStart().startsWith("<")) throw GogSessionExpiredException()
        return body
    }

    companion object {
        private const val MAX_PAGES = 40

        // The profile serves 50 games a page; this caps the walk at 500 games.
        private const val MAX_STATS_PAGES = 10

        /** Turns one GOG product into the app's own Game row. */
        fun GogProductDto.toGame(
            existingFavorites: Set<String>,
            stats: GogGameStats?,
            nowEpochSeconds: Long,
        ): Game {
            val gameId = "gog-$id"
            val playtime = stats?.playtimeMinutes ?: 0
            val lastSession = stats?.lastSessionEpochSeconds
            return Game(
                id = gameId,
                title = title.ifBlank { "GOG game $id" },
                platforms = listOf(GamePlatform.GOG),
                // From the profile page GOG serves for the signed-in account. A game with no
                // figures there keeps playtimeKnown false, so no confident "0m" is invented.
                playtimeMinutes = playtime,
                playtimeKnown = stats != null,
                // GOG publishes a total and a last session, never a "recent" window.
                recentPlaytimeMinutes = 0,
                recentPlaytimeKnown = false,
                lastPlayedLabel = lastSession
                    ?.takeIf { it > 0L }
                    ?.let { formatRelativeEpochSeconds(it, nowEpochSeconds) }
                    .orEmpty(),
                lastPlayedEpochOrder = lastSession ?: 0L,
                genres = listOfNotNull(category?.takeIf { it.isNotBlank() }),
                coverUrl = coverUrlFor(coverSource),
                isFavorite = gameId in existingFavorites,
                // GOG reports a percentage of a game's achievements, never the counts, so this
                // is its own figure rather than a number worked out from one.
                achievementPercentOverride = stats?.achievementsPercent
                    ?.takeIf { stats.achievementSupport }
                    ?.coerceIn(0, 100),
            )
        }

        fun buildProfileStatsUrl(username: String, page: Int): String =
            "https://www.gog.com/u/" + encodePathSegment(username) +
                "/games/stats?sort=title&order=asc&page=" + page

        fun buildProfileGameUrl(username: String, productId: Long): String =
            "https://www.gog.com/u/" + encodePathSegment(username) + "/game/" + productId

        private fun encodePathSegment(value: String): String = buildString {
            for (char in value) {
                if (char.isLetterOrDigit() || char == '-' || char == '_' || char == '.' || char == '~') {
                    append(char)
                } else {
                    append('%')
                    append(HEX[(char.code shr 4) and 0xF])
                    append(HEX[char.code and 0xF])
                }
            }
        }

        private const val HEX = "0123456789ABCDEF"

        /**
         * Pulls the JSON array the profile page assigns to [marker] out of its HTML. The page
         * embeds it as a plain JSON literal, so the brackets balance like JSON, strings included.
         */
        fun extractJsonArrayAfter(html: String, marker: String): String? {
            val markerIndex = html.indexOf(marker)
            if (markerIndex < 0) return null
            var index = markerIndex + marker.length
            while (index < html.length && html[index] != '[') {
                if (html[index] == ';') return null
                index++
            }
            if (index >= html.length) return null
            val start = index
            var depth = 0
            var inString = false
            var escaped = false
            while (index < html.length) {
                val char = html[index]
                when {
                    escaped -> escaped = false
                    char == '\\' && inString -> escaped = true
                    char == '"' -> inString = !inString
                    !inString && char == '[' -> depth++
                    !inString && char == ']' -> {
                        depth--
                        if (depth == 0) return html.substring(start, index + 1)
                    }
                }
                index++
            }
            return null
        }

        /** Parses the achievement rows the profile page embeds for one game. */
        fun parseAchievementsPage(html: String, accountId: String): GogAchievementPage {
            val arrayText = extractJsonArrayAfter(html, "window.profilesData.achievements")
                ?: return GogAchievementPage(emptyList(), "achievements block not found")
            val array = runCatching {
                gogJsonParser.parseToJsonElement(arrayText) as? JsonArray
            }.getOrNull() ?: return GogAchievementPage(emptyList(), "achievements block unparsable")
            val rows = array.mapNotNull { element ->
                val entry = element as? JsonObject ?: return@mapNotNull null
                val achievement = entry["achievement"] as? JsonObject ?: return@mapNotNull null
                val id = (achievement["id"] as? JsonPrimitive)?.contentOrNullValue().orEmpty()
                if (id.isBlank()) return@mapNotNull null
                val stats = entry["stats"] as? JsonObject
                val state = (stats?.get(accountId) as? JsonObject)
                    ?: stats?.values?.firstOrNull { it is JsonObject } as? JsonObject
                val unlocked = (state?.get("isUnlocked") as? JsonPrimitive)?.booleanOrNull == true
                val unlockEpoch = (state?.get("unlockDate") as? JsonPrimitive)?.longOrNull
                val visible = (achievement["visible"] as? JsonPrimitive)?.booleanOrNull != false
                val name = (achievement["name"] as? JsonPrimitive)?.contentOrNullValue()
                    .orEmpty().trim()
                val description = (achievement["description"] as? JsonPrimitive)
                    ?.contentOrNullValue().orEmpty().trim()
                val rarity = (achievement["rarity"] as? JsonPrimitive)?.doubleOrNull
                val lockedImage = (achievement["imageUrlLocked"] as? JsonPrimitive)
                    ?.contentOrNullValue()
                val unlockedImage = (achievement["imageUrlUnlocked"] as? JsonPrimitive)
                    ?.contentOrNullValue()
                // GOG hides the name of an achievement that is both secret and still locked.
                val hidden = !visible && !unlocked
                Achievement(
                    id = id,
                    title = if (hidden) "Hidden achievement" else name.ifBlank { "Achievement " + id },
                    description = if (hidden) "" else description,
                    unlocked = unlocked,
                    unlockedKnown = true,
                    unlockedAtLabel = if (unlocked && unlockEpoch != null && unlockEpoch > 0L) {
                        formatEpochDate(unlockEpoch)
                    } else {
                        null
                    },
                    rarityPercent = rarity?.toFloat() ?: 0f,
                    iconUrl = if (unlocked) unlockedImage ?: lockedImage else lockedImage,
                )
            }
            return GogAchievementPage(rows, "")
        }

        private val ISO_PATTERN = Regex(
            "(\\d{4})-(\\d{2})-(\\d{2})T(\\d{2}):(\\d{2}):(\\d{2})(?:\\.\\d+)?(Z|[+-]\\d{2}:\\d{2})?",
        )

        /** "2024-04-20T02:52:01+00:00" to epoch seconds, without pulling in a date library. */
        fun parseIsoEpochSeconds(value: String?): Long? {
            if (value.isNullOrBlank()) return null
            val match = ISO_PATTERN.find(value) ?: return null
            val (year, month, day, hour, minute, second) = match.destructured
            val days = daysFromCivil(
                year.toIntOrNull() ?: return null,
                month.toIntOrNull() ?: return null,
                day.toIntOrNull() ?: return null,
            )
            var seconds = days * 86_400L +
                (hour.toLongOrNull() ?: return null) * 3600L +
                (minute.toLongOrNull() ?: return null) * 60L +
                (second.toLongOrNull() ?: return null)
            val zone = match.groupValues.getOrNull(7).orEmpty()
            if (zone.length == 6) {
                val sign = if (zone[0] == '-') -1 else 1
                val offsetHours = zone.substring(1, 3).toLongOrNull() ?: 0L
                val offsetMinutes = zone.substring(4, 6).toLongOrNull() ?: 0L
                seconds -= sign * (offsetHours * 3600L + offsetMinutes * 60L)
            }
            return seconds
        }

        /** Epoch seconds to "YYYY-MM-DD" in UTC. */
        fun formatEpochDate(epochSeconds: Long): String {
            val days = epochSeconds / 86_400L
            var remaining = days
            var year = 1970
            while (true) {
                val length = if (isLeapYear(year)) 366 else 365
                if (remaining >= length) {
                    remaining -= length
                    year++
                } else {
                    break
                }
            }
            val monthLengths = intArrayOf(
                31,
                if (isLeapYear(year)) 29 else 28,
                31, 30, 31, 30, 31, 31, 30, 31, 30, 31,
            )
            var month = 0
            while (month < 12 && remaining >= monthLengths[month]) {
                remaining -= monthLengths[month]
                month++
            }
            val dayOfMonth = remaining + 1
            val monthText = (month + 1).toString().padStart(2, '0')
            val dayText = dayOfMonth.toString().padStart(2, '0')
            return "" + year + "-" + monthText + "-" + dayText
        }

        private fun isLeapYear(year: Int): Boolean =
            (year % 4 == 0 && year % 100 != 0) || year % 400 == 0

        /** Days since 1970-01-01 for a civil date (Howard Hinnant's algorithm). */
        fun daysFromCivil(year: Int, month: Int, day: Int): Long {
            val adjustedYear = if (month <= 2) year - 1 else year
            val era = (if (adjustedYear >= 0) adjustedYear else adjustedYear - 399) / 400
            val yearOfEra = adjustedYear - era * 400
            val monthIndex = if (month > 2) month - 3 else month + 9
            val dayOfYear = (153 * monthIndex + 2) / 5 + day - 1
            val dayOfEra = yearOfEra * 365 + yearOfEra / 4 - yearOfEra / 100 + dayOfYear
            return era.toLong() * 146_097L + dayOfEra.toLong() - 719_468L
        }

        /**
         * GOG hands back a bare image hash ("//images-2.gog.com/<hash>"), and that host does not
         * serve the hash on its own. The working shape, the one GOG's own store pages use, is
         * https://images.gog-statics.com/<hash>_product_card_v2_mobile_slider_639.jpg
         * (verified: HTTP 200, image/jpeg). So pull the hash out and rebuild it.
         */
        /**
         * The user record carries an avatar as a hash, an object or a URL. A hash becomes the
         * image service URL the storefront itself uses for big avatars.
         */

        fun coverUrlFor(image: String): String? {
            val trimmed = image.trim()
            if (trimmed.isEmpty()) return null
            val hash = Regex("[0-9a-fA-F]{16,}").find(trimmed)?.value
            if (hash != null) {
                return "https://images.gog-statics.com/${hash}_product_card_v2_mobile_slider_639.jpg"
            }
            return when {
                trimmed.startsWith("//") -> "https:$trimmed"
                trimmed.startsWith("http://") || trimmed.startsWith("https://") -> trimmed
                trimmed.startsWith("/") -> "https://images.gog.com$trimmed"
                else -> "https://images.gog.com/$trimmed"
            }
        }

        fun buildOwnedIdsUrl(): String = "https://embed.gog.com/user/data/games"

        fun buildProductsUrl(page: Int): String =
            "https://embed.gog.com/account/getFilteredProducts?mediaType=1&page=$page&sortBy=title"
    }
}
