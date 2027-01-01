package com.webos.app.discovery.ui.viewmodel

import android.app.Application
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.webos.app.discovery.R
import com.webos.app.discovery.data.model.AppFileInfo
import com.webos.app.discovery.data.model.AppItem
import com.webos.app.discovery.data.model.AppRecommendationCategory
import com.webos.app.discovery.data.model.RecentViewedItem
import com.webos.app.discovery.data.repository.SdpRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DetailUiState(
    val requestedAppId: String = "",
    val selectedApp: AppItem? = null,
    val selectedInstallMeta: AppFileInfo? = null,
    val isLoadingDetail: Boolean = false,
    val detailError: String? = null,
    val recommendations: List<AppRecommendationCategory> = emptyList(),
    val recommendationsLoading: Boolean = false,
    val isLoadingSeason: Boolean = false,
    val sellerDialogTitle: String? = null,
    val sellerApps: List<AppItem> = emptyList(),
    val sellerLoading: Boolean = false,
    val sellerError: String? = null,
    val ratingSubmitting: Boolean = false,
    val ratingMessage: String? = null
)

/**
 * Per-destination detail state holder. Each detail NavBackStackEntry owns its own
 * instance so predictive-back previews can compose two details at once without
 * one screen overwriting the other's state.
 */
class DetailViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = SdpRepository.getInstance(application.applicationContext)

    private fun str(@StringRes id: Int, vararg args: Any): String =
        getApplication<Application>().getString(id, *args)

    private val _uiState = MutableStateFlow(DetailUiState())
    val uiState: StateFlow<DetailUiState> = _uiState.asStateFlow()

    private var detailLoadJob: Job? = null
    private var seasonLoadJob: Job? = null
    private var sellerLoadJob: Job? = null
    private var detailLoadToken = 0
    private var seasonLoadToken = 0
    private var sellerLoadToken = 0

    fun loadIfNeeded(appId: String) {
        val state = _uiState.value
        if (state.requestedAppId == appId && (state.selectedApp != null || state.isLoadingDetail)) return
        load(appId)
    }

    fun load(appId: String) {
        val token = ++detailLoadToken
        detailLoadJob?.cancel()
        seasonLoadToken++
        seasonLoadJob?.cancel()
        sellerLoadToken++
        sellerLoadJob?.cancel()
        detailLoadJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    requestedAppId = appId,
                    isLoadingDetail = true,
                    detailError = null,
                    selectedApp = null,
                    selectedInstallMeta = null,
                    recommendations = emptyList(),
                    recommendationsLoading = false,
                    isLoadingSeason = false,
                    sellerDialogTitle = null,
                    sellerApps = emptyList(),
                    sellerLoading = false,
                    sellerError = null,
                    ratingSubmitting = false,
                    ratingMessage = null
                )
            }
            val detailResult = repository.fetchAppDetail(appId)
            if (token != detailLoadToken) return@launch
            val detailApp = detailResult.getOrNull()
            val isMediaDetail = detailApp?.type == "MOVIE" || detailApp?.type == "TVSHOW"
            val resolvedId = detailApp?.id?.takeIf { it.isNotBlank() && !it.contains("|") }
            val installMeta = if (resolvedId != null && !isMediaDetail) {
                repository.fetchInstallMetadata(resolvedId).getOrNull()
            } else null
            if (token != detailLoadToken) return@launch

            detailResult
                .onSuccess { app ->
                    _uiState.update {
                        it.copy(
                            selectedApp = app,
                            selectedInstallMeta = installMeta ?: app.appFileList.firstOrNull(),
                            isLoadingDetail = false
                        )
                    }
                    val recentTitle = app.displayTitle.ifBlank { app.mediaDetailTitle }
                    if (app.id.isNotBlank() && recentTitle.isNotBlank() && token == detailLoadToken) {
                        repository.recordRecentViewed(
                            RecentViewedItem(
                                id = app.id,
                                title = recentTitle,
                                thumbnail = app.iconUrl,
                                type = app.type.ifBlank { "S" },
                                categoryName = app.categoryName,
                                ageType = app.ageType,
                                mappingFlag = app.mappingFlag
                            )
                        )
                    }
                    val recommendationId = app.id.takeIf {
                        it.isNotBlank() && !it.contains("|") &&
                            app.type != "MOVIE" && app.type != "TVSHOW"
                    }
                    if (recommendationId != null && token == detailLoadToken) {
                        _uiState.update { it.copy(recommendationsLoading = true) }
                        val sections = repository.fetchRecommendations(recommendationId)
                            .getOrDefault(emptyList())
                        if (token == detailLoadToken) {
                            _uiState.update {
                                it.copy(recommendations = sections, recommendationsLoading = false)
                            }
                        }
                    }
                }
                .onFailure { err ->
                    if (token == detailLoadToken) {
                        _uiState.update {
                            it.copy(
                                isLoadingDetail = false,
                                detailError = err.message ?: str(R.string.msg_failed_load_details)
                            )
                        }
                    }
                }
        }
    }

    fun selectSeason(seasonItemId: String) {
        val current = _uiState.value.selectedApp ?: return
        if (seasonItemId.isBlank()) return
        if (current.mediaSeasons.firstOrNull { it.itemId == seasonItemId }?.selected == true) return
        val detailToken = detailLoadToken
        val token = ++seasonLoadToken
        seasonLoadJob?.cancel()
        seasonLoadJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoadingSeason = true) }
            repository.fetchMediaSeason(seasonItemId, current)
                .onSuccess { updated ->
                    if (token == seasonLoadToken && detailToken == detailLoadToken) {
                        _uiState.update { it.copy(selectedApp = updated, isLoadingSeason = false) }
                    }
                }
                .onFailure {
                    if (token == seasonLoadToken && detailToken == detailLoadToken) {
                        _uiState.update { it.copy(isLoadingSeason = false) }
                    }
                }
        }
    }

    fun openSeller(sellerId: String, sellerName: String) {
        if (sellerId.isBlank()) return
        val token = ++sellerLoadToken
        sellerLoadJob?.cancel()
        sellerLoadJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    sellerDialogTitle = sellerName.ifBlank { sellerId },
                    sellerApps = emptyList(),
                    sellerLoading = true,
                    sellerError = null
                )
            }
            repository.fetchSellerApps(sellerId, sellerName)
                .onSuccess { apps ->
                    if (token == sellerLoadToken) {
                        _uiState.update { it.copy(sellerApps = apps, sellerLoading = false) }
                    }
                }
                .onFailure { err ->
                    if (token == sellerLoadToken) {
                        _uiState.update {
                            it.copy(
                                sellerLoading = false,
                                sellerError = err.message ?: str(R.string.msg_failed_load_details)
                            )
                        }
                    }
                }
        }
    }

    fun closeSeller() {
        sellerLoadToken++
        sellerLoadJob?.cancel()
        _uiState.update {
            it.copy(
                sellerDialogTitle = null,
                sellerApps = emptyList(),
                sellerLoading = false,
                sellerError = null
            )
        }
    }

    fun submitRating(appId: String, point: Int) {
        if (appId.isBlank() || point <= 0) return
        viewModelScope.launch {
            _uiState.update { it.copy(ratingSubmitting = true, ratingMessage = null) }
            repository.rateApp(appId, point)
                .onSuccess {
                    _uiState.update {
                        it.copy(
                            ratingSubmitting = false,
                            ratingMessage = str(R.string.rating_submitted)
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            ratingSubmitting = false,
                            ratingMessage = str(R.string.rating_failed_format, err.message.orEmpty())
                        )
                    }
                }
        }
    }

    fun clearRatingMessage() {
        _uiState.update { it.copy(ratingMessage = null) }
    }
}
