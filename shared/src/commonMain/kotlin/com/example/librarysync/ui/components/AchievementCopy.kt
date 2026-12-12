package com.example.librarysync.ui.components

import com.example.librarysync.domain.model.Game
import com.example.librarysync.domain.model.GamePlatform

/**
 * What a card says when there are no achievements to show.
 *
 * It used to say "No Steam achievements" on every card, so an EA game claimed to have no Steam
 * achievements, which is true and useless. The line now names the service the game came from.
 */
/** The service's own name, so copy never calls an EA game a Steam game. */
fun serviceLabelFor(game: Game): String = when (game.platforms.firstOrNull()) {
    GamePlatform.STEAM -> "Steam"
    GamePlatform.GOG -> "GOG"
    GamePlatform.UBISOFT -> "Ubisoft"
    GamePlatform.EA -> "EA"
    GamePlatform.EPIC -> "Epic"
    null -> "this service"
}

fun noAchievementsLabel(game: Game): String =
    if (game.platforms.isEmpty()) {
        "No achievements reported yet"
    } else {
        "No " + serviceLabelFor(game) + " achievements"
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

/**
 * Which slots a card may draw. GOG's figures come from the profile page the site itself renders
 * for the signed-in account, so they appear when that page has them; Ubisoft's account has no
 * play-time field and no trustworthy achievement count, so its card shows neither slot.
 */
fun showsPlaytime(game: Game): Boolean = when (game.platforms.firstOrNull()) {
    // GOG's profile page carries a playtime for the games it has figures for. A game with none
    // keeps the slot off rather than showing a confident zero.
    GamePlatform.GOG -> game.playtimeKnown && game.playtimeMinutes > 0
    // Ubisoft's account has no play-time field at either of its endpoints: no slot, no claim.
    GamePlatform.UBISOFT -> false
    else -> true
}

fun showsAchievements(game: Game): Boolean = when (game.platforms.firstOrNull()) {
    // GOG reports how much of a game's achievements are unlocked, never how many exist, so the
    // slot appears once its own percentage is in hand.
    GamePlatform.GOG -> game.hasAchievementFigure
    // Ubisoft's only achievements stat carries no count, so it has nothing to show.
    GamePlatform.UBISOFT -> false
    else -> true
}

/** True when there is a figure to draw: exact counts, or a service's own percentage. */
fun hasAchievementFigure(game: Game): Boolean = showsAchievements(game) && game.hasAchievementFigure

/** The number on the right of an achievement bar, in whatever shape the service reports. */
fun achievementFigureLabel(game: Game): String =
    if (game.totalAchievementsCount > 0) {
        "${game.unlockedAchievementsCount} / ${game.totalAchievementsCount} (${game.achievementPercentInt}%)"
    } else if (game.hasAchievementPercentOnly) {
        "${game.achievementPercentInt}%"
    } else {
        ""
    }

/**
 * What a card says about achievements when there is no total to draw a bar from. Ubisoft reports
 * only how many are unlocked, never how many exist, so its line says exactly that.
 */
fun achievementsLine(game: Game): String = when {
    game.unlockedAchievementsOverride != null -> game.unlockedAchievementsOverride.toString() +
        if (game.unlockedAchievementsOverride == 1) " achievement unlocked" else " achievements unlocked"
    // A service that reports a count for some games and none for others is quiet on the rest: a
    // card that says "no achievements" on nine games reads as broken, not as absent.
    game.platforms.firstOrNull() == GamePlatform.UBISOFT -> ""
    else -> noAchievementsLabel(game)
}
