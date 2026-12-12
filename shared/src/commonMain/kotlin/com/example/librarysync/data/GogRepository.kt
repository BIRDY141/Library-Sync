package com.example.librarysync.data

import com.example.librarysync.domain.model.Game
import com.example.librarysync.domain.model.GamePlatform
import com.example.librarysync.domain.model.GogSession
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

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
        lastSyncDiagnostics = first.diagnostics + ", items " + products.size

        products
            .filterNot { it.isMovie || it.id <= 0L }
            .distinctBy { it.id }
            .map { it.toGame(existingFavorites) }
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

    private suspend fun get(url: String, cookies: String): HttpResponse =
        client.get(url) {
            header("Cookie", cookies)
            header("Accept", "application/json")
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

        /** Turns one GOG product into the app's own Game row. */
        fun GogProductDto.toGame(existingFavorites: Set<String>): Game {
            val gameId = "gog-$id"
            return Game(
                id = gameId,
                title = title.ifBlank { "GOG game $id" },
                platforms = listOf(GamePlatform.GOG),
                // GOG does not expose playtime or last played through these endpoints.
                playtimeMinutes = 0,
                playtimeKnown = false,
                recentPlaytimeMinutes = 0,
                lastPlayedLabel = "Not tracked by GOG",
                lastPlayedEpochOrder = 0L,
                genres = listOfNotNull(category?.takeIf { it.isNotBlank() }),
                coverUrl = coverUrlFor(coverSource),
                isFavorite = gameId in existingFavorites,
            )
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
