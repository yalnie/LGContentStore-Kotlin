package com.webos.app.discovery.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.webos.app.discovery.R
import com.webos.app.discovery.data.model.AppItem
import com.webos.app.discovery.ui.LocalStoreLabels
import com.webos.app.discovery.ui.viewmodel.MediaBrowseState
import com.webos.app.discovery.ui.viewmodel.StoreUiState

@Composable
fun PremiumScreen(
    uiState: StoreUiState,
    onOpenApp: (String) -> Unit,
    onBack: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        StoreHeader(
            title = uiState.menuLabel("premium", stringResource(R.string.section_premium)),
            subtitle = stringResource(R.string.premium_subtitle),
            onBack = onBack
        )
        when {
            uiState.isLoadingCatalog && uiState.premiumApps.isEmpty() -> {
                LoadingState()
            }
            uiState.premiumApps.isEmpty() -> {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = stringResource(R.string.no_region_content, stringResource(R.string.section_premium)),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            else -> {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 300.dp),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 28.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    gridItems(uiState.premiumApps, key = { it.id }) { app ->
                        AppListCard(
                            appId = app.id,
                            title = app.displayTitle,
                            category = app.categoryName,
                            price = app.displayPrice,
                            iconUrl = app.iconUrl,
                            onClick = { onOpenApp(app.id) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun MediaBrowseScreen(
    title: String,
    browse: MediaBrowseState,
    fallbackItems: List<AppItem>,
    fallbackLoading: Boolean,
    onSelectFilter: (String) -> Unit,
    onSelectGenre: (String) -> Unit,
    onOpenItem: (String) -> Unit
) {
    val hasBrowseResult = browse.loaded && (
        browse.items.isNotEmpty() ||
            browse.filters.isNotEmpty() ||
            browse.genres.isNotEmpty() ||
            browse.selectedMenuCode != null ||
            browse.selectedGenreCode != null
        )
    val items = if (hasBrowseResult) browse.items else fallbackItems
    val isLoading = browse.isLoading || (fallbackLoading && items.isEmpty() && !hasBrowseResult)
    val labels = LocalStoreLabels.current
    Column(modifier = Modifier.fillMaxSize()) {
        StoreHeader(title = title)
        if (browse.filters.isNotEmpty()) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(horizontal = 16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(browse.filters, key = { it.code }) { option ->
                    FilterChip(
                        selected = browse.selectedGenreCode == null &&
                            browse.selectedMenuCode == option.code,
                        onClick = { onSelectFilter(option.code) },
                        label = { Text(option.name) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                        )
                    )
                }
            }
        }
        if (browse.genres.isNotEmpty()) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(browse.genres, key = { it.code }) { option ->
                    val selected = if (browse.selectedGenreCode == null) {
                        option.code == browse.allGenreCode
                    } else {
                        option.code == browse.selectedGenreCode
                    }
                    FilterChip(
                        selected = selected,
                        onClick = { onSelectGenre(option.code) },
                        label = { Text(option.name) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                        )
                    )
                }
            }
        }
        if (browse.showTopPicks && browse.selectedGenreCode == null && !isLoading) {
            val topPicksLabel = labels.text("sdp_tv_015", browse.topPicksTitle.orEmpty())
            if (topPicksLabel.isNotBlank()) {
                Text(
                    text = topPicksLabel,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 2.dp)
                )
            }
        }
        when {
            isLoading -> {
                LoadingState()
            }
            items.isEmpty() -> {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = stringResource(R.string.no_region_content, title),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            else -> {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 320.dp),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 28.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    gridItems(items, key = { it.id }) { item ->
                        MediaListCard(
                            item = item,
                            onClick = { onOpenItem(item.id) }
                        )
                    }
                }
            }
        }
    }
}
