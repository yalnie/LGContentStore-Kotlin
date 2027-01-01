@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.webos.app.discovery

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.app.Application
import android.os.Bundle
import android.util.Base64
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.content.ContextCompat
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Alignment
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.NavigationItemIconPosition
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarArrangement
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.material3.WideNavigationRail
import androidx.compose.material3.WideNavigationRailItem
import androidx.compose.material3.WideNavigationRailValue
import androidx.compose.material3.rememberWideNavigationRailState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.webos.app.discovery.ui.screens.AppBrandIcon
import com.webos.app.discovery.ui.screens.AppDetailScreen
import com.webos.app.discovery.ui.screens.AppsGamesScreen
import com.webos.app.discovery.ui.screens.DownloadsSettingsScreen
import com.webos.app.discovery.ui.screens.HomeScreen
import com.webos.app.discovery.ui.LocalStoreLabels
import com.webos.app.discovery.data.model.MediaBrowseKind
import com.webos.app.discovery.ui.screens.LocalShowBrandIconInHeader
import com.webos.app.discovery.ui.screens.MediaBrowseScreen
import com.webos.app.discovery.ui.screens.PremiumScreen
import com.webos.app.discovery.ui.screens.WelcomeScreen
import com.webos.app.discovery.ui.theme.WebOsStoreTheme
import com.webos.app.discovery.ui.viewmodel.DetailViewModel
import com.webos.app.discovery.ui.viewmodel.StoreViewModel
import java.nio.charset.StandardCharsets
import androidx.compose.ui.res.painterResource
import androidx.annotation.DrawableRes

private enum class StoreTab(
    val route: String,
    @StringRes val labelRes: Int,
    @DrawableRes val iconFilledRes: Int,
    @DrawableRes val iconOutlineRes: Int
) {
    Main("main", R.string.nav_main, R.drawable.ic_baseline_home_24, R.drawable.ic_outline_home_24),
    TvShows("tvshows", R.string.nav_tv_shows, R.drawable.ic_baseline_live_tv_24, R.drawable.ic_outline_live_tv_24),
    Movies("movies", R.string.nav_movies, R.drawable.ic_baseline_movie_24, R.drawable.ic_outline_movie_24),
    AppsGames("appsgames", R.string.nav_apps_games, R.drawable.ic_baseline_apps_24, R.drawable.ic_outline_apps_24)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            installSplashScreen()
        } else {
            // Pre-Android 12: use the un-masked layer-list splash background.
            setTheme(R.style.Theme_WebOSStore)
        }
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT in Build.VERSION_CODES.M..Build.VERSION_CODES.P &&
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), 100)
        }
        enableEdgeToEdge()
        setContent {
            WebOsStoreTheme {
                WebOsStoreApp()
            }
        }
    }
}

