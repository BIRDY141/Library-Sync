package com.example.librarysync.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.librarysync.data.PersistedAppState
import com.example.librarysync.data.SessionStorage
import com.example.librarysync.data.SteamRepository
import com.example.librarysync.data.GogRepository
import com.example.librarysync.data.createPlatformSessionStorage
import com.example.librarysync.domain.model.AppDestination
import com.example.librarysync.domain.model.Game
import com.example.librarysync.domain.model.GamePlatform
import com.example.librarysync.domain.model.GameSortOption
import com.example.librarysync.domain.model.LibraryViewMode
import com.example.librarysync.domain.model.PlatformConnection
import com.example.librarysync.domain.model.SteamLoginResult
import com.example.librarysync.domain.model.SteamSession
import com.example.librarysync.domain.model.GogSession
import com.example.librarysync.ui.theme.ThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LibraryUiState(
    val destination: AppDestination = AppDestination.LIBRARY,
    val allGames: List<Game> = emptyList(),
    val filteredGames: List<Game> = emptyList(),
    val connections: List<PlatformConnection> = emptyList(),
    val steamSession: SteamSession? = null,
    val gogSession: GogSession? = null,
    val selectedPlatforms: Set<GamePlatform> = emptySet(),
    val sortOption: GameSortOption = GameSortOption.RECENTLY_PLAYED,
    val viewMode: LibraryViewMode = LibraryViewMode.CARDS,
    val searchQuery: String = "",
    val isSearchExpanded: Boolean = false,
    val selectedGame: Game? = null,
    val isSyncingAll: Boolean = false,
    val showSteamLoginDialog: Boolean = false,
    val errorMessage: String? = null,
    val platformGameCounts: Map<GamePlatform, Int> = emptyMap(),
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
)

private data class UiPreferences(
    val selectedPlatforms: Set<GamePlatform>,
    val sortOption: GameSortOption,
    val viewMode: LibraryViewMode,
    val searchQuery: String,
    val isSearchExpanded: Boolean,
    val themeMode: ThemeMode,
    val dynamicColor: Boolean,
)

