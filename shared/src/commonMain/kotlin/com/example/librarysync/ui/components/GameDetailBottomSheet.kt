package com.example.librarysync.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.example.librarysync.domain.model.Achievement
import com.example.librarysync.domain.model.Game
import kotlin.math.roundToInt

private enum class AchievementTab(val label: String) {
    ALL("All"),
    UNLOCKED("Unlocked"),
    LOCKED("Locked"),
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun GameDetailBottomSheet(
    game: Game,
    onDismiss: () -> Unit,
    onToggleFavorite: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var activeTab by remember(game.id) { mutableStateOf(AchievementTab.ALL) }

    // Steam can return the achievement list without saying which of them are unlocked.
    // In that case the counters come from the trusted progress summary and the
    // Unlocked/Locked tabs are disabled rather than showing every row as locked. That only
    // holds when every row is answered: a partly answered list would make the tab counts
    // read as "you have unlocked none of these".
    val perAchievementStateKnown = game.achievements.isNotEmpty() &&
        game.achievements.all { it.unlockedKnown }

    val filteredAchievements = remember(game.achievements, activeTab) {
        when (activeTab) {
            AchievementTab.ALL -> game.achievements
            AchievementTab.UNLOCKED -> game.achievements.filter { it.unlocked }
            AchievementTab.LOCKED -> game.achievements.filter { !it.unlocked }
        }
    }

    val density = LocalDensity.current
    val strokePx = with(density) { 4.5.dp.toPx() }
    val trackStrokePx = with(density) { 4.dp.toPx() }

    val subtitleText = remember(game.genres, game.releaseYear, game.steamAppId) {
        val parts = buildList {
            if (game.genres.isNotEmpty()) add(game.genres.joinToString(" • "))
            game.releaseYear?.let { add(it.toString()) }
            if (isEmpty() && game.steamAppId != null) add("Steam App #${game.steamAppId}")
        }
        parts.joinToString(" • ")
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = MaterialTheme.shapes.extraLarge,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        GameCoverArt(
                            game = game,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(168.dp),
                        )

                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    game.platforms.forEach { PlatformBadge(platform = it) }
                                }
                                FilledTonalIconButton(onClick = onToggleFavorite) {
                                    Icon(
                                        imageVector = if (game.isFavorite) {
                                            Icons.Rounded.Favorite
                                        } else {
                                            Icons.Rounded.FavoriteBorder
                                        },
                                        contentDescription = "Favorite",
                                        tint = if (game.isFavorite) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                    )
                                }
                            }

