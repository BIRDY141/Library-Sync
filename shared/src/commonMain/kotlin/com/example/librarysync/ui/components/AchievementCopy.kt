package com.example.librarysync.ui.components

import com.example.librarysync.domain.model.Game
import com.example.librarysync.domain.model.GamePlatform

/**
 * What a card says when there are no achievements to show.
 *
 * It used to say "No Steam achievements" on every card, so an EA game claimed to have no Steam
 * achievements, which is true and useless. The line now names the service the game came from.
 */
fun noAchievementsLabel(game: Game): String = when (game.platforms.firstOrNull()) {
    GamePlatform.STEAM -> "No Steam achievements"
    GamePlatform.GOG -> "No GOG achievements"
    GamePlatform.UBISOFT -> "No Ubisoft achievements"
    GamePlatform.EA -> "No EA achievements"
    GamePlatform.EPIC -> "No Epic achievements"
    null -> "No achievements reported yet"
}

/**
 * The card shows a service name, an account and a count. A raw HTTP line is debugging detail, not
 * something to read on a phone: it lives behind a tap. Only a short human line appears by itself,
 * and only when the last sync actually failed.
 */
fun cardFailureLine(diagnostics: String?): String? {
    if (diagnostics.isNullOrBlank()) return null
    // Art and avatar notes ride on the same line but are not the sync. A cover that would not
    // resolve must never tell him the sync failed.
    val syncPart = diagnostics.split(';')
        .map { it.trim() }
        .filterNot { it.startsWith("art", ignoreCase = true) }
        .filterNot { it.startsWith("avatar", ignoreCase = true) }
        .joinToString("; ")
    if (syncPart.isBlank()) return null
    val looksFailed = syncPart.contains("failed", ignoreCase = true) ||
        syncPart.contains("HTTP 4", ignoreCase = true) ||
        syncPart.contains("HTTP 5", ignoreCase = true) ||
        syncPart.contains("did not answer", ignoreCase = true) ||
        syncPart.contains("expired", ignoreCase = true)
    return if (looksFailed) "Last sync did not finish. Tap the status to see why." else null
}
