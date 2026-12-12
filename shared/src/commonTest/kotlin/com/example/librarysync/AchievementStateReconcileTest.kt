package com.example.librarysync

import com.example.librarysync.data.SteamRepository
import com.example.librarysync.domain.model.Achievement
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The keyless routes can answer for some achievements, or for none, or for a set of names that
 * does not match the schema. None of those may be rendered as "you have unlocked none of these"
 * when the progress summary already says otherwise.
 */
class AchievementStateReconcileTest {

    private fun row(name: String, unlocked: Boolean, known: Boolean) = Achievement(
        id = "620_$name",
        title = name,
        description = "",
        unlocked = unlocked,
        unlockedKnown = known,
    )

    @Test
    fun completeStateThatMatchesTheTrustedCountIsKept() {
        val rows = listOf(
            row("A", unlocked = true, known = true),
            row("B", unlocked = false, known = true),
            row("C", unlocked = true, known = true),
        )
        val result = SteamRepository.reconcilePerAchievementState(rows, expectedUnlockedCount = 2)
        assertEquals(2, result.count { it.unlocked })
        assertTrue(result.all { it.unlockedKnown })
    }

    @Test
    fun completeStateThatContradictsTheTrustedCountBecomesUnknown() {
        // Every row says locked, but the progress summary says the user has unlocked 12.
        // That is a source that did not answer, not a player with nothing unlocked.
        val rows = (1..20).map { row("A$it", unlocked = false, known = true) }
        val result = SteamRepository.reconcilePerAchievementState(rows, expectedUnlockedCount = 12)
        assertTrue(result.none { it.unlocked })
        assertFalse(result.any { it.unlockedKnown })
    }

    @Test
    fun partlyAnsweredStateBecomesUnknown() {
        // The community payload carried names that do not match the schema, so only one row
        // was answered. The rest must not silently read as locked.
        val rows = listOf(
            row("A", unlocked = true, known = true),
            row("B", unlocked = false, known = false),
            row("C", unlocked = false, known = false),
        )
        val result = SteamRepository.reconcilePerAchievementState(rows, expectedUnlockedCount = null)
        assertFalse(result.any { it.unlockedKnown })
        assertFalse(result.any { it.unlocked })
    }

    @Test
    fun completeStateIsKeptWhenNoTrustedCountIsAvailable() {
        val rows = listOf(
            row("A", unlocked = false, known = true),
            row("B", unlocked = false, known = true),
        )
        val result = SteamRepository.reconcilePerAchievementState(rows, expectedUnlockedCount = null)
        assertTrue(result.all { it.unlockedKnown })
        assertEquals(2, result.size)
    }

    @Test
    fun emptyListStaysEmpty() {
        assertEquals(emptyList(), SteamRepository.reconcilePerAchievementState(emptyList(), 3))
    }
}
