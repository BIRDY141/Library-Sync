package com.example.librarysync.data

import com.example.librarysync.domain.model.Achievement
import com.example.librarysync.domain.model.EaSession
import com.example.librarysync.domain.model.Game
import com.example.librarysync.domain.model.GamePlatform
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class EaSessionExpiredException :
    Exception("Your EA session has expired. Sign in to EA again to refresh the library.")

data class EaIdentity(
    val pid: String,
    val personaId: String,
    val eaId: String,
)

/**
 * Reads an EA account's library.
 *
 * EA has no public developer API for third-party library reads. What works, and what the open
 * source EA integrations do, is the same set of endpoints EA's own clients use, authorized by the
 * access token EA hands back at the end of its login redirect (nucleus:rest#access_token=...):
 *
 *  - identity:  gateway.ea.com/proxy/identity/pids/me, then api{1-4}.origin.com/atom/users
 *  - library:   api{1-4}.origin.com/ecommerce2/consolidatedentitlements/<pid>
 *  - metadata:  api{1-4}.origin.com/ecommerce2/public/supercat/<offerId>/en_US
 *  - playtime:  api{1-4}.origin.com/atom/users/<pid>/games/<masterTitleId>/usage
 *  - unlocks:   achievements.gameservices.ea.com/achievements/personas/<personaId>/all
 */
