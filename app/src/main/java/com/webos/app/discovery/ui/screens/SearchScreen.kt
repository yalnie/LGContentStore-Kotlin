@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.webos.app.discovery.ui.screens

import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.SearchBar
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExpandedFullScreenSearchBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.SearchBarState
import androidx.compose.material3.SearchBarValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.webos.app.discovery.R
import com.webos.app.discovery.data.model.RecentViewedItem
import com.webos.app.discovery.ui.LocalStoreLabels
import com.webos.app.discovery.ui.viewmodel.StoreUiState
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import androidx.compose.ui.res.painterResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StoreSearchBar(
    uiState: StoreUiState,
    onQueryChange: (String) -> Unit,
    onSearch: (String) -> Unit,
    onOpenApp: (String) -> Unit,
    onRemoveRecentSearch: (String) -> Unit,
    onClearRecentSearches: () -> Unit,
    onRemoveRecentViewed: (String) -> Unit,
    onClearRecentViewed: () -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier
) {
    // Deliberately not rememberSaveable: the search bar must always start collapsed,
    // even after activity/process recreation on older Android versions.
    val searchBarState = remember {
        SearchBarState(
            initialValue = SearchBarValue.Collapsed,
            animationSpecForExpand = tween(durationMillis = 320),
            animationSpecForCollapse = tween(durationMillis = 220)
        )
    }
    val textFieldState = rememberTextFieldState(initialText = uiState.searchQuery)
    val scope = rememberCoroutineScope()
    val collapsedInteractionSource = remember { MutableInteractionSource() }
    var wasExpanded by remember { mutableStateOf(false) }

    fun clearSearchAndCollapse() {
        if (textFieldState.text.isNotEmpty()) {
            textFieldState.clearText()
        }
        onQueryChange("")
        scope.launch {
            if (searchBarState.targetValue != SearchBarValue.Collapsed) {
                searchBarState.animateToCollapsed()
            }
        }
    }

    BackHandler(enabled = searchBarState.targetValue == SearchBarValue.Expanded) {
        clearSearchAndCollapse()
    }

    LaunchedEffect(searchBarState.targetValue) {
        if (searchBarState.targetValue == SearchBarValue.Expanded) {
            wasExpanded = true
        } else if (wasExpanded) {
            wasExpanded = false
            if (textFieldState.text.isNotEmpty()) {
                textFieldState.clearText()
            }
            onQueryChange("")
        }
    }

    LaunchedEffect(textFieldState) {
        snapshotFlow { textFieldState.text.toString() }
            .distinctUntilChanged()
            .collect { onQueryChange(it) }
    }
    LaunchedEffect(uiState.searchQuery) {
        if (textFieldState.text.toString() != uiState.searchQuery) {
            textFieldState.setTextAndPlaceCursorAtEnd(uiState.searchQuery)
        }
    }

    fun submitSearch(raw: String) {
        onSearch(raw)
    }

    val inputField: @Composable () -> Unit = {
        SearchBarDefaults.InputField(
            textFieldState = textFieldState,
            searchBarState = searchBarState,
            onSearch = { query -> submitSearch(query) },
            enabled = enabled,
            modifier = Modifier.focusProperties {
                // Do not let automatic/restored focus expand the bar on launch.
                canFocus = enabled && searchBarState.targetValue == SearchBarValue.Expanded
            },
            placeholder = {
                Text(
                    LocalStoreLabels.current.title(
                        "search_title",
                        stringResource(R.string.search_placeholder)
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            leadingIcon = {
                if (searchBarState.targetValue == SearchBarValue.Expanded) {
                    IconButton(
                        onClick = { clearSearchAndCollapse() },
                        shapes = IconButtonDefaults.shapes()
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_outline_arrow_back_24),
                            contentDescription = LocalStoreLabels.current.text(
                                "back",
                                stringResource(R.string.back_desc)
                            ),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    Icon(
                        painterResource(R.drawable.ic_outline_search_24),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            trailingIcon = {
                if (textFieldState.text.isNotEmpty()) {
                    IconButton(
                        onClick = { textFieldState.clearText() },
                        shapes = IconButtonDefaults.shapes()
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_outline_close_24),
                            contentDescription = stringResource(R.string.clear_desc),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        )
    }

    val collapsedBarModifier = if (searchBarState.targetValue == SearchBarValue.Collapsed) {
        modifier
            .fillMaxWidth()
            .then(if (!enabled) Modifier.alpha(0.5f) else Modifier)
            .clickable(
                enabled = enabled,
                interactionSource = collapsedInteractionSource,
                indication = null,
                onClick = { scope.launch { searchBarState.animateToExpanded() } }
            )
    } else {
        modifier.fillMaxWidth()
    }

    SearchBar(
        state = searchBarState,
        inputField = inputField,
        shape = SearchBarDefaults.inputFieldShape,
        modifier = collapsedBarModifier
    )

    ExpandedFullScreenSearchBar(
        state = searchBarState,
        inputField = inputField
    ) {
        SearchContent(
            modifier = Modifier.fillMaxSize(),
            uiState = uiState,
            onSubmit = { submitSearch(it) },
            onRemoveRecentSearch = onRemoveRecentSearch,
            onClearRecentSearches = onClearRecentSearches,
            onRemoveRecentViewed = onRemoveRecentViewed,
            onClearRecentViewed = onClearRecentViewed,
            onOpenApp = { targetId ->
                if (textFieldState.text.isNotEmpty()) {
                    textFieldState.clearText()
                }
                onQueryChange("")
                scope.launch {
                    runCatching { searchBarState.animateToCollapsed() }
                    onOpenApp(targetId)
                }
            }
        )
    }
}

@Composable
private fun SearchContent(
    modifier: Modifier = Modifier,
    uiState: StoreUiState,
    onSubmit: (String) -> Unit,
    onRemoveRecentSearch: (String) -> Unit,
    onClearRecentSearches: () -> Unit,
    onRemoveRecentViewed: (String) -> Unit,
    onClearRecentViewed: () -> Unit,
    onOpenApp: (String) -> Unit
) {
    Box(modifier = modifier) {
        when {
            uiState.isSearching -> {
                LoadingState()
            }
            uiState.searchError != null -> {
                ErrorState(
                    message = uiState.searchError ?: stringResource(R.string.msg_search_failed),
                    retryLabel = stringResource(R.string.retry)
                )
            }
            else -> {
                val query = uiState.searchQuery.trim()
                val submitted = uiState.submittedQuery.isNotBlank() &&
                    uiState.submittedQuery == query
                LazyColumn(
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (query.isBlank()) {
                        if (uiState.popularKeywords.isNotEmpty()) {
                            item(key = "popular_title") {
                                SearchSectionTitle(LocalStoreLabels.current.text("search_popularKeyword", stringResource(R.string.popular_keywords)))
                            }
                            items(uiState.popularKeywords.take(5), key = { "popular:$it" }) { keyword ->
                                SearchTextRow(
                                    text = keyword,
                                    onClick = { onSubmit(keyword) }
                                )
                            }
                        }
                        if (uiState.recentSearches.isNotEmpty()) {
                            item(key = "recent_title") {
                                SearchSectionTitle(
                                    title = LocalStoreLabels.current.text("search_recentKeyword", stringResource(R.string.recent_searches)),
                                    actionLabel = stringResource(R.string.clear_all),
                                    onAction = onClearRecentSearches
                                )
                            }
                            items(uiState.recentSearches, key = { "recent:$it" }) { keyword ->
                                SearchTextRow(
                                    text = keyword,
                                    showClear = true,
                                    onClear = { onRemoveRecentSearch(keyword) },
                                    onClick = { onSubmit(keyword) }
                                )
                            }
                        }
                        if (uiState.recentViewed.isNotEmpty()) {
                            item(key = "recent_viewed_title") {
                                SearchSectionTitle(
                                    title = LocalStoreLabels.current.text("search_recentresults", stringResource(R.string.recent_results)),
                                    actionLabel = stringResource(R.string.clear_all),
                                    onAction = onClearRecentViewed
                                )
                            }
                            item(key = "recent_viewed_row") {
                                RecentViewedRow(
                                    items = uiState.recentViewed,
                                    onOpenApp = onOpenApp,
                                    onRemove = onRemoveRecentViewed
                                )
                            }
                        }
                    } else if (!submitted) {
                        if (uiState.autoKeywords.isNotEmpty()) {
                            item(key = "suggested_title") {
                                SearchSectionTitle(LocalStoreLabels.current.text("search_suggestedKeywords", stringResource(R.string.suggested_keywords)))
                            }
                            items(uiState.autoKeywords, key = { "suggest:$it" }) { keyword ->
                                SearchTextRow(
                                    text = keyword,
                                    onClick = { onSubmit(keyword) }
                                )
                            }
                        }
                    } else {
                        val grouped = uiState.searchResults.groupBy { doc ->
                            when {
                                !doc.code.isNullOrBlank() -> doc.code!!.lowercase()
                                doc.isApp -> "app"
                                else -> "content"
                            }
                        }
                        val knownOrder = listOf("app", "apps", "movie", "tvshow", "premium", "contents", "content")
                        val knownSet = knownOrder.toSet()
                        val ordered = knownOrder.filter { grouped.containsKey(it) } +
                            grouped.keys.filterNot { it in knownSet }
                        if (ordered.isEmpty()) {
                            item(key = "no_results") {
                                Text(
                                    stringResource(R.string.no_results_for, uiState.searchQuery),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 28.dp)
                                )
                            }
                        }
                        ordered.forEach { key ->
                            val docs = grouped[key].orEmpty()
                            if (docs.isNotEmpty()) {
                                item(key = "header:$key") {
                                    SearchSectionTitle(
                                        when (key) {
                                            "app", "apps" -> uiState.menuLabel(
                                                "appsngames",
                                                stringResource(R.string.nav_apps_games)
                                            )
                                            "movie", "movies" -> uiState.menuLabel(
                                                "movies",
                                                stringResource(R.string.nav_movies)
                                            )
                                            "tvshow", "tvshows" -> uiState.menuLabel(
                                                "tvshows",
                                                stringResource(R.string.nav_tv_shows)
                                            )
                                            "premium" -> uiState.menuLabel(
                                                "premium",
                                                stringResource(R.string.nav_premium)
                                            )
                                            else -> LocalStoreLabels.current.text(
                                                "search_section08",
                                                stringResource(R.string.search_section_other)
                                            )
                                        }
                                    )
                                }
                                items(docs, key = { "$key:${it.resolvedId}" }) { doc ->
                                    val docType = when (doc.code?.lowercase()) {
                                        "movie" -> "MOVIE"
                                        "tvshow" -> "TVSHOW"
                                        "premium" -> "PREMIUM"
                                        else -> "S"
                                    }
                                    AppListCard(
                                        appId = if (doc.isApp) doc.resolvedId else "",
                                        title = doc.resolvedName,
                                        category = localizedCategoryLabel(docType, doc.resolvedCategory),
                                        price = doc.resolvedPrice,
                                        iconUrl = doc.resolvedIcon,
                                        onClick = { onOpenApp(doc.resolvedId) }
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
private fun RecentViewedRow(
    items: List<RecentViewedItem>,
    onOpenApp: (String) -> Unit,
    onRemove: (String) -> Unit
) {
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(vertical = 2.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        items(items, key = { it.id }) { item ->
            RecentViewedCard(
                item = item,
                onClick = { onOpenApp(item.id) },
                onRemove = { onRemove(item.id) }
            )
        }
    }
}

@Composable
private fun RecentViewedCard(
    item: RecentViewedItem,
    onClick: () -> Unit,
    onRemove: () -> Unit
) {
    Card(
        onClick = onClick,
        modifier = Modifier.width(132.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        shape = MaterialTheme.shapes.large
    ) {
        Box {
            Column(
                modifier = Modifier.padding(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .clip(MaterialTheme.shapes.medium)
                        .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                ) {
                    AsyncImage(
                        model = item.thumbnail,
                        contentDescription = item.title,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val categoryText = localizedCategoryLabel(item.type, item.categoryName)
                if (categoryText.isNotBlank()) {
                    Text(
                        text = categoryText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                    .clickable(onClick = onRemove),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painterResource(R.drawable.ic_outline_close_24),
                    contentDescription = stringResource(R.string.remove_desc),
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun SearchSectionTitle(
    title: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 10.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.weight(1f)
        )
        if (onAction != null && !actionLabel.isNullOrBlank()) {
            TextButton(
                onClick = onAction,
                shapes = ButtonDefaults.shapes()
            ) {
                Text(actionLabel)
            }
        }
    }
}

@Composable
private fun SearchTextRow(
    text: String,
    showClear: Boolean = false,
    onClear: () -> Unit = {},
    onClick: () -> Unit
) {
    Card(
        onClick = onClick,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        ListItem(
            colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            headlineContent = { Text(text, color = MaterialTheme.colorScheme.onSurface) },
            leadingContent = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        painterResource(R.drawable.ic_outline_search_24),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            trailingContent = if (showClear) {
                {
                    IconButton(onClick = onClear, shapes = IconButtonDefaults.shapes()) {
                        Icon(
                            painterResource(R.drawable.ic_outline_close_24),
                            contentDescription = stringResource(R.string.remove_desc),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else null
        )
    }
}
