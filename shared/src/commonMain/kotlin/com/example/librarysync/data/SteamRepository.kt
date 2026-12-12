package com.example.librarysync.data

import com.example.librarysync.domain.model.Achievement
import com.example.librarysync.domain.model.Game
import com.example.librarysync.domain.model.GamePlatform
import com.example.librarysync.domain.model.SteamLoginResult
import com.example.librarysync.domain.model.SteamSession
import com.example.librarysync.domain.model.formatRelativeEpochSeconds
import io.ktor.client.HttpClient
import io.ktor.client.request.forms.FormDataContent
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.Parameters
import io.ktor.http.URLBuilder
import io.ktor.http.isSuccess
import io.ktor.http.parseUrl
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

@Serializable
data class GetOwnedGamesEnvelope(
    val response: GetOwnedGamesResponse = GetOwnedGamesResponse(),
)

@Serializable
data class GetOwnedGamesResponse(
    @SerialName("game_count") val gameCount: Int = 0,
    val games: List<SteamOwnedGameDto> = emptyList(),
)

@Serializable
data class SteamOwnedGameDto(
    val appid: Int,
    val name: String = "",
    @SerialName("playtime_forever") val playtimeForever: Int = 0,
    @SerialName("playtime_2weeks") val playtime2Weeks: Int = 0,
    @SerialName("img_icon_url") val imgIconUrl: String? = null,
    @SerialName("has_community_visible_stats") val hasCommunityVisibleStats: Boolean = false,
    @SerialName("rtime_last_played") val rtimeLastPlayed: Long = 0L,
)

@Serializable
data class GetAchievementsProgressEnvelope(
    val response: GetAchievementsProgressResponse = GetAchievementsProgressResponse(),
)

@Serializable
data class GetAchievementsProgressResponse(
    @SerialName("achievement_progress") val achievementProgress: List<SteamAchievementProgressDto> = emptyList(),
)

@Serializable
data class SteamAchievementProgressDto(
    val appid: Int,
    val unlocked: Int = 0,
    val total: Int = 0,
    val percentage: Float = 0f,
    @SerialName("all_unlocked") val allUnlocked: Boolean = false,
)

@Serializable
private data class GetAchievementsProgressInput(
    @SerialName("steamid") val steamId: String,
    val language: String = "english",
    val appids: List<Int>,
)

@Serializable
private data class GetTopAchievementsInput(
    @SerialName("steamid") val steamId: String,
    val language: String = "english",
    @SerialName("max_achievements") val maxAchievements: Int = 5000,
    val appids: List<Int>,
)

@Serializable
data class GetGameAchievementsEnvelope(
    val response: GetGameAchievementsResponse = GetGameAchievementsResponse(),
)

@Serializable
data class GetGameAchievementsResponse(
    val achievements: List<SteamGameAchievementDto> = emptyList(),
)

@Serializable
data class SteamGameAchievementDto(
    @SerialName("internal_name") val internalName: String = "",
    @SerialName("localized_name") val localizedName: String = "",
    @SerialName("localized_desc") val localizedDesc: String = "",
    val icon: String = "",
    @SerialName("icon_gray") val iconGray: String = "",
    val hidden: Boolean = false,
    @SerialName("player_percent_unlocked") val playerPercentUnlocked: String = "0",
    // The user's achievement state is keyed by this number, not by api name.
    @SerialName("internal_key") val internalKey: Int = 0,
)

@Serializable
data class GetUserAchievementsEnvelope(
    val response: GetUserAchievementsResponse = GetUserAchievementsResponse(),
)

@Serializable
data class GetUserAchievementsResponse(
    val achievements: List<SteamUserAchievementDto> = emptyList(),
    @SerialName("schema_hash") val schemaHash: Long = 0,
)

/** One row of IPlayerService/GetUserAchievements: the signed-in user's state for an app. */
@Serializable
data class SteamUserAchievementDto(
    @SerialName("internal_key") val internalKey: Int = 0,
    val unlocked: Boolean = false,
    @SerialName("unlock_time") val unlockTime: Long = 0,
    @SerialName("progress_int") val progressInt: Int = 0,
)

@Serializable
data class GetTopAchievementsEnvelope(
    val response: GetTopAchievementsResponse = GetTopAchievementsResponse(),
)

@Serializable
data class GetTopAchievementsResponse(
    val games: List<SteamTopAchievementGameDto> = emptyList(),
)

@Serializable
data class SteamTopAchievementGameDto(
    val appid: Int = 0,
    @SerialName("total_achievements") val totalAchievements: Int = 0,
    val achievements: List<SteamTopAchievementItemDto> = emptyList(),
)

@Serializable
data class SteamTopAchievementItemDto(
    val statid: Int = 0,
    val bit: Int = 0,
    val name: String = "",
    val desc: String = "",
    val icon: String = "",
    @SerialName("player_percent_unlocked") val playerPercentUnlocked: String = "0",
)

@Serializable
data class GetPlayerAchievementsEnvelope(
    val playerstats: PlayerStatsDto = PlayerStatsDto(),
)

@Serializable
data class PlayerStatsDto(
    val steamID: String = "",
    val gameName: String = "",
    val achievements: List<PlayerAchievementDto> = emptyList(),
    val success: Boolean = false,
)

@Serializable
data class PlayerAchievementDto(
    val apiname: String = "",
    val achieved: Int = 0,
    val unlocktime: Long = 0L,
    val name: String? = null,
    val description: String? = null,
)

@Serializable
private data class GamesListConfigJson(
    val rgGames: List<CommunityRgGameDto> = emptyList(),
)

@Serializable
private data class CommunityRgGameDto(
    val appid: Int,
    val name: String = "",
    @SerialName("playtime_forever") val playtimeForever: Int = 0,
    @SerialName("playtime_2weeks") val playtime2Weeks: Int = 0,
    @SerialName("last_played") val lastPlayed: Long = 0L,
    @SerialName("has_community_visible_stats") val hasCommunityVisibleStats: Boolean = false,
)

// --- Steam Native IAuthenticationService DTOs ---

@Serializable
private data class RsaKeyEnvelope(
    val response: RsaKeyResponse = RsaKeyResponse(),
)

@Serializable
private data class RsaKeyResponse(
    @SerialName("publickey_mod") val publicKeyMod: String = "",
    @SerialName("publickey_exp") val publicKeyExp: String = "",
    val timestamp: String = "",
)

@Serializable
private data class DeviceDetailsPayload(
    @SerialName("device_friendly_name") val deviceFriendlyName: String = "Library Sync",
    @SerialName("platform_type") val platformType: Int = 2,
)

@Serializable
private data class BeginCredentialsRequestPayload(
    @SerialName("device_friendly_name") val deviceFriendlyName: String = "Library Sync",
    @SerialName("account_name") val accountName: String,
    @SerialName("encrypted_password") val encryptedPassword: String,
    @SerialName("encryption_timestamp") val encryptionTimestamp: String,
    @SerialName("remember_login") val rememberLogin: Boolean = true,
    @SerialName("platform_type") val platformType: Int = 2,
    val persistence: Int = 1,
    @SerialName("website_id") val websiteId: String = "Community",
    @SerialName("device_details") val deviceDetails: DeviceDetailsPayload = DeviceDetailsPayload(),
)

@Serializable
private data class BeginAuthEnvelope(
    val response: BeginAuthResponseDto = BeginAuthResponseDto(),
)

@Serializable
private data class BeginAuthResponseDto(
    @SerialName("client_id") val clientId: String = "",
    @SerialName("request_id") val requestId: String = "",
    val interval: Float = 4f,
    @SerialName("allowed_confirmations") val allowedConfirmations: List<AllowedConfirmationDto> = emptyList(),
    val steamid: String = "",
    @SerialName("extended_error_message") val extendedErrorMessage: String = "",
)

