package com.webos.app.discovery.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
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
import com.webos.app.discovery.ui.viewmodel.StoreUiState

@Composable
fun AppsGamesScreen(
    uiState: StoreUiState,
    onSelectRankType: (String) -> Unit,
    onSelectCategory: (String) -> Unit,
    onRetry: () -> Unit,
    onOpenApp: (String) -> Unit
) {
    val browse = uiState.appsBrowse
    val title = uiState.menuLabel("appsngames", stringResource(R.string.apps_games_title))
    val selectedRankName = uiState.appRankName(browse.selectedRankId)
    val selectedCategoryName = uiState.appCategoryName(browse.selectedCategoryId)
    val subtitle = if (selectedRankName.isNotBlank() && selectedCategoryName.isNotBlank()) {
        stringResource(R.string.apps_games_subtitle, selectedRankName, selectedCategoryName)
    } else {
        selectedRankName.ifBlank { selectedCategoryName }.takeIf { it.isNotBlank() }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        StoreHeader(title = title, subtitle = subtitle)

        if (uiState.appRankTypes.isNotEmpty()) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(horizontal = 16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(uiState.appRankTypes, key = { "rank_${it.id}" }) { rank ->
                    FilterChip(
                        selected = browse.selectedRankId == rank.id,
                        onClick = { onSelectRankType(rank.id) },
                        label = { Text(rank.name) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                        )
                    )
                }
            }
        }

        if (uiState.appCategories.isNotEmpty()) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(uiState.appCategories, key = { "category_${it.id}" }) { category ->
                    FilterChip(
                        selected = browse.selectedCategoryId == category.id,
                        onClick = { onSelectCategory(category.id) },
                        label = { Text(category.name) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                        )
                    )
                }
            }
        }

        when {
            browse.isLoading || (uiState.isLoadingCatalog && !browse.loaded) -> {
                LoadingState()
            }
            !browse.error.isNullOrBlank() -> {
                ErrorState(
                    message = browse.error ?: stringResource(R.string.msg_failed_load_store),
                    retryLabel = stringResource(R.string.retry),
                    onRetry = onRetry
                )
            }
            !browse.loaded -> {
                LoadingState()
            }
            browse.items.isEmpty() -> {
                val rankLabel = selectedRankName.ifBlank { title }
                val categoryLabel = selectedCategoryName.ifBlank { title }
                Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = stringResource(R.string.no_apps_in, rankLabel, categoryLabel),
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
                    gridItems(browse.items, key = { it.id }) { app ->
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
