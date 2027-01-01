@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.webos.app.discovery.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.SurfaceTexture
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.view.Surface
import android.view.TextureView
import android.widget.Toast
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import coil3.compose.AsyncImage
import com.webos.app.discovery.R
import com.webos.app.discovery.data.model.AppFileInfo
import com.webos.app.discovery.data.model.AppItem
import com.webos.app.discovery.data.model.AppRecommendationCategory
import com.webos.app.discovery.data.model.DownloadState
import com.webos.app.discovery.data.model.MediaProvider
import com.webos.app.discovery.ui.LocalStoreLabels
import com.webos.app.discovery.ui.viewmodel.DetailUiState
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.res.painterResource

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AppDetailScreen(
    appId: String,
    detailState: DetailUiState,
    downloadState: DownloadState,
    onBack: () -> Unit,
    onDownloadClick: (String) -> Unit,
    onDownloadImage: (
        url: String,
        folderName: String,
        baseName: String,
        isVideo: Boolean,
        onResult: (Result<String>) -> Unit
    ) -> Unit,
    onOpenApp: (String) -> Unit,
    onSelectSeason: (String) -> Unit,
    onOpenSeller: (sellerId: String, sellerName: String) -> Unit,
    onCloseSeller: () -> Unit,
    onRateApp: (String, Int) -> Unit,
    onRatingMessageShown: () -> Unit
) {
    val context = LocalContext.current
    var previewGallery by remember { mutableStateOf<PreviewGallery?>(null) }
    var imageDownloading by remember { mutableStateOf(false) }
    var imageMessage by remember { mutableStateOf<String?>(null) }
    var showRatingDialog by remember { mutableStateOf(false) }
    var selectedRatingStars by remember { mutableStateOf(0) }
    LaunchedEffect(detailState.ratingMessage) {
        detailState.ratingMessage?.let { msg ->
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            onRatingMessageShown()
        }
    }

    previewGallery?.let { gallery ->
        ImagePreviewDialog(
            previews = gallery.previews,
            initialIndex = gallery.initialIndex,
            downloading = imageDownloading,
            message = imageMessage,
            onDismiss = {
                if (!imageDownloading) {
                    previewGallery = null
                    imageMessage = null
                }
            },
            onDownload = { preview ->
                if (!imageDownloading) {
                    imageDownloading = true
                    imageMessage = null
                    onDownloadImage(
                        preview.url,
                        preview.folderName,
                        preview.baseName,
                        preview.isVideo
                    ) { result ->
                        imageDownloading = false
                        imageMessage = result.fold(
                            onSuccess = { saved ->
                                context.getString(
                                    if (preview.isVideo) R.string.video_saved_format
                                    else R.string.image_saved_format,
                                    saved
                                )
                            },
                            onFailure = { err ->
                                context.getString(R.string.image_save_failed, err.message.orEmpty())
                            }
                        )
                    }
                }
            }
        )
    }

    detailState.sellerDialogTitle?.let { sellerTitle ->
        SellerAppsDialog(
            title = sellerTitle,
            loading = detailState.sellerLoading,
            error = detailState.sellerError,
            apps = detailState.sellerApps,
            onDismiss = onCloseSeller,
            onOpenApp = { targetId ->
                onCloseSeller()
                onOpenApp(targetId)
            }
        )
    }

    if (showRatingDialog) {
        val ratingApp = detailState.selectedApp
        val ratingAppId = ratingApp?.id.orEmpty()
        if (ratingApp != null && ratingAppId.isNotBlank()) {
            AlertDialog(
                onDismissRequest = { if (!detailState.ratingSubmitting) showRatingDialog = false },
                title = {
                    Text(
                        LocalStoreLabels.current.text(
                            "alert_rate_1",
                            stringResource(R.string.rating_dialog_title)
                        )
                    )
                },
                text = {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = ratingApp.displayTitle,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        Row(horizontalArrangement = Arrangement.Center) {
                            for (index in 1..5) {
                                Icon(
                                    painter = painterResource(
                                        if (index <= selectedRatingStars) {
                                            R.drawable.ic_baseline_star_24
                                        } else {
                                            R.drawable.ic_outline_star_24
                                        }
                                    ),
                                    contentDescription = stringResource(
                                        R.string.rating_stars_format,
                                        index
                                    ),
                                    tint = if (index <= selectedRatingStars) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.outlineVariant
                                    },
                                    modifier = Modifier
                                        .size(42.dp)
                                        .padding(3.dp)
                                        .clickable(enabled = !detailState.ratingSubmitting) {
                                            selectedRatingStars = index
                                        }
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.rating_stars_format, selectedRatingStars),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showRatingDialog = false
                            onRateApp(ratingAppId, selectedRatingStars * 2)
                        },
                        enabled = selectedRatingStars > 0 && !detailState.ratingSubmitting,
                        shapes = ButtonDefaults.shapes()
                    ) {
                        Text(
                            if (detailState.ratingSubmitting) {
                                stringResource(R.string.rating_submitting)
                            } else {
                                stringResource(R.string.submit_rating)
                            }
                        )
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = { showRatingDialog = false },
                        enabled = !detailState.ratingSubmitting,
                        shapes = ButtonDefaults.shapes()
                    ) {
                        Text(
                            LocalStoreLabels.current.sentence(
                                "cancel",
                                stringResource(R.string.cancel)
                            )
                        )
                    }
                }
            )
        }
    }

    val detailTitle = detailState.selectedApp?.let { app ->
        if (app.type == "MOVIE" || app.type == "TVSHOW") {
            app.mediaDetailTitle.ifBlank { app.displayTitle }
        } else {
            app.displayTitle
        }
    }.orEmpty()

    val topApp = detailState.selectedApp
    val canRateApp = topApp != null &&
        topApp.id.isNotBlank() &&
        topApp.type != "MOVIE" &&
        topApp.type != "TVSHOW" &&
        topApp.type != "PREMIUM" &&
        !topApp.premiumFlag

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                windowInsets = WindowInsets(0, 0, 0, 0),
                title = {
                    Text(
                        text = detailTitle,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    CircleIconButton(
                        iconRes = R.drawable.ic_outline_arrow_back_24,
                        contentDescription = LocalStoreLabels.current.text(
                            "back",
                            stringResource(R.string.back_desc)
                        ),
                        onClick = onBack,
                        modifier = Modifier.padding(start = 8.dp)
                    )
                },
                actions = {
                    if (canRateApp) {
                        CircleIconButton(
                            iconRes = R.drawable.ic_outline_star_24,
                            contentDescription = LocalStoreLabels.current.text(
                                "alert_rate_1",
                                stringResource(R.string.rate_this_app)
                            ),
                            onClick = {
                                selectedRatingStars = 0
                                showRatingDialog = true
                            },
                            modifier = Modifier.padding(end = 8.dp)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground,
                    navigationIconContentColor = MaterialTheme.colorScheme.onSecondaryContainer
                )
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            when {
                detailState.isLoadingDetail -> LoadingState()
                detailState.detailError != null && detailState.selectedApp == null -> {
                    ErrorState(
                        message = detailState.detailError,
                        retryLabel = stringResource(R.string.retry),
                        onRetry = null
                    )
                }
                else -> {
                    val app = detailState.selectedApp
                    val installMeta = detailState.selectedInstallMeta
                    val isMedia = app?.type == "MOVIE" || app?.type == "TVSHOW"
                    val wide = LocalConfiguration.current.screenWidthDp >= 600
                    val openGallery: (List<PreviewImage>, Int) -> Unit = { images, index ->
                        previewGallery = PreviewGallery(images, index)
                    }
                    val openIconPreview = {
                        previewGallery = PreviewGallery(
                            listOf(
                                PreviewImage(
                                    url = app?.iconUrl.orEmpty(),
                                    folderName = appId,
                                    baseName = "icon"
                                )
                            ),
                            0
                        )
                    }
                    val onSellerClick: (String, String) -> Unit = { id, name ->
                        onOpenSeller(id, name)
                    }
                    if (wide) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(24.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(0.42f)
                                    .fillMaxHeight()
                                    .verticalScroll(rememberScrollState())
                                    .padding(bottom = 28.dp),
                                verticalArrangement = Arrangement.spacedBy(18.dp)
                            ) {
                                AppDetailHeader(
                                    app = app,
                                    appId = appId,
                                    onPreviewIcon = openIconPreview,
                                    onSellerClick = onSellerClick
                                )
                                if (isMedia) {
                                    WatchNowSection(app)
                                } else {
                                    DownloadSection(
                                        appId = app?.id?.takeIf { it.isNotBlank() } ?: appId,
                                        downloadState = downloadState,
                                        onDownloadClick = {
                                            onDownloadClick(app?.id?.takeIf { it.isNotBlank() } ?: appId)
                                        }
                                    )
                                }
                                AppInfoCard(
                                    app = app,
                                    isMedia = isMedia,
                                    installMeta = installMeta
                                )
                            }
                            Column(
                                modifier = Modifier
                                    .weight(0.58f)
                                    .fillMaxHeight()
                                    .verticalScroll(rememberScrollState())
                                    .padding(bottom = 28.dp),
                                verticalArrangement = Arrangement.spacedBy(18.dp)
                            ) {
                                AppDescriptionSection(app)
                                if (isMedia) {
                                    AppPeopleSection(app)
                                    AppScreenshotsSection(app, appId, onOpenGallery = openGallery)
                                    AppEpisodesSection(
                                        app = app,
                                        isLoadingSeason = detailState.isLoadingSeason,
                                        onSelectSeason = onSelectSeason,
                                        onOpenEpisode = onOpenApp
                                    )
                                    MediaRecommendationsSection(
                                        items = app?.mediaRecommendations.orEmpty(),
                                        onOpenItem = onOpenApp
                                    )
                                } else {
                                    AppScreenshotsSection(app, appId, onOpenGallery = openGallery)
                                    AppCapabilitiesSection(app)
                                    AppRecommendationsSection(
                                        categories = detailState.recommendations,
                                        loading = detailState.recommendationsLoading,
                                        onOpenApp = onOpenApp
                                    )
                                }
                            }
                        }
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(start = 16.dp, end = 16.dp, bottom = 28.dp),
                            verticalArrangement = Arrangement.spacedBy(18.dp)
                        ) {
                            AppDetailHeader(
                                app = app,
                                appId = appId,
                                onPreviewIcon = openIconPreview,
                                onSellerClick = onSellerClick
                            )
                            if (isMedia) {
                                WatchNowSection(app)
                            } else {
                                DownloadSection(
                                    appId = app?.id?.takeIf { it.isNotBlank() } ?: appId,
                                    downloadState = downloadState,
                                    onDownloadClick = {
                                        onDownloadClick(app?.id?.takeIf { it.isNotBlank() } ?: appId)
                                    }
                                )
                            }
                            AppInfoCard(
                                app = app,
                                isMedia = isMedia,
                                installMeta = installMeta
                            )
                            AppDescriptionSection(app)
                            if (isMedia) {
                                AppPeopleSection(app)
                                AppScreenshotsSection(app, appId, onOpenGallery = openGallery)
                                AppEpisodesSection(
                                    app = app,
                                    isLoadingSeason = detailState.isLoadingSeason,
                                    onSelectSeason = onSelectSeason,
                                    onOpenEpisode = onOpenApp
                                )
                                MediaRecommendationsSection(
                                    items = app?.mediaRecommendations.orEmpty(),
                                    onOpenItem = onOpenApp
                                )
                            } else {
                                AppScreenshotsSection(app, appId, onOpenGallery = openGallery)
                                AppCapabilitiesSection(app)
                                AppRecommendationsSection(
                                    categories = detailState.recommendations,
                                    loading = detailState.recommendationsLoading,
                                    onOpenApp = onOpenApp
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AppDetailHeader(
    app: AppItem?,
    appId: String,
    onPreviewIcon: () -> Unit,
    onSellerClick: (String, String) -> Unit
) {
    val isMedia = app?.type == "MOVIE" || app?.type == "TVSHOW"
    val title = if (isMedia) {
        app?.mediaDetailTitle?.takeIf { it.isNotBlank() } ?: app?.displayTitle.orEmpty()
    } else {
        app?.displayTitle?.takeIf { it.isNotBlank() } ?: appId
    }
    val labels = LocalStoreLabels.current
    val mediaTypeLabel = when (app?.type) {
        "MOVIE" -> labels.text("movie_title", stringResource(R.string.nav_movies))
        "TVSHOW" -> labels.text("tvShow_title", stringResource(R.string.nav_tv_shows))
        else -> ""
    }
    val subtitle = if (isMedia) {
        if (app?.type == "TVSHOW") {
            val episode = app.mediaEpisodeTitle
            if (episode.isNotBlank() && !episode.equals(title, ignoreCase = true)) {
                episode
            } else {
                app.providerName.ifBlank { mediaTypeLabel }
            }
        } else {
            app?.providerName?.takeIf { it.isNotBlank() } ?: mediaTypeLabel
        }
    } else {
        app?.sellerName?.takeIf { it.isNotBlank() } ?: ""
    }
    val sellerId = app?.sellerId.orEmpty()
    Row(verticalAlignment = Alignment.CenterVertically) {
        AppIconImage(
            iconUrl = app?.iconUrl.orEmpty(),
            contentDescription = title,
            shape = MaterialTheme.shapes.large,
            modifier = Modifier.size(112.dp),
            onClick = onPreviewIcon
        )
        Spacer(modifier = Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (subtitle.isNotBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                val clickableSeller = !isMedia && sellerId.isNotBlank() && !app?.sellerName.isNullOrBlank()
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (clickableSeller) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = if (clickableSeller) {
                        Modifier.clickable { onSellerClick(sellerId, app?.sellerName.orEmpty()) }
                    } else Modifier
                )
            }
        }
    }
}

@Composable
private fun WatchNowSection(app: AppItem?) {
    val labels = LocalStoreLabels.current
    val countryCode = labels.countryCode
    val providers = app?.mediaProviders.orEmpty().filter { it.watchUrl(countryCode) != null }
    if (providers.isEmpty()) return
    val context = LocalContext.current
    var showChooser by remember { mutableStateOf(false) }
    fun launchProvider(provider: MediaProvider) {
        val url = provider.watchUrl(countryCode) ?: return
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        }.onFailure { err ->
            Toast.makeText(
                context,
                err.message ?: context.getString(R.string.msg_failed_load_details),
                Toast.LENGTH_SHORT
            ).show()
        }
    }
    val watchNowLabel = labels.text("_3d_watchNow", stringResource(R.string.watch_now))
    if (showChooser) {
        AlertDialog(
            onDismissRequest = { showChooser = false },
            title = { Text(watchNowLabel) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    providers.forEach { provider ->
                        Surface(
                            onClick = {
                                showChooser = false
                                launchProvider(provider)
                            },
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                AppIconImage(
                                    iconUrl = provider.iconUrl,
                                    contentDescription = provider.appName,
                                    modifier = Modifier.size(44.dp)
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = provider.appName.ifBlank { provider.appId },
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    val meta = listOfNotNull(
                                        provider.quality.takeIf { it.isNotBlank() },
                                        provider.priceDisplay.takeIf { it.isNotBlank() }
                                    ).joinToString(stringResource(R.string.meta_separator))
                                    if (meta.isNotBlank()) {
                                        Text(
                                            text = meta,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Icon(
                                    painterResource(R.drawable.ic_outline_open_in_new_24),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { showChooser = false },
                    shapes = ButtonDefaults.shapes()
                ) {
                    Text(
                        LocalStoreLabels.current.sentence(
                            "close",
                            stringResource(R.string.close)
                        )
                    )
                }
            }
        )
    }
    Button(
        onClick = {
            if (providers.size == 1) launchProvider(providers.first()) else showChooser = true
        },
        shapes = ButtonDefaults.shapes(),
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
    ) {
        Icon(painterResource(R.drawable.ic_outline_play_arrow_24), contentDescription = null)
        Spacer(modifier = Modifier.width(8.dp))
        Text(watchNowLabel)
    }
}

@Composable
private fun AppInfoCard(
    app: AppItem?,
    isMedia: Boolean,
    installMeta: AppFileInfo?
) {
    val labels = LocalStoreLabels.current
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
        ),
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                labels.text(
                    "_3d_details",
                    stringResource(if (isMedia) R.string.media_details_title else R.string.ratings_package_info)
                ),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (isMedia) {
                if (!app?.gradeLabel.isNullOrBlank()) {
                    Text(
                        text = stringResource(
                            R.string.label_value_format,
                            labels.text("movie_rating", stringResource(R.string.label_rating)),
                            app?.gradeLabel.orEmpty()
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (!app?.mediaGenre.isNullOrBlank()) {
                    Text(
                        text = stringResource(
                            R.string.label_value_format,
                            labels.text("search_specialkeyword_genre", stringResource(R.string.label_genre)),
                            app?.mediaGenre.orEmpty()
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                val typeLabel = when (app?.type) {
                    "MOVIE" -> labels.text("movie_title", stringResource(R.string.nav_movies))
                    "TVSHOW" -> labels.text("tvShow_title", stringResource(R.string.nav_tv_shows))
                    else -> app?.categoryName?.takeIf { it.isNotBlank() } ?: stringResource(R.string.na)
                }
                Text(
                    stringResource(R.string.media_type_format, typeLabel),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (!app?.mediaDuration.isNullOrBlank()) {
                    val duration = app?.mediaDuration.orEmpty()
                    val unit = labels.text("min", stringResource(R.string.label_min))
                    Text(
                        text = stringResource(
                            R.string.label_value_format,
                            labels.text("movie_runningTime", stringResource(R.string.label_running_time)),
                            "$duration $unit"
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                val ratingValue = app?.evaluationAverage ?: 0.0
                if (ratingValue > 0.0) {
                    val ratingOutOf5 = (ratingValue / 2.0).coerceIn(0.0, 5.0)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            painterResource(R.drawable.ic_outline_star_24),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if ((app?.evaluationCount ?: 0) > 0) {
                                stringResource(
                                    R.string.rating_count_format,
                                    ratingOutOf5,
                                    app?.evaluationCount ?: 0,
                                    labels.text("ratings", stringResource(R.string.label_ratings_word))
                                )
                            } else {
                                stringResource(R.string.rating_average_format, ratingOutOf5)
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
                Text(
                    stringResource(
                        R.string.label_value_format,
                        labels.text("movie_releaseDate", stringResource(R.string.label_release_year)),
                        app?.updateDate?.ifBlank { stringResource(R.string.na) } ?: stringResource(R.string.na)
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (!app?.providerName.isNullOrBlank()) {
                    Text(
                        text = stringResource(R.string.media_provider, app?.providerName.orEmpty()),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                val ratingValue = app?.evaluationAverage ?: 0.0
                if (ratingValue > 0.0 || (app?.evaluationCount ?: 0) > 0) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val ratingOutOf5 = (ratingValue / 2.0).coerceIn(0.0, 5.0)
                        Icon(
                            painterResource(R.drawable.ic_outline_star_24),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if ((app?.evaluationCount ?: 0) > 0) {
                                stringResource(
                                    R.string.rating_count_format,
                                    ratingOutOf5,
                                    app?.evaluationCount ?: 0,
                                    labels.text("ratings", stringResource(R.string.label_ratings_word))
                                )
                            } else {
                                stringResource(R.string.rating_average_format, ratingOutOf5)
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
                Text(
                    stringResource(
                        R.string.label_value_format,
                        labels.sentence("category", stringResource(R.string.label_category)),
                        app?.categoryName?.ifBlank { stringResource(R.string.na) } ?: stringResource(R.string.na)
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                val sellerName = app?.sellerName.orEmpty()
                val sellerId = app?.sellerId.orEmpty()
                if (sellerName.isNotBlank()) {
                    Text(
                        text = stringResource(
                            R.string.label_value_format,
                            labels.text("sdp_apps_015", stringResource(R.string.label_seller)),
                            sellerName
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (sellerId.isNotBlank()) {
                    Text(
                        text = stringResource(R.string.seller_id_format, sellerId),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (!app?.version.isNullOrBlank()) {
                    Text(
                        text = stringResource(
                            R.string.label_value_format,
                            labels.text("apps_version", stringResource(R.string.label_version)),
                            app?.version.orEmpty()
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                val packageId = app?.id.orEmpty()
                if (packageId.isNotBlank()) {
                    Text(
                        text = stringResource(R.string.package_id_format, packageId),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                val numericPackageId = app?.webAppId.orEmpty()
                if (numericPackageId.isNotBlank()) {
                    Text(
                        text = stringResource(R.string.numeric_package_id_format, numericPackageId),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    stringResource(
                        R.string.label_value_format,
                        labels.text("apps_updated", stringResource(R.string.label_updated)),
                        app?.updateDate?.ifBlank { stringResource(R.string.na) } ?: stringResource(R.string.na)
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    stringResource(R.string.packed_size_format, formatBytes(installMeta?.packFileSize ?: 0L)),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if ((installMeta?.unpackFileSize ?: 0L) > 0L) {
                    Text(
                        stringResource(R.string.unpacked_size_format, formatBytes(installMeta?.unpackFileSize ?: 0L)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    stringResource(
                        R.string.age_rating_format,
                        if ((app?.ageType ?: 0) == 0) stringResource(R.string.age_all)
                        else stringResource(R.string.age_plus_format, app?.ageType ?: 0)
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun AppPeopleSection(app: AppItem?) {
    val isMedia = app?.type == "MOVIE" || app?.type == "TVSHOW"
    if (!isMedia) return
    val labels = LocalStoreLabels.current
    val director = app?.directorName.orEmpty()
    val cast = app?.castNames.orEmpty()
    if (director.isBlank() && cast.isBlank()) return
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            labels.text("actor_title", stringResource(R.string.media_people_title)),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground
        )
        if (director.isNotBlank()) {
            Text(
                text = stringResource(
                    R.string.label_value_format,
                    labels.text("_3d_director", stringResource(R.string.label_director)),
                    director
                ),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (cast.isNotBlank()) {
            Text(
                text = stringResource(
                    R.string.label_value_format,
                    labels.text("_3d_cast", stringResource(R.string.label_cast)),
                    cast
                ),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun AppEpisodesSection(
    app: AppItem?,
    isLoadingSeason: Boolean,
    onSelectSeason: (String) -> Unit,
    onOpenEpisode: (String) -> Unit
) {
    val labels = LocalStoreLabels.current
    val episodes = app?.mediaEpisodes.orEmpty()
    val seasons = app?.mediaSeasons.orEmpty()
    if (episodes.isEmpty() && seasons.size <= 1) return
    var expanded by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                labels.text("tvShow_episode", stringResource(R.string.media_episodes_title)),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f)
            )
            if (seasons.size > 1) {
                Box {
                    FilledTonalButton(
                        onClick = { expanded = true },
                        enabled = !isLoadingSeason,
                        shapes = ButtonDefaults.shapes()
                    ) {
                        Text(
                            labels.title(
                                "tvShow_otherSeasons",
                                stringResource(R.string.other_seasons)
                            )
                        )
                        Icon(painterResource(R.drawable.ic_outline_arrow_drop_down_24), contentDescription = null)
                    }
                    DropdownMenu(
                        expanded = expanded,
                        onDismissRequest = { expanded = false }
                    ) {
                        seasons.forEach { season ->
                            DropdownMenuItem(
                                text = { Text(season.name) },
                                leadingIcon = if (season.selected) {
                                    { Icon(painterResource(R.drawable.ic_outline_check_24), contentDescription = null) }
                                } else null,
                                onClick = {
                                    expanded = false
                                    onSelectSeason(season.itemId)
                                }
                            )
                        }
                    }
                }
            }
        }
        if (isLoadingSeason) {
            LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        episodes.forEach { ep ->
            val canOpen = ep.itemId.isNotBlank()
            val episodeContent: @Composable () -> Unit = {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(
                                R.string.media_episode_labeled_format,
                                labels.text("tvShow_episode", stringResource(R.string.media_episodes_title)),
                                ep.episodeNumber.ifBlank { stringResource(R.string.na) },
                                ep.title
                            ),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        if (canOpen) {
                            Icon(
                                painterResource(R.drawable.ic_outline_arrow_forward_24),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    if (ep.description.isNotBlank()) {
                        Text(
                            text = ep.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            if (canOpen) {
                Surface(
                    onClick = { onOpenEpisode(ep.itemId) },
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth()
                ) { episodeContent() }
            } else {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth()
                ) { episodeContent() }
            }
        }
    }
}

@Composable
private fun AppCapabilitiesSection(app: AppItem?) {
    val labels = LocalStoreLabels.current
    val reqs = buildCapabilityList(app?.capability.orEmpty())
    if (reqs.isNotEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                labels.text("apps_systemRequirement", stringResource(R.string.system_requirements)),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                reqs.forEach { (label, iconRes) ->
                    AssistChip(
                        onClick = {},
                        leadingIcon = {
                            Icon(
                                painter = painterResource(iconRes),
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        label = { Text(label) }
                    )
                }
            }
        }
    }
}

@Composable
private fun AppScreenshotsSection(
    app: AppItem?,
    appId: String,
    onOpenGallery: (List<PreviewImage>, Int) -> Unit
) {
    val previews = app?.appPreviewList.orEmpty()
    if (previews.isEmpty()) return
    var imageNumber = 0
    var videoNumber = 0
    val totalVideos = previews.count { it.isVideo }
    val gallery = previews.mapIndexed { _, preview ->
        val baseName = if (preview.isVideo) {
            videoNumber++
            if (totalVideos == 1) "trailer" else "trailer-$videoNumber"
        } else {
            imageNumber++
            "screenshot-$imageNumber"
        }
        PreviewImage(
            url = preview.previewUrl,
            folderName = appId,
            baseName = baseName,
            isVideo = preview.isVideo
        )
    }
    val labels = LocalStoreLabels.current
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val isMedia = app?.type == "MOVIE" || app?.type == "TVSHOW"
        Text(
            if (isMedia) {
                labels.text(
                    "movie_trailerPhoto_1",
                    stringResource(R.string.media_trailers_photos_title)
                )
            } else {
                labels.text("apps_screenshots", stringResource(R.string.screenshots))
            },
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground
        )
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(vertical = 2.dp)
        ) {
            itemsIndexed(previews) { index, preview ->
                val tileModifier = Modifier
                    .width(240.dp)
                    .height(135.dp)
                    .clip(MaterialTheme.shapes.large)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .clickable { onOpenGallery(gallery, index) }
                if (preview.isVideo) {
                    Box(modifier = tileModifier, contentAlignment = Alignment.Center) {
                        val thumb = app?.iconUrl.orEmpty()
                        if (thumb.isNotBlank()) {
                            AsyncImage(
                                model = thumb,
                                contentDescription = preview.previewId,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(width = 64.dp, height = 44.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.Black.copy(alpha = 0.55f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                painterResource(R.drawable.ic_baseline_play_arrow_24),
                                contentDescription = preview.previewId,
                                tint = Color.White,
                                modifier = Modifier.size(36.dp)
                            )
                        }
                    }
                } else {
                    AsyncImage(
                        model = preview.previewUrl,
                        contentDescription = preview.previewId,
                        contentScale = ContentScale.Crop,
                        modifier = tileModifier
                    )
                }
            }
        }
    }
}

@Composable
private fun AppRecommendationsSection(
    categories: List<AppRecommendationCategory>,
    loading: Boolean,
    onOpenApp: (String) -> Unit
) {
    if (!loading && categories.isEmpty()) return
    if (loading) {
        LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth())
    }
    categories.forEach { category ->
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = category.name,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground
            )
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(vertical = 2.dp)
            ) {
                items(category.apps, key = { it.id }) { recApp ->
                    AppTileCard(
                        appId = recApp.id,
                        title = recApp.displayTitle,
                        subtitle = recApp.categoryName,
                        iconUrl = recApp.iconUrl,
                        onClick = { onOpenApp(recApp.id) }
                    )
                }
            }
        }
    }
}

@Composable
private fun MediaRecommendationsSection(
    items: List<AppItem>,
    onOpenItem: (String) -> Unit
) {
    if (items.isEmpty()) return
    val labels = LocalStoreLabels.current
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            labels.text("liveTv_recommendation_1", stringResource(R.string.recommendations_title)),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground
        )
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(vertical = 2.dp)
        ) {
            items(items, key = { it.id }) { item ->
                PosterTileCard(
                    itemId = item.id,
                    title = item.displayTitle,
                    subtitle = localizedCategoryLabel(item.type, item.categoryName)
                        .ifBlank { item.providerName },
                    imageUrl = item.iconUrl,
                    onClick = { onOpenItem(item.id) }
                )
            }
        }
    }
}

@Composable
private fun AppDescriptionSection(app: AppItem?) {
    val labels = LocalStoreLabels.current
    val isMedia = app?.type == "MOVIE" || app?.type == "TVSHOW"
    Text(
        if (isMedia) {
            labels.text("movie_synopsis", stringResource(R.string.label_synopsis))
        } else {
            labels.text("apps_description", stringResource(R.string.description))
        },
        style = MaterialTheme.typography.titleLarge,
        color = MaterialTheme.colorScheme.onBackground
    )
    Text(
        text = app?.description.orEmpty()
            .replace(Regex("<[^>]*>"), "")
            .ifBlank { labels.text("nodata", stringResource(R.string.no_description)) },
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun buildCapabilityList(capability: Map<String, String>): List<Pair<String, Int>> {
    val labels = LocalStoreLabels.current
    val list = mutableListOf<Pair<String, Int>>()
    if (capability["useInternet"] == "Y") {
        list.add(
            labels.text("apps_capability_useInternet", stringResource(R.string.cap_internet)) to
                R.drawable.ic_outline_language_24
        )
    }
    if (capability["useMagic"] == "Y") {
        list.add(
            labels.text("apps_capability_useMagic", stringResource(R.string.cap_magic_remote)) to
                R.drawable.ic_outline_settings_remote_24
        )
    }
    if (capability["use3d"] == "Y") {
        list.add(
            labels.text("apps_capability_use3d", stringResource(R.string.cap_3d)) to
                R.drawable.ic_outline_view_in_ar_24
        )
    }
    if (capability["useCamera"] == "Y") {
        list.add(
            labels.text("apps_capability_useCamera", stringResource(R.string.cap_camera)) to
                R.drawable.ic_outline_videocam_24
        )
    }
    if (capability["useGamePad"] == "Y") {
        list.add(
            labels.text("apps_capability_useGamePad", stringResource(R.string.cap_gamepad)) to
                R.drawable.ic_outline_gamepad_24
        )
    }
    return list
}

@Composable
private fun DownloadSection(
    appId: String,
    downloadState: DownloadState,
    onDownloadClick: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val isBusy = downloadState is DownloadState.FetchingMetadata ||
            downloadState is DownloadState.Downloading ||
            downloadState is DownloadState.Decrypting

        Button(
            onClick = onDownloadClick,
            enabled = !isBusy,
            shapes = ButtonDefaults.shapes(),
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
        ) {
            Icon(painterResource(R.drawable.ic_outline_download_24), contentDescription = null)
            Spacer(modifier = Modifier.width(8.dp))
            Text(stringResource(if (isBusy) R.string.downloading else R.string.download_encrypted_ipk))
        }

        when (downloadState) {
            is DownloadState.FetchingMetadata -> {
                if (downloadState.appId == appId) {
                    LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Text(
                        stringResource(R.string.fetching_metadata),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            is DownloadState.Downloading -> {
                if (downloadState.appId == appId) {
                    val progress = if (downloadState.totalBytes > 0L) {
                        (downloadState.bytesRead.toFloat() / downloadState.totalBytes.toFloat()).coerceIn(0f, 1f)
                    } else 0f
                    if (downloadState.totalBytes > 0L) {
                        LinearWavyProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            stringResource(
                                R.string.progress_format,
                                formatBytes(downloadState.bytesRead),
                                formatBytes(downloadState.totalBytes),
                                (progress * 100).toInt()
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Text(
                            stringResource(R.string.downloaded_size_format, formatBytes(downloadState.bytesRead)),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            is DownloadState.Decrypting -> {
                if (downloadState.appId == appId) {
                    LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Text(
                        stringResource(R.string.decrypting),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            is DownloadState.Completed -> {
                if (downloadState.appId == appId) {
                    Text(
                        stringResource(R.string.saved_format, formatBytes(downloadState.totalBytes), downloadState.filePath),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
            is DownloadState.Error -> {
                if (downloadState.appId == appId) {
                    Text(
                        downloadState.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
            DownloadState.Idle -> Unit
        }
    }
}

@Composable
private fun SellerAppsDialog(
    title: String,
    loading: Boolean,
    error: String?,
    apps: List<AppItem>,
    onDismiss: () -> Unit,
    onOpenApp: (String) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, style = MaterialTheme.typography.headlineSmall) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                when {
                    loading -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                    }
                    !error.isNullOrBlank() -> {
                        Text(
                            text = error,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    apps.isEmpty() -> {
                        Text(
                            text = stringResource(R.string.no_results_for, title),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    else -> {
                        apps.forEach { sellerApp ->
                            AppListCard(
                                appId = sellerApp.id,
                                title = sellerApp.displayTitle,
                                category = sellerApp.categoryName,
                                price = sellerApp.displayPrice,
                                iconUrl = sellerApp.iconUrl,
                                onClick = { onOpenApp(sellerApp.id) }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                shapes = ButtonDefaults.shapes()
            ) {
                Text(
                    LocalStoreLabels.current.sentence(
                        "close",
                        stringResource(R.string.close)
                    )
                )
            }
        }
    )
}

private data class PreviewImage(
    val url: String,
    val folderName: String,
    val baseName: String,
    val isVideo: Boolean = false
)

private data class PreviewGallery(
    val previews: List<PreviewImage>,
    val initialIndex: Int
)

@Composable
private fun ImagePreviewDialog(
    previews: List<PreviewImage>,
    initialIndex: Int,
    downloading: Boolean,
    message: String?,
    onDismiss: () -> Unit,
    onDownload: (PreviewImage) -> Unit
) {
    val view = LocalView.current
    DisposableEffect(view) {
        val window = view.context.findActivity()?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        val previousBehavior = controller?.systemBarsBehavior
        controller?.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            if (controller != null) {
                if (previousBehavior != null) {
                    controller.systemBarsBehavior = previousBehavior
                }
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    val itemsList = previews.ifEmpty { listOf(PreviewImage("", "", "image")) }
    val pagerState = rememberPagerState(
        initialPage = initialIndex.coerceIn(0, itemsList.lastIndex),
        pageCount = { itemsList.size }
    )
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    var zoomed by remember { mutableStateOf(false) }
    LaunchedEffect(message) {
        if (!message.isNullOrBlank()) {
            snackbarHostState.showSnackbar(message)
        }
    }
    LaunchedEffect(pagerState.currentPage) {
        zoomed = false
    }
    val currentPreview = itemsList[pagerState.currentPage.coerceIn(0, itemsList.lastIndex)]

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.surfaceContainerLowest
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.displayCutout)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
            ) {
                HorizontalPager(
                    state = pagerState,
                    userScrollEnabled = !zoomed,
                    modifier = Modifier.fillMaxSize()
                ) { page ->
                    val pageItem = itemsList[page]
                    if (pageItem.isVideo) {
                        VideoGalleryPlayer(
                            url = pageItem.url,
                            contentDescription = stringResource(R.string.preview_image_desc),
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        ZoomableGalleryImage(
                            url = pageItem.url,
                            contentDescription = stringResource(R.string.preview_image_desc),
                            onZoomChanged = { isZoomed ->
                                if (page == pagerState.currentPage) zoomed = isZoomed
                            }
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircleIconButton(
                        iconRes = R.drawable.ic_outline_close_24,
                        contentDescription = LocalStoreLabels.current.text(
                            "close",
                            stringResource(R.string.close)
                        ),
                        onClick = onDismiss
                    )
                    Button(
                        onClick = { if (!downloading) onDownload(currentPreview) },
                        shapes = ButtonDefaults.shapes()
                    ) {
                        if (downloading) {
                            ContainedLoadingIndicator(
                                modifier = Modifier.size(18.dp),
                                containerColor = Color.Transparent,
                                indicatorColor = LocalContentColor.current
                            )
                        } else {
                            Icon(
                                painterResource(R.drawable.ic_outline_download_24),
                                contentDescription = null
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            when {
                                downloading -> stringResource(R.string.saving_image)
                                currentPreview.isVideo -> stringResource(R.string.download_video)
                                else -> stringResource(R.string.download_image)
                            }
                        )
                    }
                }

                if (itemsList.size > 1 && !currentPreview.isVideo) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 18.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        repeat(itemsList.size) { index ->
                            val selected = pagerState.currentPage == index
                            Box(
                                modifier = Modifier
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
                    Text(
                        text = stringResource(
                            R.string.preview_counter_format,
                            pagerState.currentPage + 1,
                            itemsList.size
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(16.dp)
                    )
                }

                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(
                            bottom = if (currentPreview.isVideo) 150.dp else 52.dp,
                            start = 16.dp,
                            end = 16.dp
                        )
                )
            }
        }
    }
}

@Composable
private fun VideoGalleryPlayer(
    url: String,
    contentDescription: String,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var isPrepared by remember(url) { mutableStateOf(false) }
    var isPlaying by remember(url) { mutableStateOf(false) }
    var durationMs by remember(url) { mutableStateOf(0L) }
    var positionMs by remember(url) { mutableStateOf(0L) }
    var videoWidth by remember(url) { mutableStateOf(0) }
    var videoHeight by remember(url) { mutableStateOf(0) }
    var mediaError by remember(url) { mutableStateOf<String?>(null) }
    var seekFraction by remember(url) { mutableStateOf<Float?>(null) }
    var controlsVisible by remember(url) { mutableStateOf(true) }
    var isHolding2x by remember(url) { mutableStateOf(false) }
    var seekPillDelta by remember(url) { mutableStateOf<Int?>(null) }
    var seekPillGeneration by remember(url) { mutableStateOf(0) }

    val player = remember(url) {
        MediaPlayer().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .build()
            )
        }
    }
    DisposableEffect(player) {
        onDispose {
            runCatching { player.stop() }
            runCatching { player.reset() }
            runCatching { player.release() }
        }
    }
    LaunchedEffect(player, isPrepared, isPlaying) {
        while (isPrepared) {
            if (isPlaying && seekFraction == null) {
                runCatching {
                    positionMs = player.currentPosition.toLong().coerceIn(0L, durationMs)
                }
            }
            delay(250)
        }
    }
    LaunchedEffect(controlsVisible, isPlaying, seekFraction, isHolding2x, seekPillDelta) {
        if (controlsVisible && isPlaying && seekFraction == null && !isHolding2x && seekPillDelta == null) {
            delay(3000)
            if (controlsVisible && isPlaying && seekFraction == null && !isHolding2x && seekPillDelta == null) {
                controlsVisible = false
            }
        }
    }
    LaunchedEffect(seekPillGeneration) {
        if (seekPillGeneration > 0) {
            delay(900)
            seekPillDelta = null
        }
    }

    fun applySpeed(speed: Float) {
        if (!isPrepared) return
        runCatching {
            val params = player.playbackParams
            params.speed = speed
            params.pitch = 1f
            player.playbackParams = params
        }
    }

    fun togglePlayPause() {
        if (!isPrepared) return
        controlsVisible = true
        if (isPlaying) {
            runCatching { player.pause() }
            isPlaying = false
        } else {
            if (durationMs > 0L && positionMs >= durationMs) {
                runCatching { player.seekTo(0) }
                positionMs = 0L
            }
            runCatching { player.start() }
            isPlaying = true
        }
    }

    fun seekBy(deltaMs: Long): Boolean {
        if (!isPrepared || durationMs <= 0L) return false
        val target = (positionMs + deltaMs).coerceIn(0L, durationMs)
        runCatching { player.seekTo(target.toInt()) }
        positionMs = target
        return true
    }

    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        val videoModifier = if (videoWidth > 0 && videoHeight > 0) {
            Modifier
                .fillMaxWidth()
                .aspectRatio(videoWidth.toFloat() / videoHeight.toFloat())
        } else {
            Modifier.fillMaxSize()
        }
        AndroidView(
            modifier = videoModifier,
            factory = { ctx ->
                TextureView(ctx).apply {
                    this.contentDescription = contentDescription
                    surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                        override fun onSurfaceTextureAvailable(
                            surfaceTexture: SurfaceTexture,
                            width: Int,
                            height: Int
                        ) {
                            runCatching {
                                player.setSurface(Surface(surfaceTexture))
                                player.setDataSource(ctx, Uri.parse(url))
                                player.setOnVideoSizeChangedListener { _, w, h ->
                                    if (w > 0 && h > 0) {
                                        videoWidth = w
                                        videoHeight = h
                                    }
                                }
                                player.setOnPreparedListener { mp ->
                                    isPrepared = true
                                    mediaError = null
                                    durationMs = mp.duration.toLong().coerceAtLeast(0L)
                                    mp.start()
                                    isPlaying = true
                                }
                                player.setOnCompletionListener {
                                    isPlaying = false
                                    positionMs = durationMs
                                    controlsVisible = true
                                    if (isHolding2x) {
                                        isHolding2x = false
                                        applySpeed(1f)
                                    }
                                }
                                player.setOnErrorListener { _, _, _ ->
                                    mediaError = context.getString(R.string.video_play_failed)
                                    isPrepared = false
                                    isPlaying = false
                                    true
                                }
                                player.prepareAsync()
                            }.onFailure { err ->
                                mediaError = err.message ?: context.getString(R.string.video_play_failed)
                            }
                        }

                        override fun onSurfaceTextureSizeChanged(
                            surfaceTexture: SurfaceTexture,
                            width: Int,
                            height: Int
                        ) = Unit

                        override fun onSurfaceTextureDestroyed(surfaceTexture: SurfaceTexture): Boolean {
                            runCatching { player.setSurface(null) }
                            return true
                        }

                        override fun onSurfaceTextureUpdated(surfaceTexture: SurfaceTexture) = Unit
                    }
                }
            }
        )

        if (!isPrepared && mediaError == null) {
            ContainedLoadingIndicator(
                modifier = Modifier.size(48.dp),
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                indicatorColor = MaterialTheme.colorScheme.onSecondaryContainer
            )
        }

        mediaError?.let { err ->
            Text(
                text = err,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(24.dp)
            )
        }

        if (isPrepared) {
            // YouTube-style gesture layer: tap toggles controls, double-tap seeks ±10s or toggles play in center,
            // long-press holds 2x speed while pressed.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(url) {
                        coroutineScope {
                            var lastTapTime = 0L
                            var lastTapPosition = Offset.Zero
                            var singleTapJob: Job? = null
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val downPosition = down.position
                                var released = false
                                var moved = false
                                var holdActivated = false
                                val holdJob = launch {
                                    delay(350)
                                    if (!released && !moved && isPlaying) {
                                        holdActivated = true
                                        isHolding2x = true
                                        applySpeed(2f)
                                    }
                                }
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!change.pressed) {
                                        released = true
                                        break
                                    }
                                    if (!holdActivated && (change.position - downPosition).getDistance() > viewConfiguration.touchSlop) {
                                        moved = true
                                        break
                                    }
                                }
                                holdJob.cancel()
                                if (holdActivated) {
                                    isHolding2x = false
                                    applySpeed(1f)
                                    return@awaitEachGesture
                                }
                                if (moved || !released) return@awaitEachGesture
                                val now = System.currentTimeMillis()
                                val doubleTap = now - lastTapTime <= viewConfiguration.doubleTapTimeoutMillis &&
                                    (downPosition - lastTapPosition).getDistance() <= 64.dp.toPx()
                                if (doubleTap) {
                                    singleTapJob?.cancel()
                                    lastTapTime = 0L
                                    val width = size.width.toFloat()
                                    when {
                                        downPosition.x < width / 3f -> {
                                            if (seekBy(-10_000L)) {
                                                val prev = seekPillDelta
                                                seekPillDelta = if (prev != null && prev < 0) prev - 10 else -10
                                                seekPillGeneration++
                                            }
                                        }
                                        downPosition.x > width * 2f / 3f -> {
                                            if (seekBy(10_000L)) {
                                                val prev = seekPillDelta
                                                seekPillDelta = if (prev != null && prev > 0) prev + 10 else 10
                                                seekPillGeneration++
                                            }
                                        }
                                        else -> togglePlayPause()
                                    }
                                } else {
                                    lastTapTime = now
                                    lastTapPosition = downPosition
                                    singleTapJob?.cancel()
                                    singleTapJob = launch {
                                        delay(viewConfiguration.doubleTapTimeoutMillis.toLong())
                                        if (lastTapTime == now) {
                                            controlsVisible = !controlsVisible
                                        }
                                    }
                                }
                            }
                        }
                    }
            )

            if (controlsVisible && !isHolding2x && seekPillDelta == null) {
                val centerButtonContainer = lerp(
                    Color.Black,
                    MaterialTheme.colorScheme.surfaceContainerLowest,
                    0.3f
                ).copy(alpha = 0.55f)
                FilledTonalIconButton(
                    onClick = { togglePlayPause() },
                    shapes = IconButtonDefaults.shapes(),
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = centerButtonContainer,
                        contentColor = Color.White
                    ),
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(64.dp)
                ) {
                    Icon(
                        painterResource(
                            if (isPlaying) R.drawable.ic_baseline_pause_24
                            else R.drawable.ic_baseline_play_arrow_24
                        ),
                        contentDescription = null,
                        modifier = Modifier.size(36.dp)
                    )
                }
            }

            val pillActive = isHolding2x || seekPillDelta != null
            if (controlsVisible || pillActive) {
                Surface(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                    shape = MaterialTheme.shapes.extraLarge,
                    color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.9f)
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        val progress = seekFraction ?: if (durationMs > 0L) {
                            (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                        } else 0f
                        val pillText = if (!isHolding2x) {
                            seekPillDelta?.let { delta ->
                                stringResource(
                                    if (delta >= 0) R.string.video_seek_forward_format
                                    else R.string.video_seek_backward_format,
                                    kotlin.math.abs(delta)
                                )
                            }
                        } else null
                        VideoSeekBar(
                            progress = progress,
                            pillText = pillText,
                            pill2x = isHolding2x,
                            onScrubStart = { seekPillDelta = null },
                            onScrub = { seekFraction = it },
                            onScrubFinished = {
                                val fraction = seekFraction
                                if (fraction != null && durationMs > 0L) {
                                    val target = (fraction * durationMs).toLong()
                                    runCatching { player.seekTo(target.toInt()) }
                                    positionMs = target
                                }
                                seekFraction = null
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (controlsVisible && !pillActive) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val displayPosition = seekFraction?.let { (it * durationMs).toLong() }
                                    ?: positionMs
                                Text(
                                    text = formatVideoTime(displayPosition),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Spacer(modifier = Modifier.weight(1f))
                                Text(
                                    text = formatVideoTime(durationMs),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VideoSeekBar(
    progress: Float,
    pillText: String?,
    pill2x: Boolean,
    onScrubStart: () -> Unit,
    onScrub: (Float) -> Unit,
    onScrubFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    val sliderState = remember { SliderState(value = progress.coerceIn(0f, 1f), steps = 0) }
    LaunchedEffect(progress) {
        sliderState.value = progress.coerceIn(0f, 1f)
    }
    val primary = MaterialTheme.colorScheme.primary
    Slider(
        state = sliderState,
        onValueChange = { value ->
            sliderState.value = value
            onScrubStart()
            onScrub(value)
        },
        onValueChangeFinished = { onScrubFinished() },
        modifier = modifier.fillMaxWidth(),
        colors = SliderDefaults.colors(
            thumbColor = primary,
            activeTrackColor = primary,
            inactiveTrackColor = MaterialTheme.colorScheme.outlineVariant
        ),
        thumb = { SeekPillThumb(pillText = pillText, pill2x = pill2x) }
    )
}

@Composable
private fun SeekPillThumb(
    pillText: String?,
    pill2x: Boolean
) {
    val expanded = pillText != null || pill2x
    val expansion by animateFloatAsState(
        targetValue = if (expanded) 1f else 0f,
        animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
        label = "seekPillExpansion"
    )
    val targetWidth = when {
        pill2x -> 96.dp
        pillText != null -> if (pillText.length > 3) 88.dp else 72.dp
        else -> 4.dp
    }
    val pillWidth by animateDpAsState(
        targetValue = targetWidth,
        animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
        label = "seekPillWidth"
    )
    val pillHeight = 44.dp
    var retainedText by remember { mutableStateOf<String?>(null) }
    var retained2x by remember { mutableStateOf(false) }
    LaunchedEffect(pillText, pill2x) {
        if (pill2x) {
            retained2x = true
            retainedText = null
        } else if (pillText != null) {
            retained2x = false
            retainedText = pillText
        }
    }
    val primary = MaterialTheme.colorScheme.primary
    val onPrimary = MaterialTheme.colorScheme.onPrimary
    Box(
        modifier = Modifier
            .size(pillWidth, pillHeight)
            .clip(CircleShape)
            .background(primary),
        contentAlignment = Alignment.Center
    ) {
        if ((retained2x || retainedText != null) && expansion > 0f) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = expansion },
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (retained2x) {
                    Text(
                        text = stringResource(R.string.video_speed_2x),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = onPrimary
                    )
                    Spacer(modifier = Modifier.width(2.dp))
                    Icon(
                        painter = painterResource(R.drawable.ic_outline_fast_forward_24),
                        contentDescription = null,
                        tint = onPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                } else {
                    Text(
                        text = retainedText.orEmpty(),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = onPrimary
                    )
                }
            }
        }
    }
}

@Composable
private fun formatVideoTime(ms: Long): String {
    val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0) {
        stringResource(R.string.video_time_hms_format, hours, minutes, seconds)
    } else {
        stringResource(R.string.video_time_ms_format, minutes, seconds)
    }
}

@Composable
private fun ZoomableGalleryImage(
    url: String,
    contentDescription: String,
    onZoomChanged: (Boolean) -> Unit
) {
    var scale by remember(url) { mutableStateOf(1f) }
    var offset by remember(url) { mutableStateOf(Offset.Zero) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { containerSize = it }
            .pointerInput(url) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val pressedCount = event.changes.count { it.pressed }
                        if (pressedCount >= 2) {
                            val zoomChange = event.calculateZoom()
                            val panChange = event.calculatePan()
                            if (zoomChange != 1f || (scale > 1f && panChange != Offset.Zero)) {
                                val newScale = (scale * zoomChange).coerceIn(1f, 5f)
                                val newOffset = if (newScale <= 1f) {
                                    Offset.Zero
                                } else {
                                    val maxX = (containerSize.width * (newScale - 1f)) / 2f
                                    val maxY = (containerSize.height * (newScale - 1f)) / 2f
                                    Offset(
                                        (offset.x + panChange.x).coerceIn(-maxX, maxX),
                                        (offset.y + panChange.y).coerceIn(-maxY, maxY)
                                    )
                                }
                                scale = newScale
                                offset = newOffset
                                onZoomChanged(newScale > 1.01f)
                                event.changes.forEach { it.consume() }
                            }
                        } else if (pressedCount == 1 && scale > 1.01f) {
                            val panChange = event.calculatePan()
                            if (panChange != Offset.Zero) {
                                val maxX = (containerSize.width * (scale - 1f)) / 2f
                                val maxY = (containerSize.height * (scale - 1f)) / 2f
                                offset = Offset(
                                    (offset.x + panChange.x).coerceIn(-maxX, maxX),
                                    (offset.y + panChange.y).coerceIn(-maxY, maxY)
                                )
                                event.changes.forEach { it.consume() }
                            }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
    ) {
        AsyncImage(
            model = url,
            contentDescription = contentDescription,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                }
        )
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    else -> if (this is ContextWrapper) baseContext.findActivity() else null
}
