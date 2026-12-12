package com.example.librarysync.data

import com.example.librarysync.domain.model.Game
import com.example.librarysync.domain.model.LibraryViewMode
import com.example.librarysync.domain.model.SteamSession
import com.example.librarysync.domain.model.EaSession
import com.example.librarysync.domain.model.UbisoftSession
import com.example.librarysync.domain.model.GogSession
import com.example.librarysync.ui.theme.ThemeMode
import kotlinx.serialization.Serializable

@Serializable
data class PersistedAppState(
    val steamSession: SteamSession? = null,
    val gogSession: GogSession? = null,
    val ubisoftSession: UbisoftSession? = null,
    val eaSession: EaSession? = null,
    val games: List<Game> = emptyList(),
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
    val viewMode: LibraryViewMode = LibraryViewMode.CARDS,
)

interface SessionStorage {
    fun load(): PersistedAppState
    fun save(state: PersistedAppState)
    fun clearSteamCookies()
}

expect fun createPlatformSessionStorage(): SessionStorage