class EaRepository(
    private val client: HttpClient = createPlatformHttpClient(),
) {
    /** What the last library fetch actually saw, for the settings card to show. */
    var lastSyncDiagnostics: String? = null
        private set

    private val eaJson = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    suspend fun fetchIdentity(accessToken: String): Result<EaIdentity> = runCatching {
        if (accessToken.isBlank()) throw EaSessionExpiredException()

        val pidResponse = get("https://gateway.ea.com/proxy/identity/pids/me", accessToken)
        val pidBody = pidResponse.bodyAsText()
        if (pidResponse.status.value == 401 || pidResponse.status.value == 403) throw EaSessionExpiredException()
        val pid = runCatching {
            eaJson.parseToJsonElement(pidBody).jsonObject["pid"]?.jsonObject
                ?.get("pidId")?.jsonPrimitive?.contentOrNull
        }.getOrNull() ?: throw EaSessionExpiredException()

        val usersResponse = get("${apiHost()}/atom/users?userIds=$pid", accessToken)
        val usersXml = usersResponse.bodyAsText()
        val personaId = xmlTag(usersXml, "personaId") ?: ""
        val eaId = xmlTag(usersXml, "EAID") ?: "EA player"

        EaIdentity(pid = pid, personaId = personaId, eaId = eaId)
    }

    suspend fun syncLibrary(
        session: EaSession,
        existingFavorites: Set<String>,
    ): Result<List<Game>> = runCatching {
        val token = session.accessToken.takeIf { it.isNotBlank() } ?: throw EaSessionExpiredException()
        val host = apiHost()

        val entitlementsResponse = get(
            "$host/ecommerce2/consolidatedentitlements/${session.pid}?machine_hash=1",
            token,
            accept = "application/vnd.origin.v3+json; x-cache/force-write",
        )
        if (entitlementsResponse.status.value == 401 || entitlementsResponse.status.value == 403) {
            throw EaSessionExpiredException()
        }
        val entitlementsBody = entitlementsResponse.bodyAsText()
        val entitlements = parseEntitlements(entitlementsBody)
        lastSyncDiagnostics = "entitlements HTTP " + entitlementsResponse.status.value +
            ", items " + entitlements.size + ", " + describeFirstEntitlement(entitlementsBody)

        val unlocksByTitle = runCatching {
            fetchAchievements(session.personaId, token)
        }.getOrDefault(emptyMap())

        entitlements.mapNotNull { entitlement ->
            runCatching { buildGame(entitlement, host, token, unlocksByTitle, existingFavorites) }.getOrNull()
        }
    }

    private suspend fun buildGame(
        entitlement: EaEntitlement,
        host: String,
        token: String,
        unlocksByTitle: Map<String, List<Achievement>>,
        existingFavorites: Set<String>,
    ): Game? {
        val offerId = entitlement.offerId.takeIf { it.isNotBlank() } ?: return null
        val meta = runCatching { fetchOfferMeta(host, offerId, token) }.getOrNull()

        val title = meta?.displayName?.takeIf { it.isNotBlank() }
            ?: entitlement.displayName.takeIf { it.isNotBlank() }
            ?: "EA game ${entitlement.productId}"

        val playtime = entitlement.masterTitleId.takeIf { it.isNotBlank() }?.let { masterTitleId ->
            runCatching { fetchPlaytime(host, entitlement.pidOwner, masterTitleId, entitlement.multiplayerId, token) }
                .getOrNull()
        }

        val achievements = unlocksByTitle[entitlement.masterTitleId].orEmpty()
        val gameId = "ea-$offerId"
        return Game(
            id = gameId,
            title = title,
            platforms = listOf(GamePlatform.EA),
            playtimeMinutes = playtime?.totalMinutes ?: 0,
            playtimeKnown = playtime != null,
            recentPlaytimeMinutes = 0,
            lastPlayedLabel = playtime?.lastPlayedEpochSeconds?.let { "Recently" } ?: "Not reported by EA",
            lastPlayedEpochOrder = playtime?.lastPlayedEpochSeconds ?: 0L,
            coverUrl = meta?.coverUrl(),
            achievements = achievements,
            unlockedAchievementsOverride = achievements.count { it.unlocked }.takeIf { achievements.isNotEmpty() },
            totalAchievementsOverride = achievements.size.takeIf { achievements.isNotEmpty() },
            achievementsLoaded = achievements.isNotEmpty(),
            isFavorite = gameId in existingFavorites,
        )
    }

    private suspend fun fetchOfferMeta(host: String, offerId: String, token: String): EaOfferMeta {
        val response = get(
            "$host/ecommerce2/public/supercat/$offerId/en_US",
            token,
            accept = "application/vnd.origin.v3+json; x-cache/force-write",
        )
        val body = response.bodyAsText()
        return runCatching {
            val root = eaJson.parseToJsonElement(body).jsonObject
            EaOfferMeta(
                displayName = root.string("displayName"),
                imageServer = root.string("imageServer"),
                imagePath = root.string("imagePath"),
                packArt = root.string("packArt"),
                keyArt = root.string("keyArt"),
            )
        }.getOrDefault(EaOfferMeta())
    }

    private suspend fun fetchPlaytime(
        host: String,
        pid: String,
        masterTitleId: String,
        multiplayerId: String,
        token: String,
    ): EaPlaytime? {
        val url = "$host/atom/users/$pid/games/$masterTitleId/usage"
        val response = if (multiplayerId.isNotBlank()) {
            client.get(url) {
                header("Authorization", "Bearer $token")
                header("AuthToken", token)
                header("X-AuthToken", token)
                header("Multiplayerid", multiplayerId)
            }
        } else {
            get(url, token)
        }
        val xml = response.bodyAsText()
        val totalSeconds = xmlTag(xml, "total")?.toLongOrNull() ?: return null
        val lastSessionMillis = xmlTag(xml, "lastSessionEndTimeStamp")?.toLongOrNull()
        return EaPlaytime(
            totalMinutes = (totalSeconds / 60).toInt(),
            lastPlayedEpochSeconds = lastSessionMillis?.let { it / 1000 },
        )
    }

    /**
     * One call returns every game's achievements for the account: a map of achievement set id to
     * {name, platform, achievements: {"<id>": {complete, u, name}}}. The set id is the master title
     * id, which is what the library rows are keyed by.
     */
    private suspend fun fetchAchievements(personaId: String, token: String): Map<String, List<Achievement>> {
        if (personaId.isBlank()) return emptyMap()
        val response = get(
            "https://achievements.gameservices.ea.com/achievements/personas/$personaId/all?lang=en_US&metadata=true",
            token,
        )
        val body = response.bodyAsText()
        return parseAchievements(body)
    }

    private suspend fun get(url: String, token: String, accept: String? = null): HttpResponse =
        client.get(url) {
            header("Authorization", "Bearer $token")
            header("AuthToken", token)
            header("X-AuthToken", token)
            accept?.let { header("Accept", it) }
            header(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/125.0 Mobile Safari/537.36",
            )
        }

    private fun apiHost(): String = "https://api1.origin.com"

    companion object {
        fun xmlTag(xml: String, tag: String): String? {
            val open = xml.indexOf("<$tag>")
            if (open < 0) return null
            val close = xml.indexOf("</$tag>", open)
            if (close < 0) return null
            return xml.substring(open + tag.length + 2, close).trim().ifBlank { null }
        }

        fun parseEntitlements(body: String): List<EaEntitlement> {
            val root = runCatching { Json { ignoreUnknownKeys = true; isLenient = true }
                .parseToJsonElement(body).jsonObject }.getOrNull() ?: return emptyList()
            val array = root["entitlements"]?.jsonArray ?: return emptyList()
            return array.mapNotNull { element ->
                val obj = element as? JsonObject ?: return@mapNotNull null
                EaEntitlement(
                    offerId = obj.string("offerId"),
                    productId = obj.string("productId"),
                    masterTitleId = obj.string("masterTitleId"),
                    multiplayerId = obj.string("multiplayerId"),
                    displayName = obj.string("displayName"),
                    entitlementType = obj.string("entitlementType"),
                    pidOwner = obj.string("pidId"),
                )
            }.filter { it.offerId.isNotBlank() || it.masterTitleId.isNotBlank() }
        }

        fun describeFirstEntitlement(body: String): String {
            val keys = runCatching {
                val root = Json { ignoreUnknownKeys = true; isLenient = true }
                    .parseToJsonElement(body).jsonObject
                root["entitlements"]?.jsonArray?.firstOrNull()?.jsonObject?.keys?.joinToString(",")
                    ?: "no entitlements"
            }.getOrDefault("unparsable")
            return "first fields: $keys"
        }

        fun parseAchievements(body: String): Map<String, List<Achievement>> {
            val root = runCatching { Json { ignoreUnknownKeys = true; isLenient = true }
                .parseToJsonElement(body).jsonObject }.getOrNull() ?: return emptyMap()
            val result = mutableMapOf<String, List<Achievement>>()
            for ((titleId, setElement) in root) {
                val set = setElement as? JsonObject ?: continue
                val achievements = set["achievements"]?.jsonObject ?: continue
                val rows = achievements.mapNotNull { (achievementId, raw) ->
                    val obj = raw as? JsonObject ?: return@mapNotNull null
                    val complete = obj["complete"]?.jsonPrimitive?.contentOrNull?.equals("true", true) == true
                    Achievement(
                        id = "${titleId}_$achievementId",
                        title = obj.string("name").ifBlank { "Achievement $achievementId" },
                        description = "",
                        unlocked = complete,
                        unlockedAtLabel = null,
                    )
                }
                if (rows.isNotEmpty()) result[titleId] = rows.sortedByDescending { it.unlocked }
            }
            return result
        }
    }
}

data class EaEntitlement(
    val offerId: String = "",
    val productId: String = "",
    val masterTitleId: String = "",
    val multiplayerId: String = "",
    val displayName: String = "",
    val entitlementType: String = "",
    val pidOwner: String = "",
)

data class EaOfferMeta(
    val displayName: String = "",
    val imageServer: String = "",
    val imagePath: String = "",
    val packArt: String = "",
    val keyArt: String = "",
) {
    fun coverUrl(): String? {
        if (imageServer.isNotBlank() && imagePath.isNotBlank()) return imageServer + imagePath
        return packArt.takeIf { it.isNotBlank() } ?: keyArt.takeIf { it.isNotBlank() }
    }
}

data class EaPlaytime(
    val totalMinutes: Int,
    val lastPlayedEpochSeconds: Long?,
)

private fun JsonObject.string(key: String): String =
    runCatching { this[key]?.jsonPrimitive?.contentOrNull }.getOrNull().orEmpty()
