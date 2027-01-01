package com.webos.app.discovery.data.model

import com.google.gson.annotations.SerializedName

/**
 * LG Content Store SADF discovery endpoints.
 * Only /2015/search and /2016/search exist on lgrecommends.lgappstv.com
 * (2017+ paths return 404). Older webOS 1.0/2.0 TVs use the 2015 endpoint;
 * webOS 3.0 and newer use the 2016 endpoint.
 */
enum class DiscoveryVersion(val year: String, val searchPath: String) {
    V2015("2015", "/2015/search"),
    V2016("2016", "/2016/search");

    companion object {
        fun fromWebOsVersion(webOsVersion: String?): DiscoveryVersion {
            val major = Regex("""(\d+)""").find(webOsVersion.orEmpty())
                ?.groupValues?.getOrNull(1)?.toIntOrNull()
            return if (major != null && major >= 3) V2016 else V2015
        }

        fun webOsVersionFromHeaders(headers: Map<String, String>): String {
            val product = headers.entries
                .firstOrNull { it.key.equals("X-Device-Product", ignoreCase = true) }
                ?.value.orEmpty()
            val productMatch = Regex("""webOS(?:TV)?\s*([0-9]+(?:\.[0-9]+)?)""", RegexOption.IGNORE_CASE)
                .find(product)
            if (productMatch != null) return productMatch.groupValues[1]

            val fallback = headers.entries
                .firstOrNull { it.key.equals("X-Device-Netcast-Platform-Version", ignoreCase = true) }
                ?.value
                ?: headers.entries
                    .firstOrNull { it.key.equals("X-Device-SDK-VERSION", ignoreCase = true) }
                    ?.value
            return Regex("""[0-9]+(?:\.[0-9]+)?""").find(fallback.orEmpty())?.value.orEmpty()
        }
    }
}

/**
 * Device headers imported from the user's device.json and persisted in
 * SharedPreferences for runtime session updates.
 */
data class DeviceSessionConfig(
    val country: String = "US",
    val headers: Map<String, String> = emptyMap(),
    val xAuthentication: String = "",
    val cookie: String = "",
    val webOsVersion: String = "",
    val discoveryVersion: DiscoveryVersion = DiscoveryVersion.V2015
)

data class AuthResponse(
    @SerializedName("authentication") val authentication: AuthenticationPayload? = null
)

data class AuthenticationPayload(
    @SerializedName("deviceSecret") val deviceSecret: String? = null,
    @SerializedName("sessionID") val sessionId: String? = null,
    @SerializedName("deviceUniqueID") val deviceUniqueId: String? = null
)

/**
 * Response from GET rest/appstore/v6.0/app/install?app_id=<appId>
 */
data class AppInstallResponse(
    @SerializedName("appFile") val appFile: AppFileInfo? = null,
    @SerializedName("app") val app: AppFileWrapper? = null,
    @SerializedName("error") val error: SdpError? = null
) {
    fun resolveAppFile(): AppFileInfo? = appFile ?: app?.appFile
}

data class AppFileWrapper(
    @SerializedName("appFile") val appFile: AppFileInfo? = null
)

data class AppFileInfo(
    @SerializedName("fileURL") val fileUrl: String? = null,
    @SerializedName("packFileSize") val packFileSize: Long = 0L,
    @SerializedName("unpackFileSize") val unpackFileSize: Long = 0L,
    @SerializedName("signature") val signature: String? = null,
    @SerializedName("internalInstOnly") val internalInstOnly: Boolean = false,
    @SerializedName("bPremium") val isPremium: Boolean = false
)

data class SdpError(
    @SerializedName("code") val code: String? = null,
    @SerializedName("message") val message: String? = null,
    @SerializedName("request") val request: String? = null
)

/**
 * App item shared across category listings, featured, and details.
 */