class LibrarySyncViewModel(
    val steamRepository: SteamRepository = SteamRepository(),
    val gogRepository: GogRepository = GogRepository(),
    private val sessionStorage: SessionStorage = createPlatformSessionStorage(),
) : ViewModel() {

    private val initialPersisted = sessionStorage.load()

    private val gamesFlow = MutableStateFlow(initialPersisted.games)
    private val steamSessionFlow = MutableStateFlow(initialPersisted.steamSession)
    private val gogSessionFlow = MutableStateFlow(initialPersisted.gogSession)
    private val destinationFlow = MutableStateFlow(AppDestination.LIBRARY)
    private val selectedPlatformsFlow = MutableStateFlow<Set<GamePlatform>>(emptySet())
    private val sortOptionFlow = MutableStateFlow(GameSortOption.RECENTLY_PLAYED)
    private val viewModeFlow = MutableStateFlow(initialPersisted.viewMode)
    private val searchQueryFlow = MutableStateFlow("")
    private val isSearchExpandedFlow = MutableStateFlow(false)
    private val selectedGameIdFlow = MutableStateFlow<String?>(null)
    private val isSyncingSteamFlow = MutableStateFlow(false)
    private val isSyncingGogFlow = MutableStateFlow(false)
    private val showSteamLoginDialogFlow = MutableStateFlow(false)
    private val errorMessageFlow = MutableStateFlow<String?>(null)
    private val themeModeFlow = MutableStateFlow(initialPersisted.themeMode)
    private val dynamicColorFlow = MutableStateFlow(initialPersisted.dynamicColor)

    private val prefsFlow = combine(
        selectedPlatformsFlow,
        sortOptionFlow,
        viewModeFlow,
        searchQueryFlow,
        isSearchExpandedFlow,
    ) { platforms, sortOption, viewMode, query, expanded ->
        UiPreferences(
            selectedPlatforms = platforms,
            sortOption = sortOption,
            viewMode = viewMode,
            searchQuery = query,
            isSearchExpanded = expanded,
            themeMode = themeModeFlow.value,
            dynamicColor = dynamicColorFlow.value,
        )
    }.combine(themeModeFlow) { prefs, theme ->
        prefs.copy(themeMode = theme)
    }.combine(dynamicColorFlow) { prefs, dynamic ->
        prefs.copy(dynamicColor = dynamic)
    }

    val uiState: StateFlow<LibraryUiState> = combine(
        gamesFlow,
        steamSessionFlow,
        gogSessionFlow,
        destinationFlow,
        prefsFlow,
        selectedGameIdFlow,
        isSyncingSteamFlow,
        isSyncingGogFlow,
        showSteamLoginDialogFlow,
        errorMessageFlow,
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val games = values[0] as List<Game>
        val steamSession = values[1] as SteamSession?
        val gogSession = values[2] as GogSession?
        val destination = values[3] as AppDestination
        val prefs = values[4] as UiPreferences
        val selectedGameId = values[5] as String?
        val isSyncingSteam = values[6] as Boolean
        val isSyncingGog = values[7] as Boolean
        val showSteamLogin = values[8] as Boolean
        val errorMessage = values[9] as String?

        buildUiState(
            games = games,
            steamSession = steamSession,
            gogSession = gogSession,
            destination = destination,
            prefs = prefs,
            selectedGameId = selectedGameId,
            isSyncingSteam = isSyncingSteam,
            isSyncingGog = isSyncingGog,
            showSteamLogin = showSteamLogin,
            errorMessage = errorMessage,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = buildUiState(
            games = initialPersisted.games,
            steamSession = initialPersisted.steamSession,
            gogSession = initialPersisted.gogSession,
            destination = AppDestination.LIBRARY,
            prefs = UiPreferences(
                selectedPlatforms = emptySet(),
                sortOption = GameSortOption.RECENTLY_PLAYED,
                viewMode = initialPersisted.viewMode,
                searchQuery = "",
                isSearchExpanded = false,
                themeMode = initialPersisted.themeMode,
                dynamicColor = initialPersisted.dynamicColor,
            ),
            selectedGameId = null,
            isSyncingSteam = false,
            isSyncingGog = false,
            showSteamLogin = false,
            errorMessage = null,
        ),
    )

    init {
        val persistedSession = initialPersisted.steamSession
        val persistedGames = initialPersisted.games
        val needsAchievementSync = persistedGames.isEmpty() ||
            persistedGames.any { it.totalAchievementsOverride == null }
        if (persistedSession != null && needsAchievementSync) {
            syncAllConnected()
        }
    }

    private fun buildUiState(
        games: List<Game>,
        steamSession: SteamSession?,
        gogSession: GogSession?,
        destination: AppDestination,
        prefs: UiPreferences,
        selectedGameId: String?,
        isSyncingSteam: Boolean,
        isSyncingGog: Boolean,
        showSteamLogin: Boolean,
        errorMessage: String?,
    ): LibraryUiState {
        val connections = GamePlatform.supported.map { platform ->
            when (platform) {
                GamePlatform.STEAM -> PlatformConnection(
                    platform = GamePlatform.STEAM,
                    isConnected = steamSession != null,
                    accountHandle = steamSession?.personaName,
                    accountId = steamSession?.steamId64,
                    avatarUrl = steamSession?.avatarUrl,
                    lastSyncedLabel = steamSession?.lastSyncedLabel,
                    isSyncing = isSyncingSteam,
                )
                GamePlatform.GOG -> PlatformConnection(
                    platform = platform,
                    isConnected = gogSession != null,
                    accountHandle = gogSession?.username,
                    accountId = gogSession?.accountId,
                    avatarUrl = gogSession?.avatarUrl,
                    lastSyncedLabel = gogSession?.lastSyncedLabel,
                    isSyncing = isSyncingGog,
                )
                else -> PlatformConnection(platform = platform, isConnected = false)
            }
        }

        val connectedSet = connections.filter { it.isConnected }.map { it.platform }.toSet()

        val visibleGamesByConnection = games.filter { game ->
            game.platforms.any { it in connectedSet }
        }

        val platformCounts = GamePlatform.supported.associateWith { platform ->
            if (platform !in connectedSet) 0
            else visibleGamesByConnection.count { platform in it.platforms }
        }

        val filtered = visibleGamesByConnection
            .asSequence()
            .filter { game ->
                prefs.selectedPlatforms.isEmpty() ||
                    game.platforms.any { it in prefs.selectedPlatforms }
            }
            .filter { game ->
                val q = prefs.searchQuery.trim()
                if (q.isEmpty()) true
                else {
                    game.title.contains(q, ignoreCase = true) ||
                        game.genres.any { it.contains(q, ignoreCase = true) } ||
                        game.platforms.any { it.displayName.contains(q, ignoreCase = true) }
                }
            }
            .let { seq ->
                when (prefs.sortOption) {
                    GameSortOption.RECENTLY_PLAYED ->
                        seq.sortedByDescending { it.lastPlayedEpochOrder }
                    GameSortOption.MOST_PLAYED ->
                        seq.sortedByDescending { it.playtimeMinutes }
                    GameSortOption.ACHIEVEMENT_PROGRESS ->
                        seq.sortedByDescending { it.achievementProgress }
                    GameSortOption.TITLE_AZ ->
                        seq.sortedBy { it.title.lowercase() }
                }
            }
            .toList()

        return LibraryUiState(
            destination = destination,
            allGames = visibleGamesByConnection,
            filteredGames = filtered,
            connections = connections,
            steamSession = steamSession,
            gogSession = gogSession,
            selectedPlatforms = prefs.selectedPlatforms.intersect(connectedSet),
            sortOption = prefs.sortOption,
            viewMode = prefs.viewMode,
            searchQuery = prefs.searchQuery,
            isSearchExpanded = prefs.isSearchExpanded,
            selectedGame = visibleGamesByConnection.find { it.id == selectedGameId },
            isSyncingAll = isSyncingSteam || isSyncingGog,
            showSteamLoginDialog = showSteamLogin,
            errorMessage = errorMessage,
            platformGameCounts = platformCounts,
            themeMode = prefs.themeMode,
            dynamicColor = prefs.dynamicColor,
        )
    }

    private fun persistCurrentState() {
        sessionStorage.save(
            PersistedAppState(
                steamSession = steamSessionFlow.value,
                gogSession = gogSessionFlow.value,
                games = gamesFlow.value,
                themeMode = themeModeFlow.value,
                dynamicColor = dynamicColorFlow.value,
                viewMode = viewModeFlow.value,
            ),
        )
    }

    fun setDestination(destination: AppDestination) {
        destinationFlow.value = destination
    }

    fun selectAllPlatforms() {
        selectedPlatformsFlow.value = emptySet()
    }

    fun togglePlatformFilter(platform: GamePlatform) {
        selectedPlatformsFlow.update { current ->
            if (platform in current) current - platform else current + platform
        }
    }

    fun selectSortOption(option: GameSortOption) {
        sortOptionFlow.value = option
    }

    fun setCompactMode(compact: Boolean) {
        viewModeFlow.value = if (compact) LibraryViewMode.COMPACT else LibraryViewMode.CARDS
        persistCurrentState()
    }

    fun setThemeMode(mode: ThemeMode) {
        themeModeFlow.value = mode
        persistCurrentState()
    }

    fun setDynamicColor(enabled: Boolean) {
        dynamicColorFlow.value = enabled
        persistCurrentState()
    }

    fun setSearchExpanded(expanded: Boolean) {
        isSearchExpandedFlow.value = expanded
        if (!expanded) {
            searchQueryFlow.value = ""
        }
    }

    fun onSearchQueryChange(query: String) {
        searchQueryFlow.value = query
    }

    fun dismissError() {
        errorMessageFlow.value = null
    }

    private suspend fun performGogSync(session: GogSession) {
        val existingFavorites = gamesFlow.value.filter { it.isFavorite }.map { it.id }.toSet()
        
        val syncResult = gogRepository.syncGogLibrary(
            session = session,
            existingFavorites = existingFavorites,
        )

        syncResult.fold(
            onSuccess = { gogGames ->
                gamesFlow.update { current ->
                    val otherGames = current.filterNot { GamePlatform.GOG in it.platforms }
                    otherGames + gogGames
                }
                gogSessionFlow.value = session.copy(lastSyncedLabel = "Just now")
                persistCurrentState()
            },
            onFailure = { error ->
                errorMessageFlow.value = "Failed to sync GOG: ${error.message}"
            }
        )
        isSyncingGogFlow.value = false
    }

    fun openSteamLogin() {
        errorMessageFlow.value = null
        showSteamLoginDialogFlow.value = true
    }

    fun dismissSteamLogin() {
        showSteamLoginDialogFlow.value = false
    }

    fun reportSteamLoginError(message: String) {
        showSteamLoginDialogFlow.value = false
        errorMessageFlow.value = message
    }

    fun completeSteamLogin(loginResult: SteamLoginResult) {
        showSteamLoginDialogFlow.value = false
        if (isSyncingSteamFlow.value) return

        viewModelScope.launch {
            isSyncingSteamFlow.value = true
            errorMessageFlow.value = null

            val existingApiKey = steamSessionFlow.value?.apiKey
            val resolvedResult = steamRepository.completeSteamLogin(
                if (loginResult.apiKey.isNullOrBlank() && !existingApiKey.isNullOrBlank()) {
                    loginResult.copy(apiKey = existingApiKey)
                } else {
                    loginResult
                },
            )

            resolvedResult.fold(
                onSuccess = { session ->
                    steamSessionFlow.value = session
                    persistCurrentState()
                    performSteamSync(session)
                },
                onFailure = { throwable ->
                    errorMessageFlow.value = throwable.message ?: "Steam sign-in failed."
                    isSyncingSteamFlow.value = false
                },
            )
        }
    }

    fun updateSteamApiKey(apiKey: String) {
        val current = steamSessionFlow.value ?: return
        val updated = current.copy(apiKey = apiKey.trim().takeIf { it.isNotEmpty() })
        steamSessionFlow.value = updated
        persistCurrentState()
        syncAllConnected()
    }

    fun syncPlatform(platform: GamePlatform) {
        if (platform == GamePlatform.STEAM) {
            val session = steamSessionFlow.value ?: return
            if (isSyncingSteamFlow.value) return
            viewModelScope.launch {
                isSyncingSteamFlow.value = true
                errorMessageFlow.value = null
                performSteamSync(session)
            }
        } else if (platform == GamePlatform.GOG) {
            val session = gogSessionFlow.value
            if (isSyncingGogFlow.value) return
            viewModelScope.launch {
                isSyncingGogFlow.value = true
                errorMessageFlow.value = null
                if (session == null) {
                    isSyncingGogFlow.value = false
                    errorMessageFlow.value = "GOG is not connected yet."
                    return@launch
                }
                performGogSync(session)
            }
        }
    }

    fun syncAllConnected() {
        val steam = steamSessionFlow.value
        val gog = gogSessionFlow.value
        
        if (steam != null) syncPlatform(GamePlatform.STEAM)
        if (gog != null) syncPlatform(GamePlatform.GOG)
    }

    private suspend fun performSteamSync(session: SteamSession) {
        val existingFavorites = gamesFlow.value.filter { it.isFavorite }.map { it.id }.toSet()
        val existingDetails = gamesFlow.value
            .filter { it.achievementsLoaded }
            .associateBy { it.id }

        val syncResult = steamRepository.syncSteamLibrary(
            session = session,
            existingFavorites = existingFavorites,
        )

        syncResult.fold(
            onSuccess = { fetchedGames ->
                val mergedGames = fetchedGames.map { game ->
                    val cached = existingDetails[game.id]
                    if (cached != null &&
                        cached.unlockedAchievementsCount == game.unlockedAchievementsCount &&
                        cached.totalAchievementsCount == game.totalAchievementsCount
                    ) {
                        game.copy(
                            achievements = cached.achievements,
                            achievementsLoaded = true,
                            genres = cached.genres,
                            releaseYear = cached.releaseYear,
                        )
                    } else {
                        game
                    }
                }
                // Replace only this platform's games. Assigning the whole list here used to
                // drop every other platform's games on each Steam sync.
                gamesFlow.update { current ->
                    current.filterNot { GamePlatform.STEAM in it.platforms } + mergedGames
                }
                steamSessionFlow.value = session.copy(lastSyncedLabel = "Just now")
                persistCurrentState()
            },
            onFailure = { throwable ->
                errorMessageFlow.value = throwable.message ?: "Failed to sync Steam library."
            },
        )
        isSyncingSteamFlow.value = false
    }

    fun disconnectPlatform(platform: GamePlatform) {
        if (platform != GamePlatform.STEAM) return
        steamSessionFlow.value = null
        gamesFlow.update { current -> current.filterNot { GamePlatform.STEAM in it.platforms } }
        selectedGameIdFlow.value = null
        selectedPlatformsFlow.update { it - GamePlatform.STEAM }
        errorMessageFlow.value = null
        sessionStorage.clearSteamCookies()
        persistCurrentState()
    }

    fun openGameDetail(gameId: String) {
        selectedGameIdFlow.value = gameId
        val game = gamesFlow.value.find { it.id == gameId } ?: return
        val session = steamSessionFlow.value ?: return
        val appId = game.steamAppId ?: return

        if (game.achievementsLoaded || game.isAchievementsLoading) return

        viewModelScope.launch {
            gamesFlow.update { list ->
                list.map {
                    if (it.id == gameId) it.copy(isAchievementsLoading = true) else it
                }
            }

            val enrichmentResult = steamRepository.fetchGameDetailEnrichment(
                session = session,
                appId = appId,
                // The unlocked count from the progress summary is the one number we trust;
                // the detail fetch cross-checks the per-row state against it.
                expectedUnlockedCount = game.unlockedAchievementsOverride
                    ?.takeIf { (game.totalAchievementsOverride ?: 0) > 0 },
            )

            enrichmentResult.fold(
                onSuccess = { enrichment ->
                    gamesFlow.update { list ->
                        list.map { item ->
                            if (item.id == gameId) {
                                val enrichedTotal = enrichment.achievements.size
                                val enrichedUnlocked = enrichment.achievements.count { it.unlocked }
                                item.copy(
                                    achievements = enrichment.achievements,
                                    unlockedAchievementsOverride = if (enrichedTotal > 0) {
                                        maxOf(enrichedUnlocked, item.unlockedAchievementsOverride ?: 0)
                                    } else {
                                        item.unlockedAchievementsOverride ?: 0
                                    },
                                    totalAchievementsOverride = if (enrichedTotal > 0) {
                                        enrichedTotal
                                    } else {
                                        item.totalAchievementsOverride ?: 0
                                    },
                                    genres = enrichment.genres.ifEmpty { item.genres },
                                    releaseYear = enrichment.releaseYear ?: item.releaseYear,
                                    isAchievementsLoading = false,
                                    achievementsLoaded = true,
                                    achievementStateDebug = enrichment.achievementStateDebug,
                                )
                            } else {
                                item
                            }
                        }
                    }
                    persistCurrentState()
                },
                onFailure = {
                    gamesFlow.update { list ->
                        list.map { item ->
                            if (item.id == gameId) {
                                // Keep achievementsLoaded false so opening the sheet again retries.
                                // It used to be set true on failure, which cached an empty
                                // achievement list for the rest of the session.
                                item.copy(isAchievementsLoading = false, achievementsLoaded = false)
                            } else {
                                item
                            }
                        }
                    }
                },
            )
        }
    }

    fun closeGameDetail() {
        selectedGameIdFlow.value = null
    }

    private val coverResolutionInFlight = mutableSetOf<Int>()

    /**
     * Called by the UI when a cover image fails to load. Newer Steam apps have no asset at
     * the legacy CDN path at all, so the only way to get their art is to ask the store API
     * for the current URL. Done once per app, and cached in the saved state afterwards.
     */
    fun onCoverLoadFailed(gameId: String) {
        val game = gamesFlow.value.find { it.id == gameId } ?: return
        val appId = game.steamAppId ?: return
        if (game.coverResolved || !coverResolutionInFlight.add(appId)) return
        viewModelScope.launch {
            val resolved = steamRepository.resolveCoverUrl(appId)
            coverResolutionInFlight.remove(appId)
            gamesFlow.update { list ->
                list.map { item ->
                    if (item.id == gameId) {
                        item.copy(
                            coverUrl = resolved ?: item.coverUrl,
                            coverResolved = true,
                        )
                    } else {
                        item
                    }
                }
            }
            if (resolved != null) persistCurrentState()
        }
    }

    fun toggleFavorite(gameId: String) {
        gamesFlow.update { games ->
            games.map { game ->
                if (game.id == gameId) game.copy(isFavorite = !game.isFavorite) else game
            }
        }
        persistCurrentState()
    }
}
