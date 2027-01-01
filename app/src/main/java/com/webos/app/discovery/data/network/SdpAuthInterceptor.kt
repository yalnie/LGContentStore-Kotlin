package com.webos.app.discovery.data.network

import android.content.Context
import android.content.SharedPreferences
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.webos.app.discovery.data.model.AuthResponse
import com.webos.app.discovery.data.model.DeviceSessionConfig
import com.webos.app.discovery.data.model.DiscoveryVersion
import com.webos.app.discovery.data.model.RecentViewedItem
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/**
 * Manages imported device.json headers and live X-Authentication / Cookie session state.
 */
class DeviceConfigStore(context: Context, private val gson: Gson) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("webos_sdp_prefs", Context.MODE_PRIVATE)

    @Volatile
    private var cachedConfig: DeviceSessionConfig? = null

    fun hasDeviceConfig(): Boolean {
        val raw = prefs.getString(KEY_HEADERS_JSON, "") ?: ""
        if (raw.isBlank()) return false
        return runCatching {
            val type = object : TypeToken<Map<String, String>>() {}.type
            val parsed: Map<String, String>? = gson.fromJson(raw, type)
            !parsed.isNullOrEmpty()
        }.getOrDefault(false)
    }

    fun getConfig(): DeviceSessionConfig {
        cachedConfig?.let { return it }
        val json = prefs.getString(KEY_HEADERS_JSON, "{}") ?: "{}"
        val type = object : TypeToken<Map<String, String>>() {}.type
        val parsed: Map<String, String> = runCatching { gson.fromJson<Map<String, String>>(json, type) }
            .getOrDefault(emptyMap())

        val cleanHeaders = buildMap {
            put("User-Agent", "Mozila/4.0")
            put("Accept", "application/json")
            parsed.forEach { (k, v) ->
                if (k !in IGNORED_KEYS) {
                    if (k.equals("cookie", ignoreCase = true)) {
                        put("Cookie", v.substringBefore(";").trim())
                    } else {
                        put(k, v.trim())
                    }
                }
            }
        }.toMutableMap()

        val rawCountry = cleanHeaders["X-Device-Country"]
            ?: cleanHeaders.entries.firstOrNull { it.key.equals("HOST", true) }?.value?.substringBefore('.')
            ?: "US"
        val country = rawCountry.uppercase().ifBlank { "US" }
        if (!cleanHeaders.containsKey("HOST")) cleanHeaders["HOST"] = "$country.lgtvsdp.com"

        val xAuth = prefs.getString(KEY_X_AUTH, cleanHeaders["X-Authentication"].orEmpty()).orEmpty()
        val cookie = prefs.getString(KEY_COOKIE, cleanHeaders["Cookie"].orEmpty()).orEmpty()
        val webOsVersion = DiscoveryVersion.webOsVersionFromHeaders(cleanHeaders)
        val discoveryVersion = DiscoveryVersion.fromWebOsVersion(webOsVersion)

        return DeviceSessionConfig(
            country = country,
            headers = cleanHeaders,
            xAuthentication = xAuth,
            cookie = cookie,
            webOsVersion = webOsVersion,
            discoveryVersion = discoveryVersion
        ).also { cachedConfig = it }
    }

    fun importDeviceJson(rawJson: String) {
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) throw IllegalArgumentException("empty JSON")
        val type = object : TypeToken<Map<String, Any>>() {}.type
        val rawMap: Map<String, Any> = gson.fromJson(trimmed, type)
            ?: throw IllegalArgumentException("JSON object expected")
        val stringMap = rawMap.mapNotNull { (k, v) ->
            if (k !in IGNORED_KEYS && v is String) k to v else null
        }.toMap()
        if (stringMap.isEmpty()) {
            throw IllegalArgumentException("no device headers found")
        }

        prefs.edit()
            .putString(KEY_HEADERS_JSON, gson.toJson(stringMap))
            .putString(KEY_X_AUTH, stringMap["X-Authentication"].orEmpty())
            .putString(
                KEY_COOKIE,
                stringMap["cookie"]?.substringBefore(";")?.trim()
                    ?: stringMap["Cookie"]?.substringBefore(";")?.trim().orEmpty()
            )
            .apply()
        cachedConfig = null
    }

    fun updateSession(sessionId: String, cookiePair: String?) {
        prefs.edit().apply {
            putString(KEY_X_AUTH, sessionId)
            if (!cookiePair.isNullOrBlank()) {
                putString(KEY_COOKIE, cookiePair)
            }
        }.apply()
        cachedConfig = null
    }

    fun clearAuthToken() {
        prefs.edit().putString(KEY_X_AUTH, "").apply()
        cachedConfig = null
    }

    private fun loadRawHeaders(): MutableMap<String, String> {
        val json = prefs.getString(KEY_HEADERS_JSON, "{}") ?: "{}"
        val type = object : TypeToken<Map<String, String>>() {}.type
        val parsed: Map<String, String> = runCatching {
            gson.fromJson<Map<String, String>>(json, type)
        }.getOrDefault(emptyMap())
        return LinkedHashMap(parsed)
    }

    fun updateLocale(countryCode: String, countryGroup: String, languageTag: String) {
        val headers = loadRawHeaders()
        val code = countryCode.uppercase()
        headers["X-Device-Country"] = code
        headers["X-Device-Country-Group"] = countryGroup
        headers["HOST"] = "$code.lgtvsdp.com"
        headers["X-Device-Language"] = languageTag
        headers["X-Device-Locale"] = languageTag
        prefs.edit()
            .putString(KEY_HEADERS_JSON, gson.toJson(headers))
            .putString(KEY_X_AUTH, "")
            .apply()
        cachedConfig = null
    }

    fun updateLanguage(languageTag: String) {
        val headers = loadRawHeaders()
        headers["X-Device-Language"] = languageTag
        headers["X-Device-Locale"] = languageTag
        prefs.edit()
            .putString(KEY_HEADERS_JSON, gson.toJson(headers))
            .putString(KEY_X_AUTH, "")
            .apply()
        cachedConfig = null
    }

    fun getRecentSearches(): List<String> {
        val raw = prefs.getString(KEY_RECENT_SEARCHES, "").orEmpty()
        if (raw.isBlank()) return emptyList()
        return runCatching {
            gson.fromJson<List<String>>(raw, object : TypeToken<List<String>>() {}.type)
        }.getOrNull().orEmpty()
    }

    private fun saveRecentSearches(list: List<String>) {
        prefs.edit().putString(KEY_RECENT_SEARCHES, gson.toJson(list)).apply()
    }

    fun addRecentSearch(query: String): List<String> {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return getRecentSearches()
        val current = getRecentSearches()
            .filterNot { it.equals(trimmed, ignoreCase = true) }
            .toMutableList()
        current.add(0, trimmed)
        while (current.size > 5) current.removeAt(current.size - 1)
        saveRecentSearches(current)
        return current
    }

    fun removeRecentSearch(query: String): List<String> {
        val current = getRecentSearches().filterNot { it == query }
        saveRecentSearches(current)
        return current
    }

    fun clearRecentSearches(): List<String> {
        saveRecentSearches(emptyList())
        return emptyList()
    }

    fun getRecentViewed(): List<RecentViewedItem> {
        val raw = prefs.getString(KEY_RECENT_VIEWED, "").orEmpty()
        if (raw.isBlank()) return emptyList()
        return runCatching {
            gson.fromJson<List<RecentViewedItem>>(raw, object : TypeToken<List<RecentViewedItem>>() {}.type)
        }.getOrNull().orEmpty()
    }

    private fun saveRecentViewed(list: List<RecentViewedItem>) {
        prefs.edit().putString(KEY_RECENT_VIEWED, gson.toJson(list)).apply()
    }

    fun recordRecentViewed(item: RecentViewedItem): List<RecentViewedItem> {
        if (item.id.isBlank()) return getRecentViewed()
        val current = getRecentViewed().filterNot { it.id == item.id }.toMutableList()
        current.add(0, item)
        while (current.size > 6) current.removeAt(current.size - 1)
        saveRecentViewed(current)
        return current
    }

    fun removeRecentViewed(id: String): List<RecentViewedItem> {
        val current = getRecentViewed().filterNot { it.id == id }
        saveRecentViewed(current)
        return current
    }

    fun clearRecentViewed(): List<RecentViewedItem> {
        saveRecentViewed(emptyList())
        return emptyList()
    }

    fun isForceEnableMedia(): Boolean = prefs.getBoolean(KEY_FORCE_ENABLE_MEDIA, false)

    fun setForceEnableMedia(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_FORCE_ENABLE_MEDIA, enabled).apply()
    }

    companion object {
        private val IGNORED_KEYS = setOf("returnValue", "header", "errorCode", "errorText")
        private const val KEY_HEADERS_JSON = "headers_json"
        private const val KEY_X_AUTH = "x_authentication"
        private const val KEY_COOKIE = "cookie"
        private const val KEY_FORCE_ENABLE_MEDIA = "force_enable_media"
        private const val KEY_RECENT_SEARCHES = "recent_searches_json"
        private const val KEY_RECENT_VIEWED = "recent_viewed_json"
    }
}