data class AppItem(
    @SerializedName("id") val id: String = "",
    @SerializedName("name") val name: String = "",
    @SerializedName("title") val title: String? = null,
    @SerializedName("type") val type: String = "S",
    @SerializedName("version") val version: String = "",
    @SerializedName("updateDate") val updateDate: String = "",
    @SerializedName("ageType") val ageType: Int = 0,
    @SerializedName("grade") val gradeLabel: String = "",
    @SerializedName("providername") val providerName: String = "",
    @SerializedName("hdflag") val hdFlag: String = "",
    @SerializedName("threedflag") val threeDFlag: String = "",
    @SerializedName("movietype") val movieType: String = "",
    @SerializedName("directorName") val directorName: String = "",
    @SerializedName("castNames") val castNames: String = "",
    @SerializedName("mediaDuration") val mediaDuration: String = "",
    @SerializedName("mediaGenre") val mediaGenre: String = "",
    @SerializedName("mediaDetailTitle") val mediaDetailTitle: String = "",
    @SerializedName("mediaEpisodeTitle") val mediaEpisodeTitle: String = "",
    @SerializedName("mediaEpisodes") val mediaEpisodes: List<MediaEpisode> = emptyList(),
    @SerializedName("mediaSeasons") val mediaSeasons: List<MediaSeason> = emptyList(),
    @SerializedName("mediaProviders") val mediaProviders: List<MediaProvider> = emptyList(),
    @SerializedName("mappingFlag") val mappingFlag: String = "",
    @SerializedName("sellerId") val sellerId: String = "",
    @SerializedName("premiumFlag") val premiumFlag: Boolean = false,
    @SerializedName("categoryId") val categoryId: String = "",
    @SerializedName("categoryName") val categoryName: String = "",
    @SerializedName("sellerName") val sellerName: String = "",
    @SerializedName("description") val description: String = "",
    @SerializedName("iconURL") val iconUrl: String = "",
    @SerializedName("iconColor") val iconColor: String = "",
    @SerializedName("price") val price: Double = 0.0,
    @SerializedName("displayPrice") val displayPrice: String = "",
    @SerializedName("event") val event: String = "N",
    @SerializedName("eventPrice") val eventPrice: Double = 0.0,
    @SerializedName("displayEventPrice") val displayEventPrice: String = "",
    @SerializedName("evaluationAverage") val evaluationAverage: Double = 0.0,
    @SerializedName("evaluationCount") val evaluationCount: Int = 0,
    @SerializedName("appFileList") val appFileList: List<AppFileInfo> = emptyList(),
    @SerializedName("appPreviewList") val appPreviewList: List<AppPreview> = emptyList(),
    @SerializedName("capability") val capability: Map<String, String> = emptyMap(),
    @SerializedName("webAppId") val webAppId: String = "",
    @SerializedName("mediaRecommendations") val mediaRecommendations: List<AppItem> = emptyList()
) {
    val displayTitle: String get() = name.ifBlank { title.orEmpty() }
    /** SDP categoryId 002 = Games; stable across store languages. */
    val isGame: Boolean get() = categoryId == "002"
    val isFreePrice: Boolean
        get() {
            if (price > 0.0) return false
            val digits = displayPrice.filter { it.isDigit() }
            return displayPrice.isBlank() || digits.isEmpty() || digits.all { it == '0' }
        }
    val priceLabel: String get() = if (isFreePrice) "" else displayPrice
}

data class AppPreview(
    @SerializedName("previewId") val previewId: String = "",
    @SerializedName("previewURL") val previewUrl: String = "",
    @SerializedName("isVideo") val isVideo: Boolean = false
)

data class AppDetailResponse(
    @SerializedName("app") val app: AppItem? = null,
    @SerializedName("error") val error: SdpError? = null
)

data class AppBaseInfoResponse(
    @SerializedName("app") val app: AppItem? = null,
    @SerializedName("appBaseInfo") val appBaseInfo: AppItem? = null,
    @SerializedName("error") val error: SdpError? = null
)

/**
 * Search schemas from rest/sdp/v6.0/search/
 */
data class SearchRetrievalRequest(
    @SerializedName("query") val query: String,
    @SerializedName("startindex") val startIndex: String = "1",
    @SerializedName("maxresults") val maxResults: String = "30",
    @SerializedName("domain") val domain: List<String> = listOf("app", "premium", "movie", "tvshow"),
    @SerializedName("version") val version: String = "v1",
    @SerializedName("epgcode") val epgCode: List<String> = listOf("794", "795", "796", "798", "797"),
    @SerializedName("sortby") val sortBy: List<String> = listOf(""),
    @SerializedName("filterby") val filterBy: SearchFilter = SearchFilter()
)

data class SearchFilter(
    @SerializedName("price_code") val priceCode: String = "",
    @SerializedName("genre_code") val genreCode: String = ""
)

data class PopularKeywordRequest(
    @SerializedName("maxresults") val maxResults: String = "20",
    @SerializedName("version") val version: String = "v1",
    @SerializedName("service") val service: String = "lgstore"
)

