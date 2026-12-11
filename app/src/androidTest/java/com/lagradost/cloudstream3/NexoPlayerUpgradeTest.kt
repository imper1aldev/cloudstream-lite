package com.lagradost.cloudstream3

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import com.lagradost.cloudstream4.PlayerPreferences
import com.lagradost.cloudstream4.SoftwareDecoding
import com.mihon.common.preference.AndroidPreferenceStore
import org.junit.Assert.assertEquals
import org.junit.Test

class NexoPlayerUpgradeTest {
    @Test fun oldDecoderChoicesSurviveUntilTheUserOverridesEachTrack() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = ctx.getSharedPreferences("decoder-upgrade-test", Context.MODE_PRIVATE)
        val automatic = SoftwareDecoding.Automatic
        val hardware = SoftwareDecoding.Hardware
        val preferHardware = SoftwareDecoding.HardwareThenSoftware
        val preferSoftware = SoftwareDecoding.SoftwareThenHardware
        val cases = mapOf(-1 to (automatic to automatic), 0 to (preferHardware to preferHardware),
            1 to (hardware to hardware), 2 to (preferSoftware to preferSoftware),
            3 to (hardware to preferSoftware), 4 to (hardware to preferHardware))
        try {
            for ((old, expected) in cases) {
                prefs.edit().clear().putInt("software_decoding_key2", old).commit()
                val settings = PlayerPreferences(AndroidPreferenceStore(prefs))
                assertEquals(expected.first, settings.videoSoftwareDecoding.get())
                assertEquals(expected.second, settings.audioSoftwareDecoding.get())
                settings.audioSoftwareDecoding.set(automatic)
                assertEquals(automatic, PlayerPreferences(AndroidPreferenceStore(prefs)).audioSoftwareDecoding.get())
                assertEquals(expected.first, settings.videoSoftwareDecoding.get())
            }
        } finally {
            prefs.edit().clear().commit()
        }
    }
}
