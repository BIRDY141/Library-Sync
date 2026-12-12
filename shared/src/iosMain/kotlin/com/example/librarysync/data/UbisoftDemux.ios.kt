package com.example.librarysync.data

/**
 * Ubisoft's achievement service speaks a raw TLS socket protocol; this build does not carry a
 * socket client for iOS, so the Ubisoft card shows its library, playtime and avatar without
 * achievement counts there.
 */
actual suspend fun fetchUbisoftUnlockedAchievements(
    ticket: String,
    userId: String,
    productIds: List<String>,
): UbisoftAchievementRead = UbisoftAchievementRead(steps = "not supported on iOS")
