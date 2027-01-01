package com.webos.app.discovery.data.model

data class LgCountry(
    val code: String,
    val name: String,
    val nameEn: String,
    val areaCode: String,
    val langCode: String,
    val langIsoCode: String,
    val languageName: String,
    val javaLocaleName: String,
    val defaultLanguageTag: String,
    val countryGroup: String
)

data class LgLanguage(
    val langCode: String,
    val name: String,
    val localeTag: String
)

object LgLocaleSupport {
    fun resolveLanguageTag(countryCode: String, langCode: String, langIsoCode: String): String {
        val region = when (countryCode.uppercase()) {
            "C01" -> "CN"
            "UK" -> "GB"
            else -> countryCode.uppercase()
        }
        if (langCode == "chit") return "zh-TW-Hant"
        if (langCode == "cmn") return "zh-CN"
        val base = when (langCode.lowercase()) {
            "eng", "engu" -> "en"
            "ger" -> "de"
            "fre", "freu" -> "fr"
            "spa", "spau" -> "es"
            "por" -> "pt"
            "rus" -> "ru"
            "tur" -> "tr"
            "kor" -> "ko"
            "jpn" -> "ja"
            "ind" -> "id"
            "tha" -> "th"
            "vie" -> "vi"
            "ukr" -> "uk"
            "ita" -> "it"
            "ara" -> "ar"
            "dut" -> "nl"
            "pol" -> "pl"
            "swe" -> "sv"
            "fin" -> "fi"
            "hun" -> "hu"
            "per" -> "fa"
            "dan" -> "da"
            else -> langIsoCode.substringBefore('-').ifBlank { "en" }
        }
        val safeRegion = region.takeIf { it.length == 2 } ?: "US"
        return "$base-$safeRegion"
    }

    fun canonicalLanguageTag(langCode: String, fallbackCountry: String, fallbackIso: String): String {
        return when (langCode.lowercase()) {
            "eng" -> "en-GB"
            "engu" -> "en-US"
            "ger" -> "de-DE"
            "fre" -> "fr-FR"
            "freu" -> "fr-CA"
            "spa" -> "es-ES"
            "spau" -> "es-MX"
            "por" -> "pt-PT"
            "rus" -> "ru-RU"
            "tur" -> "tr-TR"
            "kor" -> "ko-KR"
            "jpn" -> "ja-JP"
            "cmn" -> "zh-CN"
            "chit" -> "zh-TW-Hant"
            "ind" -> "id-ID"
            "tha" -> "th-TH"
            "vie" -> "vi-VN"
            "ukr" -> "uk-UA"
            "ita" -> "it-IT"
            "ara" -> "ar-SA"
            "dut" -> "nl-NL"
            "pol" -> "pl-PL"
            "swe" -> "sv-SE"
            "fin" -> "fi-FI"
            "hun" -> "hu-HU"
            "per" -> "fa-IR"
            "dan" -> "da-DK"
            else -> resolveLanguageTag(fallbackCountry, langCode, fallbackIso)
        }
    }

    fun countryGroupFor(countryCode: String, areaCode: String): String {
        return when (countryCode.uppercase()) {
            "US" -> "US"
            "BR" -> "BR"
            "GT" -> "MX"
            "ES", "GB", "DE", "FR", "BE", "AT", "IT", "PT", "TR",
            "NL", "PL", "SE", "FI", "HU", "DK", "IE", "CH", "NO" -> "EU"
            "SA", "AE", "IR" -> "JA"
            "AU" -> "AU"
            "SG" -> "AJ"
            "CN", "C01" -> "CN"
            "TW" -> "TW"
            "JP" -> "JP"
            "HK" -> "HK"
            "KR" -> "KR"
            "RU", "KZ", "UA" -> "CS"
            else -> areaCode.ifBlank { countryCode.uppercase() }
        }
    }
}
