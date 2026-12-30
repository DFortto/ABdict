// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.data.catalog

import java.util.Locale

/**
 * Mapeamento de códigos ISO-639-3 usados pelo projeto FreeDict para nomes legíveis
 * (em inglês e localizados via [Locale]) e aliases de busca multilíngues.
 */
internal object FreeDictLanguageNames {

    private data class LanguageInfo(
        val englishName: String,
        val iso639_1: String? = null
    )

    private val ISO3_MAP: Map<String, LanguageInfo> = mapOf(
        "afr" to LanguageInfo("Afrikaans", "af"),
        "amh" to LanguageInfo("Amharic", "am"),
        "ang" to LanguageInfo("Old English"),
        "ara" to LanguageInfo("Arabic", "ar"),
        "ast" to LanguageInfo("Asturian"),
        "aze" to LanguageInfo("Azerbaijani", "az"),
        "bam" to LanguageInfo("Bambara", "bm"),
        "bel" to LanguageInfo("Belarusian", "be"),
        "ben" to LanguageInfo("Bengali", "bn"),
        "bos" to LanguageInfo("Bosnian", "bs"),
        "bre" to LanguageInfo("Breton", "br"),
        "bul" to LanguageInfo("Bulgarian", "bg"),
        "cat" to LanguageInfo("Catalan", "ca"),
        "ces" to LanguageInfo("Czech", "cs"),
        "ckb" to LanguageInfo("Central Kurdish"),
        "cmn" to LanguageInfo("Mandarin Chinese", "zh"),
        "cos" to LanguageInfo("Corsican", "co"),
        "cym" to LanguageInfo("Welsh", "cy"),
        "dan" to LanguageInfo("Danish", "da"),
        "deu" to LanguageInfo("German", "de"),
        "ell" to LanguageInfo("Greek", "el"),
        "eng" to LanguageInfo("English", "en"),
        "epo" to LanguageInfo("Esperanto", "eo"),
        "est" to LanguageInfo("Estonian", "et"),
        "eus" to LanguageInfo("Basque", "eu"),
        "fas" to LanguageInfo("Persian", "fa"),
        "fin" to LanguageInfo("Finnish", "fi"),
        "fra" to LanguageInfo("French", "fr"),
        "fry" to LanguageInfo("Western Frisian", "fy"),
        "gla" to LanguageInfo("Scottish Gaelic", "gd"),
        "gle" to LanguageInfo("Irish", "ga"),
        "glg" to LanguageInfo("Galician", "gl"),
        "grc" to LanguageInfo("Ancient Greek"),
        "guj" to LanguageInfo("Gujarati", "gu"),
        "hau" to LanguageInfo("Hausa", "ha"),
        "heb" to LanguageInfo("Hebrew", "he"),
        "hin" to LanguageInfo("Hindi", "hi"),
        "hrv" to LanguageInfo("Croatian", "hr"),
        "hun" to LanguageInfo("Hungarian", "hu"),
        "hye" to LanguageInfo("Armenian", "hy"),
        "ibo" to LanguageInfo("Igbo", "ig"),
        "ind" to LanguageInfo("Indonesian", "id"),
        "isl" to LanguageInfo("Icelandic", "is"),
        "ita" to LanguageInfo("Italian", "it"),
        "jpn" to LanguageInfo("Japanese", "ja"),
        "kan" to LanguageInfo("Kannada", "kn"),
        "kat" to LanguageInfo("Georgian", "ka"),
        "kaz" to LanguageInfo("Kazakh", "kk"),
        "kha" to LanguageInfo("Khasi"),
        "khm" to LanguageInfo("Khmer", "km"),
        "kor" to LanguageInfo("Korean", "ko"),
        "kur" to LanguageInfo("Kurdish", "ku"),
        "lao" to LanguageInfo("Lao", "lo"),
        "lat" to LanguageInfo("Latin", "la"),
        "lav" to LanguageInfo("Latvian", "lv"),
        "lit" to LanguageInfo("Lithuanian", "lt"),
        "ltz" to LanguageInfo("Luxembourgish", "lb"),
        "mal" to LanguageInfo("Malayalam", "ml"),
        "mar" to LanguageInfo("Marathi", "mr"),
        "mkd" to LanguageInfo("Macedonian", "mk"),
        "mlg" to LanguageInfo("Malagasy", "mg"),
        "mon" to LanguageInfo("Mongolian", "mn"),
        "msa" to LanguageInfo("Malay", "ms"),
        "mya" to LanguageInfo("Burmese", "my"),
        "nep" to LanguageInfo("Nepali", "ne"),
        "nld" to LanguageInfo("Dutch", "nl"),
        "nno" to LanguageInfo("Norwegian Nynorsk", "nn"),
        "nob" to LanguageInfo("Norwegian Bokmål", "nb"),
        "nor" to LanguageInfo("Norwegian", "no"),
        "oci" to LanguageInfo("Occitan", "oc"),
        "pan" to LanguageInfo("Punjabi", "pa"),
        "pli" to LanguageInfo("Pali", "pi"),
        "pol" to LanguageInfo("Polish", "pl"),
        "por" to LanguageInfo("Portuguese", "pt"),
        "prs" to LanguageInfo("Dari", "prs"),
        "ron" to LanguageInfo("Romanian", "ro"),
        "rus" to LanguageInfo("Russian", "ru"),
        "san" to LanguageInfo("Sanskrit", "sa"),
        "sin" to LanguageInfo("Sinhala", "si"),
        "slk" to LanguageInfo("Slovak", "sk"),
        "slv" to LanguageInfo("Slovenian", "sl"),
        "som" to LanguageInfo("Somali", "so"),
        "spa" to LanguageInfo("Spanish", "es"),
        "sqi" to LanguageInfo("Albanian", "sq"),
        "srd" to LanguageInfo("Sardinian", "sc"),
        "srp" to LanguageInfo("Serbian", "sr"),
        "swa" to LanguageInfo("Swahili", "sw"),
        "swe" to LanguageInfo("Swedish", "sv"),
        "swh" to LanguageInfo("Swahili", "sw"),
        "tam" to LanguageInfo("Tamil", "ta"),
        "tel" to LanguageInfo("Telugu", "te"),
        "tgl" to LanguageInfo("Tagalog", "tl"),
        "tha" to LanguageInfo("Thai", "th"),
        "tur" to LanguageInfo("Turkish", "tr"),
        "ukr" to LanguageInfo("Ukrainian", "uk"),
        "urd" to LanguageInfo("Urdu", "ur"),
        "uzb" to LanguageInfo("Uzbek", "uz"),
        "vie" to LanguageInfo("Vietnamese", "vi"),
        "wol" to LanguageInfo("Wolof", "wo"),
        "xho" to LanguageInfo("Xhosa", "xh"),
        "yid" to LanguageInfo("Yiddish", "yi"),
        "yor" to LanguageInfo("Yoruba", "yo"),
        "zho" to LanguageInfo("Chinese", "zh"),
        "zsm" to LanguageInfo("Malay", "ms"),
        "zul" to LanguageInfo("Zulu", "zu"),
        // Aliases bibliográficos ISO-639-2/B usados em índices Lua/KOReader
        "alb" to LanguageInfo("Albanian", "sq"),
        "arm" to LanguageInfo("Armenian", "hy"),
        "baq" to LanguageInfo("Basque", "eu"),
        "bod" to LanguageInfo("Tibetan", "bo"),
        "bur" to LanguageInfo("Burmese", "my"),
        "chi" to LanguageInfo("Chinese", "zh"),
        "cze" to LanguageInfo("Czech", "cs"),
        "dut" to LanguageInfo("Dutch", "nl"),
        "fre" to LanguageInfo("French", "fr"),
        "geo" to LanguageInfo("Georgian", "ka"),
        "ger" to LanguageInfo("German", "de"),
        "gre" to LanguageInfo("Greek", "el"),
        "ice" to LanguageInfo("Icelandic", "is"),
        "mac" to LanguageInfo("Macedonian", "mk"),
        "may" to LanguageInfo("Malay", "ms"),
        "per" to LanguageInfo("Persian", "fa"),
        "rum" to LanguageInfo("Romanian", "ro"),
        "slo" to LanguageInfo("Slovak", "sk"),
        "tib" to LanguageInfo("Tibetan", "bo"),
        "wel" to LanguageInfo("Welsh", "cy")
    )

