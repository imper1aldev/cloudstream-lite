package com.lagradost.cloudstream3.ui.subtitles

import com.lagradost.cloudstream3.utils.SubtitleHelper.languages
import java.util.Locale

internal const val SUBTITLE_SELECTION_AUTO = "auto"
internal const val SUBTITLE_SELECTION_NONE = "none"

private val knownSubtitleLanguages = languages.mapTo(mutableSetOf()) { it.IETF_tag.substringBefore('-').lowercase(Locale.ROOT) }
private val unknownLanguageTags = setOf("und", "mul", "zxx", "mis", "unk")
private val explicitSpanishSourceTags = setOf("LAT", "CAST", "SPA")

private val languageAliases = buildMap {
    for (language in languages) {
        for (alias in listOf(language.ISO_639_1, language.ISO_639_2_B, language.ISO_639_3, language.openSubtitles)) {
            if (alias.isNotBlank() && '-' !in alias) {
                putIfAbsent(alias.lowercase(Locale.ROOT), language.IETF_tag.lowercase(Locale.ROOT))
            }
        }
    }
}

internal fun normalizeSubtitleLanguage(value: String?): String? {
    val tag = value?.trim()?.replace('_', '-')?.lowercase(Locale.ROOT) ?: return null
    val canonical = languageAliases[tag] ?: tag
    val locale = runCatching { Locale.Builder().setLanguageTag(canonical).build() }.getOrNull() ?: return null
    val primary = locale.language.takeIf { it.length in 2..3 && it !in unknownLanguageTags }
        ?: return null
    val normalized = locale.toLanguageTag().lowercase(Locale.ROOT)
    return (languageAliases[primary]?.substringBefore('-') ?: primary) + normalized.removePrefix(primary)
}

internal fun normalizeSubtitleSelection(value: String?): String {
    val token = value?.trim()?.removeSurrounding("\"")?.trim() ?: return SUBTITLE_SELECTION_AUTO
    return when (token.lowercase(Locale.ROOT)) {
        "", "none" -> SUBTITLE_SELECTION_NONE
        "auto", "automatic" -> SUBTITLE_SELECTION_AUTO
        // The legacy list also saved translated equivalents of "None" as display text.
        else -> normalizeSubtitleLanguage(token)?.takeIf { it.substringBefore('-') in knownSubtitleLanguages }
            ?: SUBTITLE_SELECTION_NONE
    }
}

internal fun chooseSubtitleLanguage(
    preference: String?,
    interfaceLocale: String,
    activeAudioLanguage: String?,
    explicitSourceAudio: String?,
): String? = when (val selection = normalizeSubtitleSelection(preference)) {
    SUBTITLE_SELECTION_NONE -> null
    SUBTITLE_SELECTION_AUTO -> {
        val interfaceLanguage = normalizeSubtitleLanguage(interfaceLocale)
        val audio = normalizeSubtitleLanguage(activeAudioLanguage)
            ?: "es".takeIf { explicitSourceAudio in explicitSpanishSourceTags }
        interfaceLanguage.takeUnless { it?.substringBefore('-') == "es" && audio?.substringBefore('-') == "es" }
    }
    else -> selection
}

internal fun subtitleLanguageRank(candidate: String?, requested: String): Int {
    val language = normalizeSubtitleLanguage(candidate) ?: return 0
    if (language == requested) return 2
    val candidateLocale = Locale.forLanguageTag(language)
    val requestedLocale = Locale.forLanguageTag(requested)
    if (candidateLocale.language != requestedLocale.language) return 0
    if (candidateLocale.script.isNotEmpty() && requestedLocale.script.isNotEmpty() &&
        candidateLocale.script != requestedLocale.script
    ) return 0
    return 1
}