@Serializable
private data class AllowedConfirmationDto(
    @SerialName("confirmation_type") val confirmationType: Int = 1,
    @SerialName("associated_message") val associatedMessage: String = "",
)

@Serializable
private data class UpdateGuardCodeRequestPayload(
    @SerialName("client_id") val clientId: String,
    val steamid: String,
    val code: String,
    @SerialName("code_type") val codeType: Int,
)

@Serializable
private data class PollAuthRequestPayload(
    @SerialName("client_id") val clientId: String,
    @SerialName("request_id") val requestId: String,
)

@Serializable
private data class PollAuthEnvelope(
    val response: PollAuthResponseDto = PollAuthResponseDto(),
)

@Serializable
private data class PollAuthResponseDto(
    @SerialName("new_client_id") val newClientId: String = "",
    @SerialName("new_challenge_url") val newChallengeUrl: String = "",
    @SerialName("refresh_token") val refreshToken: String = "",
    @SerialName("access_token") val accessToken: String = "",
    @SerialName("had_remote_interaction") val hadRemoteInteraction: Boolean = false,
    @SerialName("account_name") val accountName: String = "",
)

@Serializable
private data class FinalizeLoginResponseDto(
    val steamID: String = "",
    val redir: String = "",
    @SerialName("transfer_info") val transferInfo: List<TransferInfoItemDto> = emptyList(),
)

@Serializable
private data class TransferInfoItemDto(
    val url: String = "",
    val params: Map<String, String> = emptyMap(),
)

object SteamConfirmationType {
    const val NONE = 1
    const val EMAIL_CODE = 2
    const val DEVICE_CODE = 3
    const val DEVICE_CONFIRMATION = 4
}

data class SteamGuardConfirmation(
    val type: Int,
    val associatedMessage: String = "",
)

data class SteamPendingAuthSession(
    val accountName: String,
    val steamId64: String,
    val clientId: String,
    val requestId: String,
    val intervalSeconds: Float,
    val confirmations: List<SteamGuardConfirmation>,
) {
    val supportsMobilePush: Boolean
        get() = confirmations.any { it.type == SteamConfirmationType.DEVICE_CONFIRMATION }

    val supportsDeviceCode: Boolean
        get() = confirmations.any { it.type == SteamConfirmationType.DEVICE_CODE }

    val supportsEmailCode: Boolean
        get() = confirmations.any { it.type == SteamConfirmationType.EMAIL_CODE }

    val emailHint: String?
        get() = confirmations.firstOrNull { it.type == SteamConfirmationType.EMAIL_CODE }
            ?.associatedMessage
            ?.takeIf { it.isNotBlank() }

    val requiresGuardStep: Boolean
        get() = confirmations.any {
            it.type == SteamConfirmationType.EMAIL_CODE ||
                it.type == SteamConfirmationType.DEVICE_CODE ||
                it.type == SteamConfirmationType.DEVICE_CONFIRMATION
        }
}

sealed interface SteamPollOutcome {
    data class Pending(
        val newClientId: String? = null,
        val hadRemoteInteraction: Boolean = false,
    ) : SteamPollOutcome

    data class Authenticated(
        val loginResult: SteamLoginResult,
    ) : SteamPollOutcome

    data class Expired(
        val message: String,
    ) : SteamPollOutcome
}

data class SteamProfileInfo(
    val steamId64: String,
    val personaName: String,
    val avatarUrl: String?,
    val isPublic: Boolean,
)

data class SteamGameDetailEnrichment(
    val achievements: List<Achievement>,
    val genres: List<String>,
    val releaseYear: Int?,
    // What each achievement route answered, for the sheet to show while the state is unknown.
    val achievementStateDebug: String? = null,
)