                            Text(
                                text = game.title,
                                style = MaterialTheme.typography.headlineSmall,
                            )
                            if (subtitleText.isNotEmpty()) {
                                Text(
                                    text = subtitleText,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                                )
                            }
                        }
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Surface(
                        modifier = Modifier.weight(1f),
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Schedule,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = "Playtime",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text(
                                text = game.formattedPlaytime,
                                style = MaterialTheme.typography.headlineSmall,
                            )
                            Text(
                                text = if (game.recentPlaytimeKnown) {
                                    "${game.formattedRecentPlaytime} recent • ${game.lastPlayedLabel}"
                                } else {
                                    game.lastPlayedLabel.ifBlank { "No session recorded" }
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    Surface(
                        modifier = Modifier.weight(1f),
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.EmojiEvents,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = "Achievements",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text(
                                text = when {
                                    game.totalAchievementsCount > 0 ->
                                        "${game.unlockedAchievementsCount} / ${game.totalAchievementsCount}"
                                    game.hasAchievementPercentOnly ->
                                        "${game.achievementPercentInt}%"
                                    game.unlockedAchievementsOverride != null ->
                                        "${game.unlockedAchievementsCount} unlocked"
                                    else -> "\u2014"
                                },
                                style = MaterialTheme.typography.headlineSmall,
                            )
                            Text(
                                text = when {
                                    game.totalAchievementsCount > 0 -> "${game.achievementPercentInt}% unlocked"
                                    // GOG publishes the share unlocked, not the counts. Saying
                                    // which figure this is keeps it from reading as a count.
                                    game.hasAchievementPercentOnly -> serviceLabelFor(game) + "'s own figure"
                                    game.unlockedAchievementsOverride != null -> "Count only"
                                    else -> "Not tracked"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }

            if (hasAchievementFigure(game)) {
                item {
                    LinearWavyProgressIndicator(
                        progress = { game.achievementProgress },
                        modifier = Modifier.fillMaxWidth().height(12.dp),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        stroke = Stroke(width = strokePx, cap = StrokeCap.Round),
                        trackStroke = Stroke(width = trackStrokePx, cap = StrokeCap.Round),
                        amplitude = { p -> if ((p > 0f) && (p < 1f)) 0.5f else 0f },
                    )
                }
            }

            if (game.isAchievementsLoading) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            ContainedLoadingIndicator(modifier = Modifier.size(40.dp))
                            Text(
                                text = "Loading " + serviceLabelFor(game) + " achievements...",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else if (game.achievements.isEmpty()) {
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        Text(
                            text = when {
                                game.hasAchievementPercentOnly && game.achievementStateDebug.isNullOrBlank() ->
                                    serviceLabelFor(game) + " reports " + game.achievementPercentInt +
                                        "% of this game's achievements unlocked. The list is loading."
                                game.hasAchievementPercentOnly ->
                                    serviceLabelFor(game) + " reports " + game.achievementPercentInt +
                                        "% of this game's achievements unlocked, but the list did not arrive."
                                game.totalAchievementsCount == 0 -> noAchievementsLabel(game)
                                else -> "Achievement details unavailable right now."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
            } else {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
                    ) {
                        val tabs = AchievementTab.entries
                        tabs.forEachIndexed { index, tab ->
                            val shapes = when (index) {
                                0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                                tabs.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                                else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                            }
                            val count = if (game.achievements.isNotEmpty() && perAchievementStateKnown) {
                                when (tab) {
                                    AchievementTab.ALL -> game.achievements.size
                                    AchievementTab.UNLOCKED -> game.achievements.count { it.unlocked }
                                    AchievementTab.LOCKED -> game.achievements.count { !it.unlocked }
                                }
                            } else {
                                when (tab) {
                                    AchievementTab.ALL -> game.totalAchievementsCount
                                    AchievementTab.UNLOCKED -> game.unlockedAchievementsCount
                                    AchievementTab.LOCKED -> (game.totalAchievementsCount - game.unlockedAchievementsCount).coerceAtLeast(0)
                                }
                            }
                            ToggleButton(
                                checked = activeTab == tab,
                                onCheckedChange = { activeTab = tab },
                                shapes = shapes,
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(
                                    text = "${tab.label} ($count)",
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }

                if (!perAchievementStateKnown) {
                    item {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        ) {
                            Text(
                                text = "Steam didn't return which of these achievements are unlocked for this game. The counts above come from your progress summary.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(16.dp),
                            )
                        }
                    }
                }

                if (!perAchievementStateKnown) {
                    game.achievementStateDebug?.takeIf { it.isNotBlank() }?.let { diagnostics ->
                        item {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                            ) {
                                Text(
                                    text = diagnostics,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(12.dp),
                                )
                            }
                        }
                    }
                }

                items(filteredAchievements, key = { it.id }) { achievement ->
                    AchievementRow(achievement = achievement)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AchievementRow(
    achievement: Achievement,
    modifier: Modifier = Modifier,
) {
    val unlocked = achievement.unlocked
    val rarityDisplay = if (achievement.rarityPercent > 0f) {
        "${((achievement.rarityPercent * 10f).roundToInt() / 10f)}%"
    } else {
        null
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = if (unlocked) {
            MaterialTheme.colorScheme.surfaceContainerHigh
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        },
        border = if (unlocked && achievement.isRare) {
            BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.5f))
        } else null,
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val badgeShape = if (unlocked && achievement.isRare) {
                MaterialShapes.VerySunny.toShape()
            } else if (unlocked) {
                MaterialShapes.Cookie6Sided.toShape()
            } else {
                CircleShape
            }

            Surface(
                modifier = Modifier.size(44.dp),
                shape = badgeShape,
                color = if (unlocked && achievement.isRare) {
                    MaterialTheme.colorScheme.tertiaryContainer
                } else if (unlocked) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHighest
                },
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = when {
                            unlocked && achievement.isRare -> Icons.Rounded.AutoAwesome
                            unlocked -> Icons.Rounded.CheckCircle
                            else -> Icons.Rounded.Lock
                        },
                        contentDescription = null,
                        tint = when {
                            unlocked && achievement.isRare -> MaterialTheme.colorScheme.onTertiaryContainer
                            unlocked -> MaterialTheme.colorScheme.onPrimaryContainer
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(20.dp),
                    )
                    if (!achievement.iconUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = achievement.iconUrl,
                            contentDescription = achievement.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(badgeShape),
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = achievement.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = if (unlocked) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (achievement.isRare && rarityDisplay != null) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                        ) {
                            Text(
                                text = "RARE $rarityDisplay",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
                if (achievement.description.isNotBlank()) {
                    Text(
                        text = achievement.description,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Spacer(Modifier.width(4.dp))

            Column(horizontalAlignment = Alignment.End) {
                if (unlocked && achievement.unlockedAtLabel != null) {
                    Text(
                        text = achievement.unlockedAtLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                } else if (rarityDisplay != null) {
                    Text(
                        text = rarityDisplay,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
