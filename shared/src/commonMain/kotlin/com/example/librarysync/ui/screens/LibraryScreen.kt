package com.example.librarysync.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.librarysync.domain.model.GamePlatform
import com.example.librarysync.domain.model.GameSortOption
import com.example.librarysync.domain.model.LibraryViewMode
import com.example.librarysync.ui.LibraryUiState
import com.example.librarysync.ui.components.CompactGameRow
import com.example.librarysync.ui.components.ExpressiveGameCard
import com.example.librarysync.ui.components.PlatformFilterBar
import com.example.librarysync.ui.components.PlatformIcon

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LibraryScreen(
    state: LibraryUiState,
    onSelectAllPlatforms: () -> Unit,
    onTogglePlatform: (GamePlatform) -> Unit,
    onSelectSortOption: (GameSortOption) -> Unit,
    onSetSearchExpanded: (Boolean) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onOpenGameDetail: (String) -> Unit,
    onSyncAll: () -> Unit,
    onOpenSteamLogin: () -> Unit,
    onDismissError: () -> Unit,
    onOpenSettings: () -> Unit,
    onCoverFailed: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val connectedCount = state.connections.count { it.isConnected }
    var sortMenuExpanded by remember { mutableStateOf(false) }
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Library",
                        style = MaterialTheme.typography.headlineMedium,
                    )
                },
                actions = {
                    if (connectedCount > 0) {
                        IconButton(onClick = { onSetSearchExpanded(!state.isSearchExpanded) }) {
                            Icon(
                                imageVector = if (state.isSearchExpanded) {
                                    Icons.Rounded.Close
                                } else {
                                    Icons.Rounded.Search
                                },
                                contentDescription = "Search",
                            )
                        }

                        Box {
                            IconButton(onClick = { sortMenuExpanded = true }) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.Sort,
                                    contentDescription = "Sort games",
                                )
                            }
                            DropdownMenu(
                                expanded = sortMenuExpanded,
                                onDismissRequest = { sortMenuExpanded = false },
                            ) {
                                GameSortOption.entries.forEach { option ->
                                    DropdownMenuItem(
                                        text = { Text(option.label) },
                                        trailingIcon = if (option == state.sortOption) {
                                            {
                                                Icon(
                                                    imageVector = Icons.Rounded.CheckCircle,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                            }
                                        } else null,
                                        onClick = {
                                            onSelectSortOption(option)
                                            sortMenuExpanded = false
                                        },
                                    )
                                }
                            }
                        }
                    }

                    if (state.isSyncingAll) {
                        ContainedLoadingIndicator(
                            modifier = Modifier.padding(horizontal = 8.dp).size(32.dp),
                        )
                    } else if (connectedCount > 0) {
                        IconButton(onClick = onSyncAll) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Sync library",
                            )
                        }
                    }

                    IconButton(onClick = onOpenSettings) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = "Settings",
                        )
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = innerPadding.calculateTopPadding() + 4.dp,
                bottom = navBarBottom + 20.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (state.errorMessage != null) {
                item(key = "error-banner") {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                            )
                            Text(
                                text = state.errorMessage,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(onClick = onDismissError) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Dismiss error",
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }

            item(key = "search-bar") {
                AnimatedVisibility(
                    visible = state.isSearchExpanded && connectedCount > 0,
                    enter = expandVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) +
                        fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()),
                    exit = shrinkVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) +
                        fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()),
                ) {
                    OutlinedTextField(
                        value = state.searchQuery,
                        onValueChange = onSearchQueryChange,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        placeholder = { Text("Search your games...") },
                        leadingIcon = {
                            Icon(Icons.Rounded.Search, contentDescription = null)
                        },
                        trailingIcon = {
                            if (state.searchQuery.isNotEmpty()) {
                                IconButton(onClick = { onSearchQueryChange("") }) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Clear")
                                }
                            }
                        },
                        singleLine = true,
                        shape = CircleShape,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        ),
                    )
                }
            }

            if (connectedCount > 0) {
                item(key = "platform-filters") {
                    PlatformFilterBar(
                        connections = state.connections,
                        selectedPlatforms = state.selectedPlatforms,
                        onSelectAll = onSelectAllPlatforms,
                        onTogglePlatform = onTogglePlatform,
                    )
                }
            }

            when {
                state.isSyncingAll && state.allGames.isEmpty() -> {
                    item(key = "syncing-initial") {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 24.dp),
                            shape = MaterialTheme.shapes.extraLarge,
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                        ) {
                            Column(
                                modifier = Modifier.padding(32.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                ContainedLoadingIndicator(modifier = Modifier.size(48.dp))
                                Text(
                                    text = "Syncing your Steam library...",
                                    style = MaterialTheme.typography.titleLarge,
                                )
                                Text(
                                    text = "Fetching owned games, playtime, and achievement progress.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }
                }

                connectedCount == 0 -> {
                    item(key = "no-connections") {
                        EmptyLibraryState(
                            title = "Connect your game accounts",
                            subtitle = "Pick a service and connect it to pull your owned games, playtime, cover art and achievements.",
                            actionLabel = "Connect your accounts",
                            showSteamIcon = false,
                            onAction = onOpenSettings,
                        )
                    }
                }

                state.allGames.isEmpty() -> {
                    item(key = "empty-account") {
                        EmptyLibraryState(
                            title = "No games found",
                            subtitle = "Check that the connected services can see your library, or add a Steam Web API Key in Settings.",
                            actionLabel = "Open Settings",
                            onAction = onOpenSettings,
                        )
                    }
                }

                state.filteredGames.isEmpty() -> {
                    item(key = "no-matches") {
                        EmptyLibraryState(
                            title = "No matching games",
                            subtitle = "Try selecting All platforms or clearing your search.",
                            actionLabel = "Show All",
                            onAction = {
                                onSelectAllPlatforms()
                                onSearchQueryChange("")
                            },
                        )
                    }
                }

                else -> {
                    items(
                        items = state.filteredGames,
                        key = { it.id },
                        contentType = { state.viewMode },
                    ) { game ->
                        Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                            if (state.viewMode == LibraryViewMode.CARDS) {
                                ExpressiveGameCard(
                                    game = game,
                                    onClick = { onOpenGameDetail(game.id) },
                                    onCoverError = { onCoverFailed(game.id) },
                                )
                            } else {
                                CompactGameRow(
                                    game = game,
                                    onClick = { onOpenGameDetail(game.id) },
                                    onCoverError = { onCoverFailed(game.id) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun EmptyLibraryState(
    title: String,
    subtitle: String,
    actionLabel: String,
    onAction: () -> Unit,
    showSteamIcon: Boolean = false,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                modifier = Modifier.size(68.dp),
                shape = MaterialShapes.Cookie9Sided.toShape(),
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Link,
                        contentDescription = null,
                        modifier = Modifier.size(30.dp),
                    )
                }
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                textAlign = TextAlign.Center,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(4.dp))
            Button(onClick = onAction) {
                if (showSteamIcon) {
                    PlatformIcon(
                        platform = GamePlatform.STEAM,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                }
                Text(actionLabel)
            }
        }
    }
}
