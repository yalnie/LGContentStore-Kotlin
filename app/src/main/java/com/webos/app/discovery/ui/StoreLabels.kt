package com.webos.app.discovery.ui

import androidx.compose.runtime.compositionLocalOf
import java.util.Locale

/**
 * Localized UI strings fetched from LG's discovery_2015 commonLang.jsp.
 * Keys are LG message keys (e.g. apps_screenshots, movie_runningTime).
 */
data class StoreLabels(
    private val values: Map<String, String> = emptyMap(),
    private val languageTag: String = "en",
    val countryCode: String = ""
) {
    private val locale: Locale
        get() = runCatching {
            Locale.forLanguageTag(languageTag.replace('_', '-'))
        }.getOrDefault(Locale.ENGLISH)

    fun text(key: String, fallback: String): String =
        values[key]?.takeIf { it.isNotBlank() } ?: fallback

    /** Converts ALL-CAPS LG labels (e.g. ANASAYFA, OTHER SEASONS) to title case. */
    fun title(key: String, fallback: String): String = smartTitle(text(key, fallback))

    /** Capitalizes the first letter for sentence-style labels (e.g. more -> More). */
    fun sentence(key: String, fallback: String): String {
        val value = text(key, fallback)
        if (value.isBlank()) return value
        val loc = locale
        return value.replaceFirstChar { ch ->
            if (ch.isLowerCase()) ch.titlecase(loc) else ch.toString()
        }
    }

    fun smartTitle(value: String): String {
        if (value.isBlank()) return value
        val loc = locale
        val letters = value.filter { it.isLetter() }
        if (letters.isEmpty() || value != value.uppercase(loc)) return value
        return value.split(Regex("\\s+")).joinToString(" ") { word ->
            word.lowercase(loc).replaceFirstChar { ch ->
                if (ch.isLowerCase()) ch.titlecase(loc) else ch.toString()
            }
        }
    }
}

val LocalStoreLabels = compositionLocalOf { StoreLabels() }
