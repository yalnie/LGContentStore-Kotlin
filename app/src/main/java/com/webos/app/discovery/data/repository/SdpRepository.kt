package com.webos.app.discovery.data.repository

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.webos.app.discovery.data.model.AppFileInfo
import com.webos.app.discovery.data.model.AppItem
import com.webos.app.discovery.data.model.AppPreview
import com.webos.app.discovery.data.model.AppRecommendationCategory
import com.webos.app.discovery.data.model.AppstoreCategory
import com.webos.app.discovery.data.model.AutoKeywordRequest
import com.webos.app.discovery.data.model.DeviceSessionConfig
import com.webos.app.discovery.data.model.DownloadedIpk
import com.webos.app.discovery.data.model.DownloadState
import com.webos.app.discovery.data.model.LgCountry
import com.webos.app.discovery.data.model.LgLanguage
import com.webos.app.discovery.data.model.MediaBrowseKind
import com.webos.app.discovery.data.model.MediaCategoryPage
import com.webos.app.discovery.data.model.MediaEpisode
import com.webos.app.discovery.data.model.MediaFilterOption
import com.webos.app.discovery.data.model.MediaProvider
import com.webos.app.discovery.data.model.MediaSeason
import com.webos.app.discovery.data.model.LgLocaleSupport
import com.webos.app.discovery.data.model.PopularKeywordRequest
import com.webos.app.discovery.data.model.RecentViewedItem
import com.webos.app.discovery.data.model.SearchDocItem
import com.webos.app.discovery.data.model.SearchResponse
import com.webos.app.discovery.data.model.SearchRetrievalRequest
import com.webos.app.discovery.data.model.StoreShelf
import com.webos.app.discovery.data.network.DeviceConfigStore
import com.webos.app.discovery.data.network.SdpApiService
import com.webos.app.discovery.R
import com.webos.app.discovery.data.drm.DrmManager
import com.webos.app.discovery.data.drm.NcgIpkDecryptor
import com.webos.app.discovery.data.drm.RoClient
import com.webos.app.discovery.data.network.SdpAuthInterceptor
import com.webos.app.discovery.data.network.SdpSslHelper.configureLegacySdpSsl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import org.json.JSONArray
import org.json.JSONObject
import retrofit2.converter.gson.GsonConverterFactory
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class StoreCatalogSnapshot(
    val apps: List<AppItem> = emptyList(),
    val premiumApps: List<AppItem> = emptyList(),
    val featuredApps: List<AppItem> = emptyList(),
    val shelves: List<StoreShelf> = emptyList(),
    val menuServices: Set<String> = emptySet(),
    val tvShows: List<AppItem> = emptyList(),
    val movies: List<AppItem> = emptyList(),
    val mediaHiddenByApi: Boolean = false,
    val menuTitles: Map<String, String> = emptyMap(),
    val appCategories: List<AppstoreCategory> = emptyList(),
    val appRankTypes: List<AppstoreCategory> = emptyList(),
    val commonLang: Map<String, String> = emptyMap()
) {
    val hasTvShows: Boolean get() = menuServices.contains("tvshows") && tvShows.isNotEmpty()
    val hasMovies: Boolean get() = menuServices.contains("movies") && movies.isNotEmpty()
}

class SdpRepository(private val context: Context) {

    private val gson: Gson = GsonBuilder().setLenient().create()
    private val configStore = DeviceConfigStore(context, gson)
    private val drmManager = DrmManager(context)
    private val roClient by lazy { RoClient(downloadClient) }

    @Volatile
    private var cachedSnapshot: StoreCatalogSnapshot? = null
    @Volatile
    private var cachedCommonLang: Map<String, String> = emptyMap()
    private val webAppIdCache = ConcurrentHashMap<String, String>()
    private val appListCache = ConcurrentHashMap<String, List<AppItem>>()
    private val mediaGenreCache = ConcurrentHashMap<String, List<MediaFilterOption>>()
    private val mediaGenreMenuCache = ConcurrentHashMap<String, Pair<String, String>>()
    private val mediaItemCache = ConcurrentHashMap<String, AppItem>()

    private val sdpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .configureLegacySdpSsl()
            .addInterceptor(SdpAuthInterceptor(configStore, gson))
            .addInterceptor(HttpLoggingInterceptor().apply {
                level = HttpLoggingInterceptor.Level.BASIC
            })
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    private val downloadClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .configureLegacySdpSsl()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    private val websiteClient: OkHttpClient by lazy {
        downloadClient.newBuilder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .build()
    }

    private fun api(): SdpApiService {
        val country = configStore.getConfig().country
        return Retrofit.Builder()
            .baseUrl("https://$country.lgtvsdp.com/")
            .client(sdpClient)
            .addConverterFactory(GsonConverterFactory.create(gson))
            .build()
            .create(SdpApiService::class.java)
    }

    private fun currentSadfHeaders(): Map<String, String> {
        val cfg = configStore.getConfig()
        val result = LinkedHashMap<String, String>()
        cfg.headers.forEach { (key, value) ->
            if (!key.equals("X-Authentication", ignoreCase = true) &&
                !key.equals("Cookie", ignoreCase = true)
            ) {
                result[key] = value
            }
        }
        if (cfg.xAuthentication.isNotBlank()) result["X-Authentication"] = cfg.xAuthentication
        if (cfg.cookie.isNotBlank()) result["cookie"] = cfg.cookie
        return result
    }

    private class DiscoveryHttpException(val statusCode: Int) : Exception("discovery HTTP $statusCode")

