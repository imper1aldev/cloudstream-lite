package com.lagradost.cloudstream3

import com.lagradost.cloudstream3.ui.subtitles.SUBTITLE_SELECTION_AUTO
import com.lagradost.cloudstream3.ui.subtitles.SUBTITLE_SELECTION_NONE
import com.lagradost.cloudstream3.ui.subtitles.chooseSubtitleLanguage
import com.lagradost.cloudstream3.ui.subtitles.normalizeSubtitleSelection
import com.lagradost.cloudstream3.ui.subtitles.subtitleLanguageRank
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NexoSubtitleSelectionPolicyTest {
    @Test
    fun readsLegacyAndCurrentPreferences() {
        assertEquals(SUBTITLE_SELECTION_AUTO, normalizeSubtitleSelection(null))
        assertEquals(SUBTITLE_SELECTION_AUTO, normalizeSubtitleSelection("Auto"))
        assertEquals(SUBTITLE_SELECTION_NONE, normalizeSubtitleSelection("\"None\""))
        assertEquals(SUBTITLE_SELECTION_NONE, normalizeSubtitleSelection(""))
        assertEquals(SUBTITLE_SELECTION_NONE, normalizeSubtitleSelection("\"\""))
        assertEquals(SUBTITLE_SELECTION_NONE, normalizeSubtitleSelection("\"Ninguno\""))
        assertEquals("en", normalizeSubtitleSelection("\"en\""))
        assertEquals("es-419", normalizeSubtitleSelection("es-419"))
    }

    @Test
    fun spanishInterfaceAndSpanishAudioDisableAutomaticSubtitles() {
        assertNull(chooseSubtitleLanguage(SUBTITLE_SELECTION_AUTO, "es-MX", "spa", "ENG"))
        assertNull(chooseSubtitleLanguage(null, "es-ES", "es-419", null))
        assertEquals("es-mx", chooseSubtitleLanguage(null, "es-MX", "en-US", "LAT"))
    }

    @Test
    fun usesExplicitSourceTagWhenActiveLanguageIsUnknown() {
        assertNull(chooseSubtitleLanguage(null, "es-MX", "und", "LAT"))
        assertNull(chooseSubtitleLanguage(null, "es-ES", null, "CAST"))
        assertEquals("es-mx", chooseSubtitleLanguage(null, "es-MX", null, "SUB"))
        assertEquals("es-mx", chooseSubtitleLanguage(null, "es-MX", "und", null))
    }

    @Test
    fun englishAndOtherInterfacesFollowTheirLanguage() {
        assertEquals("en-us", chooseSubtitleLanguage(null, "en-US", "en-US", null))
        assertEquals("pt-br", chooseSubtitleLanguage(null, "pt-BR", "es", null))
        assertEquals("ko-kr", chooseSubtitleLanguage(null, "ko-KR", "kor", null))
    }

    @Test
    fun aSavedLanguageOrNoneOverridesTheAutomaticDecision() {
        assertEquals("en", chooseSubtitleLanguage("en", "es-MX", "es-MX", "LAT"))
        assertEquals("es-419", chooseSubtitleLanguage("es-419", "es-MX", "spa", "LAT"))
        assertNull(chooseSubtitleLanguage("None", "en-US", "es", null))
    }

    @Test
    fun exactLanguageVariantsOutrankGenericMatchAndDifferentLanguagesAreIgnored() {
        assertTrue(subtitleLanguageRank("eng", "en-US") > 0)
        assertTrue(subtitleLanguageRank("es-419", "es-419") > subtitleLanguageRank("es", "es-419"))
        assertEquals(0, subtitleLanguageRank("en", "es-419"))
        assertEquals(0, subtitleLanguageRank("zh-hans", "zh-hant-TW"))
        assertEquals(0, subtitleLanguageRank("und", "en"))
    }
}
