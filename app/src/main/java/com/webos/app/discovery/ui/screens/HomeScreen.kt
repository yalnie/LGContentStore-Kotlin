@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class
)

package com.webos.app.discovery.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.webos.app.discovery.R
import com.webos.app.discovery.data.model.AppItem
import com.webos.app.discovery.ui.LocalStoreLabels
import com.webos.app.discovery.ui.viewmodel.StoreUiState
import kotlinx.coroutines.launch
import androidx.compose.ui.res.painterResource

@Composable
fun HomeScreen(
    uiState: StoreUiState,
    onRefresh: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenPremium: () -> Unit,
    onQueryChange: (String) -> Unit,
    onSearch: (String) -> Unit,
    onOpenApp: (String) -> Unit,
    onRemoveRecentSearch: (String) -> Unit,
    onClearRecentSearches: () -> Unit,
    onRemoveRecentViewed: (String) -> Unit,
    onClearRecentViewed: () -> Unit
) {
    val labels = LocalStoreLabels.current
    val loadingCatalog = uiState.isLoadingCatalog
    Column(modifier = Modifier.fillMaxSize()) {
        StoreHeader(
            title = labels.text("title", stringResource(R.string.app_name)),
            actions = {
                CircleIconButton(
                    iconRes = R.drawable.ic_outline_workspace_premium_24,
                    contentDescription = uiState.menuLabel("premium", stringResource(R.string.nav_premium)),
                    onClick = onOpenPremium,
                    enabled = !loadingCatalog
                )
                CircleIconButton(
                    iconRes = R.drawable.ic_outline_settings_24,
                    contentDescription = stringResource(R.string.settings_desc),
                    onClick = onOpenSettings,
                    enabled = !loadingCatalog
                )
            }
        )

        StoreSearchBar(
            uiState = uiState,
            onQueryChange = onQueryChange,
            onSearch = onSearch,
            onOpenApp = onOpenApp,
            onRemoveRecentSearch = onRemoveRecentSearch,
            onClearRecentSearches = onClearRecentSearches,
            onRemoveRecentViewed = onRemoveRecentViewed,
            onClearRecentViewed = onClearRecentViewed,
            enabled = !loadingCatalog,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp)
        )

        val initialLoading = uiState.isLoadingCatalog && uiState.allApps.isEmpty()
        val isRefreshing = uiState.isLoadingCatalog && !initialLoading
        val pullToRefreshState = rememberPullToRefreshState()
        PullToRefreshBox(
            modifier = Modifier.fillMaxSize(),
            state = pullToRefreshState,
            isRefreshing = isRefreshing,
            onRefresh = onRefresh,
            indicator = {
                PullToRefreshDefaults.LoadingIndicator(
                    state = pullToRefreshState,
                    isRefreshing = isRefreshing,
                    modifier = Modifier.align(Alignment.TopCenter)
                )
            }
        ) {
            when {
                initialLoading -> {
                    LoadingState()
                }
                uiState.catalogError != null && uiState.allApps.isEmpty() -> {
                    ErrorState(
                        message = uiState.catalogError,
                        retryLabel = stringResource(R.string.retry),
                        onRetry = onRefresh
                    )
                }
                else -> {
                    val featured = uiState.featuredApps.ifEmpty {
                        buildList {
                            addAll(uiState.movies.take(2))
                            addAll(uiState.tvShows.take(2))
                            addAll(uiState.allApps.sortedByDescending { it.evaluationAverage }.take(4))
                        }.distinctBy { it.id }.take(8)
                    }
                    val topApps = uiState.allApps
                        .sortedWith(compareByDescending<AppItem> { it.evaluationAverage }.thenByDescending { it.evaluationCount })
                        .take(20)

                    LazyColumn(
                        contentPadding = PaddingValues(bottom = 28.dp),
                        verticalArrangement = Arrangement.spacedBy(22.dp)
                    ) {
            if (featured.isNotEmpty()) {
                item(key = "hero") {
                    FeaturedCarousel(
                        featured = featured,
                        onOpenApp = onOpenApp,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                }
            }

            if (uiState.homeShelves.isNotEmpty()) {
                items(uiState.homeShelves, key = { it.serviceCode }) { shelf ->
                    if (shelf.serviceCode == "tvshows" || shelf.serviceCode == "movies") {
                        MediaShelf(
                            title = shelf.title,
                            items = shelf.items.take(20),
                            onOpenItem = onOpenApp
                        )
                    } else {
                        StoreShelf(
                            title = shelf.title,
                            items = shelf.items.take(20),
                            onOpenApp = onOpenApp,
                            actionLabel = if (shelf.serviceCode == "premium") {
                                labels.sentence("more", stringResource(R.string.see_all))
                            } else null,
                            onAction = if (shelf.serviceCode == "premium") onOpenPremium else null
                        )
                    }
                }
            } else {
                if (topApps.isNotEmpty()) {
                    item(key = "top_apps") {
                        StoreShelf(
                            title = stringResource(R.string.section_top_apps),
                            items = topApps,
                            onOpenApp = onOpenApp
                        )
                    }
                }
                if (uiState.hasTvShows && uiState.tvShows.isNotEmpty()) {
                    item(key = "tv_shows") {
                        MediaShelf(
                            title = uiState.menuLabel(
                                "tvshows",
                                stringResource(R.string.section_tv_shows)
                            ),
                            items = uiState.tvShows.take(20),
                            onOpenItem = onOpenApp
                        )
                    }
                }
                if (uiState.hasMovies && uiState.movies.isNotEmpty()) {
                    item(key = "movies") {
                        MediaShelf(
                            title = uiState.menuLabel(
                                "movies",
                                stringResource(R.string.section_movies)
                            ),
                            items = uiState.movies.take(20),
                            onOpenItem = onOpenApp
                        )
                    }
                }
            }
                    }
                }
            }
        }
    }
}

