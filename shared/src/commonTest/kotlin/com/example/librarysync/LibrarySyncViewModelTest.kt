package com.example.librarysync

import com.example.librarysync.data.GogRepository
import com.example.librarysync.data.PersistedAppState
import com.example.librarysync.data.SessionStorage
import com.example.librarysync.data.SteamConfirmationType
import com.example.librarysync.data.SteamPollOutcome
import com.example.librarysync.data.SteamRepository
import com.example.librarysync.data.configureLibrarySyncClient
import com.example.librarysync.domain.model.AppDestination
import com.example.librarysync.domain.model.GamePlatform
import com.example.librarysync.domain.model.GameSortOption
import com.example.librarysync.domain.model.LibraryViewMode
import com.example.librarysync.domain.model.SteamLoginResult
import com.example.librarysync.domain.model.UbisoftSession
import com.example.librarysync.domain.model.formatMinutes
import com.example.librarysync.ui.LibrarySyncViewModel
import com.example.librarysync.ui.theme.ThemeMode
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class InMemorySessionStorage(
    initial: PersistedAppState = PersistedAppState(),
) : SessionStorage {
    var savedState: PersistedAppState = initial
    var cookiesCleared: Boolean = false

    override fun load(): PersistedAppState = savedState

    override fun save(state: PersistedAppState) {
        savedState = state
    }

    override fun clearSteamCookies() {
        cookiesCleared = true
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class LibrarySyncViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createMockSteamRepository(): SteamRepository {
        val config = MockEngineConfig().apply {
            dispatcher = testDispatcher
            addHandler { request ->
            val url = request.url.toString()
            when {
                url.startsWith("https://steamcommunity.com/openid/login") -> {
                    respond(
                        content = "ns:http://specs.openid.net/auth/2.0\nis_valid:true\n",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Text.Plain.toString()),
                    )
                }

                url.contains("/profiles/76561197960435530/?xml=1") -> {
                    respond(
                        content = """
                            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                            <profile>
                                <steamID64>76561197960435530</steamID64>
                                <steamID><![CDATA[Robin]]></steamID>
                                <privacyState>public</privacyState>
                                <avatarFull><![CDATA[https://avatars.fastly.steamstatic.com/test_full.jpg]]></avatarFull>
                            </profile>
                        """.trimIndent(),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Xml.toString()),
                    )
                }

                url.contains("IPlayerService/GetOwnedGames/v1/") -> {
                    respond(
                        content = """
                            {
                              "response": {
                                "game_count": 3,
                                "games": [
                                  {
                                    "appid": 1245620,
                                    "name": "ELDEN RING",
                                    "playtime_forever": 9840,
                                    "playtime_2weeks": 320,
                                    "has_community_visible_stats": true,
                                    "rtime_last_played": 1730000000
                                  },
                                  {
                                    "appid": 1145350,
                                    "name": "Hades II",
                                    "playtime_forever": 3450,
                                    "playtime_2weeks": 120,
                                    "has_community_visible_stats": true,
                                    "rtime_last_played": 1731000000
                                  },
                                  {
                                    "appid": 1030300,
                                    "name": "Hollow Knight: Silksong",
                                    "playtime_forever": 0,
                                    "playtime_2weeks": 0,
                                    "has_community_visible_stats": true,
                                    "rtime_last_played": 0
                                  }
                                ]
                              }
                            }
                        """.trimIndent(),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                }

                url.contains("IPlayerService/GetAchievementsProgress/v1/") -> {
                    // Real Steam Web API returns 405 Method Not Allowed on GET; require POST!
                    if (request.method != io.ktor.http.HttpMethod.Post) {
                        respond(
                            content = "",
                            status = HttpStatusCode.MethodNotAllowed,
                        )
                    } else {
                        respond(
                            content = """
                                {
                                  "response": {
                                    "achievement_progress": [
                                      {
                                        "appid": 1245620,
                                        "unlocked": 42,
                                        "total": 42,
                                        "percentage": 100.0,
                                        "all_unlocked": true
                                      },
                                      {
                                        "appid": 1145350,
                                        "unlocked": 15,
                                        "total": 30,
                                        "percentage": 50.0,
                                        "all_unlocked": false
                                      }
                                    ]
                                  }
                                }
                            """.trimIndent(),
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                        )
                    }
                }

                url.contains("IPlayerService/GetGameAchievements/v1/") && url.contains("appid=1030300") -> {
                    respond(
                        content = """
                            {
                              "response": {
                                "achievements": [
                                  { "internal_name": "ACH_1", "localized_name": "First Step" },
                                  { "internal_name": "ACH_2", "localized_name": "Silk Weaver" }
                                ]
                              }
                            }
                        """.trimIndent(),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                }

                url.contains("IAuthenticationService/GetPasswordRSAPublicKey/v1/") -> {
                    respond(
                        content = """
                            {
                              "response": {
                                "publickey_mod": "a0bfa610ac4a25fed0acd81632b9feb81b58b0c1f219e7c0294fae5a2a3fe8a240d29e8e459a5e5b8272cc961f87bdd5894b54a0c8b5731d9b54ce0d481441d6f6954d396c6a8ecf8d7520efd373c799eca112bb67d32d5c7858a05f3bc4e535ff7de9031ea006a80e5dd642c7ee828311598ca3fcf09e2fec549d508ac7640f318c14cf7c6bc9c724d8621659c29d59b7eea35464d0a121aea0a5b1117833af3068c381930c39a5a9cd1456aea0af95d714ada5b880b24d2e1ac0dde08477e69180af911d6fc7fd073bd5e7a124a96816b9c83868c2bf92a5334e7db785e8753515f5a78025b44a01e90367f4735e02c39b263b4c41413614c0c86778c15b29",
                                "publickey_exp": "010001",
                                "timestamp": "76576650000"
                              }
                            }
                        """.trimIndent(),
                        status = HttpStatusCode.OK,
                        headers = headersOf(
                            HttpHeaders.ContentType to listOf(ContentType.Application.Json.toString()),
                            "X-eresult" to listOf("1"),
                        ),
                    )
                }

                url.contains("IAuthenticationService/BeginAuthSessionViaCredentials/v1/") -> {
                    respond(
                        content = """
                            {
                              "response": {
                                "client_id": "123456789",
                                "request_id": "dGVzdF9yZXF1ZXN0X2lk",
                                "interval": 4.0,
                                "steamid": "76561197960435530",
                                "allowed_confirmations": [
                                  { "confirmation_type": 3 },
                                  { "confirmation_type": 4 }
                                ]
                              }
                            }
                        """.trimIndent(),
                        status = HttpStatusCode.OK,
                        headers = headersOf(
                            HttpHeaders.ContentType to listOf(ContentType.Application.Json.toString()),
                            "X-eresult" to listOf("1"),
                        ),
                    )
                }

                url.contains("IAuthenticationService/UpdateAuthSessionWithSteamGuardCode/v1/") -> {
                    respond(
                        content = """{"response":{}}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(
                            HttpHeaders.ContentType to listOf(ContentType.Application.Json.toString()),
                            "X-eresult" to listOf("1"),
                        ),
                    )
                }

                url.contains("IAuthenticationService/PollAuthSessionStatus/v1/") -> {
                    respond(
                        content = """
                            {
                              "response": {
                                "refresh_token": "eyJhbGciOiJFZERTQSJ9.eyJzdWIiOiI3NjU2MTE5Nzk2MDQzNTUzMCJ9.sig",
                                "access_token": "eyJhbGciOiJFZERTQSJ9.eyJzdWIiOiI3NjU2MTE5Nzk2MDQzNTUzMCJ9.web_sig",
                                "account_name": "robinwalker"
                              }
                            }
                        """.trimIndent(),
                        status = HttpStatusCode.OK,
                        headers = headersOf(
                            HttpHeaders.ContentType to listOf(ContentType.Application.Json.toString()),
                            "X-eresult" to listOf("1"),
                        ),
                    )
                }

                else -> respond(
                    content = "{}",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                )
            }
            }
        }
        val engine = MockEngine(config)
        val client = HttpClient(engine) {
            configureLibrarySyncClient()
        }
        return SteamRepository(client)
    }

    @Test
    fun formatMinutesFormatsHoursAndMinutes() {
        assertEquals("0m", formatMinutes(0))
        assertEquals("45m", formatMinutes(45))
        assertEquals("2.5h", formatMinutes(150))
        assertEquals("164h", formatMinutes(9840))
    }

    @Test
    fun extractAccessTokenFromSteamLoginSecureCookie() {
        val cookieHeader = "sessionid=abc123; steamLoginSecure=76561197960435530%7C%7CeyJhbGciOiJFZERTQSJ9.payload.sig; browserid=999"
        val token = SteamRepository.extractAccessTokenFromCookies(cookieHeader)
        assertEquals("eyJhbGciOiJFZERTQSJ9.payload.sig", token)
    }

    @Test
    fun initialLibraryIsEmptyWithoutPlaceholderGames() = runTest(testDispatcher) {
        val vm = LibrarySyncViewModel(
            steamRepository = createMockSteamRepository(),
            sessionStorage = InMemorySessionStorage(),
        )
        val collectJob = launch { vm.uiState.collect {} }
        advanceUntilIdle()

        assertTrue(vm.uiState.value.allGames.isEmpty())
        assertNull(vm.uiState.value.steamSession)

        collectJob.cancel()
    }

    @Test
    fun gogConnectOpensTheLoginPageNotASheet() = runTest(testDispatcher) {
        val vm = LibrarySyncViewModel(
            steamRepository = createMockSteamRepository(),
            sessionStorage = InMemorySessionStorage(),
        )
        val collectJob = launch { vm.uiState.collect {} }
        advanceUntilIdle()

        vm.openGogLogin()
        advanceUntilIdle()

        // Tapping Connect on GOG must reach the login page view: the sheet stays out of the way.
        assertTrue(vm.uiState.value.showGogWebLoginDialog)
        assertFalse(vm.uiState.value.showGogLoginDialog)

        collectJob.cancel()
    }

    @Test
    fun gogDoneWithoutASessionClosesTheViewAndSaysWhy() = runTest(testDispatcher) {
        val vm = LibrarySyncViewModel(
            steamRepository = createMockSteamRepository(),
            sessionStorage = InMemorySessionStorage(),
        )
        val collectJob = launch { vm.uiState.collect {} }
        advanceUntilIdle()

        vm.openGogWebLogin()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.showGogWebLoginDialog)

        // Done with no GOG session cookie: the view closes and the reason is on the screen, not
        // hidden behind a dialog that stays open.
        vm.reportGogWebLoginError("GOG has not finished signing you in yet.")
        advanceUntilIdle()

        assertFalse(vm.uiState.value.showGogWebLoginDialog)
        assertEquals("GOG has not finished signing you in yet.", vm.uiState.value.errorMessage)

        collectJob.cancel()
    }

    @Test
    fun steamOpenIdLoginVerifiesSyncsAndSortsLibrary() = runTest(testDispatcher) {
        val storage = InMemorySessionStorage()
        val vm = LibrarySyncViewModel(
            steamRepository = createMockSteamRepository(),
            sessionStorage = storage,
        )
        val collectJob = launch { vm.uiState.collect {} }
        advanceUntilIdle()

        vm.completeSteamLogin(
            SteamLoginResult(
                steamId64 = "76561197960435530",
                openIdParams = mapOf(
                    "openid.ns" to "http://specs.openid.net/auth/2.0",
                    "openid.mode" to "id_res",
                    "openid.claimed_id" to "https://steamcommunity.com/openid/id/76561197960435530",
                ),
                communityCookies = "steamLoginSecure=76561197960435530%7C%7Cjwt_token_value",
            ),
        )
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals("Robin", state.steamSession?.personaName)
        assertEquals(3, state.filteredGames.size)
        // Default sort is RECENTLY_PLAYED -> Hades II (1731000000), ELDEN RING (1730000000), Silksong (0)
        assertEquals("Hades II", state.filteredGames[0].title)
        assertEquals(15, state.filteredGames[0].unlockedAchievementsCount)
        assertEquals(30, state.filteredGames[0].totalAchievementsCount)

        // Unplayed backlog game also resolves total achievements upfront without clicking
        val silksong = state.filteredGames.first { it.title == "Hollow Knight: Silksong" }
        assertEquals(0, silksong.unlockedAchievementsCount)
        assertEquals(2, silksong.totalAchievementsCount)

        vm.selectSortOption(GameSortOption.MOST_PLAYED)
        advanceUntilIdle()
        assertEquals("ELDEN RING", vm.uiState.value.filteredGames[0].title)
        assertTrue(vm.uiState.value.filteredGames[0].isPerfected)

        // Disconnect clears games and cookies
        vm.disconnectPlatform(GamePlatform.STEAM)
        advanceUntilIdle()
        assertTrue(vm.uiState.value.allGames.isEmpty())
        assertNull(vm.uiState.value.steamSession)
        assertTrue(storage.cookiesCleared)

        collectJob.cancel()
    }

    @Test
    fun openIdWebsiteUrlAndCallbackParsingExtractsSteamIdAndToken() {
        val loginUrl = SteamRepository.buildOpenIdLoginUrl()
        assertTrue(loginUrl.startsWith("https://steamcommunity.com/openid/login?"))
        assertTrue(loginUrl.contains("openid.mode=checkid_setup"))

        val callbackUrl =
            "https://librarysync.local/steam-callback?openid.ns=http%3A%2F%2Fspecs.openid.net%2Fauth%2F2.0&openid.mode=id_res&openid.claimed_id=https%3A%2F%2Fsteamcommunity.com%2Fopenid%2Fid%2F76561197960435530&openid.sig=abc"
        val cookies = "sessionid=xyz; steamLoginSecure=76561197960435530%7C%7CeyJhbGciOiJFZERTQSJ9.test.sig"
        val parsed = SteamRepository.parseOpenIdCallbackUrl(callbackUrl, cookies)

        assertEquals("76561197960435530", parsed?.steamId64)
        assertEquals("eyJhbGciOiJFZERTQSJ9.test.sig", parsed?.accessToken)
        assertEquals("id_res", parsed?.openIdParams?.get("openid.mode"))
    }

    @Test
    fun existingPersistedLibraryWithoutAchievementsAutoHydratesOnStartup() = runTest(testDispatcher) {
        val storage = InMemorySessionStorage(
            initial = PersistedAppState(
                steamSession = com.example.librarysync.domain.model.SteamSession(
                    steamId64 = "76561197960435530",
                    personaName = "Robin",
                    accessToken = "jwt_token_value",
                ),
                games = listOf(
                    com.example.librarysync.domain.model.Game(
                        id = "steam-1145350",
                        title = "Hades II",
                        platforms = listOf(GamePlatform.STEAM),
                        playtimeMinutes = 3450,
                        lastPlayedLabel = "Today",
                        lastPlayedEpochOrder = 1731000000,
                        steamAppId = 1145350,
                        unlockedAchievementsOverride = null,
                        totalAchievementsOverride = null,
                    ),
                ),
            ),
        )
        val vm = LibrarySyncViewModel(
            steamRepository = createMockSteamRepository(),
            sessionStorage = storage,
        )
        val collectJob = launch { vm.uiState.collect {} }
        advanceUntilIdle()

        val hades = vm.uiState.value.filteredGames.first { it.title == "Hades II" }
        assertEquals(15, hades.unlockedAchievementsCount)
        assertEquals(30, hades.totalAchievementsCount)

        collectJob.cancel()
    }

    @Test
    fun settingsPreferencesPersistAndUpdateState() = runTest(testDispatcher) {
        val storage = InMemorySessionStorage()
        val vm = LibrarySyncViewModel(
            steamRepository = createMockSteamRepository(),
            sessionStorage = storage,
        )
        val collectJob = launch { vm.uiState.collect {} }
        advanceUntilIdle()

        vm.setDestination(AppDestination.SETTINGS)
        vm.setThemeMode(ThemeMode.DARK)
        vm.setDynamicColor(false)
        vm.setCompactMode(true)
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals(AppDestination.SETTINGS, state.destination)
        assertEquals(ThemeMode.DARK, state.themeMode)
        assertFalse(state.dynamicColor)
        assertEquals(LibraryViewMode.COMPACT, state.viewMode)
        assertEquals(ThemeMode.DARK, storage.savedState.themeMode)

        collectJob.cancel()
    }

    @Test
    fun nativeCredentialsAuthEncryptsSubmitsGuardCodeAndPollsToken() = runTest(testDispatcher) {
        val repo = createMockSteamRepository()
        val storage = InMemorySessionStorage()
        val vm = LibrarySyncViewModel(
            steamRepository = repo,
            sessionStorage = storage,
        )
        val collectJob = launch { vm.uiState.collect {} }
        advanceUntilIdle()

        val beginResult = repo.beginCredentialsAuthSession("robinwalker", "MySecretPass123!")
        assertTrue(beginResult.isSuccess)
        val pending = beginResult.getOrThrow()
        assertEquals("76561197960435530", pending.steamId64)
        assertTrue(pending.supportsMobilePush)
        assertTrue(pending.supportsDeviceCode)

        val guardResult = repo.submitSteamGuardCode(
            session = pending,
            code = "x9k2p",
            codeType = SteamConfirmationType.DEVICE_CODE,
        )
        assertTrue(guardResult.isSuccess)

        val pollOutcome = repo.pollAuthSessionStatus(pending).getOrThrow()
        assertTrue(pollOutcome is SteamPollOutcome.Authenticated)

        vm.completeSteamLogin(pollOutcome.loginResult)
        advanceUntilIdle()

        assertEquals("Robin", vm.uiState.value.steamSession?.personaName)
        assertEquals(3, vm.uiState.value.filteredGames.size)

        collectJob.cancel()
    }

    @Test
    fun ubisoftCardShowsTheAvatarAndNameTheRepositoryResolved() = runTest(testDispatcher) {
        val storage = InMemorySessionStorage(
            PersistedAppState(
                ubisoftSession = UbisoftSession(
                    userId = "u-1",
                    profileId = "profile-1",
                    nameOnPlatform = "Seif",
                    ticket = "ticket",
                    avatarUrl = "https://example.com/avatar.png",
                ),
            ),
        )
        val vm = LibrarySyncViewModel(
            steamRepository = createMockSteamRepository(),
            sessionStorage = storage,
        )
        val collectJob = launch { vm.uiState.collect {} }
        advanceUntilIdle()

        val ubisoft = vm.uiState.value.connections.first { it.platform == GamePlatform.UBISOFT }
        assertTrue(ubisoft.isConnected)
        assertEquals("Seif", ubisoft.accountHandle)
        assertEquals("https://example.com/avatar.png", ubisoft.avatarUrl)

        collectJob.cancel()
    }

    @Test
    fun gogDoneFromTheWebViewClosesTheViewAndKeepsTheSession() = runTest(testDispatcher) {
        // Done is tapped inside the GOG web view, which covers the whole screen. If the view stays
        // open, the sign-in runs behind it and the button looks dead. This pins the view closing.
        // The engine runs on the test dispatcher like the Steam one, otherwise the response lands
        // outside advanceUntilIdle() and the test fails for timing rather than for behaviour.
        val gogEngine = MockEngine(
            MockEngineConfig().apply {
                dispatcher = testDispatcher
                addHandler {
                    respond(
                        content = """{"isLoggedIn":true,"userId":"42","username":"Seif"}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(
                            HttpHeaders.ContentType,
                            ContentType.Application.Json.toString(),
                        ),
                    )
                }
            },
        )
        val gogClient = HttpClient(gogEngine) {
            configureLibrarySyncClient()
        }
        val vm = LibrarySyncViewModel(
            steamRepository = createMockSteamRepository(),
            gogRepository = GogRepository(gogClient),
            sessionStorage = InMemorySessionStorage(),
        )
        val collectJob = launch { vm.uiState.collect {} }
        advanceUntilIdle()

        vm.openGogWebLogin()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.showGogWebLoginDialog)

        vm.completeGogLogin("gog-al=session-token")
        advanceUntilIdle()

        assertFalse(vm.uiState.value.showGogWebLoginDialog)
        assertFalse(vm.uiState.value.showGogLoginDialog)
        assertEquals("Seif", vm.uiState.value.gogSession?.username)

        collectJob.cancel()
    }
}