    private val ISO1_TO_INFO: Map<String, LanguageInfo> = buildMap {
        for ((_, info) in ISO3_MAP) {
            val iso1 = info.iso639_1 ?: continue
            putIfAbsent(iso1, info)
        }
        putIfAbsent("zh", LanguageInfo("Chinese", "zh"))
        putIfAbsent("sh", LanguageInfo("Serbo-Croatian", "sh"))
        putIfAbsent("tl", LanguageInfo("Tagalog", "tl"))
    }

    private val EXTRA_SEARCH_ALIASES: Map<String, List<String>> = mapOf(
        "bn" to listOf("ben", "bengali", "bangla", "বাংলা"),
        "tr" to listOf("tur", "turkish", "turco", "türkçe"),
        "so" to listOf("som", "somali", "somali", "soomaali"),
        "uk" to listOf("ukr", "ukrainian", "ucraniano", "українська", "ua"),
        "fa" to listOf("fas", "per", "prs", "fa-af", "persian", "persa", "farsi", "dari", "فارسی", "دری"),
        "prs" to listOf("prs", "fa", "fa-af", "fas", "per", "dari", "persian", "persa", "farsi", "دری", "فارسی"),
        "wo" to listOf("wol", "wolof"),
        "bm" to listOf("bam", "bambara", "bamanankan")
    )

    fun normalizeToIso1(code: String): String {
        val raw = code.trim().lowercase(Locale.ROOT).substringBefore('_').substringBefore('-')
        val normalized = when (raw) {
            "iw" -> "he"
            "in" -> "id"
            "ji" -> "yi"
            else -> raw
        }
        ISO3_MAP[normalized]?.iso639_1?.let { return it }
        return normalized
    }

