package com.webos.app.discovery.ui.viewmodel

import android.app.Application
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.webos.app.discovery.R
import com.webos.app.discovery.ui.StoreLabels
import com.webos.app.discovery.data.model.AppItem
import com.webos.app.discovery.data.model.AppstoreCategory
import com.webos.app.discovery.data.model.MediaBrowseKind
import com.webos.app.discovery.data.model.MediaFilterOption
import com.webos.app.discovery.data.model.DeviceSessionConfig
import com.webos.app.discovery.data.model.DownloadState
import com.webos.app.discovery.data.model.DownloadedIpk
import com.webos.app.discovery.data.model.LgCountry
import com.webos.app.discovery.data.model.LgLanguage
import com.webos.app.discovery.data.model.RecentViewedItem
import com.webos.app.discovery.data.model.SearchDocItem
import com.webos.app.discovery.data.model.StoreShelf
import com.webos.app.discovery.data.repository.SdpRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class MediaBrowseState(
    val items: List<AppItem> = emptyList(),
    val filters: List<MediaFilterOption> = emptyList(),
    val genres: List<MediaFilterOption> = emptyList(),
    val allGenreCode: String? = null,
    val selectedMenuCode: String? = null,
    val selectedGenreCode: String? = null,
    val showTopPicks: Boolean = false,
    val topPicksTitle: String? = null,
    val isLoading: Boolean = false,
    val loaded: Boolean = false,
    val error: String? = null
)

data class AppsBrowseState(
    val items: List<AppItem> = emptyList(),
    val selectedRankId: String = "",
    val selectedCategoryId: String = "",
    val isLoading: Boolean = false,
    val loaded: Boolean = false,
    val error: String? = null
)

data class StoreUiState(
    val allApps: List<AppItem> = emptyList(),
    val premiumApps: List<AppItem> = emptyList(),
    val featuredApps: List<AppItem> = emptyList(),
    val homeShelves: List<StoreShelf> = emptyList(),
    val tvShows: List<AppItem> = emptyList(),
    val movies: List<AppItem> = emptyList(),
    val hasTvShows: Boolean = false,
    val hasMovies: Boolean = false,
    val isLoadingCatalog: Boolean = false,
    val catalogError: String? = null,

    val searchQuery: String = "",
    val submittedQuery: String = "",
    val popularKeywords: List<String> = emptyList(),
    val autoKeywords: List<String> = emptyList(),
    val searchResults: List<SearchDocItem> = emptyList(),
    val recentSearches: List<String> = emptyList(),
    val recentViewed: List<RecentViewedItem> = emptyList(),
    val isSearching: Boolean = false,
    val searchError: String? = null,

    val downloadState: DownloadState = DownloadState.Idle,
    val downloadedFiles: List<DownloadedIpk> = emptyList(),
    val deviceConfig: DeviceSessionConfig = DeviceSessionConfig(),
    val sessionStatusMessage: String? = null,
    val hasDeviceConfig: Boolean = false,
    val hasCmdline: Boolean = false,
    val lgCountries: List<LgCountry> = emptyList(),
    val lgLanguages: List<LgLanguage> = emptyList(),
    val lgLocalesLoading: Boolean = false,
    val lgLocalesError: String? = null,

    val forceEnableMedia: Boolean = false,
    val mediaHiddenByApi: Boolean = false,
    val menuTitles: Map<String, String> = emptyMap(),
    val appCategories: List<AppstoreCategory> = emptyList(),
    val appRankTypes: List<AppstoreCategory> = emptyList(),
    val commonLang: Map<String, String> = emptyMap(),
    val movieBrowse: MediaBrowseState = MediaBrowseState(),
    val tvBrowse: MediaBrowseState = MediaBrowseState(),
    val appsBrowse: AppsBrowseState = AppsBrowseState()
) {
    val labels: StoreLabels
        get() = StoreLabels(
            values = commonLang,
            countryCode = deviceConfig.country,
            languageTag = deviceConfig.headers.entries
                .firstOrNull { it.key.equals("X-Device-Language", ignoreCase = true) }
                ?.value
                ?.takeIf { it.isNotBlank() }
                ?: deviceConfig.headers.entries
                    .firstOrNull { it.key.equals("X-Device-Locale", ignoreCase = true) }
                    ?.value
                    ?.takeIf { it.isNotBlank() }
                ?: "en"
        )

    fun menuLabel(serviceCode: String, fallback: String): String {
        val normalized = if (serviceCode == "appsgames") "appsngames" else serviceCode
        menuTitles[normalized]?.takeIf { it.isNotBlank() }?.let { return it }
        val key = when (normalized) {
            "main" -> "main_title_1"
            "tvshows" -> "tvShow_title"
            "movies" -> "movie_title"
            "appsngames" -> "search_section04"
            "premium" -> "premium"
            else -> null
        }
        if (key != null) {
            val raw = commonLang[key]?.takeIf { value -> value.isNotBlank() } ?: fallback
            return labels.smartTitle(raw)
        }
        return fallback
    }

    fun appRankName(rankId: String): String =
        appRankTypes.firstOrNull { it.id == rankId }?.name.orEmpty()

    fun appCategoryName(categoryId: String): String =
        appCategories.firstOrNull { it.id == categoryId }?.name.orEmpty()
}

class StoreViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = SdpRepository.getInstance(application.applicationContext)

    private fun str(@StringRes id: Int, vararg args: Any): String =
        getApplication<Application>().getString(id, *args)

    private val hasConfigAtStart = repository.hasDeviceConfig()

    private val _uiState = MutableStateFlow(
        StoreUiState(
            deviceConfig = repository.getDeviceConfig(),
            downloadedFiles = repository.listDownloadedIpks(),
            hasDeviceConfig = hasConfigAtStart,
            isLoadingCatalog = hasConfigAtStart,
            hasCmdline = repository.hasCmdline(),
            forceEnableMedia = repository.isForceEnableMedia(),
            recentSearches = repository.getRecentSearches(),
            recentViewed = repository.getRecentViewed()
        )
    )
    val uiState: StateFlow<StoreUiState> = _uiState.asStateFlow()

    private var autoSuggestJob: Job? = null
    private var searchJob: Job? = null
    private var searchToken = 0
    private var suggestionToken = 0
    private var movieBrowseJob: Job? = null
    private var tvBrowseJob: Job? = null
    private var appsBrowseJob: Job? = null
    private var movieBrowseToken = 0
    private var tvBrowseToken = 0
    private var appsBrowseToken = 0

    init {
        loadLgLocales()
        if (hasConfigAtStart) {
            loadCatalog(forceRefresh = false)
            loadPopularKeywords()
        }
    }

    fun loadLgLocales() {
        viewModelScope.launch {
            _uiState.update { it.copy(lgLocalesLoading = true, lgLocalesError = null) }
            val result = withContext(Dispatchers.IO) { repository.fetchLgCatalogLocales() }
            result.onSuccess { (countries, languages) ->
                _uiState.update {
                    it.copy(
                        lgCountries = countries,
                        lgLanguages = languages,
                        lgLocalesLoading = false
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        lgLocalesLoading = false,
                        lgLocalesError = err.message ?: str(R.string.load_locales_failed)
                    )
                }
            }
        }
    }

    fun changeCountry(country: LgCountry) {
        viewModelScope.launch {
            _uiState.update { it.copy(sessionStatusMessage = str(R.string.msg_changing_country, country.nameEn)) }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    repository.updateCountry(country)
                    repository.forceRefreshSession().getOrThrow()
                }
            }
            result.onSuccess { cfg ->
                _uiState.update {
                    it.copy(
                        deviceConfig = cfg,
                        sessionStatusMessage = str(R.string.msg_country_changed, country.nameEn, country.code)
                    )
                }
                loadCatalog(forceRefresh = true, clearBeforeLoad = true)
                loadPopularKeywords()
            }.onFailure { err ->
                _uiState.update {
                    it.copy(sessionStatusMessage = str(R.string.msg_country_change_failed, err.message.orEmpty()))
                }
            }
        }
    }

    fun changeLanguage(language: LgLanguage) {
        viewModelScope.launch {
            _uiState.update { it.copy(sessionStatusMessage = str(R.string.msg_changing_language, language.name)) }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    repository.updateLanguage(language)
                    repository.forceRefreshSession().getOrThrow()
                }
            }
            result.onSuccess { cfg ->
                _uiState.update {
                    it.copy(
                        deviceConfig = cfg,
                        sessionStatusMessage = str(R.string.msg_language_changed, language.name)
                    )
                }
                loadCatalog(forceRefresh = true, clearBeforeLoad = true)
                loadPopularKeywords()
            }.onFailure { err ->
                _uiState.update {
                    it.copy(sessionStatusMessage = str(R.string.msg_language_change_failed, err.message.orEmpty()))
                }
            }
        }
    }

    fun setForceEnableMedia(enabled: Boolean) {
        repository.setForceEnableMedia(enabled)
        _uiState.update { it.copy(forceEnableMedia = enabled) }
        loadCatalog(forceRefresh = true, clearBeforeLoad = true)
    }

    fun loadCatalog(forceRefresh: Boolean = false, clearBeforeLoad: Boolean = false) {
        if (!_uiState.value.hasDeviceConfig) return
        viewModelScope.launch {
            if (clearBeforeLoad) {
                movieBrowseJob?.cancel()
                tvBrowseJob?.cancel()
                appsBrowseJob?.cancel()
                movieBrowseToken++
                tvBrowseToken++
                appsBrowseToken++
                _uiState.update { state ->
                    state.copy(
                        allApps = emptyList(),
                        premiumApps = emptyList(),
                        featuredApps = emptyList(),
                        homeShelves = emptyList(),
                        tvShows = emptyList(),
                        movies = emptyList(),
                        hasTvShows = false,
                        hasMovies = false,
                        catalogError = null,
                        isLoadingCatalog = true,
                        movieBrowse = MediaBrowseState(),
                        tvBrowse = MediaBrowseState(),
                        appsBrowse = AppsBrowseState()
                    )
                }
            } else {
                _uiState.update { it.copy(isLoadingCatalog = true, catalogError = null) }
            }
            repository.loadCatalogSnapshot(forceRefresh = forceRefresh)
                .onSuccess { snap ->
                    _uiState.update { state ->
                        val rankIds = snap.appRankTypes.map { it.id }.toSet()
                        val categoryIds = snap.appCategories.map { it.id }.toSet()
                        val currentBrowse = state.appsBrowse
                        val selectedRank = currentBrowse.selectedRankId.takeIf { it in rankIds }
                            ?: snap.appRankTypes.firstOrNull()?.id.orEmpty()
                        val selectedCategory = currentBrowse.selectedCategoryId.takeIf { it in categoryIds }
                            ?: snap.appCategories.firstOrNull()?.id.orEmpty()
                        val appsBrowse = if (
                            selectedRank != currentBrowse.selectedRankId ||
                            selectedCategory != currentBrowse.selectedCategoryId
                        ) {
                            currentBrowse.copy(
                                items = emptyList(),
                                selectedRankId = selectedRank,
                                selectedCategoryId = selectedCategory,
                                isLoading = false,
                                loaded = false,
                                error = null
                            )
                        } else {
                            currentBrowse
                        }
                        state.copy(
                            allApps = snap.apps,
                            premiumApps = snap.premiumApps,
                            featuredApps = snap.featuredApps,
                            homeShelves = snap.shelves,
                            tvShows = snap.tvShows,
                            movies = snap.movies,
                            hasTvShows = snap.hasTvShows,
                            hasMovies = snap.hasMovies,
                            mediaHiddenByApi = snap.mediaHiddenByApi,
                            menuTitles = snap.menuTitles,
                            appCategories = snap.appCategories,
                            appRankTypes = snap.appRankTypes,
                            commonLang = snap.commonLang,
                            isLoadingCatalog = false,
                            appsBrowse = appsBrowse
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isLoadingCatalog = false,
                            catalogError = err.message ?: str(R.string.msg_failed_load_store)
                        )
                    }
                }
        }
    }

    fun ensureAppsBrowse() {
        val state = _uiState.value
        if (!state.hasDeviceConfig) return
        val browse = state.appsBrowse
        if (browse.loaded || browse.isLoading) return
        val categoryId = browse.selectedCategoryId.ifBlank {
            state.appCategories.firstOrNull()?.id.orEmpty()
        }
        val rankId = browse.selectedRankId.ifBlank {
            state.appRankTypes.firstOrNull()?.id.orEmpty()
        }
        if (categoryId.isBlank() || rankId.isBlank()) {
            if (!state.isLoadingCatalog) {
                _uiState.update {
                    it.copy(
                        appsBrowse = it.appsBrowse.copy(
                            loaded = true,
                            isLoading = false,
                            error = str(R.string.msg_failed_load_store)
                        )
                    )
                }
            }
            return
        }
        loadAppsBrowse(categoryId, rankId)
    }

    fun selectAppsRank(rankId: String) {
        val state = _uiState.value
        val browse = state.appsBrowse
        if (browse.selectedRankId == rankId && browse.loaded) return
        val categoryId = browse.selectedCategoryId.ifBlank {
            state.appCategories.firstOrNull()?.id.orEmpty()
        }
        loadAppsBrowse(categoryId, rankId)
    }

    fun selectAppsCategory(categoryId: String) {
        val state = _uiState.value
        val browse = state.appsBrowse
        if (browse.selectedCategoryId == categoryId && browse.loaded) return
        val rankId = browse.selectedRankId.ifBlank {
            state.appRankTypes.firstOrNull()?.id.orEmpty()
        }
        loadAppsBrowse(categoryId, rankId)
    }

    fun retryAppsBrowse() {
        val state = _uiState.value
        val browse = state.appsBrowse
        if (browse.isLoading) return
        loadAppsBrowse(
            browse.selectedCategoryId.ifBlank { state.appCategories.firstOrNull()?.id.orEmpty() },
            browse.selectedRankId.ifBlank { state.appRankTypes.firstOrNull()?.id.orEmpty() }
        )
    }

    fun loadAppsBrowse(categoryId: String, rankId: String) {
        if (!_uiState.value.hasDeviceConfig) return
        if (categoryId.isBlank() || rankId.isBlank()) return
        val token = ++appsBrowseToken
        appsBrowseJob?.cancel()
        appsBrowseJob = viewModelScope.launch {
            _uiState.update { state ->
                state.copy(
                    appsBrowse = state.appsBrowse.copy(
                        selectedCategoryId = categoryId,
                        selectedRankId = rankId,
                        isLoading = true,
                        error = null
                    )
                )
            }
            val rankType = rankId.toIntOrNull()
            val result = if (rankType == null) {
                Result.failure(IllegalArgumentException(str(R.string.msg_failed_load_store)))
            } else {
                repository.fetchAppstoreAppList(categoryId, rankType)
            }
            if (token != appsBrowseToken) return@launch
            result.onSuccess { items ->
                _uiState.update { state ->
                    state.copy(
                        appsBrowse = state.appsBrowse.copy(
                            items = items,
                            isLoading = false,
                            loaded = true,
                            error = null
                        )
                    )
                }
            }.onFailure { err ->
                _uiState.update { state ->
                    state.copy(
                        appsBrowse = state.appsBrowse.copy(
                            isLoading = false,
                            loaded = true,
                            error = err.message ?: str(R.string.msg_failed_load_store)
                        )
                    )
                }
            }
        }
    }

    private fun browseState(kind: MediaBrowseKind): MediaBrowseState =
        if (kind == MediaBrowseKind.MOVIE) _uiState.value.movieBrowse else _uiState.value.tvBrowse

    private fun updateBrowseState(kind: MediaBrowseKind, transform: (MediaBrowseState) -> MediaBrowseState) {
        _uiState.update { state ->
            if (kind == MediaBrowseKind.MOVIE) {
                state.copy(movieBrowse = transform(state.movieBrowse))
            } else {
                state.copy(tvBrowse = transform(state.tvBrowse))
            }
        }
    }

    fun ensureMediaBrowse(kind: MediaBrowseKind) {
        val state = browseState(kind)
        if (!state.loaded && !state.isLoading) {
            loadMediaBrowse(kind, state.selectedMenuCode, state.selectedGenreCode)
        }
    }

    fun selectMediaFilter(kind: MediaBrowseKind, filterCode: String) {
        loadMediaBrowse(kind, menuCode = filterCode, genreCode = null)
    }

    fun selectMediaGenre(kind: MediaBrowseKind, genreCode: String) {
        val state = browseState(kind)
        if (genreCode == state.allGenreCode) {
            loadMediaBrowse(kind, menuCode = null, genreCode = null)
        } else {
            loadMediaBrowse(kind, menuCode = null, genreCode = genreCode)
        }
    }

    fun loadMediaBrowse(
        kind: MediaBrowseKind,
        menuCode: String? = browseState(kind).selectedMenuCode,
        genreCode: String? = browseState(kind).selectedGenreCode
    ) {
        if (!_uiState.value.hasDeviceConfig) return
        val token = if (kind == MediaBrowseKind.MOVIE) ++movieBrowseToken else ++tvBrowseToken
        if (kind == MediaBrowseKind.MOVIE) {
            movieBrowseJob?.cancel()
        } else {
            tvBrowseJob?.cancel()
        }
        val job = viewModelScope.launch {
            updateBrowseState(kind) {
                it.copy(
                    isLoading = true,
                    error = null,
                    selectedMenuCode = menuCode,
                    selectedGenreCode = genreCode
                )
            }
            repository.fetchMediaCategory(kind, menuCode, genreCode)
                .onSuccess { page ->
                    val current = if (kind == MediaBrowseKind.MOVIE) movieBrowseToken else tvBrowseToken
                    if (token != current) return@onSuccess
                    updateBrowseState(kind) { state ->
                        val genres = page.genres.ifEmpty { state.genres }
                        val allGenreCode = state.allGenreCode
                            ?: genres.firstOrNull { it.selected }?.code
                            ?: genres.firstOrNull()?.code
                        state.copy(
                            items = page.items,
                            filters = page.filters,
                            genres = genres,
                            allGenreCode = allGenreCode,
                            selectedMenuCode = page.selectedMenuCode ?: menuCode,
                            selectedGenreCode = genreCode,
                            showTopPicks = page.hasTopPicks && genreCode == null,
                            topPicksTitle = page.topPicksTitle,
                            isLoading = false,
                            loaded = true,
                            error = null
                        )
                    }
                }
                .onFailure { err ->
                    val current = if (kind == MediaBrowseKind.MOVIE) movieBrowseToken else tvBrowseToken
                    if (token != current) return@onFailure
                    updateBrowseState(kind) {
                        it.copy(
                            isLoading = false,
                            loaded = true,
                            error = err.message ?: str(R.string.msg_failed_load_store)
                        )
                    }
                }
        }
        if (kind == MediaBrowseKind.MOVIE) movieBrowseJob = job else tvBrowseJob = job
    }

    fun loadPopularKeywords() {
        if (!_uiState.value.hasDeviceConfig) return
        viewModelScope.launch {
            repository.fetchPopularKeywords().onSuccess { keywords ->
                _uiState.update { it.copy(popularKeywords = keywords) }
            }
        }
    }

    private fun localSuggestions(query: String): List<String> {
        val q = query.trim().lowercase()
        if (q.isBlank()) return emptyList()
        val state = _uiState.value
        val pool = buildList {
            addAll(state.recentSearches)
            addAll(state.allApps.map { it.displayTitle })
            addAll(state.premiumApps.map { it.displayTitle })
            addAll(state.tvShows.map { it.displayTitle })
            addAll(state.movies.map { it.displayTitle })
        }
        return pool
            .map { it.trim() }
            .filter { it.isNotBlank() && it.lowercase().contains(q) }
            .distinctBy { it.lowercase() }
            .sortedWith(
                compareBy<String> { if (it.lowercase().startsWith(q)) 0 else 1 }
                    .thenBy { it.lowercase() }
            )
            .take(8)
    }

    fun onSearchQueryChanged(query: String) {
        val state = _uiState.value
        if (query == state.searchQuery) return
        autoSuggestJob?.cancel()
        if (query.isBlank()) {
            searchJob?.cancel()
            searchToken++
            suggestionToken++
            _uiState.update {
                it.copy(
                    searchQuery = "",
                    submittedQuery = "",
                    autoKeywords = emptyList(),
                    searchResults = emptyList(),
                    searchError = null,
                    isSearching = false
                )
            }
            return
        }
        searchJob?.cancel()
        searchToken++
        val local = localSuggestions(query)
        _uiState.update {
            it.copy(
                searchQuery = query,
                submittedQuery = "",
                autoKeywords = local,
                searchResults = emptyList(),
                searchError = null,
                isSearching = false
            )
        }
        val token = ++suggestionToken
        autoSuggestJob = viewModelScope.launch {
            delay(250)
            repository.fetchAutoKeywords(query).onSuccess { apiSuggestions ->
                if (token == suggestionToken) {
                    val merged = (apiSuggestions + localSuggestions(query))
                        .map { it.trim() }
                        .filter { it.isNotBlank() }
                        .distinctBy { it.lowercase() }
                        .take(8)
                    _uiState.update { it.copy(autoKeywords = merged) }
                }
            }
        }
    }

    fun executeSearch(query: String = _uiState.value.searchQuery) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return
        val token = ++searchToken
        suggestionToken++
        autoSuggestJob?.cancel()
        searchJob?.cancel()
        val updatedRecent = repository.addRecentSearch(trimmed)
        _uiState.update {
            it.copy(
                searchQuery = trimmed,
                submittedQuery = trimmed,
                isSearching = true,
                searchError = null,
                autoKeywords = emptyList(),
                recentSearches = updatedRecent
            )
        }
        searchJob = viewModelScope.launch {
            repository.searchApps(trimmed)
                .onSuccess { results ->
                    if (token == searchToken) {
                        _uiState.update { it.copy(searchResults = results, isSearching = false) }
                    }
                }
                .onFailure { err ->
                    if (token == searchToken) {
                        _uiState.update {
                            it.copy(isSearching = false, searchError = err.message ?: str(R.string.msg_search_failed))
                        }
                    }
                }
        }
    }

    fun removeRecentSearch(query: String) {
        val updated = repository.removeRecentSearch(query)
        _uiState.update { it.copy(recentSearches = updated) }
    }

    fun clearRecentSearches() {
        val updated = repository.clearRecentSearches()
        _uiState.update { it.copy(recentSearches = updated) }
    }

    fun removeRecentViewed(id: String) {
        val updated = repository.removeRecentViewed(id)
        _uiState.update { it.copy(recentViewed = updated) }
    }

    fun clearRecentViewed() {
        val updated = repository.clearRecentViewed()
        _uiState.update { it.copy(recentViewed = updated) }
    }

    fun refreshRecentViewed() {
        _uiState.update { it.copy(recentViewed = repository.getRecentViewed()) }
    }

    fun downloadIpk(appId: String) {
        viewModelScope.launch {
            repository.downloadIpk(appId).collect { state ->
                _uiState.update {
                    it.copy(
                        downloadState = state,
                        downloadedFiles = if (state is DownloadState.Completed) {
                            repository.listDownloadedIpks()
                        } else {
                            it.downloadedFiles
                        }
                    )
                }
            }
        }
    }

    fun importDeviceJson(rawJson: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(sessionStatusMessage = str(R.string.msg_importing_device_json)) }
            val importResult = withContext(Dispatchers.IO) {
                runCatching { repository.importDeviceConfigJson(rawJson) }
            }
            importResult.onFailure { err ->
                _uiState.update {
                    it.copy(sessionStatusMessage = str(R.string.msg_invalid_json, err.message.orEmpty()))
                }
                return@launch
            }
            val cfg = repository.getDeviceConfig()
            _uiState.update { it.copy(hasDeviceConfig = true, deviceConfig = cfg) }

            val refresh = withContext(Dispatchers.IO) { repository.forceRefreshSession() }
            refresh.onSuccess { refreshed ->
                _uiState.update {
                    it.copy(
                        deviceConfig = refreshed,
                        sessionStatusMessage = str(R.string.msg_device_json_imported, refreshed.country)
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(sessionStatusMessage = str(R.string.msg_refresh_failed, err.message.orEmpty()))
                }
            }
            loadCatalog(forceRefresh = true, clearBeforeLoad = true)
            loadPopularKeywords()
        }
    }

    fun downloadPreview(
        url: String,
        folderName: String,
        baseName: String,
        isVideo: Boolean,
        onResult: (Result<String>) -> Unit
    ) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                repository.downloadPreviewToContentStore(url, folderName, baseName, isVideo)
            }
            onResult(result)
        }
    }

    fun importCmdline(raw: String) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { repository.importDrmCmdline(raw) }
            }
            result.onSuccess {
                _uiState.update {
                    it.copy(
                        hasCmdline = true,
                        sessionStatusMessage = str(R.string.msg_cmdline_imported)
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(sessionStatusMessage = str(R.string.msg_cmdline_import_failed, err.message.orEmpty()))
                }
            }
        }
    }
}