/**
 * OkHttp Interceptor that:
 * 1. Injects all LG SDP device headers + X-Authentication + Cookie.
 * 2. Refreshes session via GET https://<country>.lgtvsdp.com/rest/sdp/v6.1/authentication
 *    if X-Authentication is blank or if the server returns HTTP 400 (device session expired).
 */
class SdpAuthInterceptor(
    private val configStore: DeviceConfigStore,
    private val gson: Gson
) : Interceptor {

    private val authLock = Any()

    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()

        // Do not recursively intercept the authentication endpoint itself
        if (original.url.encodedPath.endsWith("/rest/sdp/v6.1/authentication")) {
            return chain.proceed(original)
        }

        var config = configStore.getConfig()
        if (config.xAuthentication.isBlank()) {
            refreshSession(chain, config)
            config = configStore.getConfig()
        }

        val firstResponse = chain.proceed(buildSignedRequest(original, config))
        if (firstResponse.code == 400) {
            firstResponse.close()
            synchronized(authLock) {
                configStore.clearAuthToken()
                refreshSession(chain, configStore.getConfig())
            }
            val updatedConfig = configStore.getConfig()
            return chain.proceed(buildSignedRequest(original, updatedConfig))
        }
        return firstResponse
    }

    private fun buildSignedRequest(original: Request, config: DeviceSessionConfig): Request {
        val builder = original.newBuilder()
        config.headers.forEach { (key, value) ->
            if (!key.equals("X-Authentication", ignoreCase = true) &&
                !key.equals("Cookie", ignoreCase = true)
            ) {
                builder.header(key, value)
            }
        }
        if (config.xAuthentication.isNotBlank()) {
            builder.header("X-Authentication", config.xAuthentication)
        }
        if (config.cookie.isNotBlank()) {
            builder.header("Cookie", config.cookie)
        }
        return builder.build()
    }

    private fun refreshSession(chain: Interceptor.Chain, config: DeviceSessionConfig) {
        val authUrl = "https://${config.country}.lgtvsdp.com/rest/sdp/v6.1/authentication"
        val authReqBuilder = Request.Builder()
            .url(authUrl)
            .get()

        config.headers.forEach { (key, value) ->
            if (!key.equals("Cookie", ignoreCase = true) &&
                !key.equals("X-Authentication", ignoreCase = true)
            ) {
                authReqBuilder.header(key, value)
            }
        }
        authReqBuilder.header("X-Authentication", "")

        chain.proceed(authReqBuilder.build()).use { resp ->
            if (!resp.isSuccessful) return
            val bodyStr = resp.body?.string().orEmpty()
            val authResp = runCatching { gson.fromJson(bodyStr, AuthResponse::class.java) }.getOrNull()
            val sessionId = authResp?.authentication?.sessionId.orEmpty()
            if (sessionId.isNotBlank()) {
                val cookies = resp.headers("Set-Cookie")
                    .map { it.substringBefore(";").trim() }
                    .filter { it.contains("=") }
                val cookieHeader = cookies.joinToString("; ").ifBlank { null }
                configStore.updateSession(sessionId, cookieHeader)
            }
        }
    }
}

object SdpSslHelper {
    /**
     * Permissive TLS configuration for LG SDP / CDN endpoints.
     */
    fun OkHttpClient.Builder.configureLegacySdpSsl(): OkHttpClient.Builder {
        val trustManager = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        val sslContext = SSLContext.getInstance("TLS").apply {
            init(null, arrayOf<TrustManager>(trustManager), SecureRandom())
        }
        sslSocketFactory(sslContext.socketFactory, trustManager)
        hostnameVerifier { _, _ -> true }
        return this
    }
}