    fun resolveDisplayName(
        isoCode: String,
        displayLocale: Locale = Locale.ENGLISH
    ): String {
        val normalized = isoCode.trim().lowercase(Locale.ROOT).substringBefore('_')
        if (normalized == "fa-af") {
            return resolveDisplayName("prs", displayLocale)
        }
        val canonical = when (normalized.substringBefore('-')) {
            "iw" -> "he"
            "in" -> "id"
            "ji" -> "yi"
            else -> normalized.substringBefore('-')
        }
        val info = ISO3_MAP[canonical] ?: ISO1_TO_INFO[canonical]
        if (info != null) {
            if (displayLocale.language != Locale.ENGLISH.language && info.iso639_1 != null) {
                val localized = Locale.forLanguageTag(info.iso639_1)
                    .getDisplayLanguage(displayLocale)
                    .trim()
                if (localized.isNotEmpty() && !localized.equals(info.iso639_1, ignoreCase = true)) {
                    return localized.replaceFirstChar { it.titlecase(displayLocale) }
                }
            }
            return info.englishName
        }

        val fallbackLocale = Locale.forLanguageTag(canonical)
        val fallbackName = fallbackLocale.getDisplayLanguage(displayLocale).trim()
        if (fallbackName.isNotEmpty() && !fallbackName.equals(canonical, ignoreCase = true)) {
            return fallbackName.replaceFirstChar { it.titlecase(displayLocale) }
        }
        return canonical.uppercase(Locale.ROOT)
    }

    /**
     * Formata o rótulo de exibição do idioma no catálogo de downloads.
     * Para Persa (`fa`/`fas`/`per`), torna explícito que o pacote cobre também Dari (`prs`/`fa-AF`).
     */
    fun formatCatalogLanguageLabel(
        isoCode: String,
        displayLocale: Locale = Locale.ENGLISH
    ): String {
        val display = resolveDisplayName(isoCode, displayLocale)
        val iso1 = normalizeToIso1(isoCode)
        if (iso1 == "fa" && !isoCode.trim().equals("fa-af", ignoreCase = true)) {
            val dariLabel = resolveDisplayName("prs", displayLocale)
            if (!display.contains(dariLabel, ignoreCase = true)) {
                return "$display / $dariLabel"
            }
        }
        return display
    }

    fun buildSearchAliases(
        isoCode: String,
        displayLocale: Locale = Locale.getDefault()
    ): String {
        val normalized = isoCode.trim().lowercase(Locale.ROOT).substringBefore('_')
        val primary = normalized.substringBefore('-')
        val canonical = when (primary) {
            "iw" -> "he"
            "in" -> "id"
            "ji" -> "yi"
            else -> primary
        }
        val info = ISO3_MAP[canonical] ?: ISO1_TO_INFO[canonical]
        val parts = LinkedHashSet<String>()
        parts.add(normalized)
        parts.add(canonical)
        if (info != null) {
            parts.add(info.englishName.lowercase(Locale.ROOT))
            info.iso639_1?.let { iso1 ->
                parts.add(iso1)
                val langLocale = Locale.forLanguageTag(iso1)
                parts.add(langLocale.getDisplayLanguage(displayLocale).lowercase(Locale.ROOT))
                parts.add(langLocale.getDisplayLanguage(langLocale).lowercase(Locale.ROOT))
                parts.add(langLocale.getDisplayLanguage(Locale.ENGLISH).lowercase(Locale.ROOT))
                EXTRA_SEARCH_ALIASES[iso1]?.let { parts.addAll(it) }
            }
        } else {
            val langLocale = Locale.forLanguageTag(canonical)
            parts.add(langLocale.getDisplayLanguage(displayLocale).lowercase(Locale.ROOT))
            parts.add(langLocale.getDisplayLanguage(Locale.ENGLISH).lowercase(Locale.ROOT))
        }
        EXTRA_SEARCH_ALIASES[canonical]?.let { parts.addAll(it) }
        return parts.filter { it.isNotBlank() }.joinToString(separator = " ")
    }

    /**
     * Converte o idioma de um [Locale] (ISO-639-1 ou ISO-639-3, incluindo códigos legados da JVM
     * como `iw` -> `he` e `in` -> `id`) para os códigos ISO-639-3 correspondentes usados no FreeDict.
     */
    fun iso3CodesForLocale(locale: Locale): Set<String> {
        val rawLang = locale.language.trim().lowercase(Locale.ROOT)
        if (rawLang.isEmpty()) return emptySet()
        val normalizedIso1 = when (rawLang) {
            "iw" -> "he"
            "in" -> "id"
            "ji" -> "yi"
            else -> rawLang
        }
        val matches = LinkedHashSet<String>()
        if (ISO3_MAP.containsKey(normalizedIso1)) {
            matches.add(normalizedIso1)
        }
        for ((iso3, info) in ISO3_MAP) {
            if (info.iso639_1 == normalizedIso1) {
                matches.add(iso3)
            }
        }
        return matches
    }
}
