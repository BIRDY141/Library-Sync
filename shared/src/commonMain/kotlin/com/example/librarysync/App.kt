package com.example.librarysync

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.ImageLoader
import coil3.compose.setSingletonImageLoaderFactory
import coil3.network.ktor3.KtorNetworkFetcherFactory
import com.example.librarysync.domain.model.AppDestination
import com.example.librarysync.ui.LibrarySyncViewModel
import com.example.librarysync.ui.components.GameDetailBottomSheet
import com.example.librarysync.ui.components.EaLoginDialog
import com.example.librarysync.ui.components.UbisoftLoginDialog
import com.example.librarysync.ui.components.GogPasswordDialog
import com.example.librarysync.ui.components.GogWebLoginDialog
import com.example.librarysync.ui.components.SteamLoginDialog
import com.example.librarysync.ui.screens.LibraryScreen
import com.example.librarysync.ui.screens.SettingsScreen
import com.example.librarysync.ui.theme.LibrarySyncTheme

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun App() {
    setSingletonImageLoaderFactory { context ->
        ImageLoader.Builder(context)
            .components {
                add(KtorNetworkFetcherFactory())
            }
            .build()
    }

    val viewModel: LibrarySyncViewModel = viewModel { LibrarySyncViewModel() }
    val state by viewModel.uiState.collectAsState()

    LibrarySyncTheme(
        themeMode = state.themeMode,
        dynamicColor = state.dynamicColor,
    ) {
        val fastSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
        val spatialSpec = MaterialTheme.motionScheme.defaultSpatialSpec<androidx.compose.ui.unit.IntOffset>()

        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
        ) {
            androidx.compose.foundation.layout.Box(
                modifier = Modifier.fillMaxSize(),
            ) {
                AnimatedContent(
                    targetState = state.destination,
                    transitionSpec = {
                        if (targetState == AppDestination.SETTINGS) {
                            (slideInHorizontally(
                                animationSpec = spatialSpec,
                                initialOffsetX = { fullWidth -> fullWidth / 3 },
                            ) + fadeIn(fastSpec)) togetherWith
                            (slideOutHorizontally(
                                animationSpec = spatialSpec,
                                targetOffsetX = { fullWidth -> -fullWidth / 4 },
                            ) + fadeOut(fastSpec))
                        } else {
                            (slideInHorizontally(
                                animationSpec = spatialSpec,
                                initialOffsetX = { fullWidth -> -fullWidth / 4 },
                            ) + fadeIn(fastSpec)) togetherWith
                            (slideOutHorizontally(
                                animationSpec = spatialSpec,
                                targetOffsetX = { fullWidth -> fullWidth / 3 },
                            ) + fadeOut(fastSpec))
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                ) { destination ->
                    when (destination) {
                        AppDestination.LIBRARY -> {
                            LibraryScreen(
                                state = state,
                                onSelectAllPlatforms = viewModel::selectAllPlatforms,
                                onTogglePlatform = viewModel::togglePlatformFilter,
                                onSelectSortOption = viewModel::selectSortOption,
                                onSetSearchExpanded = viewModel::setSearchExpanded,
                                onSearchQueryChange = viewModel::onSearchQueryChange,
                                onOpenGameDetail = viewModel::openGameDetail,
                                onSyncAll = viewModel::syncAllConnected,
                                onOpenSteamLogin = viewModel::openSteamLogin,
                                onDismissError = viewModel::dismissError,
                                onOpenSettings = { viewModel.setDestination(AppDestination.SETTINGS) },
                                onCoverFailed = viewModel::onCoverLoadFailed,
                            )
                        }

                        AppDestination.SETTINGS -> {
                            SettingsScreen(
                                state = state,
                                onNavigateBack = { viewModel.setDestination(AppDestination.LIBRARY) },
                                onSetThemeMode = viewModel::setThemeMode,
                                onSetDynamicColor = viewModel::setDynamicColor,
                                onSetCompactMode = viewModel::setCompactMode,
                                onOpenSteamLogin = viewModel::openSteamLogin,
                                onOpenGogLogin = viewModel::openGogLogin,
                                onOpenUbisoftLogin = viewModel::openUbisoftLogin,
                                onOpenEaLogin = viewModel::openEaLogin,
                                onUpdateSteamApiKey = viewModel::updateSteamApiKey,
                                onSyncPlatform = viewModel::syncPlatform,
                                onSyncAll = viewModel::syncAllConnected,
                                onDisconnectPlatform = viewModel::disconnectPlatform,
                                onDismissError = viewModel::dismissError,
                            )
                        }
                    }
                }

                if (state.showSteamLoginDialog) {
                    SteamLoginDialog(
                        onDismiss = viewModel::dismissSteamLogin,
                        onSteamSignedIn = viewModel::completeSteamLogin,
                        onError = viewModel::reportSteamLoginError,
                    )
                }

                if (state.showUbisoftLoginDialog) {
                    UbisoftLoginDialog(
                        twoFactorPending = state.ubisoftTwoFactorPending,
                        twoFactorHint = state.ubisoftTwoFactorHint,
                        isSubmitting = state.isSyncingUbisoft,
                        onDismiss = viewModel::dismissUbisoftLogin,
                        onSubmit = viewModel::completeUbisoftLogin,
                        onSubmitCode = viewModel::completeUbisoftTwoFactor,
                    )
                }

                if (state.showEaLoginDialog) {
                    EaLoginDialog(
                        diagnostic = state.eaDiagnostics,
                        onDismiss = viewModel::dismissEaLogin,
                        onEvidence = viewModel::completeEaEvidence,
                    )
                }

                if (state.showGogWebLoginDialog) {
                    GogWebLoginDialog(
                        onDismiss = viewModel::dismissGogWebLogin,
                        onGogSignedIn = viewModel::completeGogLogin,
                        onError = viewModel::reportGogWebLoginError,
                    )
                }



                state.selectedGame?.let { game ->
                    GameDetailBottomSheet(
                        game = game,
                        onDismiss = viewModel::closeGameDetail,
                        onToggleFavorite = { viewModel.toggleFavorite(game.id) },
                    )
                }
            }
        }
    }
}
