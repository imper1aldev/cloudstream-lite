package com.lagradost.cloudstream3

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.media3.common.Player
import androidx.test.platform.app.InstrumentationRegistry
import com.lagradost.cloudstream3.ui.subtitles.normalizeSubtitleLanguage
import com.lagradost.cloudstream3.ui.subtitles.SUBTITLE_AUTO_SELECT_KEY
import com.lagradost.cloudstream3.ui.subtitles.SUBTITLE_SELECTION_AUTO
import com.lagradost.cloudstream3.ui.subtitles.SUBTITLE_SELECTION_NONE
import com.lagradost.cloudstream3.ui.subtitles.subtitleSelectionPreference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.UUID

class NexoSubtitlePreferenceTest {
    @Test fun missingLegacyAndNewPreferencesShareTheSameStore() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val isolatedName = "subtitle-test-${UUID.randomUUID()}"
        val context = object : ContextWrapper(app) {
            override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences =
                super.getSharedPreferences(isolatedName, mode)
        }
        val preference = context.subtitleSelectionPreference()
        val storage = context.getSharedPreferences(isolatedName, Context.MODE_PRIVATE)
        try {
            assertEquals(SUBTITLE_SELECTION_AUTO, preference.get())
            storage.edit().putString(SUBTITLE_AUTO_SELECT_KEY, "\"Ninguno\"").commit()
            assertEquals(SUBTITLE_SELECTION_NONE, preference.get())
            storage.edit().putString(SUBTITLE_AUTO_SELECT_KEY, "en").commit()
            assertEquals("en", preference.get())
            preference.set(SUBTITLE_SELECTION_NONE)
            assertEquals(SUBTITLE_SELECTION_NONE, context.subtitleSelectionPreference().get())
            preference.set("es-419")
            assertEquals("es-419", context.subtitleSelectionPreference().get())
        } finally {
            app.deleteSharedPreferences(isolatedName)
        }
    }

    @Test fun embeddedSubtitleChangesOnTheActivePlayer() {
        val args = InstrumentationRegistry.getArguments()
        val mediaPort = args.getString("precachingProbePort")?.toIntOrNull()
        assumeTrue("Requires the local embedded subtitles sample", args.getString("embeddedSubtitleProbe") == "true" && mediaPort != null)
        LiteProgressivePlaybackTest.Fixture(realPlayer = true).use { fixture ->
            val preferenceField = fixture.fragment.javaClass.getDeclaredField("subtitleSelection").apply { isAccessible = true }
            fixture.scenario.onActivity { preferenceField.set(fixture.fragment, "es") }
            fixture.emit("LAT", url = "http://127.0.0.1:$mediaPort/initial/subtitle-probe/mp4/embedded.mp4")
            fixture.await(8_000) {
                var selected = false
                fixture.scenario.onActivity {
                    val tracks = fixture.fragment.player.getVideoTracks()
                    selected = tracks.currentTextTracks.any { normalizeSubtitleLanguage(it.language) == "es" }
                }
                selected
            }
            var active: Player? = null
            fixture.scenario.onActivity {
                active = requireNotNull(fixture.fragment.playerView?.player)
                preferenceField.set(fixture.fragment, SUBTITLE_SELECTION_NONE)
                fixture.fragment.onTracksInfoChanged()
            }
            fixture.await(8_000) {
                var disabled = false
                fixture.scenario.onActivity {
                    assertSame(active, fixture.fragment.playerView?.player)
                    disabled = fixture.fragment.player.getVideoTracks().currentTextTracks.isEmpty()
                }
                disabled
            }
        }
    }
}
