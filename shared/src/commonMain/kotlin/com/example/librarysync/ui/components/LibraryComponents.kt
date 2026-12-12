package com.example.librarysync.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.WavyProgressIndicatorDefaults
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.compose.AsyncImagePainter
import com.example.librarysync.domain.model.Game
import com.example.librarysync.domain.model.GamePlatform
import com.example.librarysync.domain.model.PlatformConnection

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PlatformFilterBar(
    connections: List<PlatformConnection>,
    selectedPlatforms: Set<GamePlatform>,
    onSelectAll: () -> Unit,
    onTogglePlatform: (GamePlatform) -> Unit,
    modifier: Modifier = Modifier,
) {
    val connectedPlatforms = remember(connections) {
        connections.filter { it.isConnected }.map { it.platform }
    }

    LazyRow(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        item(key = "all-platforms") {
            val isAllSelected = selectedPlatforms.isEmpty()
            ToggleButton(
                checked = isAllSelected,
                onCheckedChange = { onSelectAll() },
                shapes = ToggleButtonDefaults.shapes(),
                colors = ToggleButtonDefaults.toggleButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    checkedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    checkedContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Text(
                    text = "All",
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                )
            }
        }

        items(connectedPlatforms, key = { it.id }) { platform ->
            val checked = platform in selectedPlatforms
            ToggleButton(
                checked = checked,
                onCheckedChange = { onTogglePlatform(platform) },
                shapes = ToggleButtonDefaults.shapes(),
                colors = ToggleButtonDefaults.toggleButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    checkedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    checkedContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
            ) {
                PlatformIcon(
                    platform = platform,
                    tint = if (checked) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = platform.shortName,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun GameCoverArt(
    game: Game,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    onCoverError: (() -> Unit)? = null,
) {
    val platformContext = LocalPlatformContext.current
    val candidateUrls = remember(game.coverUrl, game.steamAppId) {
        buildList {
            game.coverUrl?.let { add(it) }
            game.steamAppId?.let { appId ->
                add("https://cdn.cloudflare.steamstatic.com/steam/apps/$appId/header.jpg")
                add("https://shared.fastly.steamstatic.com/store_item_assets/steam/apps/$appId/capsule_616x353.jpg")
                add("https://cdn.akamai.steamstatic.com/steam/apps/$appId/header.jpg")
                add("https://shared.fastly.steamstatic.com/store_item_assets/steam/apps/$appId/header.jpg")
                add("https://shared.fastly.steamstatic.com/store_item_assets/steam/apps/$appId/library_600x900.jpg")
            }
        }.distinct()
    }

    var urlIndex by remember(candidateUrls) { mutableStateOf(0) }
    var reportedFailure by remember(candidateUrls) { mutableStateOf(false) }
    val currentUrl = candidateUrls.getOrNull(urlIndex)
    // A tile that is fetching says so: a cover arrives a moment after the sync, and a blank tile
    // in that moment reads as broken rather than loading.
    var isLoading by remember(currentUrl) { mutableStateOf(currentUrl != null) }

    val request = remember(currentUrl, platformContext) {
        currentUrl?.let { url ->
            ImageRequest.Builder(platformContext)
                .data(url)
                .crossfade(true)
                .build()
        }
    }

    val containerColor = when (game.platforms.firstOrNull()) {
        GamePlatform.STEAM -> MaterialTheme.colorScheme.primaryContainer
        GamePlatform.GOG -> MaterialTheme.colorScheme.tertiaryContainer
        GamePlatform.EPIC -> MaterialTheme.colorScheme.secondaryContainer
        GamePlatform.EA -> MaterialTheme.colorScheme.primaryContainer
        GamePlatform.UBISOFT -> MaterialTheme.colorScheme.secondaryContainer
        null -> MaterialTheme.colorScheme.surfaceContainerHighest
    }
    val contentColor = when (game.platforms.firstOrNull()) {
        GamePlatform.STEAM -> MaterialTheme.colorScheme.onPrimaryContainer
        GamePlatform.GOG -> MaterialTheme.colorScheme.onTertiaryContainer
        GamePlatform.EPIC -> MaterialTheme.colorScheme.onSecondaryContainer
        GamePlatform.EA -> MaterialTheme.colorScheme.onPrimaryContainer
        GamePlatform.UBISOFT -> MaterialTheme.colorScheme.onSecondaryContainer
        null -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Box(
        modifier = modifier.background(
            Brush.linearGradient(
                colors = listOf(
                    containerColor,
                    MaterialTheme.colorScheme.surfaceContainerHighest,
                ),
            ),
        ),
        contentAlignment = Alignment.Center,
    ) {
        // Fallback artwork shown while loading or when offline/in preview
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 8.dp),
        ) {
            Surface(
                modifier = Modifier.size(if (compact) 34.dp else 56.dp),
                shape = if (game.isPerfected) {
                    MaterialShapes.VerySunny.toShape()
                } else {
                    MaterialShapes.Cookie7Sided.toShape()
                },
                color = contentColor.copy(alpha = 0.14f),
                contentColor = contentColor,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (!game.iconUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = game.iconUrl,
                            contentDescription = null,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.size(if (compact) 22.dp else 34.dp),
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.SportsEsports,
                            contentDescription = null,
                            modifier = Modifier.size(if (compact) 18.dp else 28.dp),
                        )
                    }
                }
            }
            if (!compact) {
                Text(
                    text = game.title,
                    style = MaterialTheme.typography.labelLarge,
                    color = contentColor.copy(alpha = 0.78f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 24.dp),
                )
            }
        }

        if (isLoading) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = if (compact) 6.dp else 12.dp),
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(if (compact) 14.dp else 18.dp),
                    strokeWidth = 2.dp,
                    color = contentColor.copy(alpha = 0.7f),
                )
            }
        }

        if (request != null) {
            AsyncImage(
                model = request,
                contentDescription = "${game.title} cover art",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                onState = { state ->
                    isLoading = state is AsyncImagePainter.State.Loading
                    if (state is AsyncImagePainter.State.Error) {
                        if (urlIndex < candidateUrls.lastIndex) {
                            urlIndex++
                        } else if (!reportedFailure) {
                            // Every deterministic candidate is dead. Let the caller look the
                            // real asset up once instead of leaving a placeholder behind.
                            reportedFailure = true
                            onCoverError?.invoke()
                        }
                    }
                },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExpressiveGameCard(
    game: Game,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onCoverError: () -> Unit = {},
) {
    val animatedProgress by animateFloatAsState(
        targetValue = game.achievementProgress,
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
    )
    val cardColor by animateColorAsState(
        targetValue = MaterialTheme.colorScheme.surfaceContainerLow,
        animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
    )
    val density = LocalDensity.current
    val strokePx = with(density) { 4.5.dp.toPx() }
    val trackStrokePx = with(density) { 4.dp.toPx() }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = cardColor,
        border = BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
        ),
        onClick = onClick,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Big Hero Cover Art
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(196.dp),
            ) {
                GameCoverArt(
                    game = game,
                    modifier = Modifier.fillMaxSize(),
                    compact = false,
                    onCoverError = onCoverError,
                )

                // Soft bottom blend into card body
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    cardColor.copy(alpha = 0.85f),
                                ),
                            ),
                        ),
                )

                // Playtime pill on top-end of cover
                if (showsPlaytime(game)) {
                    Surface(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(12.dp),
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f),
                        border = BorderStroke(
                            1.dp,
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                        ),
                    ) {
                        Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Schedule,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(15.dp),
                        )
                        Text(
                            text = game.formattedPlaytime,
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
                }
            }

            Column(
                modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = game.title,
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        game.platforms.forEach { platform ->
                            PlatformBadge(platform = platform)
                        }
                        }
                        if (showsPlaytime(game) && game.lastPlayedLabel.isNotBlank()) {
                            Text(
                                text = "• ${game.lastPlayedLabel}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }
                }

                // Achievement Progress. GOG reports a percentage without counts, so the bar
                // appears for its own figure too and the label says which shape it is.
                if (hasAchievementFigure(game)) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector = if (game.isPerfected) {
                                        Icons.Rounded.AutoAwesome
                                    } else {
                                        Icons.Rounded.EmojiEvents
                                    },
                                    contentDescription = null,
                                    tint = if (game.isPerfected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = if (game.isPerfected) "100% Mastered" else "Achievements",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (game.isPerfected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            }

                            Text(
                                text = achievementFigureLabel(game),
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = if (game.isPerfected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }

                        LinearWavyProgressIndicator(
                            progress = { animatedProgress },
                            modifier = Modifier.fillMaxWidth().height(11.dp),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            stroke = Stroke(width = strokePx, cap = StrokeCap.Round),
                            trackStroke = Stroke(width = trackStrokePx, cap = StrokeCap.Round),
                            amplitude = { p -> if (p > 0f && p < 1f) 0.5f else 0f },
                            wavelength = WavyProgressIndicatorDefaults.LinearDeterminateWavelength,
                        )
                    }
                } else if (showsAchievements(game) && achievementsLine(game).isNotBlank()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.EmojiEvents,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                            modifier = Modifier.size(15.dp),
                        )
                        Text(
                            text = achievementsLine(game),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                        )
                    }
                }
            }
        }
    }

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CompactGameRow(
    game: Game,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onCoverError: () -> Unit = {},
) {
    val animatedProgress by animateFloatAsState(
        targetValue = game.achievementProgress,
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
    )
    val density = LocalDensity.current
    val strokePx = with(density) { 3.5.dp.toPx() }
    val trackStrokePx = with(density) { 3.dp.toPx() }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            GameCoverArt(
                game = game,
                compact = true,
                modifier = Modifier
                    .width(136.dp)
                    .height(84.dp)
                    .clip(MaterialTheme.shapes.medium),
                onCoverError = onCoverError,
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = game.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    game.platforms.forEach { platform ->
                        PlatformBadge(platform = platform, compact = true)
                    }
                    if (showsPlaytime(game)) {
                        Text(
                            text = game.formattedPlaytime,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }

                if (showsAchievements(game) && game.totalAchievementsCount == 0 &&
                    game.unlockedAchievementsOverride != null
                ) {
                    Text(
                        text = achievementsLine(game),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                if (hasAchievementFigure(game)) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = if (game.isPerfected) "Mastered" else "Achievements",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (game.isPerfected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                            Text(
                                text = achievementFigureLabel(game),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = if (game.isPerfected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }

                        LinearWavyProgressIndicator(
                            progress = { animatedProgress },
                            modifier = Modifier.fillMaxWidth().height(8.dp),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            stroke = Stroke(width = strokePx, cap = StrokeCap.Round),
                            trackStroke = Stroke(width = trackStrokePx, cap = StrokeCap.Round),
                            amplitude = { p -> if (p > 0f && p < 1f) 0.4f else 0f },
                            wavelength = WavyProgressIndicatorDefaults.LinearDeterminateWavelength,
                        )
                    }
                } else if (showsAchievements(game)) {
                    // Only a service that does report achievements gets to say a game has none.
                    Text(
                        text = noAchievementsLabel(game),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                    )
                }
            }
        }
    }
}