data class AutoKeywordRequest(
    @SerializedName("query") val query: String,
    @SerializedName("startindex") val startIndex: String = "1",
    @SerializedName("maxresults") val maxResults: String = "8",
    @SerializedName("domain") val domain: List<String> = listOf("movie", "tvshow", "app", "youtube", "premium", "cp", "web"),
    @SerializedName("version") val version: String = "v1",
    @SerializedName("service") val service: String = "lgstore"
)

data class SearchResponse(
    @SerializedName("response") val response: SearchResponseBody? = null,
    @SerializedName("error") val error: SdpError? = null
)

data class SearchResponseBody(
    @SerializedName("results") val results: List<SearchResultGroup> = emptyList()
)

data class SearchResultGroup(
    @SerializedName("code") val code: String = "",
    @SerializedName("keyword") val keyword: String? = null,
    @SerializedName("doc") val docs: List<SearchDocItem> = emptyList()
)

data class SearchDocItem(
    @SerializedName("id") val id: String? = null,
    @SerializedName("appid") val appId: String? = null,
    @SerializedName("contentssetid") val contentsSetId: String? = null,
    @SerializedName("contentsid") val contentsId: String? = null,
    @SerializedName("item_id") val itemId: String? = null,
    @SerializedName("name") val name: String? = null,
    @SerializedName("title") val title: String? = null,
    @SerializedName("keyword") val keyword: String? = null,
    @SerializedName("iconURL") val iconUrl: String? = null,
    @SerializedName("thumbnail") val thumbnail: String? = null,
    @SerializedName("imgurl") val imgUrl: String? = null,
    @SerializedName("categoryId") val categoryId: String? = null,
    @SerializedName("categoryName") val categoryName: String? = null,
    @SerializedName("genre") val genre: String? = null,
    @SerializedName("category") val category: String? = null,
    @SerializedName("price") val price: String? = null,
    @SerializedName("displayPrice") val displayPrice: String? = null,
    @SerializedName("freeflag") val freeFlag: String? = null,
    @SerializedName("director") val director: String? = null,
    @SerializedName("cast") val cast: String? = null,
    @SerializedName("makeyear") val makeYear: String? = null,
    @SerializedName("description") val description: String? = null,
    @SerializedName("grade") val grade: String? = null,
    @SerializedName("providername") val providerName: String? = null,
    @SerializedName("hdflag") val hdFlag: String? = null,
    @SerializedName("threedflag") val threeDFlag: String? = null,
    @SerializedName("movietype") val movieType: String? = null,
    @SerializedName("mappingflag") val mappingFlag: String? = null,
    @SerializedName("url") val url: String? = null,
    @SerializedName("code") val code: String? = null,
    @SerializedName("age") val age: String? = null,
    @SerializedName("ageType") val ageType: Int = 0
) {
    val isApp: Boolean get() = !appId.isNullOrBlank() || !id.isNullOrBlank()
    val resolvedId: String
        get() = if (code == "movie" || code == "tvshow") {
            val contentId = contentsId?.takeIf { it.isNotBlank() }
                ?: id?.takeIf { it.isNotBlank() }
                ?: itemId?.takeIf { it.isNotBlank() }
                ?: appId.orEmpty()
            if (contentId.isNotBlank() && !contentId.contains("|") && !contentsSetId.isNullOrBlank()) {
                "${contentsSetId}|$contentId"
            } else {
                contentId
            }
        } else {
            appId?.takeIf { it.isNotBlank() }
                ?: id?.takeIf { it.isNotBlank() }
                ?: contentsId
                ?: itemId.orEmpty()
        }
    val resolvedName: String get() = name ?: title ?: keyword.orEmpty()
    val resolvedIcon: String get() = (iconUrl ?: thumbnail ?: imgUrl.orEmpty()).substringBefore("#ADDSIZE#")
    val resolvedCategory: String get() = genre?.takeIf { it.isNotBlank() } ?: categoryName?.takeIf { it.isNotBlank() } ?: category?.takeIf { it.isNotBlank() } ?: code.orEmpty()
    val resolvedPrice: String get() = when {
        freeFlag == "Y" -> ""
        !displayPrice.isNullOrBlank() -> normalizeZeroPrice(displayPrice)
        !price.isNullOrBlank() -> normalizeZeroPrice(price)
        else -> ""
    }

    private fun normalizeZeroPrice(raw: String): String {
        val digits = raw.filter { it.isDigit() }
        return if (digits.isEmpty() || digits.all { it == '0' }) "" else raw
    }
}