@Composable
private fun WebOsStoreApp(viewModel: StoreViewModel = viewModel()) {
    val navController = rememberNavController()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val startDestination = remember {
        if (viewModel.uiState.value.hasDeviceConfig) StoreTab.Main.route else "welcome"
    }
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route.orEmpty()
    val initialCatalogLoading = uiState.isLoadingCatalog && uiState.allApps.isEmpty()

    val visibleTabs = buildList {
        add(StoreTab.Main)
        if (uiState.hasTvShows) add(StoreTab.TvShows)
        if (uiState.hasMovies) add(StoreTab.Movies)
        add(StoreTab.AppsGames)
    }
    val showBottomBar = if (currentRoute.isNotEmpty()) {
        currentRoute != "welcome" && currentRoute != "settings" && !initialCatalogLoading
    } else {
        uiState.hasDeviceConfig && !initialCatalogLoading
    }

    @Composable
    fun StoreTab.localizedLabel(): String =
        uiState.menuLabel(route, stringResource(labelRes))

    val navigateTab: (StoreTab) -> Unit = { tab ->
        if (tab == StoreTab.Main) {
            // Always return to the Home root, closing any detail/settings/premium screen.
            navController.popBackStack(StoreTab.Main.route, inclusive = false)
        } else {
            // Open the tab's root screen fresh instead of restoring a previous detail/result.
            navController.navigate(tab.route) {
                popUpTo(StoreTab.Main.route) { inclusive = false }
                launchSingleTop = true
            }
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isExpandedScreen = maxWidth >= 840.dp
        val isMediumScreen = maxWidth >= 600.dp && !isExpandedScreen
        CompositionLocalProvider(
            LocalShowBrandIconInHeader provides !isExpandedScreen,
            LocalStoreLabels provides uiState.labels
        ) {
        Row(modifier = Modifier.fillMaxSize()) {
            if (isExpandedScreen && showBottomBar) {
                val railState = rememberWideNavigationRailState(WideNavigationRailValue.Collapsed)
                WideNavigationRail(
                    state = railState,
                    modifier = Modifier.fillMaxHeight(),
                    header = {
                        Box(
                            modifier = Modifier.width(96.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            AppBrandIcon(modifier = Modifier.size(48.dp))
                        }
                    }
                ) {
                    visibleTabs.forEach { tab ->
                        val selected = currentRoute == tab.route
                        val label = tab.localizedLabel()
                        WideNavigationRailItem(
                            selected = selected,
                            onClick = { navigateTab(tab) },
                            icon = {
                                Icon(
                                    painter = painterResource(
                                        if (selected) tab.iconFilledRes else tab.iconOutlineRes
                                    ),
                                    contentDescription = label
                                )
                            },
                            label = {
                                Text(
                                    text = label,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            railExpanded = railState.currentValue == WideNavigationRailValue.Expanded
                        )
                    }
                }
            }

            Scaffold(
                modifier = Modifier.weight(1f),
                containerColor = MaterialTheme.colorScheme.background,
                contentWindowInsets = WindowInsets.safeDrawing,
                bottomBar = {
                    if (showBottomBar && !isExpandedScreen) {
                        if (isMediumScreen) {
                            ShortNavigationBar(arrangement = ShortNavigationBarArrangement.Centered) {
                                visibleTabs.forEach { tab ->
                                    val selected = currentRoute == tab.route
                                    val label = tab.localizedLabel()
                                    ShortNavigationBarItem(
                                        selected = selected,
                                        onClick = { navigateTab(tab) },
                                        iconPosition = NavigationItemIconPosition.Start,
                                        icon = {
                                            Icon(
                                                painter = painterResource(
                                                    if (selected) tab.iconFilledRes else tab.iconOutlineRes
                                                ),
                                                contentDescription = label
                                            )
                                        },
                                        label = {
                                            Text(
                                                text = label,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    )
                                }
                            }
                        } else {
                            ShortNavigationBar {
                                visibleTabs.forEach { tab ->
                                    val selected = currentRoute == tab.route
                                    val label = tab.localizedLabel()
                                    ShortNavigationBarItem(
                                        selected = selected,
                                        onClick = { navigateTab(tab) },
                                        icon = {
                                            Icon(
                                                painter = painterResource(
                                                    if (selected) tab.iconFilledRes else tab.iconOutlineRes
                                                ),
                                                contentDescription = label
                                            )
                                        },
                                        label = {
                                            Text(
                                                text = label,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            ) { innerPadding ->
                NavHost(
                    navController = navController,
                    startDestination = startDestination,
                    modifier = Modifier.padding(innerPadding)
                ) {
                    val openDetail: (String) -> Unit = { appId ->
                        val encoded = Base64.encodeToString(
                            appId.toByteArray(StandardCharsets.UTF_8),
                            Base64.URL_SAFE or Base64.NO_WRAP
                        )
                        navController.navigate("detail/$encoded")
                    }

                    composable("welcome") {
                        val hasPrevious = navController.previousBackStackEntry != null
                        WelcomeScreen(
                            hasDeviceJson = uiState.hasDeviceConfig,
                            hasCmdline = uiState.hasCmdline,
                            statusMessage = uiState.sessionStatusMessage,
                            onImportDeviceJson = { viewModel.importDeviceJson(it) },
                            onImportCmdline = { viewModel.importCmdline(it) },
                            onContinue = {
                                if (hasPrevious) {
                                    navController.popBackStack(StoreTab.Main.route, inclusive = false)
                                } else {
                                    navController.navigate(StoreTab.Main.route) {
                                        popUpTo("welcome") { inclusive = true }
                                        launchSingleTop = true
                                    }
                                }
                            },
                            onBack = if (hasPrevious) {
                                { navController.popBackStack() }
                            } else null
                        )
                    }

                    composable(StoreTab.Main.route) {
                        LaunchedEffect(Unit) {
                            viewModel.refreshRecentViewed()
                        }
                        HomeScreen(
                            uiState = uiState,
                            onRefresh = { viewModel.loadCatalog(forceRefresh = true) },
                            onOpenSettings = { navController.navigate("settings") },
                            onOpenPremium = { navController.navigate("premium") },
                            onQueryChange = { viewModel.onSearchQueryChanged(it) },
                            onSearch = { viewModel.executeSearch(it) },
                            onOpenApp = openDetail,
                            onRemoveRecentSearch = { viewModel.removeRecentSearch(it) },
                            onClearRecentSearches = { viewModel.clearRecentSearches() },
                            onRemoveRecentViewed = { viewModel.removeRecentViewed(it) },
                            onClearRecentViewed = { viewModel.clearRecentViewed() }
                        )
                    }

                    composable(StoreTab.TvShows.route) {
                        val browseLanguage = uiState.deviceConfig.headers.entries
                            .firstOrNull { it.key.equals("X-Device-Language", ignoreCase = true) }
                            ?.value.orEmpty()
                        LaunchedEffect(uiState.deviceConfig.country, browseLanguage, uiState.forceEnableMedia) {
                            viewModel.ensureMediaBrowse(MediaBrowseKind.TVSHOW)
                        }
                        MediaBrowseScreen(
                            title = uiState.menuLabel("tvshows", stringResource(R.string.section_tv_shows)),
                            browse = uiState.tvBrowse,
                            fallbackItems = uiState.tvShows,
                            fallbackLoading = uiState.isLoadingCatalog,
                            onSelectFilter = { viewModel.selectMediaFilter(MediaBrowseKind.TVSHOW, it) },
                            onSelectGenre = { viewModel.selectMediaGenre(MediaBrowseKind.TVSHOW, it) },
                            onOpenItem = openDetail
                        )
                    }

                    composable(StoreTab.Movies.route) {
                        val browseLanguage = uiState.deviceConfig.headers.entries
                            .firstOrNull { it.key.equals("X-Device-Language", ignoreCase = true) }
                            ?.value.orEmpty()
                        LaunchedEffect(uiState.deviceConfig.country, browseLanguage, uiState.forceEnableMedia) {
                            viewModel.ensureMediaBrowse(MediaBrowseKind.MOVIE)
                        }
                        MediaBrowseScreen(
                            title = uiState.menuLabel("movies", stringResource(R.string.section_movies)),
                            browse = uiState.movieBrowse,
                            fallbackItems = uiState.movies,
                            fallbackLoading = uiState.isLoadingCatalog,
                            onSelectFilter = { viewModel.selectMediaFilter(MediaBrowseKind.MOVIE, it) },
                            onSelectGenre = { viewModel.selectMediaGenre(MediaBrowseKind.MOVIE, it) },
                            onOpenItem = openDetail
                        )
                    }

                    composable("premium") {
                        PremiumScreen(
                            uiState = uiState,
                            onOpenApp = openDetail,
                            onBack = { navController.popBackStack() }
                        )
                    }

                    composable(StoreTab.AppsGames.route) {
                        val browseLanguage = uiState.deviceConfig.headers.entries
                            .firstOrNull { it.key.equals("X-Device-Language", ignoreCase = true) }
                            ?.value.orEmpty()
                        LaunchedEffect(
                            uiState.deviceConfig.country,
                            browseLanguage,
                            uiState.isLoadingCatalog,
                            uiState.appCategories,
                            uiState.appRankTypes
                        ) {
                            viewModel.ensureAppsBrowse()
                        }
                        AppsGamesScreen(
                            uiState = uiState,
                            onSelectRankType = { viewModel.selectAppsRank(it) },
                            onSelectCategory = { viewModel.selectAppsCategory(it) },
                            onRetry = { viewModel.retryAppsBrowse() },
                            onOpenApp = openDetail
                        )
                    }

                    composable("settings") {
                        DownloadsSettingsScreen(
                            uiState = uiState,
                            onBack = { navController.popBackStack() },
                            onOpenWelcome = { navController.navigate("welcome") },
                            onChangeCountry = { viewModel.changeCountry(it) },
                            onChangeLanguage = { viewModel.changeLanguage(it) },
                            onReloadLocales = { viewModel.loadLgLocales() },
                            onToggleForceMedia = { viewModel.setForceEnableMedia(it) }
                        )
                    }

                    composable(
                        route = "detail/{appId}",
                        arguments = listOf(navArgument("appId") { type = NavType.StringType })
                    ) { entry ->
                        val rawId = entry.arguments?.getString("appId").orEmpty()
                        val appId = runCatching {
                            String(
                                Base64.decode(
                                    rawId,
                                    Base64.URL_SAFE or Base64.NO_WRAP
                                ),
                                StandardCharsets.UTF_8
                            )
                        }.getOrDefault(rawId)
                        val appContext = LocalContext.current.applicationContext as Application
                        val detailViewModel: DetailViewModel = viewModel(
                            viewModelStoreOwner = entry,
                            factory = ViewModelProvider.AndroidViewModelFactory.getInstance(appContext)
                        )
                        val detailState by detailViewModel.uiState.collectAsStateWithLifecycle()
                        LaunchedEffect(appId) {
                            detailViewModel.loadIfNeeded(appId)
                        }
                        AppDetailScreen(
                            appId = appId,
                            detailState = detailState,
                            downloadState = uiState.downloadState,
                            onBack = { navController.popBackStack() },
                            onDownloadClick = { viewModel.downloadIpk(it) },
                            onDownloadImage = { url, folderName, baseName, isVideo, callback ->
                                viewModel.downloadPreview(
                                    url,
                                    folderName,
                                    baseName,
                                    isVideo,
                                    callback
                                )
                            },
                            onOpenApp = { targetId ->
                                val encodedTarget = Base64.encodeToString(
                                    targetId.toByteArray(StandardCharsets.UTF_8),
                                    Base64.URL_SAFE or Base64.NO_WRAP
                                )
                                navController.navigate("detail/$encodedTarget")
                            },
                            onSelectSeason = { seasonId -> detailViewModel.selectSeason(seasonId) },
                            onOpenSeller = { sellerId, sellerName ->
                                detailViewModel.openSeller(sellerId, sellerName)
                            },
                            onCloseSeller = { detailViewModel.closeSeller() },
                            onRateApp = { targetId, point -> detailViewModel.submitRating(targetId, point) },
                            onRatingMessageShown = { detailViewModel.clearRatingMessage() }
                        )
                    }
                }
            }
        }
    }
    }
}