class SteamRepository(
    private val client: HttpClient = createPlatformHttpClient(),
) {

    // --- Native IAuthenticationService Flow ---

    suspend fun beginCredentialsAuthSession(
        accountName: String,
        password: String,
    ): Result<SteamPendingAuthSession> = runCatching {
        val cleanAccount = accountName.trim()
        require(cleanAccount.isNotEmpty()) { "Enter your Steam account name." }
        require(password.isNotEmpty()) { "Enter your Steam password." }

        val rsaHttpResponse = client.get("https://api.steampowered.com/IAuthenticationService/GetPasswordRSAPublicKey/v1/") {
            parameter("account_name", cleanAccount)
        }
        val rsaEResult = rsaHttpResponse.steamEResult()
        if (!rsaHttpResponse.status.isSuccess() || rsaEResult != 1) {
            error("Could not contact Steam authentication server (code $rsaEResult).")
        }

        val rsaKey = steamJson.decodeFromString<RsaKeyEnvelope>(rsaHttpResponse.bodyAsText()).response
        if (rsaKey.publicKeyMod.isBlank() || rsaKey.publicKeyExp.isBlank() || rsaKey.timestamp.isBlank()) {
            error("Steam returned an invalid encryption key. Please try again.")
        }

        val encryptedPassword = encryptSteamPasswordRsaPkcs1(
            password = password,
            modulusHex = rsaKey.publicKeyMod,
            exponentHex = rsaKey.publicKeyExp,
        )

        val requestPayload = BeginCredentialsRequestPayload(
            accountName = cleanAccount,
            encryptedPassword = encryptedPassword,
            encryptionTimestamp = rsaKey.timestamp,
        )

        val authHttpResponse = client.post("https://api.steampowered.com/IAuthenticationService/BeginAuthSessionViaCredentials/v1/") {
            setBody(
                FormDataContent(
                    Parameters.build {
                        append("input_json", steamJson.encodeToString(requestPayload))
                    },
                ),
            )
        }

        val eResult = authHttpResponse.steamEResult()
        val bodyText = authHttpResponse.bodyAsText()
        val parsed = runCatching { steamJson.decodeFromString<BeginAuthEnvelope>(bodyText).response }
            .getOrDefault(BeginAuthResponseDto())

        if (eResult != 1) {
            val message = when (eResult) {
                5, 18 -> "Incorrect Steam account name or password."
                84, 87 -> "Too many sign-in attempts. Please wait a few minutes and try again."
                20, 3 -> "Steam authentication servers are temporarily unavailable."
                else -> parsed.extendedErrorMessage.takeIf { it.isNotBlank() }
                    ?: "Steam sign-in failed (code $eResult)."
            }
            error(message)
        }

        if (parsed.clientId.isBlank() || parsed.requestId.isBlank()) {
            error("Steam did not start an authentication session. Please try again.")
        }

        SteamPendingAuthSession(
            accountName = cleanAccount,
            steamId64 = parsed.steamid,
            clientId = parsed.clientId,
            requestId = parsed.requestId,
            intervalSeconds = parsed.interval.coerceIn(2f, 10f),
            confirmations = parsed.allowedConfirmations.map {
                SteamGuardConfirmation(
                    type = it.confirmationType,
                    associatedMessage = it.associatedMessage,
                )
            },
        )
    }

    suspend fun submitSteamGuardCode(
        session: SteamPendingAuthSession,
        code: String,
        codeType: Int,
    ): Result<Unit> = runCatching {
        val cleanCode = code.trim().uppercase()
        require(cleanCode.length >= 5) { "Enter your 5-character Steam Guard code." }

        val payload = UpdateGuardCodeRequestPayload(
            clientId = session.clientId,
            steamid = session.steamId64,
            code = cleanCode,
            codeType = codeType,
        )

        val response = client.post("https://api.steampowered.com/IAuthenticationService/UpdateAuthSessionWithSteamGuardCode/v1/") {
            setBody(
                FormDataContent(
                    Parameters.build {
                        append("input_json", steamJson.encodeToString(payload))
                    },
                ),
            )
        }

        val eResult = response.steamEResult()
        if (eResult != 1) {
            val message = when (eResult) {
                65, 88 -> "Invalid Steam Guard code. Please check the code and try again."
                9, 27 -> "Your sign-in session expired. Please go back and sign in again."
                84 -> "Too many code attempts. Please wait a moment and try again."
                else -> "Could not verify Steam Guard code (code $eResult)."
            }
            error(message)
        }
    }

    suspend fun pollAuthSessionStatus(
        session: SteamPendingAuthSession,
    ): Result<SteamPollOutcome> = runCatching {
        val payload = PollAuthRequestPayload(
            clientId = session.clientId,
            requestId = session.requestId,
        )

        val response = client.post("https://api.steampowered.com/IAuthenticationService/PollAuthSessionStatus/v1/") {
            setBody(
                FormDataContent(
                    Parameters.build {
                        append("input_json", steamJson.encodeToString(payload))
                    },
                ),
            )
        }

        val eResult = response.steamEResult()
        if (eResult == 9 || eResult == 27) {
            return@runCatching SteamPollOutcome.Expired("Sign-in session timed out. Please try again.")
        }
        if (eResult != 1) {
            error("Steam authentication poll failed (code $eResult).")
        }

        val poll = steamJson.decodeFromString<PollAuthEnvelope>(response.bodyAsText()).response
        if (poll.refreshToken.isNotBlank()) {
            val finalized = finalizeWebCookies(poll.refreshToken)
            val resolvedSteamId = finalized.first
                ?.takeIf { it.isNotBlank() }
                ?: session.steamId64.takeIf { it.isNotBlank() }
                ?: extractSteamIdFromJwt(poll.accessToken)
                ?: extractSteamIdFromJwt(poll.refreshToken)
                ?: error("Steam did not return a SteamID.")

            val cookies = finalized.second
            val cookieToken = extractAccessTokenFromCookies(cookies)
            val bestAccessToken = cookieToken
                ?: poll.accessToken.takeIf { it.isNotBlank() }
                ?: poll.refreshToken

            SteamPollOutcome.Authenticated(
                SteamLoginResult(
                    steamId64 = resolvedSteamId,
                    accountName = poll.accountName.ifBlank { session.accountName },
                    accessToken = bestAccessToken,
                    communityCookies = cookies,
                ),
            )
        } else {
            SteamPollOutcome.Pending(
                newClientId = poll.newClientId.takeIf { it.isNotBlank() },
                hadRemoteInteraction = poll.hadRemoteInteraction,
            )
        }
    }

    private suspend fun finalizeWebCookies(refreshToken: String): Pair<String?, String?> {
        return runCatching {
            val finalizeResp = client.post("https://login.steampowered.com/jwt/finalizelogin") {
                header(HttpHeaders.Origin, "https://steamcommunity.com")
                header(HttpHeaders.Referrer, "https://steamcommunity.com/")
                setBody(
                    FormDataContent(
                        Parameters.build {
                            append("nonce", refreshToken)
                            append("sessionid", "")
                            append("redir", "https://steamcommunity.com/login/home/?goto=")
                        },
                    ),
                )
            }
            if (!finalizeResp.status.isSuccess()) return null to null
            val dto = steamJson.decodeFromString<FinalizeLoginResponseDto>(finalizeResp.bodyAsText())
            val collectedCookies = mutableListOf<String>()

            dto.transferInfo
                .filter { it.url.contains("steamcommunity.com") || it.url.contains("steampowered.com") }
                .forEach { transfer ->
                    runCatching {
                        val setTokenResp = client.post(transfer.url) {
                            setBody(
                                FormDataContent(
                                    Parameters.build {
                                        transfer.params.forEach { (k, v) -> append(k, v) }
                                        if (dto.steamID.isNotBlank()) {
                                            append("steamID", dto.steamID)
                                        }
                                    },
                                ),
                            )
                        }
                        setTokenResp.headers.getAll(HttpHeaders.SetCookie)?.forEach { rawCookie ->
                            val pair = rawCookie.substringBefore(';').trim()
                            if (pair.contains('=') && !pair.endsWith("=deleted")) {
                                collectedCookies.add(pair)
                            }
                        }
                    }
                }

            val cookieHeader = collectedCookies
                .distinctBy { it.substringBefore('=') }
                .joinToString("; ")
                .takeIf { it.isNotBlank() }

            dto.steamID.takeIf { it.isNotBlank() } to cookieHeader
        }.getOrDefault(null to null)
    }

    // --- OpenID & Session Completion ---

    suspend fun verifyOpenIdAssertion(openIdParams: Map<String, String>): Boolean {
        if (openIdParams.isEmpty()) return false
        val response = client.post("https://steamcommunity.com/openid/login") {
            setBody(
                FormDataContent(
                    Parameters.build {
                        openIdParams.forEach { (key, value) ->
                            if (key == "openid.mode") {
                                append(key, "check_authentication")
                            } else {
                                append(key, value)
                            }
                        }
                        if (!openIdParams.containsKey("openid.mode")) {
                            append("openid.mode", "check_authentication")
                        }
                    },
                ),
            )
        }
        if (!response.status.isSuccess()) return false
        val body = response.bodyAsText()
        return body.lines().any { it.trim() == "is_valid:true" }
    }

    suspend fun completeSteamLogin(loginResult: SteamLoginResult): Result<SteamSession> = runCatching {
        if (loginResult.openIdParams.isNotEmpty()) {
            val valid = verifyOpenIdAssertion(loginResult.openIdParams)
            if (!valid) {
                error("Steam OpenID signature verification failed. Please sign in again.")
            }
        }

        val accessToken = loginResult.accessToken
            ?: extractAccessTokenFromCookies(loginResult.communityCookies)

        val resolvedProfile = resolveProfileByIdOrInput(
            rawInput = loginResult.steamId64,
            cookies = loginResult.communityCookies,
            apiKey = loginResult.apiKey,
            fallbackName = loginResult.accountName,
            hasAuthenticatedToken = !accessToken.isNullOrBlank(),
        )

        if (accessToken.isNullOrBlank() && loginResult.apiKey.isNullOrBlank() && !resolvedProfile.isPublic) {
            error("Signed in as ${resolvedProfile.personaName}, but no Steam session token or API key was received.")
        }

        SteamSession(
            steamId64 = resolvedProfile.steamId64,
            personaName = resolvedProfile.personaName,
            avatarUrl = resolvedProfile.avatarUrl,
            accessToken = accessToken,
            apiKey = loginResult.apiKey?.trim()?.takeIf { it.isNotEmpty() },
            communityCookies = loginResult.communityCookies,
            lastSyncedLabel = "Just now",
        )
    }

    suspend fun resolveProfileByIdOrInput(
        rawInput: String,
        cookies: String? = null,
        apiKey: String? = null,
        fallbackName: String? = null,
        hasAuthenticatedToken: Boolean = false,
    ): SteamProfileInfo {
        val cleaned = extractSteamIdentifier(rawInput)
        val isNumericSteamId = cleaned.all { it.isDigit() } && cleaned.length >= 16

        // 1. Try XML profile endpoint (works with session cookies and existing mocks)
        val xmlUrl = if (isNumericSteamId) {
            "https://steamcommunity.com/profiles/$cleaned/?xml=1"
        } else {
            "https://steamcommunity.com/id/$cleaned/?xml=1"
        }

        runCatching {
            val xmlResponse = client.get(xmlUrl) {
                if (!cookies.isNullOrBlank()) {
                    header("Cookie", cookies)
                }
            }
            if (xmlResponse.status.isSuccess()) {
                val parsed = parseSteamProfileXml(xmlResponse.bodyAsText())
                if (parsed != null) return parsed
            }
        }

        // 2. Try fast public ajaxresolveusers endpoint for numeric SteamID64
        if (isNumericSteamId) {
            runCatching {
                val ajaxText = client.get("https://steamcommunity.com/actions/ajaxresolveusers") {
                    parameter("steamids", cleaned)
                }.bodyAsText()
                val arr = steamJson.parseToJsonElement(ajaxText).jsonArray
                val userObj = arr.firstOrNull()?.jsonObject
                val persona = userObj?.get("persona_name")?.jsonPrimitive?.contentOrNull
                val avatarHash = userObj?.get("avatar_url")?.jsonPrimitive?.contentOrNull
                if (!persona.isNullOrBlank()) {
                    val avatarFull = avatarHash
                        ?.takeIf { it.isNotBlank() }
                        ?.let { hash ->
                            if (hash.startsWith("http")) hash
                            else "https://avatars.fastly.steamstatic.com/${hash}_full.jpg"
                        }
                    return SteamProfileInfo(
                        steamId64 = cleaned,
                        personaName = persona,
                        avatarUrl = avatarFull,
                        isPublic = true,
                    )
                }
            }
        }

        // 3. Try ISteamUser/GetPlayerSummaries/v2/ if API key is provided
        if (!apiKey.isNullOrBlank() && isNumericSteamId) {
            runCatching {
                val summaryText = client.get("https://api.steampowered.com/ISteamUser/GetPlayerSummaries/v2/") {
                    parameter("key", apiKey)
                    parameter("steamids", cleaned)
                }.bodyAsText()
                val root = steamJson.parseToJsonElement(summaryText).jsonObject
                val players = root["response"]?.jsonObject?.get("players")?.jsonArray
                val player = players?.firstOrNull()?.jsonObject
                if (player != null) {
                    return SteamProfileInfo(
                        steamId64 = player["steamid"]?.jsonPrimitive?.contentOrNull ?: cleaned,
                        personaName = player["personaname"]?.jsonPrimitive?.contentOrNull ?: cleaned,
                        avatarUrl = player["avatarfull"]?.jsonPrimitive?.contentOrNull,
                        isPublic = (player["communityvisibilitystate"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 1) == 3,
                    )
                }
            }
        }

        // 4. Graceful fallback when authenticated via IAuthenticationService
        if (isNumericSteamId && hasAuthenticatedToken) {
            return SteamProfileInfo(
                steamId64 = cleaned,
                personaName = fallbackName?.takeIf { it.isNotBlank() } ?: cleaned,
                avatarUrl = null,
                isPublic = false,
            )
        }

        error("Could not load Steam profile for \"$rawInput\". Check your Steam ID or sign in with Steam.")
    }

    suspend fun syncSteamLibrary(
        session: SteamSession,
        existingFavorites: Set<String> = emptySet(),
        nowEpochSeconds: Long = currentEpochSeconds(),
    ): Result<List<Game>> = runCatching {
        val ownedGames = fetchOwnedGames(session)
        if (ownedGames.isEmpty()) {
            return@runCatching emptyList()
        }

        val allAppIds = ownedGames.map { it.appid }.distinct()
        val progressByAppId = fetchBatchAchievementProgress(
            session = session,
            appIds = allAppIds,
        ).toMutableMap()

        // Fill total achievement counts for owned games with community stats that weren't
        // included in player progress (e.g. unplayed 0m backlog games or cookie-only sessions).
        val missingStatsGames = ownedGames
            .filter { dto ->
                dto.hasCommunityVisibleStats &&
                    (progressByAppId[dto.appid] == null ||
                        (dto.playtimeForever == 0 && progressByAppId[dto.appid]?.total == 0))
            }
            .take(80)

        if (missingStatsGames.isNotEmpty()) {
            val schemaSemaphore = Semaphore(8)
            val resolvedMissing = coroutineScope {
                missingStatsGames.map { dto ->
                    async {
                        schemaSemaphore.withPermit {
                            if (dto.playtimeForever > 0) {
                                val playerStats = fetchPlayerAchievements(session, dto.appid, mutableListOf())
                                if (!playerStats.isNullOrEmpty()) {
                                    val unlockedCount = playerStats.values.count { it.achieved == 1 }
                                    val totalCount = playerStats.size
                                    return@withPermit SteamAchievementProgressDto(
                                        appid = dto.appid,
                                        unlocked = unlockedCount,
                                        total = totalCount,
                                        allUnlocked = totalCount > 0 && unlockedCount == totalCount,
                                    )
                                }
                            }
                            val schema = fetchGameAchievementSchema(dto.appid)
                            if (schema.isNotEmpty()) {
                                SteamAchievementProgressDto(
                                    appid = dto.appid,
                                    unlocked = 0,
                                    total = schema.size,
                                )
                            } else {
                                null
                            }
                        }
                    }
                }.awaitAll()
            }
            resolvedMissing.filterNotNull().forEach { item ->
                progressByAppId[item.appid] = item
            }
        }

        ownedGames.map { dto ->
            val progress = progressByAppId[dto.appid]
            val gameId = "steam-${dto.appid}"
            val iconUrl = dto.imgIconUrl
                ?.takeIf { it.isNotBlank() }
                ?.let { "https://media.steampowered.com/steamcommunity/public/images/apps/${dto.appid}/$it.jpg" }

            Game(
                id = gameId,
                title = dto.name.ifBlank { "App ${dto.appid}" },
                platforms = listOf(GamePlatform.STEAM),
                playtimeMinutes = dto.playtimeForever,
                recentPlaytimeMinutes = dto.playtime2Weeks,
                lastPlayedLabel = formatRelativeEpochSeconds(dto.rtimeLastPlayed, nowEpochSeconds),
                lastPlayedEpochOrder = dto.rtimeLastPlayed,
                steamAppId = dto.appid,
                unlockedAchievementsOverride = progress?.unlocked ?: 0,
                totalAchievementsOverride = progress?.total ?: 0,
                coverUrl = steamHeaderUrl(dto.appid),
                iconUrl = iconUrl,
                isFavorite = gameId in existingFavorites,
            )
        }
    }

    private suspend fun fetchOwnedGames(session: SteamSession): List<SteamOwnedGameDto> {
        val token = session.accessToken?.takeIf { it.isNotBlank() }
            ?: extractAccessTokenFromCookies(session.communityCookies)
        val apiKey = session.apiKey?.takeIf { it.isNotBlank() }

        if (token != null || apiKey != null) {
            val response = client.get("https://api.steampowered.com/IPlayerService/GetOwnedGames/v1/") {
                if (token != null) {
                    parameter("access_token", token)
                } else if (apiKey != null) {
                    parameter("key", apiKey)
                }
                parameter("steamid", session.steamId64)
                parameter("include_appinfo", "1")
                parameter("include_played_free_games", "1")
                parameter("include_free_sub", "1")
                parameter("skip_unvetted_apps", "false")
                parameter("format", "json")
            }

            if (response.status.isSuccess()) {
                val parsed = steamJson.decodeFromString<GetOwnedGamesEnvelope>(response.bodyAsText())
                if (parsed.response.games.isNotEmpty() || parsed.response.gameCount == 0) {
                    return parsed.response.games
                }
            }
        }

        // Fallback via authenticated Steam Community /games/?tab=all page
        if (!session.communityCookies.isNullOrBlank()) {
            val htmlResponse = client.get("https://steamcommunity.com/profiles/${session.steamId64}/games/?tab=all") {
                header("Cookie", session.communityCookies)
                header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/125.0 Mobile Safari/537.36")
            }
            if (htmlResponse.status.isSuccess()) {
                val html = htmlResponse.bodyAsText()
                val communityGames = parseGamesListFromHtml(html)
                if (communityGames.isNotEmpty()) return communityGames
            }
        }

        error(
            if (token == null && apiKey == null) {
                "Steam session expired or missing API access. Please sign in with Steam again."
            } else {
                "Could not fetch your Steam library. Make sure your Steam session is active or your Game Details are public."
            },
        )
    }

    private suspend fun fetchBatchAchievementProgress(
        session: SteamSession,
        appIds: List<Int>,
    ): Map<Int, SteamAchievementProgressDto> {
        if (appIds.isEmpty()) return emptyMap()
        val token = session.accessToken?.takeIf { it.isNotBlank() }
            ?: extractAccessTokenFromCookies(session.communityCookies)
        val apiKey = session.apiKey?.takeIf { it.isNotBlank() }
        if (token == null && apiKey == null) return emptyMap()

        val batchSemaphore = Semaphore(4)
        val batchResults = coroutineScope {
            appIds.chunked(60).map { batch ->
                async {
                    batchSemaphore.withPermit {
                        fetchSingleBatchAchievementProgress(
                            steamId64 = session.steamId64,
                            token = token,
                            apiKey = apiKey,
                            batch = batch,
                        )
                    }
                }
            }.awaitAll()
        }

        val result = mutableMapOf<Int, SteamAchievementProgressDto>()
        batchResults.flatten().forEach { item ->
            result[item.appid] = item
        }
        return result
    }

    private suspend fun fetchSingleBatchAchievementProgress(
        steamId64: String,
        token: String?,
        apiKey: String?,
        batch: List<Int>,
    ): List<SteamAchievementProgressDto> {
        // 1. Primary endpoint: POST IPlayerService/GetAchievementsProgress/v1/ with input_json
        val primaryItems = runCatching {
            val inputJson = steamJson.encodeToString(
                GetAchievementsProgressInput(
                    steamId = steamId64,
                    language = "english",
                    appids = batch,
                ),
            )
            val response = client.post("https://api.steampowered.com/IPlayerService/GetAchievementsProgress/v1/") {
                setBody(
                    FormDataContent(
                        Parameters.build {
                            if (token != null) {
                                append("access_token", token)
                            } else if (apiKey != null) {
                                append("key", apiKey)
                            }
                            append("input_json", inputJson)
                            append("format", "json")
                        },
                    ),
                )
            }
            if (response.status.isSuccess()) {
                steamJson.decodeFromString<GetAchievementsProgressEnvelope>(response.bodyAsText())
                    .response
                    .achievementProgress
            } else {
                null
            }
        }.getOrNull()

        if (!primaryItems.isNullOrEmpty()) {
            return primaryItems
        }

        // 2. Fallback endpoint: GET IPlayerService/GetTopAchievementsForGames/v1/ with input_json
        return runCatching {
            val topInputJson = steamJson.encodeToString(
                GetTopAchievementsInput(
                    steamId = steamId64,
                    language = "english",
                    maxAchievements = 5000,
                    appids = batch,
                ),
            )
            val response = client.get("https://api.steampowered.com/IPlayerService/GetTopAchievementsForGames/v1/") {
                if (token != null) {
                    parameter("access_token", token)
                } else if (apiKey != null) {
                    parameter("key", apiKey)
                }
                parameter("input_json", topInputJson)
                parameter("format", "json")
            }
            if (!response.status.isSuccess()) return emptyList()
            val envelope = steamJson.decodeFromString<GetTopAchievementsEnvelope>(response.bodyAsText())
            envelope.response.games.map { gameDto ->
                val unlockedCount = gameDto.achievements.size
                val totalCount = gameDto.totalAchievements
                SteamAchievementProgressDto(
                    appid = gameDto.appid,
                    unlocked = unlockedCount,
                    total = totalCount,
                    allUnlocked = totalCount > 0 && unlockedCount >= totalCount,
                )
            }
        }.getOrDefault(emptyList())
    }

    suspend fun fetchGameDetailEnrichment(
        session: SteamSession,
        appId: Int,
        nowEpochSeconds: Long = currentEpochSeconds(),
        expectedUnlockedCount: Int? = null,
    ): Result<SteamGameDetailEnrichment> = runCatching {
        val schemaAchievements = fetchGameAchievementSchema(appId)
        val debug = mutableListOf<String>()

        val playerAchievementsByApiName = fetchPlayerAchievements(session, appId, debug)
        // Keyless routes, in order: the Web API call the community page itself makes (it needs
        // the session token from sign-in, not an API key), then the page's own embedded state.
        val communityState = if (playerAchievementsByApiName == null) {
            fetchAchievementStateFromUserAchievements(session, appId, debug)
                ?: fetchAchievementStateFromCommunityPage(session, appId, debug)
        } else {
            null
        }
        val unlockedTitlesFromTop = if (playerAchievementsByApiName == null && communityState == null) {
            fetchUnlockedAchievementNamesViaTop(session, appId)
        } else {
            emptySet()
        }
        // A source that answers for some achievements but not for others is not a source that
        // says "everything else is locked". Each row carries its own known/unknown flag, and
        // the list is only marked when every row is answered and the total agrees with the
        // unlocked count we already trust from GetAchievementsProgress.
        val mergedAchievements = if (schemaAchievements.isNotEmpty()) {
            schemaAchievements.map { schema ->
                val playerMatch = playerAchievementsByApiName?.get(schema.internalName)
                val communityMatch = communityState?.let { state ->
                    // The payload is keyed by internal_key, so that is the only exact match.
                    // The name keys are kept for payload shapes that use them instead.
                    (schema.internalKey.takeIf { it > 0 }?.let { state[it.toString()] })
                        ?: state[schema.internalName]
                        ?: state[normalizeAchievementKey(schema.internalName)]
                        ?: state[normalizeAchievementKey(schema.localizedName)]
                }
                val topMatch = normalizeAchievementKey(schema.localizedName) in unlockedTitlesFromTop ||
                    normalizeAchievementKey(schema.internalName) in unlockedTitlesFromTop
                val unlocked = when {
                    playerMatch != null -> playerMatch.achieved == 1
                    // Both keyless sources list the achievements the user has, so a row that is
                    // not in the list is locked. A wrong join shows up as a total that does not
                    // match the progress summary, and reconcilePerAchievementState drops it.
                    communityState != null -> communityMatch ?: false
                    else -> topMatch
                }
                val unlockedKnown = playerMatch != null ||
                    communityState != null ||
                    unlockedTitlesFromTop.isNotEmpty()
                val unlockedLabel = playerMatch?.unlocktime
                    ?.takeIf { unlocked && it > 0L }
                    ?.let { formatRelativeEpochSeconds(it, nowEpochSeconds) }

                val rarity = schema.playerPercentUnlocked.toFloatOrNull() ?: 0f
                // Never fall back to the achieved artwork: on a row whose state we do not
                // know, a coloured icon reads as unlocked. No grey icon means no icon.
                val iconFile = if (unlocked) schema.icon else schema.iconGray
                val iconUrl = iconFile.takeIf { it.isNotBlank() }?.let {
                    "https://steamcdn-a.akamaihd.net/steamcommunity/public/images/apps/$appId/$it"
                }

                Achievement(
                    id = "${appId}_${schema.internalName}",
                    title = schema.localizedName.ifBlank { schema.internalName },
                    description = schema.localizedDesc.ifBlank {
                        if (schema.hidden && !unlocked) "Hidden achievement" else ""
                    },
                    unlocked = unlocked,
                    unlockedKnown = unlockedKnown,
                    unlockedAtLabel = unlockedLabel,
                    rarityPercent = rarity,
                    iconUrl = iconUrl,
                )
            }.sortedByDescending { it.unlocked }
        } else if (playerAchievementsByApiName != null) {
            playerAchievementsByApiName.values.map { p ->
                val unlocked = p.achieved == 1
                Achievement(
                    id = "${appId}_${p.apiname}",
                    title = p.name?.ifBlank { p.apiname } ?: p.apiname,
                    description = p.description.orEmpty(),
                    unlocked = unlocked,
                    unlockedAtLabel = p.unlocktime
                        .takeIf { unlocked && it > 0L }
                        ?.let { formatRelativeEpochSeconds(it, nowEpochSeconds) },
                    rarityPercent = 0f,
                )
            }.sortedByDescending { it.unlocked }
        } else {
            emptyList()
        }

        debug += "join: state " + (communityState?.size ?: 0) + " entries, rows " +
            mergedAchievements.size + ", matched " +
            mergedAchievements.count { it.unlockedKnown } + ", unlocked " +
            mergedAchievements.count { it.unlocked } + ", expected " + (expectedUnlockedCount ?: -1) +
            ", keys " + (schemaAchievements.take(3).joinToString(",") { it.internalKey.toString() })

        val storeMeta = fetchStoreMetadata(appId)

        SteamGameDetailEnrichment(
            // A Web API key answers for the user directly, so its rows are taken as they come.
            // The keyless routes are cross-checked against the trusted progress count instead.
            achievements = if (playerAchievementsByApiName == null) {
                reconcilePerAchievementState(mergedAchievements, expectedUnlockedCount)
            } else {
                mergedAchievements
            },
            genres = storeMeta.first,
            releaseYear = storeMeta.second,
            achievementStateDebug = debug.takeIf { it.isNotEmpty() }
                ?.joinToString("\n")
                ?.take(600),
        )
    }

    private suspend fun fetchGameAchievementSchema(appId: Int): List<SteamGameAchievementDto> {
        return runCatching {
            val response = client.get("https://api.steampowered.com/IPlayerService/GetGameAchievements/v1/") {
                parameter("appid", appId)
                parameter("language", "english")
                parameter("format", "json")
            }
            if (!response.status.isSuccess()) return emptyList()
            steamJson.decodeFromString<GetGameAchievementsEnvelope>(response.bodyAsText())
                .response
                .achievements
        }.getOrDefault(emptyList())
    }

    private suspend fun fetchPlayerAchievements(
        session: SteamSession,
        appId: Int,
        debug: MutableList<String>,
    ): Map<String, PlayerAchievementDto>? {
        val apiKey = session.apiKey?.takeIf { it.isNotBlank() }
        if (apiKey == null) {
            debug += "GetPlayerAchievements: skipped, Steam rejects access_token here (key required)"
            return null
        }
        return runCatching {
            val response = client.get("https://api.steampowered.com/ISteamUserStats/GetPlayerAchievements/v1/") {
                // The Web API key is optional: the OpenID login already gives us an access
                // token, and this endpoint accepts it for the signed-in user.
                parameter("key", apiKey)
                parameter("steamid", session.steamId64)
                parameter("appid", appId)
                parameter("l", "english")
            }
            val body = response.bodyAsText()
            debug += "GetPlayerAchievements (key): HTTP " + response.status.value +
                ", body " + scrubSecrets(body).take(200)
            if (!response.status.isSuccess()) return null
            val envelope = steamJson.decodeFromString<GetPlayerAchievementsEnvelope>(body)
            if (!envelope.playerstats.success) return null
            // An empty list is Steam answering with nothing, not with "nothing unlocked".
            envelope.playerstats.achievements.associateBy { it.apiname }.takeIf { it.isNotEmpty() }
        }.getOrNull()
    }

    /**
     * The community achievements page renders from IPlayerService/GetUserAchievements, which it
     * calls with the session's access token and no API key. The token is the JWT inside the
     * steamLoginSecure cookie captured at sign-in, so the app can make the same call.
     *
     * Returns internal_key -> unlocked, or null when the call gave us no state.
     */
    private suspend fun fetchAchievementStateFromUserAchievements(
        session: SteamSession,
        appId: Int,
        debug: MutableList<String>,
    ): Map<String, Boolean>? {
        val cookieToken = extractAccessTokenFromCookies(session.communityCookies)
        val token = session.accessToken?.takeIf { it.isNotBlank() } ?: cookieToken
        debug += "token: " + when {
            token == null -> "none (cookies " + (session.communityCookies?.length ?: 0) + " chars)"
            token === cookieToken -> "from steamLoginSecure cookie, " + token.length + " chars"
            else -> "from sign-in result, " + token.length + " chars"
        }
        if (token == null) return null

        val inputJson = "{\"appid\":$appId,\"steamid\":\"${session.steamId64}\"}"
        val url = "https://api.steampowered.com/IPlayerService/GetUserAchievements/v1/"

        suspend fun attempt(viaHeader: Boolean): Map<String, Boolean>? = runCatching {
            val response = client.get(url) {
                if (viaHeader) {
                    header(HttpHeaders.Authorization, "Bearer $token")
                } else {
                    parameter("access_token", token)
                }
                parameter("input_json", inputJson)
                parameter("format", "json")
            }
            val body = response.bodyAsText()
            val label = if (viaHeader) "GetUserAchievements (Authorization header)" else "GetUserAchievements"
            debug += label + ": HTTP " + response.status.value + ", body " + scrubSecrets(body).take(200)
            if (!response.status.isSuccess()) return null
            val envelope = runCatching {
                steamJson.decodeFromString<GetUserAchievementsEnvelope>(body)
            }.getOrNull() ?: return null
            envelope.response.achievements
                .filter { it.internalKey > 0 }
                .associate { it.internalKey.toString() to it.unlocked }
                .takeIf { it.isNotEmpty() }
        }.getOrNull()

        return attempt(viaHeader = false) ?: attempt(viaHeader = true)
    }

    /**
     * The old /stats/<appid>/?xml=1 page is gone, but the new achievements page still ships
     * its data server-side: the React Query cache embedded in the HTML carries an entry keyed
     * ["achievements", <appid>, "user_achievements", "<steamid>"]. For an anonymous request
     * that object comes back empty, so the page has to be fetched with the cookies captured
     * at sign-in.
     *
     * Returns internal_key (or api name, when the payload uses names) -> unlocked, or null when
     * the page carries no usable state.
     */
    private suspend fun fetchAchievementStateFromCommunityPage(
        session: SteamSession,
        appId: Int,
        debug: MutableList<String>,
    ): Map<String, Boolean>? {
        val cookies = session.communityCookies?.takeIf { it.isNotBlank() }
        if (cookies == null) {
            debug += "community page: no cookies stored"
            return null
        }
        return runCatching {
            val response = client.get("https://steamcommunity.com/profiles/${session.steamId64}/achievements/$appId") {
                header("Cookie", cookies)
                header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/125.0 Mobile Safari/537.36")
                header("Accept-Language", "en-US,en;q=0.9")
            }
            if (!response.status.isSuccess()) {
                debug += "community page: HTTP " + response.status.value
                return null
            }
            val html = response.bodyAsText()
            val parsed = parseCommunityUserAchievements(html, appId)
            debug += "community page: HTTP " + response.status.value + ", " + html.length +
                " chars, entries " + (parsed?.size ?: 0)
            parsed
        }.getOrNull()
    }

    private suspend fun fetchUnlockedAchievementNamesViaTop(
        session: SteamSession,
        appId: Int,
    ): Set<String> {
        val token = session.accessToken?.takeIf { it.isNotBlank() }
            ?: extractAccessTokenFromCookies(session.communityCookies)
        val apiKey = session.apiKey?.takeIf { it.isNotBlank() }
        if (token == null && apiKey == null) return emptySet()

        return runCatching {
            val inputJson = steamJson.encodeToString(
                GetTopAchievementsInput(
                    steamId = session.steamId64,
                    language = "english",
                    maxAchievements = 5000,
                    appids = listOf(appId),
                ),
            )
            val response = client.get("https://api.steampowered.com/IPlayerService/GetTopAchievementsForGames/v1/") {
                if (token != null) {
                    parameter("access_token", token)
                } else if (apiKey != null) {
                    parameter("key", apiKey)
                }
                parameter("input_json", inputJson)
                parameter("format", "json")
            }
            if (!response.status.isSuccess()) return emptySet()
            val envelope = steamJson.decodeFromString<GetTopAchievementsEnvelope>(response.bodyAsText())
            envelope.response.games
                .firstOrNull { it.appid == appId }
                ?.achievements
                ?.flatMap { dto ->
                    listOf(
                        normalizeAchievementKey(dto.name),
                        normalizeAchievementKey(dto.statid.toString()),
                    ).filter { it.isNotBlank() }
                }
                ?.toSet()
                ?: emptySet()
        }.getOrDefault(emptySet())
    }

    /**
     * Steam's older image path (/steam/apps/<appid>/header.jpg) is gone for newer apps:
     * anything published after the store moved to hashed asset paths answers 404 there,
     * which is why those cards fell back to a placeholder. The store API is the only
     * place that knows the current URL for those apps.
     */
    suspend fun resolveCoverUrl(appId: Int): String? = runCatching {
        val response = client.get("https://store.steampowered.com/api/appdetails") {
            parameter("appids", appId)
            parameter("l", "english")
            parameter("filters", "basic")
        }
        if (!response.status.isSuccess()) return null
        val appNode = steamJson.parseToJsonElement(response.bodyAsText()).jsonObject[appId.toString()]?.jsonObject
            ?: return null
        if (appNode["success"]?.jsonPrimitive?.booleanOrNull != true) return null
        val data = appNode["data"]?.jsonObject ?: return null
        data["header_image"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: data["capsule_image"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
    }.getOrNull()

    private suspend fun fetchStoreMetadata(appId: Int): Pair<List<String>, Int?> {
        return runCatching {
            val response = client.get("https://store.steampowered.com/api/appdetails") {
                parameter("appids", appId)
                parameter("l", "english")
            }
            if (!response.status.isSuccess()) return emptyList<String>() to null
            val root = steamJson.parseToJsonElement(response.bodyAsText()).jsonObject
            val appNode = root[appId.toString()]?.jsonObject ?: return emptyList<String>() to null
            if (appNode["success"]?.jsonPrimitive?.booleanOrNull != true) {
                return emptyList<String>() to null
            }
            val data = appNode["data"]?.jsonObject ?: return emptyList<String>() to null
            val genres = data["genres"]?.jsonArray
                ?.mapNotNull { it.jsonObject["description"]?.jsonPrimitive?.contentOrNull }
                ?.take(3)
                ?: emptyList()
            val releaseDateStr = data["release_date"]?.jsonObject
                ?.get("date")?.jsonPrimitive?.contentOrNull
                .orEmpty()
            val year = Regex("""\b(19|20)\d{2}\b""").find(releaseDateStr)?.value?.toIntOrNull()
            genres to year
        }.getOrDefault(emptyList<String>() to null)
    }

    private fun HttpResponse.steamEResult(): Int =
        headers["X-eresult"]?.toIntOrNull()
            ?: headers["x-eresult"]?.toIntOrNull()
            ?: 1

    companion object {
        const val DEFAULT_OPENID_REALM = "https://librarysync.local"
        const val DEFAULT_OPENID_RETURN_TO = "https://librarysync.local/steam-callback"

        fun steamHeaderUrl(appId: Int): String =
            "https://cdn.cloudflare.steamstatic.com/steam/apps/$appId/header.jpg"

        fun buildOpenIdLoginUrl(
            realm: String = DEFAULT_OPENID_REALM,
            returnTo: String = DEFAULT_OPENID_RETURN_TO,
        ): String = URLBuilder("https://steamcommunity.com/openid/login").apply {
            parameters.append("openid.ns", "http://specs.openid.net/auth/2.0")
            parameters.append("openid.mode", "checkid_setup")
            parameters.append("openid.return_to", returnTo)
            parameters.append("openid.realm", realm)
            parameters.append("openid.identity", "http://specs.openid.net/auth/2.0/identifier_select")
            parameters.append("openid.claimed_id", "http://specs.openid.net/auth/2.0/identifier_select")
        }.buildString()

        fun parseOpenIdCallbackUrl(
            callbackUrl: String,
            communityCookies: String? = null,
        ): SteamLoginResult? {
            val parsedUrl = parseUrl(callbackUrl) ?: return null
            val mode = parsedUrl.parameters["openid.mode"]
            if (mode != "id_res") return null

            val openIdParams = mutableMapOf<String, String>()
            parsedUrl.parameters.entries().forEach { (key, values) ->
                if (key.startsWith("openid.") && values.isNotEmpty()) {
                    openIdParams[key] = values.first()
                }
            }

            val claimedId = openIdParams["openid.claimed_id"]
                ?: openIdParams["openid.identity"]
                .orEmpty()
            val steamIdFromClaim = Regex("""/openid/id/(\d+)""")
                .find(claimedId)
                ?.groupValues
                ?.get(1)

            val steamId64 = steamIdFromClaim
                ?: extractSteamIdFromCookies(communityCookies)
                ?: return null

            val accessToken = extractAccessTokenFromCookies(communityCookies)

            return SteamLoginResult(
                steamId64 = steamId64,
                openIdParams = openIdParams,
                accessToken = accessToken,
                communityCookies = communityCookies,
            )
        }

        /**
         * Pulls the user's achievement state out of the achievements page HTML.
         *
         * The page embeds its React Query cache as a JS string, so the JSON arrives escaped.
         * The state object sits immediately before its queryKey, which is the only reliable
         * way to find the right entry. Returns api-name -> unlocked, or null when the payload
         * carries no state at all (anonymous fetch, private profile, unknown shape).
         */
        fun parseCommunityUserAchievements(html: String, appId: Int): Map<String, Boolean>? {
            if (html.isBlank()) return null
            var unescaped = html
            repeat(2) { unescaped = unescaped.replace("\\\"", "\"") }

            val keyIndex = unescaped.indexOf("\"user_achievements\"")
            if (keyIndex < 0) return null

            val dataIndex = unescaped.lastIndexOf("\"data\":", keyIndex)
            if (dataIndex < 0) return null
            val objectStart = unescaped.indexOf('{', dataIndex)
            if (objectStart < 0 || objectStart > keyIndex) return null

            var depth = 0
            var objectEnd = -1
            for (i in objectStart until unescaped.length) {
                when (unescaped[i]) {
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) {
                            objectEnd = i
                            break
                        }
                    }
                }
            }
            if (objectEnd < 0) return null

            val payload = runCatching {
                steamJson.parseToJsonElement(unescaped.substring(objectStart, objectEnd + 1)).jsonObject
            }.getOrNull() ?: return null

            val achievementsNode = payload["achievements"] ?: return null
            val result = mutableMapOf<String, Boolean>()

            fun readState(node: JsonElement): Boolean? {
                val obj = node as? JsonObject ?: return null
                val direct = obj["earned"] ?: obj["achieved"] ?: obj["unlocked"] ?: obj["is_earned"]
                direct?.jsonPrimitive?.booleanOrNull?.let { return it }
                for (field in listOf("earned_time", "unlock_time", "unlocktime", "time")) {
                    val value = obj[field]?.jsonPrimitive?.contentOrNull?.toLongOrNull()
                    if (value != null) return value > 0L
                }
                return null
            }

            fun record(name: String?, state: Boolean, internalKey: String? = null) {
                val cleaned = name?.takeIf { it.isNotBlank() }
                if (cleaned != null) {
                    result[cleaned] = state
                    result[normalizeAchievementKey(cleaned)] = state
                }
                // The page keys this map by internal_key, which is how the schema is matched.
                internalKey?.takeIf { it.isNotBlank() }?.let { result[it] = state }
            }

            when (achievementsNode) {
                is JsonObject -> {
                    achievementsNode.forEach { (name, value) ->
                        val state = when {
                            value is JsonPrimitive ->
                                value.booleanOrNull ?: value.contentOrNull?.toLongOrNull()?.let { it > 0L }
                            else -> readState(value)
                        }
                        if (state != null) {
                            record(
                                name = name,
                                state = state,
                                internalKey = (value as? JsonObject)
                                    ?.get("internal_key")
                                    ?.jsonPrimitive
                                    ?.contentOrNull,
                            )
                        }
                    }
                }
                is JsonArray -> {
                    achievementsNode.forEach { element ->
                        val obj = element as? JsonObject ?: return@forEach
                        val name = obj["apiname"]?.jsonPrimitive?.contentOrNull
                            ?: obj["api_name"]?.jsonPrimitive?.contentOrNull
                            ?: obj["name"]?.jsonPrimitive?.contentOrNull
                        val state = readState(obj)
                        if (state != null) {
                            record(
                                name = name,
                                state = state,
                                internalKey = obj["internal_key"]?.jsonPrimitive?.contentOrNull,
                            )
                        }
                    }
                }
                else -> return null
            }

            return result.takeIf { it.isNotEmpty() }
        }

        @OptIn(ExperimentalEncodingApi::class)
        fun extractSteamIdFromJwt(jwt: String?): String? {
            if (jwt.isNullOrBlank()) return null
            val parts = jwt.split('.')
            if (parts.size < 2) return null
            return runCatching {
                val payloadPart = parts[1]
                val padded = payloadPart + "=".repeat((4 - payloadPart.length % 4) % 4)
                val jsonBytes = Base64.UrlSafe.decode(padded)
                val obj = steamJson.parseToJsonElement(jsonBytes.decodeToString()).jsonObject
                obj["sub"]?.jsonPrimitive?.contentOrNull?.takeIf { it.all(Char::isDigit) }
            }.getOrNull()
        }

        fun extractSteamIdFromCookies(cookies: String?): String? {
            if (cookies.isNullOrBlank()) return null
            val pairs = cookies.split(";").map { it.trim() }
            val loginCookie = pairs.firstOrNull { it.startsWith("steamLoginSecure=") } ?: return null
            val rawValue = loginCookie.substringAfter("steamLoginSecure=").trim()
            val decoded = percentDecode(rawValue)
            val steamId = decoded.substringBefore("||", "").trim()
            return steamId.takeIf { it.length >= 16 && it.all(Char::isDigit) }
                ?: extractSteamIdFromJwt(extractAccessTokenFromCookies(cookies))
        }

        fun extractAccessTokenFromCookies(cookies: String?): String? {
            if (cookies.isNullOrBlank()) return null
            val pairs = cookies.split(";").map { it.trim() }
            val loginCookie = pairs.firstOrNull { it.startsWith("steamLoginSecure=") } ?: return null
            val rawValue = loginCookie.substringAfter("steamLoginSecure=").trim()
            val decoded = percentDecode(rawValue)
            val separatorIndex = decoded.indexOf("||")
            if (separatorIndex == -1) return null
            return decoded.substring(separatorIndex + 2).takeIf { it.isNotBlank() }
        }

        fun extractSteamIdentifier(rawInput: String): String {
            val trimmed = rawInput.trim().trimEnd('/')
            val profilesMatch = Regex("""steamcommunity\.com/profiles/(\d+)""").find(trimmed)
            if (profilesMatch != null) return profilesMatch.groupValues[1]
            val idMatch = Regex("""steamcommunity\.com/id/([^/?#]+)""").find(trimmed)
            if (idMatch != null) return idMatch.groupValues[1]
            return trimmed
        }

        fun parseSteamProfileXml(xml: String): SteamProfileInfo? {
            val steamId64 = extractXmlTag(xml, "steamID64") ?: return null
            val personaName = extractXmlTag(xml, "steamID") ?: steamId64
            val avatarFull = extractXmlTag(xml, "avatarFull")
            val privacyState = extractXmlTag(xml, "privacyState")
            return SteamProfileInfo(
                steamId64 = steamId64,
                personaName = personaName,
                avatarUrl = avatarFull,
                isPublic = privacyState.equals("public", ignoreCase = true),
            )
        }

        fun parseGamesListFromHtml(html: String): List<SteamOwnedGameDto> {
            val attrRegex = Regex("""data-profile-gameslist="([^"]+)"""")
            val encodedJson = attrRegex.find(html)?.groupValues?.get(1) ?: return emptyList()
            val unescaped = htmlUnescape(encodedJson)
            return runCatching {
                steamJson.decodeFromString<GamesListConfigJson>(unescaped).rgGames.map {
                    SteamOwnedGameDto(
                        appid = it.appid,
                        name = it.name,
                        playtimeForever = it.playtimeForever,
                        playtime2Weeks = it.playtime2Weeks,
                        rtimeLastPlayed = it.lastPlayed,
                        hasCommunityVisibleStats = it.hasCommunityVisibleStats,
                    )
                }
            }.getOrDefault(emptyList())
        }

        private fun extractXmlTag(xml: String, tag: String): String? {
            val regex = Regex("""<$tag>(?:\s*<!\[CDATA\[([\s\S]*?)]]>\s*|([^<]*))</$tag>""")
            val match = regex.find(xml) ?: return null
            val value = match.groupValues[1].ifEmpty { match.groupValues[2] }.trim()
            return value.takeIf { it.isNotEmpty() }
        }

        private fun htmlUnescape(input: String): String = input
            .replace("&quot;", "\"")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&#39;", "'")

        private fun percentDecode(input: String): String {
            val out = StringBuilder(input.length)
            var i = 0
            while (i < input.length) {
                val c = input[i]
                if (c == '%' && i + 2 < input.length) {
                    val hex = input.substring(i + 1, i + 3).toIntOrNull(16)
                    if (hex != null) {
                        out.append(hex.toChar())
                        i += 3
                        continue
                    }
                }
                out.append(c)
                i++
            }
            return out.toString()
        }

        /**
         * Keeps the per-row unlocked flags only when every row was answered and, when we know
         * the unlocked count from GetAchievementsProgress, when the two agree.
         *
         * A keyless source that answers for nothing, or for a different set of achievements
         * than the schema lists, must not turn into "you have unlocked none of these". When the
         * flags cannot be trusted the rows go back to unknown, and the sheet shows the counts
         * it already trusts instead of a wrong zero.
         */
        fun reconcilePerAchievementState(
            achievements: List<Achievement>,
            expectedUnlockedCount: Int?,
        ): List<Achievement> {
            if (achievements.isEmpty()) return achievements
            val everyRowAnswered = achievements.all { it.unlockedKnown }
            val agreesWithTrustedCount = expectedUnlockedCount == null ||
                achievements.count { it.unlocked } == expectedUnlockedCount
            return if (everyRowAnswered && agreesWithTrustedCount) {
                achievements
            } else {
                achievements.map { it.copy(unlocked = false, unlockedKnown = false) }
            }
        }

        /** Diagnostics are screenshotted, so strip anything shaped like a credential. */
        fun scrubSecrets(text: String): String = text.replace(
            Regex("(?i)(access_token|refresh_token|token|key|ticket|sessionid|steamLoginSecure)\"?\\s*[:=]\\s*\"?[^&,\"\\s}]+"),
            "$1=REDACTED",
        )

        private fun normalizeAchievementKey(name: String): String =
            name.trim().lowercase().replace(Regex("[^a-z0-9]"), "")
    }
}