data class MediaEpisode(
    val itemId: String = "",
    val title: String = "",
    val episodeNumber: String = "",
    val description: String = "",
    val imageUrl: String = ""
)

data class MediaFilterOption(
    val code: String = "",
    val name: String = "",
    val selected: Boolean = false
)

enum class MediaBrowseKind(val apiType: String) {
    MOVIE("MV"),
    TVSHOW("TS")
}

data class MediaCategoryPage(
    val items: List<AppItem> = emptyList(),
    val filters: List<MediaFilterOption> = emptyList(),
    val genres: List<MediaFilterOption> = emptyList(),
    val selectedMenuCode: String? = null,
    val hasTopPicks: Boolean = false,
    val topPicksTitle: String? = null
)

data class MediaSeason(
    val itemId: String = "",
    val name: String = "",
    val selected: Boolean = false,
    val seasonNumber: String = "",
    val episodeCount: String = "",
    val imageUrl: String = ""
)

data class MediaProvider(
    val itemId: String = "",
    val cpTitle: String = "",
    val execType: String = "",
    val appId: String = "",
    val appName: String = "",
    val contentId: String = "",
    val quality: String = "",
    val priceDisplay: String = "",
    val iconUrl: String = "",
    val premiumFlag: Boolean = false
) {
    /**
     * Builds a real provider content link from the Content Store exec entry
     * (no web search fallback). Returns null when no safe link can be built.
     */
    fun watchUrl(countryCode: String = ""): String? {
        val rawId = contentId.trim()
        val app = appId.lowercase()
        if (rawId.startsWith("http://") || rawId.startsWith("https://")) return rawId
        return when {
            app.contains("lovefilm") || app.contains("amazon") || app.contains("primevideo") ->
                rawId.takeIf { it.isNotBlank() }?.let { "https://www.primevideo.com/detail/$it" }
            app.contains("netflix") -> {
                val decoded = runCatching {
                    java.net.URLDecoder.decode(rawId, "UTF-8")
                }.getOrDefault(rawId)
                val titleId = Regex("""titles/(?:series|movie)/(\d+)""")
                    .find(decoded)?.groupValues?.getOrNull(1)
                    ?: rawId.takeIf { it.matches(Regex("""\d{5,}""")) }
                titleId?.let { "https://www.netflix.com/title/$it" }
            }
            app.contains("youtube") ->
                rawId.takeIf { it.isNotBlank() && it.matches(Regex("""[A-Za-z0-9_-]{6,}""")) }
                    ?.let { "https://www.youtube.com/watch?v=$it" }
            app == "bbc" || app.contains("iplayer") -> "https://www.bbc.co.uk/iplayer"
            app.contains("disney") || app.contains("hotstar") -> {
                val singleId = Regex("""(?:^|[?&])id=([^&]+)""")
                    .find(rawId)?.groupValues?.getOrNull(1)
                    ?.let { runCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrDefault(it) }
                when {
                    singleId.isNullOrBlank() -> "https://www.disneyplus.com"
                    singleId.startsWith("entity-", ignoreCase = true) ->
                        "https://www.disneyplus.com/browse/$singleId"
                    app.contains("hotstar") -> "https://www.disneyplus.com/play/$singleId"
                    else -> "https://www.disneyplus.com/play/$singleId"
                }
            }
            app.contains("apple") -> "https://tv.apple.com"
            app.contains("paramount") -> "https://www.paramountplus.com"
            app.contains("rakuten") || app == "ui30" -> {
                val path = rawId.substringAfter('$', "").trim().trimStart('/')
                if (path.isNotBlank()) {
                    val region = countryCode.lowercase().takeIf { it.length == 2 } ?: "gb"
                    "https://www.rakuten.tv/$region/$path"
                } else {
                    "https://www.rakuten.tv"
                }
            }
            app.contains("plex") || app == "cdp-30" -> {
                val title = cpTitle.trim()
                if (title.isNotBlank()) {
                    val query = runCatching {
                        java.net.URLEncoder.encode(title, "UTF-8")
                    }.getOrDefault(title)
                    "https://watch.plex.tv/search?query=$query"
                } else {
                    "https://watch.plex.tv"
                }
            }
            app.contains("crunchyroll") -> "https://www.crunchyroll.com"
            app.contains("tubi") -> "https://tubitv.com"
            app.contains("pluto") -> "https://pluto.tv"
            app.contains("dazn") -> "https://www.dazn.com"
            app.contains("itv") -> "https://www.itv.com/itvx"
            app.contains("channel4") || app.contains("all4") -> "https://www.channel4.com"
            else -> null
        }
    }
}