    private suspend fun callDiscoveryApi(
        api: String,
        method: String = "POST",
        payload: Any? = null,
        params: Map<String, Any?>? = null
    ): JSONObject? {
        if (configStore.getConfig().xAuthentication.isBlank()) {
            runCatching { forceRefreshSession() }
        }
        repeat(2) { attempt ->
            val cfg = configStore.getConfig()
            val headers = currentSadfHeaders()
            val deviceInfo = headers.filterKeys { it.startsWith("X-", ignoreCase = true) }
            val bodyMap = linkedMapOf<String, Any?>(
                "method" to method,
                "api" to api,
                "payload" to (payload ?: emptyMap<String, Any?>()),
                "headers" to headers,
                "apiAppStoreVersion" to "6.0",
                "resolutionRatio" to "16:9",
                "isLite" to false,
                "adBannerProviderFlag" to false,
                "currentTime" to java.util.Date().toString(),
                "storeInitTime" to System.currentTimeMillis(),
                "deviceInfo" to deviceInfo,
                "deviceProp" to mapOf(
                    "storeType" to 2,
                    "resolutionRatio" to "16:9",
                    "tvType" to "FHD",
                    "tierType" to 3,
                    "powerState" to "Active"
                ),
                "initLuna" to emptyMap<String, Any?>()
            )
            if (params != null) bodyMap["params"] = params
            val year = cfg.discoveryVersion.year
            val endpoint = if (api.contains("/search/")) "search" else "api"
            val url = "https://${cfg.country.lowercase()}.lgrecommends.lgappstv.com/$year/$endpoint"
            val bodyJson = gson.toJson(bodyMap)
            val req = Request.Builder()
                .url(url)
                .header("Content-Type", "application/json")
                .post(bodyJson.toRequestBody("application/json".toMediaType()))
                .build()
            var httpCode: Int? = null
            val result = runCatching {
                downloadClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        httpCode = resp.code
                        throw DiscoveryHttpException(resp.code)
                    }
                    JSONObject(resp.body?.string().orEmpty())
                }
            }
            result.getOrNull()?.let { return it }
            if (attempt == 0 && (httpCode == 400 || httpCode == 401)) {
                runCatching { forceRefreshSession() }
            } else {
                return null
            }
        }
        return null
    }

    private suspend fun callSadfSearch(payload: Any): SearchResponse? {
        val json = callDiscoveryApi("/rest/sdp/v6.0/search/retrieval", payload = payload) ?: return null
        return runCatching { gson.fromJson(json.toString(), SearchResponse::class.java) }.getOrNull()
    }

    private data class ContentStoreMain(
        val menuServices: Set<String>,
        val menuTitles: Map<String, String>,
        val featured: List<AppItem>,
        val shelves: List<StoreShelf>,
        val tvShows: List<AppItem>,
        val movies: List<AppItem>,
        val premiumApps: List<AppItem>,
        val homeApps: List<AppItem>
    )

    private fun parseRankAppList(container: JSONObject?): List<AppItem> {
        if (container == null) return emptyList()
        val result = ArrayList<AppItem>()
        fun addArray(arr: JSONArray?) {
            if (arr == null) return
            for (i in 0 until arr.length()) {
                parseMainAppItem(arr.optJSONObject(i) ?: continue)?.let { result.add(it) }
            }
        }
        val rankArr = container.optJSONArray("rankTypeList")
        if (rankArr != null) {
            for (i in 0 until rankArr.length()) {
                val rank = rankArr.optJSONObject(i) ?: continue
                addArray(rank.optJSONArray("appList"))
            }
        }
        addArray(container.optJSONArray("appList"))
        return result.distinctBy { it.id }
    }

    private fun parseMainAppItem(o: JSONObject): AppItem? {
        val id = cleanText(o, "id").ifBlank { cleanText(o, "appId") }
        if (id.isBlank()) return null
        val name = cleanText(o, "name").ifBlank { cleanText(o, "appName") }
        if (name.isBlank()) return null
        val icon = cleanText(o, "iconURL").ifBlank { cleanText(o, "appPath") }
        val categoryId = cleanText(o, "categoryId").ifBlank { cleanText(o, "catCode") }
        val categoryName = cleanText(o, "categoryName").ifBlank { cleanText(o, "catName") }
        val isPremium = o.optBoolean("bPremium", false)
        return AppItem(
            id = id,
            name = name,
            type = if (isPremium) "PREMIUM" else "S",
            updateDate = cleanText(o, "dplyDate"),
            ageType = (cleanText(o, "ageType").ifBlank { cleanText(o, "age") }.toIntOrNull() ?: 0).coerceAtLeast(0),
            categoryId = categoryId,
            categoryName = categoryName,
            sellerName = cleanText(o, "sellerName").ifBlank { cleanText(o, "sellrUsrName") },
            iconUrl = icon,
            price = o.optDouble("price", 0.0).takeUnless { it.isNaN() } ?: 0.0,
            displayPrice = cleanText(o, "displayPrice"),
            evaluationAverage = o.optDouble("evaluationAverage", 0.0).takeUnless { it.isNaN() } ?: 0.0,
            evaluationCount = o.optInt("evaluationCount", 0)
        )
    }

    private fun parseMainMediaItem(o: JSONObject, category: String, categoryText: String): AppItem? {
        val itemId = cleanText(o, "item_id")
        if (itemId.isBlank()) return null
        val contsType = cleanText(o, "conts_type")
        val isMovie = category == "movies" || contsType == "MV"
        val name = cleanText(o, "item_name")
        val img = cleanText(o, "item_img").ifBlank { cleanText(o, "item_img_bg") }
        val item = AppItem(
            id = itemId,
            name = name,
            type = if (isMovie) "MOVIE" else "TVSHOW",
            updateDate = cleanText(o, "conts_make_year"),
            ageType = (cleanText(o, "item_rating").toIntOrNull() ?: 0).coerceAtLeast(0),
            gradeLabel = cleanText(o, "item_rating_disp"),
            providerName = cleanText(o, "item_provider_name"),
            mediaDuration = cleanText(o, "conts_duration"),
            mediaGenre = cleanText(o, "item_genre_disp"),
            categoryName = if (isGenericMediaCategory(categoryText)) {
                localizedMediaCategoryFallback(isMovie)
            } else categoryText,
            description = cleanText(o, "item_desc"),
            iconUrl = img,
            price = 0.0,
            displayPrice = ""
        )
        mediaItemCache[itemId] = item
        return item
    }

    private suspend fun fetchContentStoreMain(): ContentStoreMain? {
        val json = callDiscoveryApi("/discoveryv6") ?: return null
        val lr = json.optJSONObject("lgrecommendations") ?: return null
        val menuServices = LinkedHashSet<String>()
        val menuTitles = LinkedHashMap<String, String>()
        lr.optJSONArray("menuList")?.let { arr ->
            for (i in 0 until arr.length()) {
                val m = arr.optJSONObject(i) ?: continue
                val code = m.optString("serviceCode").trim()
                if (code.isBlank()) continue
                menuServices.add(code)
                menuTitles[code] = m.optString("menuText")
            }
        }
        val featured = ArrayList<AppItem>()
        val headPremium = ArrayList<AppItem>()
        val headApps = ArrayList<AppItem>()
        lr.optJSONArray("headList")?.let { arr ->
            for (i in 0 until arr.length()) {
                val h = arr.optJSONObject(i) ?: continue
                val category = h.optString("contentsCategory")
                val categoryText = h.optString("contentsCategoryText")
                val contents = h.optJSONObject("contents")
                val vodList = contents?.optJSONArray("vodList")
                val media = if (vodList != null && vodList.length() > 0) {
                    parseMainMediaItem(vodList.optJSONObject(0), category, categoryText)
                } else null
                if (media != null) {
                    val headDesc = h.optString("description")
                    featured.add(media.copy(description = headDesc.ifBlank { media.description }))
                    continue
                }
                val app = when {
                    contents?.optJSONObject("premiumList") != null -> {
                        parseRankAppList(contents.optJSONObject("premiumList")).firstOrNull()?.let { app ->
                            val premium = app.copy(type = "PREMIUM")
                            headPremium.add(premium)
                            premium
                        }
                    }
                    contents?.optJSONObject("appList") != null ->
                        parseRankAppList(contents.optJSONObject("appList")).firstOrNull()?.also { headApps.add(it) }
                    else -> null
                }
                if (app != null) featured.add(app)
            }
        }

        val tvShows = ArrayList<AppItem>()
        val movies = ArrayList<AppItem>()
        val premiumApps = ArrayList<AppItem>(headPremium)
        val homeApps = ArrayList<AppItem>(headApps)
        val shelves = ArrayList<StoreShelf>()
        lr.optJSONArray("contentsList")?.let { arr ->
            for (i in 0 until arr.length()) {
                val cl = arr.optJSONObject(i) ?: continue
                val code = cl.optString("contentsCategory")
                val title = cl.optString("contentsTitle").ifBlank { menuTitles[code] ?: code }
                val contents = cl.optJSONObject("contents") ?: continue
                val items = ArrayList<AppItem>()
                contents.optJSONArray("vodList")?.let { list ->
                    for (j in 0 until list.length()) {
                        parseMainMediaItem(list.optJSONObject(j) ?: continue, "tvshows", title)?.let {
                            tvShows.add(it); items.add(it)
                        }
                    }
                }
                contents.optJSONArray("movieList")?.let { list ->
                    for (j in 0 until list.length()) {
                        parseMainMediaItem(list.optJSONObject(j) ?: continue, "movies", title)?.let {
                            movies.add(it); items.add(it)
                        }
                    }
                }
                contents.optJSONObject("appList")?.let { obj ->
                    val apps = parseRankAppList(obj)
                    items.addAll(apps)
                    if (code == "appsngames") homeApps.addAll(apps)
                    if (code == "premium") premiumApps.addAll(apps.map { it.copy(type = "PREMIUM") })
                }
                contents.optJSONObject("cpList")?.let { obj ->
                    val apps = parseRankAppList(obj).map { it.copy(type = "PREMIUM") }
                    items.addAll(apps)
                    premiumApps.addAll(apps)
                }
                if (items.isNotEmpty()) {
                    shelves.add(StoreShelf(title = title, serviceCode = code, items = items.distinctBy { it.id }))
                }
            }
        }
        return ContentStoreMain(
            menuServices = menuServices,
            menuTitles = menuTitles,
            featured = featured.distinctBy { it.id },
            shelves = shelves,
            tvShows = tvShows.distinctBy { it.id },
            movies = movies.distinctBy { it.id },
            premiumApps = premiumApps.distinctBy { it.id },
            homeApps = homeApps.distinctBy { it.id }
        )
    }

    fun getDeviceConfig(): DeviceSessionConfig = configStore.getConfig()

    fun getRecentSearches(): List<String> = configStore.getRecentSearches()
    fun addRecentSearch(query: String): List<String> = configStore.addRecentSearch(query)
    fun removeRecentSearch(query: String): List<String> = configStore.removeRecentSearch(query)
    fun clearRecentSearches(): List<String> = configStore.clearRecentSearches()
    fun getRecentViewed(): List<RecentViewedItem> = configStore.getRecentViewed()
    fun recordRecentViewed(item: RecentViewedItem): List<RecentViewedItem> = configStore.recordRecentViewed(item)
    fun removeRecentViewed(id: String): List<RecentViewedItem> = configStore.removeRecentViewed(id)
    fun clearRecentViewed(): List<RecentViewedItem> = configStore.clearRecentViewed()

    fun isForceEnableMedia(): Boolean = configStore.isForceEnableMedia()

    fun setForceEnableMedia(enabled: Boolean) {
        configStore.setForceEnableMedia(enabled)
        clearCaches()
    }

    fun importDeviceConfigJson(rawJson: String) {
        configStore.importDeviceJson(rawJson)
        clearCaches()
    }

    private fun clearCaches() {
        cachedSnapshot = null
        mediaItemCache.clear()
        webAppIdCache.clear()
        appListCache.clear()
        mediaGenreCache.clear()
        mediaGenreMenuCache.clear()
    }

    suspend fun forceRefreshSession(): Result<DeviceSessionConfig> = withContext(Dispatchers.IO) {
        runCatching {
            configStore.clearAuthToken()
            val config = configStore.getConfig()
            val req = Request.Builder()
                .url("https://${config.country}.lgtvsdp.com/rest/sdp/v6.1/authentication")
                .apply {
                    config.headers.forEach { (k, v) ->
                        if (!k.equals("Cookie", true) && !k.equals("X-Authentication", true)) {
                            header(k, v)
                        }
                    }
                    header("X-Authentication", "")
                }
                .get()
                .build()

            downloadClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error(context.getString(R.string.msg_auth_failed, resp.code))
                val bodyStr = resp.body?.string().orEmpty()
                val auth = gson.fromJson(bodyStr, com.webos.app.discovery.data.model.AuthResponse::class.java)
                val sessionId = auth?.authentication?.sessionId
                    ?: error(context.getString(R.string.msg_session_missing))
                val cookie = resp.headers("Set-Cookie")
                    .map { it.substringBefore(";").trim() }
                    .filter { it.contains("=") }
                    .joinToString("; ")
                    .ifBlank { null }
                configStore.updateSession(sessionId, cookie)
            }
            configStore.getConfig()
        }
    }

    private fun parseObjectList(raw: Any?): List<JSONObject> = when (raw) {
        is JSONArray -> (0 until raw.length()).mapNotNull { raw.optJSONObject(it) }
        is JSONObject -> listOf(raw)
        else -> emptyList()
    }

    private suspend fun callContentDetail(itemId: String, unmapped: Boolean): JSONObject? {
        val nonMappingPayload = mapOf("item_id" to itemId)
        val discoveryPayload = mapOf("item_id" to itemId, "z_client_type" to "WTV_STORE")
        suspend fun nonMapping(): JSONObject? = callDiscoveryApi(
            "/nonMapping/itemDetail",
            payload = nonMappingPayload
        )?.takeIf { it.optJSONObject("item") != null }
        suspend fun discovery(): JSONObject? = callDiscoveryApi(
            "/discovery/item/CONTS",
            payload = discoveryPayload
        )?.takeIf { it.optJSONObject("item") != null }
        return if (unmapped) {
            nonMapping() ?: discovery()
        } else {
            discovery() ?: nonMapping()
        }
    }

    private suspend fun fetchContentDetail(itemId: String): AppItem? {
        val cached = mediaItemCache[itemId]
        val unmapped = cached?.mappingFlag.equals("N", ignoreCase = true) ||
            (cached == null && itemId.substringBefore("|").contains("Crawler", ignoreCase = true))
        val json = callContentDetail(itemId, unmapped) ?: return null
        val item = json.optJSONObject("item") ?: return null
        val detail = item.optJSONObject("item_detail")
        val directors = ArrayList<String>()
        val actors = ArrayList<String>()
        parseObjectList(detail?.optJSONObject("tab_cast")?.opt("items")).forEach { person ->
            val name = cleanText(person, "item_name")
            if (name.isBlank()) return@forEach
            if (cleanText(person, "person_role_type").equals("DIRECTOR", ignoreCase = true)) {
                directors.add(name)
            } else {
                actors.add(name)
            }
        }
        val clips = ArrayList<AppPreview>()
        parseObjectList(detail?.optJSONObject("tab_clip")?.opt("items")).forEachIndexed { index, clip ->
            val img = cleanText(clip, "item_img")
            val clipId = cleanText(clip, "item_id")
            val clipType = cleanText(clip, "@type")
            val url = img.ifBlank { clipId }
            if (url.startsWith("http")) {
                val clipName = cleanText(clip, "item_name").takeIf { it.isNotEmpty() && it != "-" }
                clips.add(
                    AppPreview(
                        previewId = clipName ?: "clip$index",
                        previewUrl = url,
                        isVideo = clipType.equals("CLIP_VIDEO", ignoreCase = true) || isVideoUrl(url)
                    )
                )
            }
        }
        val episodes = ArrayList<MediaEpisode>()
        parseObjectList(detail?.optJSONObject("tab_episode")?.opt("items")).forEach { ep ->
            val number = cleanText(ep, "item_name")
            val realName = cleanText(ep, "conts_epsd_real_name")
            episodes.add(
                MediaEpisode(
                    itemId = cleanText(ep, "item_id"),
                    title = realName.ifBlank { number },
                    episodeNumber = number,
                    description = cleanText(ep, "item_desc"),
                    imageUrl = cleanText(ep, "item_img").ifBlank { cleanText(ep, "item_img_bg") }
                )
            )
        }
        val mediaRecommendations = parseObjectList(detail?.optJSONObject("tab_vod")?.opt("items")).mapNotNull { rec ->
            val recId = cleanText(rec, "item_id")
            if (recId.isBlank()) return@mapNotNull null
            val isRecMovie = cleanText(rec, "conts_type").equals("MV", ignoreCase = true)
            AppItem(
                id = recId,
                name = cleanText(rec, "item_name"),
                type = if (isRecMovie) "MOVIE" else "TVSHOW",
                updateDate = cleanText(rec, "conts_make_year"),
                ageType = (cleanText(rec, "item_rating").toIntOrNull() ?: 0).coerceAtLeast(0),
                gradeLabel = cleanText(rec, "item_rating_disp"),
                providerName = cleanText(rec, "item_provider_name"),
                categoryName = localizedMediaCategoryFallback(isRecMovie),
                description = cleanText(rec, "item_desc"),
                iconUrl = cleanText(rec, "item_img").ifBlank { cleanText(rec, "item_img_bg") },
                mappingFlag = if (recId.startsWith("MasterSet_", ignoreCase = true)) "Y" else "N"
            ).also { mediaItemCache[recId] = it }
        }
        val seasons = parseObjectList(detail?.optJSONObject("season_list")?.opt("items")).map { s ->
            MediaSeason(
                itemId = cleanText(s, "item_id"),
                name = cleanText(s, "item_name"),
                selected = cleanText(s, "@selected").equals("TRUE", ignoreCase = true) ||
                    s.optBoolean("@selected", false),
                seasonNumber = cleanText(s, "conts_season_num"),
                episodeCount = cleanText(s, "conts_episode_cnt"),
                imageUrl = cleanText(s, "item_img")
            )
        }
        val providers = ArrayList<MediaProvider>()
        val execSource = listOfNotNull(
            detail?.optJSONObject("exec_list")?.opt("execs"),
            detail?.optJSONObject("exec_multi_list")?.opt("execs")
        ).firstOrNull { (it is JSONArray && it.length() > 0) || it is JSONObject }
        parseObjectList(execSource).forEach { ex ->
            val appId = cleanText(ex, "exec_app_id")
            val appName = cleanText(ex, "exec_app_name")
            val contentId = cleanText(ex, "exec_id")
            if (appId.isBlank() && appName.isBlank() && contentId.isBlank()) return@forEach
            providers.add(
                MediaProvider(
                    itemId = cleanText(ex, "item_id"),
                    cpTitle = cleanText(ex, "cp_conts_name"),
                    execType = cleanText(ex, "exec_type"),
                    appId = appId,
                    appName = appName,
                    contentId = contentId,
                    quality = cleanText(ex, "add_info_disp"),
                    priceDisplay = cleanText(ex, "price_disp"),
                    iconUrl = cleanText(ex, "img_url_cp"),
                    premiumFlag = cleanText(ex, "premium_app_flag").equals("TRUE", ignoreCase = true)
                )
            )
        }
        val contsType = cleanText(item, "conts_type")
        val isMovie = cached?.type == "MOVIE" || contsType == "MV"
        val genre = cleanText(item, "item_genre_disp")
        val itemTitle = cleanText(item, "item_name")
        val fallbackTitle = cached?.displayTitle?.takeIf { it.isNotBlank() } ?: itemTitle
        val providerName = cleanText(item, "item_provider_name").ifBlank { cached?.providerName.orEmpty() }
        val selectedSeason = seasons.firstOrNull { it.selected } ?: seasons.firstOrNull()
        val detailTitle = if (selectedSeason != null && selectedSeason.name.isNotBlank()) {
            if (providerName.isNotBlank()) "[$providerName]${selectedSeason.name}" else selectedSeason.name
        } else {
            if (providerName.isNotBlank()) "[$providerName]$itemTitle" else itemTitle
        }
        val episodeTitle = if (isMovie) "" else itemTitle
        val fallbackCategory = localizedMediaCategoryFallback(isMovie)
        val app = (cached ?: AppItem(
            id = itemId,
            name = fallbackTitle,
            type = if (isMovie) "MOVIE" else "TVSHOW",
            categoryName = fallbackCategory
        )).copy(
            id = itemId,
            name = fallbackTitle,
            type = if (isMovie) "MOVIE" else "TVSHOW",
            categoryName = cached?.categoryName?.takeIf { it.isNotBlank() } ?: fallbackCategory,
            updateDate = cleanText(item, "conts_make_year").ifBlank { cached?.updateDate.orEmpty() },
            gradeLabel = cleanText(item, "item_rating_disp").ifBlank { cached?.gradeLabel.orEmpty() },
            providerName = providerName,
            mediaDuration = cleanText(item, "conts_duration").ifBlank { cached?.mediaDuration.orEmpty() },
            mediaGenre = genre.ifBlank { cached?.mediaGenre.orEmpty() },
            mediaDetailTitle = detailTitle,
            mediaEpisodeTitle = episodeTitle,
            description = cached?.description?.takeIf { it.isNotBlank() } ?: cleanText(item, "item_desc"),
            iconUrl = cleanText(item, "item_img").ifBlank {
                cleanText(item, "item_img_bg").ifBlank { cached?.iconUrl.orEmpty() }
            },
            directorName = directors.joinToString(", ").ifBlank { cached?.directorName.orEmpty() },
            castNames = actors.take(12).joinToString(", ").ifBlank { cached?.castNames.orEmpty() },
            appPreviewList = clips.ifEmpty { cached?.appPreviewList.orEmpty() },
            mediaEpisodes = episodes,
            mediaSeasons = seasons,
            mediaProviders = providers,
            mediaRecommendations = mediaRecommendations.ifEmpty { cached?.mediaRecommendations.orEmpty() },
            mappingFlag = cached?.mappingFlag?.takeIf { it.isNotBlank() } ?: if (unmapped) "N" else "Y"
        )
        mediaItemCache[itemId] = app
        return app
    }

    suspend fun fetchMediaSeason(seasonItemId: String, base: AppItem?): Result<AppItem> =
        withContext(Dispatchers.IO) {
            runCatching {
                if (base != null) mediaItemCache[seasonItemId] = base.copy(id = seasonItemId)
                fetchContentDetail(seasonItemId)
                    ?: mediaItemCache[seasonItemId]
                    ?: error(context.getString(R.string.msg_failed_load_details))
            }
        }

    private fun mediaCountryKey(): String = configStore.getConfig().country.uppercase()

    private fun parseFilterOptions(raw: JSONArray?): List<MediaFilterOption> {
        if (raw == null) return emptyList()
        val out = ArrayList<MediaFilterOption>()
        for (i in 0 until raw.length()) {
            val o = raw.optJSONObject(i) ?: continue
            val code = cleanText(o, "code")
            if (code.isBlank()) continue
            out.add(
                MediaFilterOption(
                    code = code,
                    name = cleanText(o, "name").ifBlank { code },
                    selected = cleanText(o, "@selected").equals("TRUE", ignoreCase = true)
                )
            )
        }
        return out
    }

    private fun parseMenus(menuList: JSONObject?): List<MediaFilterOption> {
        val arr = menuList?.opt("menus")
        val list = when (arr) {
            is JSONArray -> (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
            is JSONObject -> listOf(arr)
            else -> emptyList()
        }
        val out = ArrayList<MediaFilterOption>()
        for (o in list) {
            val code = cleanText(o, "code")
            if (code.isBlank()) continue
            out.add(
                MediaFilterOption(
                    code = code,
                    name = cleanText(o, "name").ifBlank { code },
                    selected = cleanText(o, "@selected").equals("TRUE", ignoreCase = true)
                )
            )
        }
        return out
    }

    private fun parseGenreFilters(filterList: JSONObject?): List<MediaFilterOption> {
        val arr = filterList?.opt("filters") ?: return emptyList()
        val filters = when (arr) {
            is JSONArray -> (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
            is JSONObject -> listOf(arr)
            else -> emptyList()
        }
        val genre = filters.firstOrNull {
            cleanText(it, "key").equals("FILTER_GENRE", ignoreCase = true)
        } ?: filters.firstOrNull() ?: return emptyList()
        return parseFilterOptions(genre.opt("values") as? JSONArray)
    }

    private suspend fun resolveGenreMenu(kind: MediaBrowseKind): Pair<String, String>? {
        val key = "${mediaCountryKey()}:${kind.apiType}"
        mediaGenreMenuCache[key]?.let { return it }
        if (kind == MediaBrowseKind.MOVIE) {
            val json = callDiscoveryApi(
                "/discovery/category/MV/ME2312",
                payload = mapOf("index" to 1, "max" to 1)
            )
            val menus = parseMenus(json?.optJSONObject("menu_list"))
            val genre = menus.firstOrNull { !it.code.startsWith("CP_", ignoreCase = true) }
            if (genre != null) {
                val spec = "MV" to genre.code
                mediaGenreMenuCache[key] = spec
                return spec
            }
            return null
        }
        // TV Shows endpoint does not expose a genre menu in this backend; reuse LG's movie genre menu values.
        val movieJson = callDiscoveryApi(
            "/discovery/category/MV/ME2312",
            payload = mapOf("index" to 1, "max" to 1)
        )
        val movieMenus = parseMenus(movieJson?.optJSONObject("menu_list"))
        val movieGenre = movieMenus.firstOrNull { !it.code.startsWith("CP_", ignoreCase = true) } ?: return null
        val spec = movieGenre.code
        val result = "MV" to spec
        mediaGenreMenuCache[key] = result
        return result
    }

    private suspend fun loadGenreOptions(kind: MediaBrowseKind): List<MediaFilterOption> {
        val key = "${mediaCountryKey()}:${kind.apiType}"
        mediaGenreCache[key]?.let { return it }
        val spec = resolveGenreMenu(kind) ?: return emptyList()
        val json = callDiscoveryApi(
            "/discovery/category/${spec.first}/${spec.second}",
            payload = mapOf("index" to 1, "max" to 1)
        )
        val genres = parseGenreFilters(json?.optJSONObject("filter_list"))
        if (genres.isNotEmpty()) mediaGenreCache[key] = genres
        return genres
    }

    private fun parseCategoryMediaItem(o: JSONObject, kind: MediaBrowseKind): AppItem? {
        val id = cleanText(o, "item_id")
        if (id.isBlank()) return null
        val isMovie = kind == MediaBrowseKind.MOVIE
        val item = AppItem(
            id = id,
            name = cleanText(o, "item_name"),
            type = if (isMovie) "MOVIE" else "TVSHOW",
            updateDate = cleanText(o, "conts_make_year"),
            ageType = (cleanText(o, "item_rating").toIntOrNull() ?: 0).coerceAtLeast(0),
            gradeLabel = cleanText(o, "item_rating_disp"),
            providerName = cleanText(o, "item_provider_name"),
            categoryName = localizedMediaCategoryFallback(isMovie),
            description = cleanText(o, "item_desc"),
            mediaDuration = cleanText(o, "conts_duration"),
            iconUrl = cleanText(o, "item_img").ifBlank { cleanText(o, "item_img_bg") },
            mappingFlag = if (id.startsWith("MasterSet_", ignoreCase = true)) "Y" else "N"
        )
        mediaItemCache[id] = item
        return item
    }

    private suspend fun fetchCategoryPage(
        kind: MediaBrowseKind,
        code: String,
        genreCode: String?
    ): MediaCategoryPage {
        val payload = LinkedHashMap<String, Any>()
        payload["index"] = 1
        payload["max"] = 100
        if (!genreCode.isNullOrBlank()) payload["FILTER_GENRE"] = genreCode
        val json = callDiscoveryApi(
            "/discovery/category/${kind.apiType}/$code",
            payload = payload
        ) ?: error(context.getString(R.string.msg_failed_load_store))
        val menus = parseMenus(json.optJSONObject("menu_list"))
        menus.firstOrNull { !it.code.startsWith("CP_", ignoreCase = true) }?.let { genreMenu ->
            mediaGenreMenuCache["${mediaCountryKey()}:${kind.apiType}"] = kind.apiType to genreMenu.code
        }
        val providerFilters = menus.filter { it.code.startsWith("CP_", ignoreCase = true) }
        val selectedMenu = providerFilters.firstOrNull { it.selected }?.code
        val inlineGenres = parseGenreFilters(json.optJSONObject("filter_list"))
        if (inlineGenres.isNotEmpty()) {
            mediaGenreCache["${mediaCountryKey()}:${kind.apiType}"] = inlineGenres
        }
        val rawItems = parseObjectList(json.optJSONObject("item_list")?.opt("items"))
        val items = ArrayList<AppItem>()
        var hasTopPicks = false
        var topPicksTitle: String? = null
        rawItems.forEach { raw ->
            if (cleanText(raw, "@type").equals("SPLIT", ignoreCase = true)) {
                if (!hasTopPicks) {
                    hasTopPicks = true
                    topPicksTitle = cleanText(raw, "item_name").takeIf { it.isNotBlank() }
                }
            } else {
                parseCategoryMediaItem(raw, kind)?.let { items.add(it) }
            }
        }
        return MediaCategoryPage(
            items = items,
            filters = providerFilters,
            genres = inlineGenres,
            selectedMenuCode = selectedMenu,
            hasTopPicks = hasTopPicks,
            topPicksTitle = topPicksTitle
        )
    }

    private suspend fun filterTvItemsByGenre(items: List<AppItem>, genreName: String): List<AppItem> {
        val target = normalizeName(genreName)
        if (target.isBlank()) return items
        val result = ArrayList<AppItem>()
        items.chunked(8).forEach { chunk ->
            val details = coroutineScope {
                chunk.map { item ->
                    async {
                        val cached = mediaItemCache[item.id]
                        if (cached != null && cached.mediaGenre.isNotBlank()) {
                            cached
                        } else {
                            runCatching { fetchContentDetail(item.id) }.getOrNull() ?: cached
                        }
                    }
                }.awaitAll()
            }
            details.forEach { detail ->
                if (detail == null) return@forEach
                val tokens = detail.mediaGenre.orEmpty()
                    .split(',', '/', '|')
                    .map { normalizeName(it) }
                    .filter { it.isNotBlank() }
                val matches = tokens.any { it == target || it.contains(target) || target.contains(it) }
                if (matches) result.add(detail)
            }
        }
        return result
    }

    suspend fun fetchMediaCategory(
        kind: MediaBrowseKind,
        menuCode: String? = null,
        genreCode: String? = null
    ): Result<MediaCategoryPage> = withContext(Dispatchers.IO) {
        runCatching {
            val options = loadGenreOptions(kind)
            val defaultCode = if (kind == MediaBrowseKind.MOVIE) "ME2312" else "ME2212"
            val page: MediaCategoryPage
            if (kind == MediaBrowseKind.TVSHOW && !genreCode.isNullOrBlank()) {
                val base = fetchCategoryPage(kind, menuCode ?: defaultCode, null)
                val genreName = options.firstOrNull { it.code == genreCode }?.name ?: genreCode
                val filtered = filterTvItemsByGenre(base.items, genreName)
                page = base.copy(
                    items = filtered,
                    genres = options,
                    hasTopPicks = false,
                    topPicksTitle = null
                )
            } else if (!genreCode.isNullOrBlank()) {
                val spec = mediaGenreMenuCache["${mediaCountryKey()}:${kind.apiType}"]
                    ?: resolveGenreMenu(kind)
                    ?: error(context.getString(R.string.msg_failed_load_store))
                val fetched = fetchCategoryPage(kind, spec.second, genreCode)
                page = fetched.copy(
                    genres = fetched.genres.ifEmpty { options },
                    hasTopPicks = false,
                    topPicksTitle = null
                )
            } else {
                val code = menuCode?.takeIf { it.isNotBlank() } ?: defaultCode
                val fetched = fetchCategoryPage(kind, code, null)
                page = fetched.copy(genres = fetched.genres.ifEmpty { options })
            }
            page.copy(genres = page.genres.ifEmpty { options })
        }
    }

    suspend fun fetchRecommendations(appId: String): Result<List<AppRecommendationCategory>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val resp = api().getRecommendedApps(appId)
                resp.recommendedApp?.categories.orEmpty()
                    .map { cat ->
                        AppRecommendationCategory(
                            id = cat.id,
                            name = cat.name,
                            apps = cat.apps.map { rec ->
                                AppItem(
                                    id = rec.id,
                                    name = rec.name,
                                    type = if (rec.premiumFlag) "PREMIUM" else rec.type.ifBlank { "S" },
                                    price = rec.price,
                                    displayPrice = rec.displayPrice,
                                    evaluationAverage = rec.evaluationAverage,
                                    evaluationCount = rec.evaluationCount ?: 0,
                                    ageType = rec.ageType?.toIntOrNull()?.coerceAtLeast(0) ?: 0,
                                    categoryId = rec.categoryId,
                                    categoryName = rec.categoryName,
                                    iconUrl = rec.iconUrl,
                                    sellerId = rec.sellerId.orEmpty(),
                                    sellerName = rec.sellerName.orEmpty(),
                                    premiumFlag = rec.premiumFlag
                                )
                            }
                        )
                    }
                    .filter { it.apps.isNotEmpty() }
            }
        }

    suspend fun rateApp(appId: String, point: Int): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val resp = api().submitAppRating(appId, point)
            if (resp.serverResult.equals("Y", ignoreCase = true)) {
                Unit
            } else {
                error(resp.error?.message ?: context.getString(R.string.msg_failed_load_details))
            }
        }
    }

    private suspend fun availableAppIds(): Set<String> {
        val ids = LinkedHashSet<String>()
        val snap = cachedSnapshot
        snap?.apps?.forEach { app ->
            if (app.id.isNotBlank() && !app.id.contains("|")) ids.add(app.id)
        }
        snap?.premiumApps?.forEach { app ->
            if (app.id.isNotBlank() && !app.id.contains("|")) ids.add(app.id)
        }
        if (ids.isEmpty()) {
            runCatching { fetchSdpStoreApps() }.getOrDefault(emptyList()).forEach { app ->
                if (app.id.isNotBlank()) ids.add(app.id)
            }
        }
        return ids
    }

    private suspend fun fetchPremiumSearchApps(): List<AppItem> = coroutineScope {
        val queries = listOf("a", "e", "i", "o", "u", "t", "y", "n")
        queries.map { q ->
            async {
                runCatching {
                    callSadfSearch(
                        SearchRetrievalRequest(
                            query = q,
                            maxResults = "20",
                            domain = listOf("premium")
                        )
                    )?.response?.results.orEmpty()
                        .filter { it.code == "premium" }
                        .flatMap { it.docs }
                }.getOrDefault(emptyList())
            }
        }.awaitAll()
            .flatten()
            .filter { it.resolvedId.isNotBlank() }
            .distinctBy { it.resolvedId }
            .map { doc -> docToAppItem(doc, "premium") }
            .distinctBy { it.id }
    }

    suspend fun fetchSellerApps(sellerId: String, sellerName: String): Result<List<AppItem>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val target = normalizeName(sellerName)
                if (target.isBlank()) return@runCatching emptyList()
                val queries = LinkedHashSet<String>()
                val trimmed = sellerName.trim()
                queries.add(trimmed)
                val words = trimmed.split(" ").map { it.trim() }.filter { it.length >= 2 }
                if (words.size > 1) {
                    queries.add(words.first())
                    queries.add(words.joinToString(" "))
                }
                val docs = coroutineScope {
                    queries.take(4).map { q ->
                        async {
                            runCatching {
                                callSadfSearch(
                                    SearchRetrievalRequest(
                                        query = q,
                                        maxResults = "50",
                                        domain = listOf("app", "premium")
                                    )
                                )?.response?.results.orEmpty()
                                    .filter { it.code == "app" || it.code == "premium" }
                                    .flatMap { it.docs }
                            }.getOrDefault(emptyList())
                        }
                    }.awaitAll()
                }.flatten()
                    .filter { it.resolvedId.isNotBlank() }
                    .distinctBy { it.resolvedId }
                val availableIds = availableAppIds()
                val result = ArrayList<AppItem>()
                val seenIds = HashSet<String>()
                for (doc in docs) {
                    val pkg = doc.appId?.trim().orEmpty()
                    if (pkg.isBlank()) continue
                    val director = normalizeName(doc.director.orEmpty())
                    val matchesSeller = director.isNotBlank() && (
                        director == target ||
                            director.startsWith(target) ||
                            (target.startsWith(director) && director.length >= 4)
                        )
                    if (!matchesSeller) continue
                    if (availableIds.isNotEmpty() && pkg !in availableIds) continue
                    if (!seenIds.add(pkg)) continue
                    result.add(docToAppItem(doc, doc.code?.takeIf { it.isNotBlank() } ?: "app"))
                }
                result
            }
        }

    suspend fun loadCatalogSnapshot(forceRefresh: Boolean = false): Result<StoreCatalogSnapshot> =
        withContext(Dispatchers.IO) {
            runCatching {
                if (!configStore.hasDeviceConfig()) {
                    error(context.getString(R.string.msg_no_device_config))
                }
                if (!forceRefresh) {
                    cachedSnapshot?.let { return@runCatching it }
                }
                if (configStore.getConfig().xAuthentication.isBlank()) {
                    forceRefreshSession()
                }
                val forceMedia = configStore.isForceEnableMedia()

                coroutineScope {
                    val mainDeferred = async {
                        runCatching { fetchContentStoreMain() }.getOrNull()
                    }
                    val sdpAppsDeferred = async {
                        runCatching { fetchSdpStoreApps() }.getOrDefault(emptyList())
                    }
                    val searchPremiumDeferred = async {
                        runCatching { fetchPremiumSearchApps() }.getOrDefault(emptyList())
                    }
                    val appStoreMetaDeferred = async {
                        runCatching { fetchAppstoreCategories() }
                            .getOrDefault(emptyList<AppstoreCategory>() to emptyList())
                    }
                    val commonLangDeferred = async {
                        runCatching { fetchCommonLang() }.getOrDefault(emptyMap())
                    }

                    val main = mainDeferred.await()
                    val sdpStoreApps = sdpAppsDeferred.await()
                    val searchPremium = searchPremiumDeferred.await()
                    val (appCategories, appRankTypes) = appStoreMetaDeferred.await()
                    val commonLang = commonLangDeferred.await()
                    cachedCommonLang = commonLang
                    fun commonLabel(key: String, fallback: String): String =
                        commonLang[key]?.takeIf { it.isNotBlank() } ?: fallback

                    var apps = sdpStoreApps.distinctBy { it.id }
                    val premium = (main?.premiumApps.orEmpty() + searchPremium)
                        .distinctBy { normalizeName(it.name).ifBlank { it.id } }

                    val snapshot: StoreCatalogSnapshot
                    if (main != null) {
                        val extraTvShows = if (forceMedia && main.tvShows.isEmpty()) {
                            runCatching { fetchMediaDomain("tvshow", includeUnmapped = true) }.getOrDefault(emptyList())
                        } else emptyList()
                        val extraMovies = if (forceMedia && main.movies.isEmpty()) {
                            runCatching { fetchMediaDomain("movie", includeUnmapped = true) }.getOrDefault(emptyList())
                        } else emptyList()
                        val tvShows = (main.tvShows + extraTvShows).distinctBy { it.id }
                        val movies = (main.movies + extraMovies).distinctBy { it.id }
                        val mediaHiddenByApi = !main.menuServices.contains("tvshows") ||
                            !main.menuServices.contains("movies")
                        val menuServices = LinkedHashSet(main.menuServices)
                        val shelves = main.shelves.toMutableList()
                        if (tvShows.isNotEmpty()) {
                            menuServices.add("tvshows")
                            if (shelves.none { it.serviceCode == "tvshows" }) {
                                shelves.add(
                                    0,
                                    StoreShelf(
                                        commonLabel("tvShow_title", context.getString(R.string.section_tv_shows)),
                                        "tvshows",
                                        tvShows.take(20)
                                    )
                                )
                            }
                        }
                        if (movies.isNotEmpty()) {
                            menuServices.add("movies")
                            if (shelves.none { it.serviceCode == "movies" }) {
                                val insertAt = if (shelves.isNotEmpty() && shelves[0].serviceCode == "tvshows") 1 else 0
                                shelves.add(
                                    insertAt,
                                    StoreShelf(
                                        commonLabel("movie_title", context.getString(R.string.section_movies)),
                                        "movies",
                                        movies.take(20)
                                    )
                                )
                            }
                        }
                        val allApps = apps.ifEmpty { main.homeApps }.distinctBy { it.id }
                        val featured = main.featured
                            .ifEmpty {
                                buildList {
                                    addAll(tvShows.take(2))
                                    addAll(movies.take(2))
                                    addAll(premium.take(2))
                                    addAll(allApps.sortedByDescending { it.evaluationAverage }.take(4))
                                }.distinctBy { it.id }
                            }
                        snapshot = StoreCatalogSnapshot(
                            apps = allApps,
                            premiumApps = premium,
                            featuredApps = featured.take(8),
                            shelves = shelves,
                            menuServices = menuServices,
                            tvShows = tvShows,
                            movies = movies,
                            mediaHiddenByApi = mediaHiddenByApi,
                            menuTitles = main.menuTitles,
                            appCategories = appCategories,
                            appRankTypes = appRankTypes,
                            commonLang = commonLang
                        )
                    } else {
                        val tvShows = runCatching {
                            fetchMediaDomain("tvshow", includeUnmapped = forceMedia)
                        }.getOrDefault(emptyList())
                        val movies = runCatching {
                            fetchMediaDomain("movie", includeUnmapped = forceMedia)
                        }.getOrDefault(emptyList())
                        if (apps.isEmpty()) {
                            val searchGroups = listOf("a", "e", "o").map { q ->
                                callSadfSearch(
                                    SearchRetrievalRequest(
                                        query = q,
                                        maxResults = "30",
                                        domain = listOf("app", "premium")
                                    )
                                )?.response?.results.orEmpty()
                            }.flatten()
                            apps = searchGroups
                                .filter { it.code == "app" || it.code == "premium" }
                                .flatMap { group ->
                                    group.docs.mapNotNull { doc ->
                                        val id = doc.resolvedId
                                        if (id.isBlank() || id.contains("|")) null
                                        else docToAppItem(doc, group.code)
                                    }
                                }
                                .distinctBy { it.id }
                        }
                        val menuServices = LinkedHashSet<String>()
                        val shelves = ArrayList<StoreShelf>()
                        if (tvShows.isNotEmpty()) {
                            menuServices.add("tvshows")
                            shelves.add(
                                StoreShelf(
                                    commonLabel("tvShow_title", context.getString(R.string.section_tv_shows)),
                                    "tvshows",
                                    tvShows
                                )
                            )
                        }
                        if (movies.isNotEmpty()) {
                            menuServices.add("movies")
                            shelves.add(
                                StoreShelf(
                                    commonLabel("movie_title", context.getString(R.string.section_movies)),
                                    "movies",
                                    movies
                                )
                            )
                        }
                        if (premium.isNotEmpty()) {
                            menuServices.add("premium")
                            shelves.add(
                                StoreShelf(
                                    commonLabel("premium", context.getString(R.string.section_premium)),
                                    "premium",
                                    premium.take(20)
                                )
                            )
                        }
                        if (apps.isNotEmpty()) {
                            menuServices.add("appsngames")
                            shelves.add(
                                StoreShelf(
                                    commonLabel("search_section04", context.getString(R.string.nav_apps_games)),
                                    "appsngames",
                                    apps.sortedByDescending { it.evaluationAverage }.take(20)
                                )
                            )
                        }
                        val featured = buildList {
                            addAll(tvShows.take(2))
                            addAll(movies.take(2))
                            addAll(premium.take(2))
                            addAll(apps.sortedByDescending { it.evaluationAverage }.take(4))
                        }.distinctBy { it.id }.take(8)
                        snapshot = StoreCatalogSnapshot(
                            apps = apps,
                            premiumApps = premium,
                            featuredApps = featured,
                            shelves = shelves,
                            menuServices = menuServices,
                            tvShows = tvShows,
                            movies = movies,
                            mediaHiddenByApi = !menuServices.contains("tvshows") ||
                                !menuServices.contains("movies"),
                            appCategories = appCategories,
                            appRankTypes = appRankTypes,
                            commonLang = commonLang
                        )
                    }
                    cachedSnapshot = snapshot
                    snapshot
                }
            }
        }

    private suspend fun fetchMediaDomain(domain: String, includeUnmapped: Boolean = false): List<AppItem> {
        val docs = listOf("a", "e", "i", "o", "the").flatMap { q ->
            runCatching {
                callSadfSearch(
                    SearchRetrievalRequest(
                        query = q,
                        maxResults = "50",
                        domain = listOf(domain)
                    )
                )?.response?.results
                    ?.filter { it.code == domain }
                    ?.flatMap { it.docs }
                    ?.filter { includeUnmapped || it.mappingFlag == "Y" }
                    .orEmpty()
            }.getOrDefault(emptyList())
        }.filter { it.resolvedId.isNotBlank() }.distinctBy { it.resolvedId }

        return docs.map { doc -> docToAppItem(doc, domain) }
    }

    private suspend fun fetchSdpStoreApps(): List<AppItem> =
        fetchAppstoreAppListInternal("000100", 5)

    suspend fun fetchAppstoreAppList(categoryId: String, rankType: Int): Result<List<AppItem>> =
        withContext(Dispatchers.IO) {
            runCatching { fetchAppstoreAppListInternal(categoryId, rankType) }
        }

    private suspend fun fetchAppstoreAppListInternal(
        categoryId: String,
        rankType: Int
    ): List<AppItem> {
        val cacheKey = "${categoryId.trim()}:$rankType"
        appListCache[cacheKey]?.let { return it }
        val service = api()
        val first = service.getAppstoreApps(
            categoryId = categoryId,
            rankType = rankType,
            startIdx = 1,
            itemCount = 48
        )
        val firstRank = first.rankType ?: return emptyList()
        val total = firstRank.totalAppCount
        val result = LinkedHashMap<String, AppItem>()
        firstRank.appList.forEach { app ->
            if (app.id.isNotBlank() && !result.containsKey(app.id)) result[app.id] = app
        }
        val pageStarts = ArrayList<Int>()
        var nextIndex = 1 + firstRank.appList.size
        while (nextIndex <= total && firstRank.appList.isNotEmpty()) {
            pageStarts.add(nextIndex)
            nextIndex += 48
        }
        if (pageStarts.isNotEmpty()) {
            val pages = coroutineScope {
                pageStarts.map { startIdx ->
                    async {
                        runCatching {
                            service.getAppstoreApps(
                                categoryId = categoryId,
                                rankType = rankType,
                                startIdx = startIdx,
                                itemCount = 48
                            ).rankType?.appList.orEmpty()
                        }.getOrDefault(emptyList())
                    }
                }.awaitAll()
            }
            pages.forEach { pageApps ->
                pageApps.forEach { app ->
                    if (app.id.isNotBlank() && !result.containsKey(app.id)) result[app.id] = app
                }
            }
        }
        val list = result.values.toList()
        appListCache[cacheKey] = list
        return list
    }

    private suspend fun fetchAppstoreCategories(): Pair<List<AppstoreCategory>, List<AppstoreCategory>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val meta = api().getAppstoreCategories().appstoreApps
                meta?.categoryList.orEmpty() to meta?.rankTypeList.orEmpty()
            }.getOrDefault(emptyList<AppstoreCategory>() to emptyList())
        }

    private fun commonLangLabel(key: String, fallback: String): String =
        cachedCommonLang[key]?.takeIf { it.isNotBlank() } ?: fallback

    private fun isGenericMediaCategory(value: String): Boolean {
        val v = value.trim().lowercase()
        return v.isBlank() || v == "movie" || v == "movies" || v == "tvshow" || v == "tvshows" ||
            v == "tv show" || v == "tv shows"
    }

    private fun localizedMediaCategoryFallback(isMovie: Boolean): String =
        if (isMovie) commonLangLabel("movie_title", context.getString(R.string.nav_movies))
        else commonLangLabel("tvShow_title", context.getString(R.string.nav_tv_shows))

    private suspend fun fetchCommonLang(): Map<String, String> = withContext(Dispatchers.IO) {
        val cfg = configStore.getConfig()
        val languageTag = cfg.headers.entries
            .firstOrNull { it.key.equals("X-Device-Language", ignoreCase = true) }
            ?.value
            ?.takeIf { it.isNotBlank() }
            ?: cfg.headers.entries
                .firstOrNull { it.key.equals("X-Device-Locale", ignoreCase = true) }
                ?.value
                ?.takeIf { it.isNotBlank() }
            ?: "en-GB"
        val languageParam = languageTag.replace('-', '_')
        val url = "https://${cfg.country.lowercase()}.lgrecommends.lgappstv.com/" +
            "discovery_2015/commonLang.jsp?language=$languageParam"
        runCatching {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "Mozilla/5.0")
                .get()
                .build()
            downloadClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyMap()
                parseCommonLang(resp.body?.string().orEmpty())
            }
        }.getOrDefault(emptyMap())
    }

    private fun parseCommonLang(text: String): Map<String, String> {
        if (text.isBlank()) return emptyMap()
        val regex = Regex("""msgLang\.([A-Za-z0-9_]+)\s*=\s*'((?:[^'\\]|\\.)*)';""")
        val result = HashMap<String, String>()
        regex.findAll(text).forEach { match ->
            val key = match.groupValues[1]
            val value = unescapeJsString(match.groupValues[2])
            if (value.isNotBlank()) result[key] = value
        }
        return result
    }

    private fun unescapeJsString(raw: String): String = buildString(raw.length) {
        var i = 0
        while (i < raw.length) {
            val c = raw[i]
            if (c == '\\' && i + 1 < raw.length) {
                val n = raw[i + 1]
                when (n) {
                    'n' -> append('\n')
                    'r' -> append('\r')
                    't' -> append('\t')
                    '\'' -> append('\'')
                    '"' -> append('"')
                    '\\' -> append('\\')
                    '/' -> append('/')
                    'u' -> {
                        val code = if (i + 5 < raw.length) raw.substring(i + 2, i + 6).toIntOrNull(16) else null
                        if (code != null) {
                            append(code.toChar())
                            i += 6
                            continue
                        }
                        append(n)
                    }
                    else -> append(n)
                }
                i += 2
            } else {
                append(c)
                i++
            }
        }
    }

    private fun cleanText(o: JSONObject, key: String): String {
        val value = o.opt(key) ?: return ""
        if (value == JSONObject.NULL) return ""
        return value.toString().trim().takeUnless { it.equals("null", ignoreCase = true) }.orEmpty()
    }

    private fun normalizeName(value: String): String =
        value.lowercase().filter { it.isLetterOrDigit() }

    private fun isVideoUrl(url: String): Boolean {
        val path = url.substringBefore('?').lowercase()
        return path.endsWith(".mp4") || path.endsWith(".m3u8") ||
            path.endsWith(".mov") || path.endsWith(".webm") || path.endsWith(".mkv")
    }

    private fun docToAppItem(doc: SearchDocItem, groupCode: String): AppItem {
        val isMedia = groupCode == "movie" || groupCode == "tvshow"
        val item = AppItem(
            id = doc.resolvedId,
            name = doc.resolvedName,
            type = when (groupCode) {
                "movie" -> "MOVIE"
                "tvshow" -> "TVSHOW"
                "premium" -> "PREMIUM"
                else -> "S"
            },
            updateDate = doc.makeYear.orEmpty(),
            ageType = (doc.age?.toIntOrNull() ?: doc.ageType).coerceAtLeast(0),
            categoryId = doc.categoryId.orEmpty(),
            categoryName = if (isMedia) {
                val raw = doc.genre?.takeIf { it.isNotBlank() }
                    ?: doc.categoryName?.takeIf { it.isNotBlank() }
                if (raw == null || isGenericMediaCategory(raw)) {
                    localizedMediaCategoryFallback(groupCode == "movie")
                } else raw
            } else {
                doc.resolvedCategory
            },
            sellerName = doc.director.orEmpty(),
            gradeLabel = doc.grade.orEmpty(),
            providerName = doc.providerName.orEmpty(),
            directorName = doc.director.orEmpty(),
            castNames = doc.cast.orEmpty().replace("-_-", ", "),
            hdFlag = doc.hdFlag.orEmpty(),
            threeDFlag = doc.threeDFlag.orEmpty(),
            movieType = doc.movieType.orEmpty(),
            mediaGenre = doc.genre.orEmpty(),
            mappingFlag = doc.mappingFlag.orEmpty(),
            description = doc.description.orEmpty(),
            iconUrl = doc.resolvedIcon,
            price = if (doc.freeFlag == "Y") 0.0 else 1.0,
            displayPrice = doc.resolvedPrice
        )
        if (isMedia) {
            mediaItemCache[item.id] = item
        }
        return item
    }

    private suspend fun fetchKeywordList(apiPath: String, payload: Any, limit: Int): List<String> {
        val json = callDiscoveryApi(apiPath, payload = payload) ?: return emptyList()
        val results = json.optJSONObject("response")?.optJSONArray("results") ?: return emptyList()
        val out = ArrayList<String>()
        for (i in 0 until results.length()) {
            val keyword = results.optJSONObject(i)?.optString("keyword").orEmpty().trim()
            if (keyword.isNotBlank() && out.none { it.equals(keyword, ignoreCase = true) }) {
                out.add(keyword)
                if (out.size >= limit) break
            }
        }
        return out
    }

    suspend fun fetchPopularKeywords(): Result<List<String>> = withContext(Dispatchers.IO) {
        runCatching {
            fetchKeywordList(
                "/rest/sdp/v6.0/search/popular_keyword",
                PopularKeywordRequest(maxResults = "5"),
                limit = 5
            )
        }
    }

    suspend fun fetchAutoKeywords(query: String): Result<List<String>> = withContext(Dispatchers.IO) {
        runCatching {
            val q = query.trim()
            if (q.isBlank()) return@runCatching emptyList()
            fetchKeywordList(
                "/rest/sdp/v6.0/search/auto_keyword",
                AutoKeywordRequest(query = q),
                limit = 8
            )
        }
    }

    suspend fun searchApps(query: String): Result<List<SearchDocItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val q = query.trim()
            if (configStore.getConfig().xAuthentication.isBlank()) {
                forceRefreshSession()
            }
            val rawMatches = runCatching {
                val resp = callSadfSearch(SearchRetrievalRequest(query = q, maxResults = "30"))
                resp?.response?.results
                    ?.filter { group ->
                        group.code in setOf("app", "premium", "movie", "tvshow")
                    }
                    ?.flatMap { group ->
                        group.docs.map { doc ->
                            if (doc.code.isNullOrBlank()) doc.copy(code = group.code) else doc
                        }
                    }
                    ?.filter { it.resolvedId.isNotBlank() }
                    .orEmpty()
            }.getOrDefault(emptyList())
            val availableIds = availableAppIds()
            val sadfMatches = if (availableIds.isEmpty()) {
                rawMatches
            } else {
                rawMatches.filter { doc ->
                    val code = doc.code.orEmpty()
                    if (code == "movie" || code == "tvshow") true
                    else doc.resolvedId in availableIds
                }
            }

            sadfMatches.forEach { doc ->
                val docCode = doc.code.orEmpty()
                if (docCode == "movie" || docCode == "tvshow") {
                    docToAppItem(doc, docCode)
                }
            }

            val directMatch = if (sadfMatches.none { it.resolvedId.equals(q, ignoreCase = true) }) {
                val app = runCatching { api().getAppDetail(q).app }.getOrNull()
                    ?: runCatching {
                        val base = api().getAppBaseInfo(q)
                        base.app ?: base.appBaseInfo
                    }.getOrNull()
                app?.let {
                    SearchDocItem(
                        id = it.id,
                        appId = it.id,
                        name = it.displayTitle,
                        iconUrl = it.iconUrl,
                        categoryName = it.categoryName,
                        displayPrice = it.displayPrice,
                        code = "app",
                        ageType = it.ageType
                    )
                }
            } else {
                null
            }

            buildList {
                if (directMatch != null) add(directMatch)
                addAll(sadfMatches)
            }.distinctBy { it.resolvedId }
        }
    }

    suspend fun fetchAppDetail(appId: String): Result<AppItem> = withContext(Dispatchers.IO) {
        runCatching {
            if (mediaItemCache.containsKey(appId) || appId.contains("|")) {
                fetchContentDetail(appId)?.let { return@runCatching it }
                mediaItemCache[appId]?.let { return@runCatching it }
            }
            val detail = runCatching { api().getAppDetail(appId) }.getOrNull()
            detail?.app?.let { return@runCatching withWebsiteAppId(it) }

            val base = runCatching { api().getAppBaseInfo(appId) }.getOrNull()
            (base?.app ?: base?.appBaseInfo)?.let { return@runCatching withWebsiteAppId(it) }

            val installMeta = api().getAppInstallMetadata(appId).resolveAppFile()
                ?: error(context.getString(R.string.msg_app_not_found, appId))
            AppItem(
                id = appId,
                name = appId,
                appFileList = listOf(installMeta)
            )
        }
    }

    private fun withWebsiteAppId(app: AppItem): AppItem {
        if (app.type == "MOVIE" || app.type == "TVSHOW" || app.id.isBlank() || app.id.contains("|")) {
            return app
        }
        val cfg = configStore.getConfig()
        val cacheKey = "${cfg.country.uppercase()}:${app.id}"
        val cached = webAppIdCache[cacheKey]
        if (cached != null) {
            return if (cached.isNotBlank()) app.copy(webAppId = cached) else app
        }
        val numericId = runCatching { fetchWebsiteAppId(cfg, app) }.getOrDefault("")
        webAppIdCache[cacheKey] = numericId
        return if (numericId.isNotBlank()) app.copy(webAppId = numericId) else app
    }

    private fun fetchWebsiteAppId(cfg: com.webos.app.discovery.data.model.DeviceSessionConfig, app: AppItem): String {
        val title = app.displayTitle.trim()
        if (title.isBlank()) return ""
        val country = cfg.country.uppercase()
        val host = websiteHost(country)
        val salesModel = cfg.headers.entries
            .firstOrNull { it.key.equals("X-Device-Sales-Model", ignoreCase = true) }
            ?.value
            ?.trim()
            .orEmpty()
        val normalizedQuery = title.lowercase()
            .replace(Regex("[^\\p{L}\\p{N} ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (normalizedQuery.isBlank()) return ""

        fun search(query: String, modelName: String): List<JSONObject> {
            val body = FormBody.Builder()
                .add("modelName", modelName)
                .add("cntryCode", country)
                .add("searchCntryCode", country)
                .add("searchContents", query)
                .add("orderType", "0")
                .add("curPage", "1")
                .add("catCode1", "")
                .build()
            val req = Request.Builder()
                .url("https://$host/api/tvapp/retrieveSearchAppList.ajax")
                .header("User-Agent", "Mozilla/5.0")
                .header("Accept", "application/json")
                .header("Referer", "https://$host/main")
                .post(body)
                .build()
            return runCatching {
                websiteClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use emptyList()
                    val json = JSONObject(resp.body?.string().orEmpty())
                    val list = json.optJSONArray("searchAppList") ?: return@use emptyList()
                    (0 until list.length()).mapNotNull { list.optJSONObject(it) }
                }
            }.getOrDefault(emptyList())
        }

        val queries = listOf(normalizedQuery, normalizedQuery.substringBefore(' '))
            .filter { it.isNotBlank() }
            .distinct()
        for (query in queries) {
            if (salesModel.isNotBlank()) {
                chooseWebsiteApp(app, search(query, salesModel))?.let { match ->
                    val id = match.optInt("appId", 0)
                    if (id > 0) return id.toString()
                }
            }
            chooseWebsiteApp(app, search(query, ""))?.let { match ->
                val id = match.optInt("appId", 0)
                if (id > 0) return id.toString()
            }
        }
        return ""
    }

    private fun chooseWebsiteApp(app: AppItem, candidates: List<JSONObject>): JSONObject? {
        if (candidates.isEmpty()) return null
        val targetName = normalizeName(app.displayTitle)
        val targetSeller = normalizeName(app.sellerName)
        if (targetName.isBlank()) return null
        fun cName(o: JSONObject): String = normalizeName(o.optString("appName"))
        fun cSeller(o: JSONObject): String = normalizeName(o.optString("sellrUsrName"))
        val byName = candidates.filter { c ->
            val n = cName(c)
            n.isNotBlank() && (n == targetName || n.contains(targetName) || targetName.contains(n))
        }
        return byName.firstOrNull { targetSeller.isNotBlank() && cSeller(it) == targetSeller }
            ?: byName.singleOrNull()
    }

    private fun websiteHost(country: String): String = when (country.uppercase()) {
        "C01" -> "www.lgappstv.com"
        "UK" -> "gb.lgappstv.com"
        else -> "${country.lowercase()}.lgappstv.com"
    }

    suspend fun fetchInstallMetadata(appId: String): Result<AppFileInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val resp = api().getAppInstallMetadata(appId)
            if (resp.error != null) {
                error(resp.error.message ?: context.getString(R.string.msg_app_error, resp.error.code.orEmpty()))
            }
            resp.resolveAppFile() ?: error(context.getString(R.string.msg_fileurl_missing))
        }
    }

    fun downloadIpk(appId: String): Flow<DownloadState> = flow {
        emit(DownloadState.FetchingMetadata(appId))
        val metadata = fetchInstallMetadata(appId).getOrElse { err ->
            emit(DownloadState.Error(appId, err.message ?: context.getString(R.string.msg_failed_fetch_metadata)))
            return@flow
        }
        val fileUrl = metadata.fileUrl
        if (fileUrl.isNullOrBlank()) {
            emit(DownloadState.Error(appId, context.getString(R.string.msg_empty_file_url)))
            return@flow
        }

        val workDir = File(context.cacheDir, "ipk_work").apply { if (!exists()) mkdirs() }
        val outFile = File(workDir, "$appId.ipk")
        if (outFile.exists()) outFile.delete()
        val decryptedTmp = File(workDir, "$appId.plain.tmp")
        if (decryptedTmp.exists()) decryptedTmp.delete()

        var downloaded = 0L
        try {
            val req = Request.Builder()
                .url(fileUrl)
                .header("User-Agent", "Mozila/4.0")
                .get()
                .build()

            downloadClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    emit(DownloadState.Error(appId, context.getString(R.string.msg_cdn_failed, resp.code)))
                    return@flow
                }
                val body = resp.body ?: run {
                    emit(DownloadState.Error(appId, context.getString(R.string.msg_empty_download_body)))
                    return@flow
                }
                val expectedSize = metadata.packFileSize.takeIf { it > 0L }
                    ?: body.contentLength().coerceAtLeast(0L)

                emit(DownloadState.Downloading(appId, 0L, expectedSize))

                body.byteStream().use { input ->
                    FileOutputStream(outFile).use { output ->
                        val buffer = ByteArray(65_536)
                        var lastEmitTime = 0L
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            val now = System.currentTimeMillis()
                            if (now - lastEmitTime >= 100L) {
                                lastEmitTime = now
                                emit(DownloadState.Downloading(appId, downloaded, expectedSize))
                            }
                        }
                        output.flush()
                    }
                }
            }

            emit(DownloadState.Decrypting(appId))
            val outcome = try {
                decryptIpkWithRo(outFile, decryptedTmp)
            } catch (e: Exception) {
                DrmManager.IpkDecryptOutcome.Failed(e.message ?: e.javaClass.simpleName)
            }

            val finalSource = when (outcome) {
                is DrmManager.IpkDecryptOutcome.NotEncrypted -> outFile
                is DrmManager.IpkDecryptOutcome.Decrypted -> outcome.output
                is DrmManager.IpkDecryptOutcome.MissingCeks -> {
                    emit(DownloadState.Error(appId, context.getString(R.string.msg_missing_cek)))
                    return@flow
                }
                is DrmManager.IpkDecryptOutcome.Failed -> {
                    emit(
                        DownloadState.Error(
                            appId,
                            context.getString(R.string.msg_decryption_failed, outcome.message.orEmpty())
                        )
                    )
                    return@flow
                }
            }

            val control = drmManager.readIpkControlInfo(finalSource)
            val finalName = buildFinalIpkName(appId, control)
            val publicPath = try {
                publishToPublicDownloads(finalSource, finalName)
            } catch (e: Exception) {
                emit(DownloadState.Error(appId, context.getString(R.string.msg_save_failed, e.message.orEmpty())))
                return@flow
            }
            emit(DownloadState.Completed(appId, publicPath, downloaded))
        } finally {
            runCatching { if (outFile.exists()) outFile.delete() }
            runCatching { if (decryptedTmp.exists()) decryptedTmp.delete() }
        }
    }.flowOn(Dispatchers.IO)

    private suspend fun fetchCeksViaRo(appId: String, version: String?): Result<Map<String, ByteArray>> =
        withContext(Dispatchers.IO) {
            var lastError: Exception? = null
            var refreshed = false
            for (attempt in 0..1) {
                try {
                    if (configStore.getConfig().xAuthentication.isBlank() && !refreshed) {
                        forceRefreshSession().getOrThrow()
                        refreshed = true
                    }
                    val cfg = configStore.getConfig()
                    val headers = LinkedHashMap<String, String>()
                    cfg.headers.forEach { (k, v) ->
                        if (!k.equals("HOST", true)) headers[k] = v
                    }
                    if (cfg.xAuthentication.isNotBlank()) {
                        headers["X-Authentication"] = cfg.xAuthentication
                    } else {
                        headers.remove("X-Authentication")
                    }
                    if (cfg.cookie.isNotBlank()) headers["Cookie"] = cfg.cookie
                    val host = cfg.headers.entries
                        .firstOrNull { it.key.equals("HOST", true) }?.value
                        ?.removePrefix("https://")?.removePrefix("http://")
                        ?.trim()?.trimEnd('/')
                        ?: "${cfg.country}.lgtvsdp.com"

                    val info = roClient.fetchApplicense(host, appId, version, headers)
                    val deviceId = drmManager.getDeviceId()
                    if (deviceId.isBlank()) {
                        throw RoClient.RoException(context.getString(R.string.msg_no_device_id))
                    }
                    val licenses = roClient.exchange(info.roUrl, info.sid, deviceId, headers)
                    val map = LinkedHashMap<String, ByteArray>()
                    for (lic in licenses) map[lic.cid] = lic.cek
                    if (map.isEmpty()) throw RoClient.RoException(context.getString(R.string.msg_ro_no_licenses))
                    return@withContext Result.success(map)
                } catch (e: Exception) {
                    lastError = e
                    val status = (e as? RoClient.RoException)?.httpStatus
                    if (!refreshed && (status == 400 || status == 401)) {
                        refreshed = true
                        runCatching { forceRefreshSession().getOrThrow() }
                        continue
                    }
                    break
                }
            }
            Result.failure(lastError ?: RoClient.RoException(context.getString(R.string.msg_ro_exchange_failed)))
        }

    private suspend fun decryptIpkWithRo(input: File, output: File): DrmManager.IpkDecryptOutcome {
        val first = drmManager.decryptIpk(input, output)
        if (first !is DrmManager.IpkDecryptOutcome.MissingCeks) return first
        val info = drmManager.readIpkControlInfo(input)
        if (info == null) {
            return first.copy(roError = context.getString(R.string.msg_could_not_read_control))
        }
        val ro = fetchCeksViaRo(info.packageName, info.version)
        return ro.fold(
            onSuccess = { ceks ->
                drmManager.putCeks(ceks)
                val retry = drmManager.decryptIpk(input, output)
                if (retry is DrmManager.IpkDecryptOutcome.MissingCeks) {
                    retry.copy(
                        roError = context.getString(R.string.msg_ro_missing_still, ceks.keys.joinToString())
                    )
                } else {
                    retry
                }
            },
            onFailure = { err ->
                first.copy(roError = context.getString(R.string.msg_ro_fetch_failed, err.message.orEmpty()))
            }
        )
    }

    private fun sanitizeIpkPart(value: String?): String =
        value.orEmpty().trim()
            .replace(Regex("[^A-Za-z0-9._+-]"), "_")
            .trim('_', '.')

    private fun buildFinalIpkName(appId: String, info: NcgIpkDecryptor.ControlInfo?): String {
        if (info == null) return "$appId.ipk"
        val pkg = sanitizeIpkPart(info.packageName)
        val ver = sanitizeIpkPart(info.version)
        if (pkg.isBlank() || ver.isBlank()) return "$appId.ipk"
        return "${pkg}_${ver}.ipk"
    }

    suspend fun fetchLgCatalogLocales(): Result<Pair<List<LgCountry>, List<LgLanguage>>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val req = Request.Builder()
                    .url("https://gb.lgappstv.com/api/common/retrieveNation.ajax")
                    .post(ByteArray(0).toRequestBody("application/x-www-form-urlencoded; charset=UTF-8".toMediaType()))
                    .header("User-Agent", "Mozilla/5.0")
                    .header("Accept", "application/json, text/plain, */*")
                    .header("Referer", "https://gb.lgappstv.com/main")
                    .build()
                val body = downloadClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) error(context.getString(R.string.msg_lg_locale_api_failed, resp.code))
                    resp.body?.string().orEmpty()
                }
                val root = JSONObject(body)
                val arr = root.getJSONArray("cntryList")
                val countriesByCode = LinkedHashMap<String, LgCountry>()
                val languagesByCode = LinkedHashMap<String, LgLanguage>()
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val code = o.optString("cntryCode").uppercase()
                    if (code.isBlank()) continue
                    val name = o.optString("cntryName").ifBlank { o.optString("cntryNameEng") }
                    val nameEn = o.optString("cntryNameEng").ifBlank { name }
                    val areaCode = o.optString("bizAreaCode")
                    val langCode = o.optString("langCode")
                    val langIso = o.optString("langIsoCode")
                    val langName = o.optString("dpCntryLangName")
                    val javaLocale = o.optString("javaLocaleName")
                    val defaultTag = LgLocaleSupport.resolveLanguageTag(code, langCode, langIso)
                    val group = LgLocaleSupport.countryGroupFor(code, areaCode)
                    if (!countriesByCode.containsKey(code)) {
                        countriesByCode[code] = LgCountry(
                            code = code,
                            name = name,
                            nameEn = nameEn,
                            areaCode = areaCode,
                            langCode = langCode,
                            langIsoCode = langIso,
                            languageName = langName,
                            javaLocaleName = javaLocale,
                            defaultLanguageTag = defaultTag,
                            countryGroup = group
                        )
                    }
                    if (langCode.isNotBlank() && !languagesByCode.containsKey(langCode)) {
                        languagesByCode[langCode] = LgLanguage(
                            langCode = langCode,
                            name = langName,
                            localeTag = LgLocaleSupport.canonicalLanguageTag(langCode, code, langIso)
                        )
                    }
                }
                val countries = countriesByCode.values.sortedBy { it.name.lowercase() }
                val languages = languagesByCode.values.sortedWith(
                    compareBy<LgLanguage> { it.name.lowercase() }.thenBy { it.localeTag }
                )
                countries to languages
            }
        }

    fun updateCountry(country: LgCountry) {
        val currentHeaders = configStore.getConfig().headers
        val currentLanguage = currentHeaders.entries
            .firstOrNull { it.key.equals("X-Device-Language", ignoreCase = true) }
            ?.value?.takeIf { it.isNotBlank() }
            ?: currentHeaders.entries
                .firstOrNull { it.key.equals("X-Device-Locale", ignoreCase = true) }
                ?.value?.takeIf { it.isNotBlank() }
            ?: country.defaultLanguageTag
        configStore.updateLocale(country.code, country.countryGroup, currentLanguage)
        clearCaches()
    }

    fun updateLanguage(language: LgLanguage) {
        configStore.updateLanguage(language.localeTag)
        clearCaches()
    }

    fun hasDeviceConfig(): Boolean = configStore.hasDeviceConfig()

    fun hasCmdline(): Boolean = drmManager.getDeviceId().isNotBlank()

    fun importDrmCmdline(raw: String) {
        drmManager.setDeviceIdFromCmdline(raw)
    }

    private fun publicDownloadDir(): File =
        File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            DOWNLOAD_SUBDIR
        )

    private fun publicDownloadDisplayPath(name: String, subDir: String = DOWNLOAD_SUBDIR): String =
        File(File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), subDir), name).absolutePath

    /**
     * Saves a file into /sdcard/Download/ContentStore.
     * Android 10+ uses MediaStore.Downloads (no storage permission needed);
     * Android 8/9 writes the public Downloads directory directly.
     */
    private fun publishToPublicDownloads(
        source: File,
        targetName: String,
        subDir: String = DOWNLOAD_SUBDIR
    ): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/$subDir/"
            runCatching {
                resolver.delete(
                    collection,
                    "${MediaStore.Downloads.RELATIVE_PATH} IN (?, ?) AND ${MediaStore.Downloads.DISPLAY_NAME} = ?",
                    arrayOf(relativePath, relativePath.trimEnd('/'), targetName)
                )
            }
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, targetName)
                put(MediaStore.Downloads.MIME_TYPE, mimeTypeForName(targetName))
                put(MediaStore.Downloads.RELATIVE_PATH, relativePath)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(collection, values)
                ?: error("MediaStore insert failed")
            try {
                resolver.openOutputStream(uri, "w")?.use { output ->
                    source.inputStream().use { input -> input.copyTo(output) }
                } ?: error("MediaStore output stream unavailable")
                val done = ContentValues().apply {
                    put(MediaStore.Downloads.IS_PENDING, 0)
                }
                resolver.update(uri, done, null, null)
            } catch (e: Exception) {
                runCatching { resolver.delete(uri, null, null) }
                throw e
            }
            return publicDownloadDisplayPath(targetName, subDir)
        } else {
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                subDir
            )
            if (!dir.exists()) dir.mkdirs()
            val dest = File(dir, targetName)
            source.copyTo(dest, overwrite = true)
            return dest.absolutePath
        }
    }

    suspend fun downloadPreviewToContentStore(
        url: String,
        folderName: String,
        baseName: String,
        isVideo: Boolean
    ): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                if (url.isBlank()) error(context.getString(R.string.msg_empty_file_url))
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", "Mozila/4.0")
                    .get()
                    .build()
                downloadClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) error(context.getString(R.string.msg_cdn_failed, resp.code))
                    val body = resp.body ?: error(context.getString(R.string.msg_empty_download_body))
                    val workDir = File(context.cacheDir, "media_work").apply { if (!exists()) mkdirs() }
                    val tmp = File.createTempFile("media-", ".tmp", workDir)
                    try {
                        tmp.outputStream().use { out ->
                            body.byteStream().use { input -> input.copyTo(out) }
                        }
                        val name = previewFileName(
                            baseName = baseName,
                            url = url,
                            contentType = resp.header("Content-Type"),
                            downloadedFile = tmp,
                            isVideo = isVideo
                        )
                        val safeFolder = sanitizeIpkPart(folderName).ifBlank { "media" }
                        publishToPublicDownloads(tmp, name, "$DOWNLOAD_SUBDIR/$safeFolder")
                    } finally {
                        runCatching { tmp.delete() }
                    }
                }
            }
        }

    private fun previewFileName(
        baseName: String,
        url: String,
        contentType: String?,
        downloadedFile: File,
        isVideo: Boolean
    ): String {
        val base = sanitizeIpkPart(baseName).ifBlank { if (isVideo) "trailer" else "image" }
        val urlBase = url.substringBefore('?').substringAfterLast('/')
        val urlExt = urlBase.substringAfterLast('.', "").lowercase()
        val ct = contentType.orEmpty().lowercase()
        if (isVideo) {
            if (base.substringAfterLast('.', "").lowercase() in VIDEO_EXTENSIONS) return base
            val ext = when {
                urlExt in VIDEO_EXTENSIONS -> urlExt
                ct.contains("webm") -> "webm"
                ct.contains("quicktime") -> "mov"
                ct.contains("matroska") -> "mkv"
                ct.contains("mpegurl") -> "m3u8"
                else -> "mp4"
            }
            return "$base.$ext"
        }
        if (base.substringAfterLast('.', "").lowercase() in IMAGE_EXTENSIONS) return base
        // The CDN can label PNG/WebP content as .gif or image/gif; trust the actual bytes first.
        detectImageExtension(downloadedFile)?.let { return "$base.$it" }
        if (urlExt in IMAGE_EXTENSIONS) return "$base.$urlExt"
        val ext = when {
            ct.contains("png") -> "png"
            ct.contains("webp") -> "webp"
            ct.contains("gif") -> "gif"
            ct.contains("bmp") -> "bmp"
            else -> "jpg"
        }
        return "$base.$ext"
    }

    private fun detectImageExtension(file: File): String? {
        val header = ByteArray(16)
        val count = runCatching {
            file.inputStream().use { it.read(header) }
        }.getOrDefault(0)
        if (count < 4) return null
        fun byteAt(index: Int): Int = header[index].toInt() and 0xFF
        fun matches(offset: Int, vararg bytes: Int): Boolean =
            count >= offset + bytes.size && bytes.indices.all { byteAt(offset + it) == bytes[it] }

        return when {
            matches(0, 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) -> "png"
            matches(0, 0xFF, 0xD8, 0xFF) -> "jpg"
            matches(0, 0x47, 0x49, 0x46, 0x38) && count >= 6 &&
                (byteAt(4) == 0x37 || byteAt(4) == 0x39) && byteAt(5) == 0x61 -> "gif"
            matches(0, 0x52, 0x49, 0x46, 0x46) && matches(8, 0x57, 0x45, 0x42, 0x50) -> "webp"
            matches(0, 0x42, 0x4D) -> "bmp"
            matches(4, 0x66, 0x74, 0x79, 0x70) -> {
                val brand = String(header, 8, (count - 8).coerceAtLeast(0), Charsets.ISO_8859_1)
                when {
                    brand.contains("avif") || brand.contains("avis") -> "avif"
                    brand.contains("heic") || brand.contains("heix") || brand.contains("mif1") -> "heic"
                    else -> null
                }
            }
            else -> null
        }
    }

    private fun mimeTypeForName(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "gif" -> "image/gif"
        "webp" -> "image/webp"
        "bmp" -> "image/bmp"
        "avif" -> "image/avif"
        "heic", "heif" -> "image/heic"
        "mp4", "m4v" -> "video/mp4"
        "webm" -> "video/webm"
        "mov" -> "video/quicktime"
        "mkv" -> "video/x-matroska"
        "m3u8" -> "application/vnd.apple.mpegurl"
        else -> "application/octet-stream"
    }

    fun listDownloadedIpks(): List<DownloadedIpk> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val projection = arrayOf(
                MediaStore.Downloads.DISPLAY_NAME,
                MediaStore.Downloads.SIZE
            )
            val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/$DOWNLOAD_SUBDIR"
            val items = mutableListOf<DownloadedIpk>()
            context.contentResolver.query(
                collection,
                projection,
                "${MediaStore.Downloads.RELATIVE_PATH} IN (?, ?)",
                arrayOf(relativePath, "$relativePath/"),
                null
            )?.use { cursor ->
                val nameIdx = cursor.getColumnIndexOrThrow(MediaStore.Downloads.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndexOrThrow(MediaStore.Downloads.SIZE)
                while (cursor.moveToNext()) {
                    val name = cursor.getString(nameIdx) ?: continue
                    if (!name.endsWith(".ipk", ignoreCase = true)) continue
                    items += DownloadedIpk(
                        name = name,
                        path = publicDownloadDisplayPath(name),
                        sizeBytes = cursor.getLong(sizeIdx)
                    )
                }
            }
            return items.sortedBy { it.name.lowercase() }
        }
        val dir = publicDownloadDir()
        return dir.listFiles { file -> file.extension.equals("ipk", ignoreCase = true) }
            ?.sortedByDescending { it.lastModified() }
            ?.map { DownloadedIpk(it.name, it.absolutePath, it.length()) }
            ?: emptyList()
    }

    companion object {
        @Volatile
        private var sharedInstance: SdpRepository? = null

        fun getInstance(context: Context): SdpRepository =
            sharedInstance ?: synchronized(this) {
                sharedInstance ?: SdpRepository(context.applicationContext).also { sharedInstance = it }
            }

        private const val DOWNLOAD_SUBDIR = "ContentStore"
        private const val IMAGE_SUBDIR = "Images"
        private val IMAGE_EXTENSIONS = setOf("png", "jpg", "jpeg", "webp", "gif", "bmp", "avif", "heic")
        private val VIDEO_EXTENSIONS = setOf("mp4", "m4v", "webm", "mov", "mkv")
    }
}
