package com.lagradost.cloudstream3

import com.lagradost.cloudstream3.ui.lite.NexoCredits
import com.lagradost.cloudstream3.ui.lite.NexoNextEpisodeCountdown
import com.lagradost.cloudstream3.ui.lite.corroborateNexoCredits
import com.lagradost.cloudstream3.ui.lite.findNexoCredits
import com.lagradost.cloudstream3.ui.lite.nexoNextPreloadPosition
import com.lagradost.cloudstream3.utils.videoskip.SkipStamp
import com.lagradost.cloudstream3.utils.videoskip.SkipType
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class NexoNextEpisodePolicyTest {
    @Test fun preloadsBeforeCreditedEndOrInTheLastFiveMinutes() {
        assertEquals(1_190_000L, nexoNextPreloadPosition(1_440_000, NexoCredits(1_310_000, 1_439_000)))
        assertEquals(650_000L, nexoNextPreloadPosition(1_000_000, NexoCredits(670_000, 1_000_000)))
        assertEquals(1_152_000L, nexoNextPreloadPosition(1_440_000, null))
        assertEquals(2_700_000L, nexoNextPreloadPosition(3_000_000, null))
        assertNull(nexoNextPreloadPosition(-1, null))
    }

    @Test fun requiresExplicitTerminalTimingThatMatchesTheCurrentStream() {
        val stamp = SkipStamp(SkipType.Credits, 900_000, 998_000, reportedEnd = true)
        assertEquals(NexoCredits(900_000, 998_000), findNexoCredits(listOf(stamp), 1_000_000))
        assertNull(findNexoCredits(listOf(stamp.copy(reportedEnd = false)), 1_000_000))
        assertNull(findNexoCredits(listOf(stamp), 1_030_000))
        assertNull(findNexoCredits(listOf(stamp.copy(reportedDurationMs = 1_020_000)), 1_000_000))
        assertNull(findNexoCredits(listOf(stamp.copy(type = SkipType.MixedEnding)), 1_000_000))
        val preview = SkipStamp(SkipType.Preview, 960_000, 990_000)
        assertNull(findNexoCredits(listOf(stamp, preview), 1_000_000))
    }

    @Test fun corroboratesOpenCreditsWithAnExplicitEndOnTheSameCut() = runBlocking {
        val duration = 3_582_000L
        val recap = SkipStamp(SkipType.Recap, 0, 10_000)
        val openCredits = SkipStamp(SkipType.Credits, 3_312_513, duration)
        val alternative = SkipStamp(SkipType.Ending, 3_312_000, duration, reportedEnd = true)

        val corroborated = corroborateNexoCredits(listOf(recap, openCredits), duration) { listOf(alternative) }

        assertEquals(listOf(recap, openCredits.copy(reportedEnd = true)), corroborated)
        assertEquals(NexoCredits(3_312_513, duration), findNexoCredits(corroborated, duration))
    }

    @Test fun keepsOpenCreditsUnverifiedWhenTheOtherCutDisagrees() = runBlocking {
        val duration = 3_582_000L
        val stamps = listOf(SkipStamp(SkipType.Credits, 3_312_513, duration))
        val alternative = SkipStamp(SkipType.Ending, 3_312_000, duration, reportedEnd = true)

        assertSame(stamps, corroborateNexoCredits(stamps, duration) { listOf(alternative.copy(startMs = 3_300_000)) })
        assertSame(stamps, corroborateNexoCredits(stamps, duration) { listOf(alternative.copy(endMs = 3_570_000)) })
    }

    @Test fun doesNotQueryAgainForKnownCreditsOrForAnEndingWithAPreview() = runBlocking {
        val duration = 3_582_000L
        val credits = SkipStamp(SkipType.Credits, 3_312_513, duration)
        val explicit = listOf(credits.copy(reportedEnd = true))
        val withPreview = listOf(credits, SkipStamp(SkipType.Preview, 3_490_000, 3_540_000))

        assertSame(explicit, corroborateNexoCredits(explicit, duration) { error("Explicit credits need no second request") })
        assertSame(withPreview, corroborateNexoCredits(withPreview, duration) { error("A preview already rules out early autoplay") })
    }

    @Test fun waitsForWatchedCreditsAndAnAvailableLinkAndFreezesWhilePaused() {
        val countdown = NexoNextEpisodeCountdown()
        val credits = NexoCredits(900_000, 1_000_000)
        assertNull(countdown.update(credits, 900_000, 0, playing = true, automatic = false))
        assertNull(countdown.update(credits, 904_999, 4_999, playing = true, automatic = false))
        val manual = countdown.update(credits, 905_000, 5_000, playing = true, automatic = false)
        assertNotNull(manual)
        assertNull(manual?.secondsRemaining)
        assertEquals(10, countdown.update(credits, 905_500, 5_500, playing = true, automatic = true)?.secondsRemaining)
        countdown.update(credits, 907_500, 7_500, playing = true, automatic = true)
        assertEquals(8, countdown.update(credits, 907_500, 17_500, playing = false, automatic = true)?.secondsRemaining)
        assertEquals(8, countdown.update(credits, 907_500, 27_500, playing = true, automatic = true)?.secondsRemaining)
        assertTrue(countdown.update(credits, 915_500, 35_500, playing = true, automatic = true)?.advance == true)
        assertFalse(countdown.update(credits, 915_600, 35_600, playing = true, automatic = true)?.advance == true)
    }

    @Test fun seekingRearmsFiveSecondsButDismissalPersistsForTheEpisode() {
        val countdown = NexoNextEpisodeCountdown()
        val credits = NexoCredits(900_000, 1_000_000)
        countdown.update(credits, 900_000, 0, playing = true, automatic = true)
        assertEquals(10, countdown.update(credits, 905_000, 5_000, playing = true, automatic = true)?.secondsRemaining)
        countdown.resetTiming()
        assertNull(countdown.update(credits, 935_000, 6_000, playing = true, automatic = true))
        assertEquals(10, countdown.update(credits, 940_000, 11_000, playing = true, automatic = true)?.secondsRemaining)
        countdown.dismiss()
        countdown.resetTiming()
        assertNull(countdown.update(credits, 941_000, 12_000, playing = true, automatic = true))
    }
}