data class AppRecommendationCategory(
    val id: Int = 0,
    val name: String = "",
    val apps: List<AppItem> = emptyList()
)

data class StoreShelf(
    val title: String,
    val serviceCode: String,
    val items: List<AppItem> = emptyList()
)

data class RatingSubmissionResponse(
    @SerializedName("serverResult") val serverResult: String? = null,
    @SerializedName("error") val error: SdpError? = null
)

data class RecommendedAppsResponse(
    @SerializedName("recommendedApp") val recommendedApp: RecommendedAppPayload? = null,
    @SerializedName("error") val error: SdpError? = null
)

data class RecommendedAppPayload(
    @SerializedName("rcmdCategoryCount") val categoryCount: Int = 0,
    @SerializedName("rcmdCategoryList") val categories: List<RecommendedCategory> = emptyList()
)

data class RecommendedCategory(
    @SerializedName("rcmdId") val id: Int = 0,
    @SerializedName("rcmdName") val name: String = "",
    @SerializedName("rcmdAppCount") val appCount: Int = 0,
    @SerializedName("appList") val apps: List<RecommendedAppItem> = emptyList()
)

data class RecommendedAppItem(
    @SerializedName("type") val type: String = "S",
    @SerializedName("id") val id: String = "",
    @SerializedName("bPremium") val premiumFlag: Boolean = false,
    @SerializedName("name") val name: String = "",
    @SerializedName("categoryId") val categoryId: String = "",
    @SerializedName("categoryName") val categoryName: String = "",
    @SerializedName("iconURL") val iconUrl: String = "",
    @SerializedName("price") val price: Double = 0.0,
    @SerializedName("displayPrice") val displayPrice: String = "",
    @SerializedName("evaluationAverage") val evaluationAverage: Double = 0.0,
    @SerializedName("evaluationCount") val evaluationCount: Int? = null,
    @SerializedName("ageType") val ageType: String? = null,
    @SerializedName("sellerId") val sellerId: String? = null,
    @SerializedName("sellerName") val sellerName: String? = null
)

data class AppstoreCategoryResponse(
    @SerializedName("appstoreApps") val appstoreApps: AppstoreCategoryMeta? = null,
    @SerializedName("error") val error: SdpError? = null
)

data class AppstoreCategoryMeta(
    @SerializedName("categoryList") val categoryList: List<AppstoreCategory> = emptyList(),
    @SerializedName("rankTypeList") val rankTypeList: List<AppstoreCategory> = emptyList()
)

data class AppstoreCategory(
    @SerializedName("id") val id: String = "",
    @SerializedName("name") val name: String = ""
)

data class AppstoreAppsResponse(
    @SerializedName("rankType") val rankType: AppstoreRankType? = null,
    @SerializedName("error") val error: SdpError? = null
)

data class AppstoreRankType(
    @SerializedName("lastModifiedDate") val lastModifiedDate: String = "",
    @SerializedName("type") val type: Int = 0,
    @SerializedName("name") val name: String = "",
    @SerializedName("promotionCount") val promotionCount: Int = 0,
    @SerializedName("totalAppCount") val totalAppCount: Int = 0,
    @SerializedName("appCount") val appCount: Int = 0,
    @SerializedName("appList") val appList: List<AppItem> = emptyList()
)

data class RecentViewedItem(
    val id: String = "",
    val title: String = "",
    val thumbnail: String = "",
    val type: String = "S",
    val categoryName: String = "",
    val ageType: Int = 0,
    val mappingFlag: String = ""
)

data class DownloadedIpk(
    val name: String,
    val path: String,
    val sizeBytes: Long
)

sealed class DownloadState {
    data object Idle : DownloadState()
    data class FetchingMetadata(val appId: String) : DownloadState()
    data class Downloading(val appId: String, val bytesRead: Long, val totalBytes: Long) : DownloadState()
    data class Decrypting(val appId: String) : DownloadState()
    data class Completed(
        val appId: String,
        val filePath: String,
        val totalBytes: Long
    ) : DownloadState()
    data class Error(val appId: String, val message: String) : DownloadState()
}