@Composable
private fun FeaturedCarousel(
    featured: List<AppItem>,
    onOpenApp: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val pagerState = rememberPagerState(pageCount = { featured.size })
    val scope = rememberCoroutineScope()
    Column(modifier = modifier.fillMaxWidth()) {
        HorizontalPager(
            state = pagerState,
            pageSpacing = 12.dp,
            modifier = Modifier.fillMaxWidth()
        ) { page ->
            val app = featured[page]
            HeroBannerCard(
                app = app,
                onClick = { onOpenApp(app.id) },
                modifier = Modifier.fillMaxWidth()
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            repeat(featured.size) { index ->
                val selected = pagerState.currentPage == index
                Box(
                    modifier = Modifier
                        .padding(horizontal = 4.dp)
                        .size(width = if (selected) 20.dp else 8.dp, height = 8.dp)
                        .clip(MaterialTheme.shapes.small)
                        .background(
                            if (selected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.outlineVariant
                        )
                        .clickable {
                            scope.launch { pagerState.animateScrollToPage(index) }
                        }
                )
            }
        }
    }
}

@Composable
private fun HeroBannerCard(
    app: AppItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.linearGradient(
                        listOf(
                            MaterialTheme.colorScheme.primaryContainer,
                            MaterialTheme.colorScheme.tertiaryContainer
                        )
                    )
                )
                .padding(18.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIconImage(
                    iconUrl = app.iconUrl,
                    contentDescription = app.displayTitle,
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier.size(112.dp)
                )
                Spacer(modifier = Modifier.width(16.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = app.displayTitle,
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = localizedCategoryLabel(app.type, app.categoryName)
                            .ifBlank { LocalStoreLabels.current.text("premium", stringResource(R.string.nav_premium)) },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                    )
                    val isMedia = app.type == "MOVIE" || app.type == "TVSHOW"
                    if (isMedia) {
                        if (app.description.isNotBlank()) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = app.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    } else {
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (app.evaluationAverage > 0.0) {
                                Surface(
                                    shape = MaterialTheme.shapes.small,
                                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.75f)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                    ) {
                                        Icon(
                                            painterResource(R.drawable.ic_outline_star_24),
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = "%.1f".format((app.evaluationAverage / 2.0).coerceIn(0.0, 5.0)),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Text(
                                text = app.priceLabel.ifBlank {
                                    LocalStoreLabels.current.text("_3d_price_free", stringResource(R.string.free))
                                },
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StoreShelf(
    title: String,
    items: List<AppItem>,
    onOpenApp: (String) -> Unit,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionHeader(
            title = title,
            actionLabel = actionLabel,
            onAction = onAction
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(items, key = { it.id }) { item ->
                AppTileCard(
                    appId = item.id,
                    title = item.displayTitle,
                    subtitle = item.categoryName.ifBlank { item.priceLabel },
                    iconUrl = item.iconUrl,
                    onClick = { onOpenApp(item.id) }
                )
            }
        }
    }
}

@Composable
private fun MediaShelf(
    title: String,
    items: List<AppItem>,
    onOpenItem: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionHeader(title = title)
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(items, key = { it.id }) { item ->
                PosterTileCard(
                    itemId = item.id,
                    title = item.displayTitle,
                    subtitle = localizedCategoryLabel(item.type, item.categoryName),
                    imageUrl = item.iconUrl,
                    onClick = { onOpenItem(item.id) }
                )
            }
        }
    }
}
