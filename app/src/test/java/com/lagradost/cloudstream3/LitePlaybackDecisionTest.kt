package com.lagradost.cloudstream3

import com.lagradost.cloudstream3.ui.lite.*
import org.junit.Assert.*
import org.junit.Test

class LitePlaybackDecisionTest {
    @Test fun documentedLatUsesOneFiveSecondBudget() {
        val timing = LiteAudioTiming()
        assertNull(timing.startDeadline(900, hasFallback = false, documentedLat = true))
        assertEquals(6_000L, timing.startDeadline(1_000, hasFallback = true, documentedLat = true))
        assertEquals(6_000L, timing.startDeadline(5_500, hasFallback = true, preparingLatSince = 5_400))
    }

    @Test fun lateCatalogResultCannotExtendAnUnknownAttempt() {
        val timing = LiteAudioTiming()
        assertEquals(3_000L, timing.startDeadline(1_000, hasFallback = true))
        assertEquals(3_000L, timing.startDeadline(2_500, hasFallback = true, documentedLat = true))
    }

    @Test fun identicalLinksStartInLatOnlyWhenTheDocumentedWindowIsOpen() {
        val cast = LiteCandidate("cast", parseLiteLinkName("[A][CAST] Test"), 1080)
        val lat = LiteCandidate("lat", parseLiteLinkName("[A][LAT] Test"), 720)
        fun selectedAtTwoSeconds(documentedLat: Boolean): String? {
            val timing = LiteAudioTiming()
            val deadline = timing.startDeadline(100, hasFallback = true, documentedLat = documentedLat)!!
            return chooseLiteStart(listOf(cast), false, false, fallbackAllowed = 2_100 >= deadline)
        }
        assertEquals("cast", selectedAtTwoSeconds(false))
        assertNull(selectedAtTwoSeconds(true))
        assertEquals("lat", chooseLiteStart(listOf(cast, lat), false, false))
        assertEquals("cast", chooseLiteStart(listOf(cast), true, false))
    }

    @Test fun finalUpgradeUsesExistingRankingWithinTheActiveAudio() {
        val current = LiteCandidate("current", parseLiteLinkName("[A][CAST] Voe"), 720)
        val sameAudio = current.copy(id = "same", quality = 1080)
        val otherAudio = LiteCandidate("lat", parseLiteLinkName("[A][LAT] Voe"), 2160)
        val failed = sameAudio.copy(id = "failed", quality = 2160, failed = true)
        assertEquals("same", chooseLiteUpgrade(listOf(current, otherAudio, sameAudio, failed), current.id))
        assertNull(chooseLiteUpgrade(listOf(current, otherAudio), current.id))
    }

    @Test fun finalUpgradeRequiresAnObjectiveImprovementAndKnownAudio() {
        val current = LiteCandidate("current", parseLiteLinkName("[A][LAT] Zulu"), 1080, startupMs = 500)
        val faster = current.copy(id = "faster", startupMs = 100)
        val unmeasured = current.copy(id = "unmeasured", info = parseLiteLinkName("[A][LAT] Alpha"), startupMs = null)
        assertEquals("faster", chooseLiteUpgrade(listOf(current, faster), current.id))
        assertNull(chooseLiteUpgrade(listOf(current, faster, unmeasured), current.id))
        val unknown = current.copy(info = parseLiteLinkName("[A][UNK] Zulu"))
        assertNull(chooseLiteUpgrade(listOf(unknown, unknown.copy(id = "high", quality = 2160)), unknown.id))
    }

    @Test fun fallbackStartsAtTwoSecondsEvenWhileSourcesContinue() {
        val timing = LiteAudioTiming()
        assertNull(timing.startDeadline(100, hasFallback = false))
        assertEquals(3_000L, timing.startDeadline(1_000, hasFallback = true))
        assertEquals(3_000L, timing.startDeadline(2_900, hasFallback = true))
        val cast = LiteCandidate("cast", parseLiteLinkName("[A][CAST] Voe"), 1080)
        assertEquals("cast", chooseLiteStart(listOf(cast), false, false, fallbackAllowed = true))
    }

    @Test fun onlyTimelyLatPreparationExtendsTheOriginalDeadline() {
        val timing = LiteAudioTiming()
        timing.startDeadline(1_000, hasFallback = true)
        assertEquals(6_000L, timing.startDeadline(2_500, hasFallback = true, preparingLatSince = 2_400))
        assertEquals(3_000L, timing.startDeadline(3_400, hasFallback = true, preparingLatSince = 3_100))
        assertEquals(3_000L, timing.startDeadline(3_450, hasFallback = true))
        val korean = LiteCandidate("ko", parseLiteLinkName("[A][KOR] Voe"), 1080)
        val lat = LiteCandidate("lat", parseLiteLinkName("[A][LAT] Voe"), 720)
        assertNull(chooseLiteStart(listOf(korean, lat), false, false, preparingLatId = "lat"))
        assertEquals("ko", chooseLiteStart(listOf(korean, lat), false, false,
            fallbackAllowed = true, preparingLatId = "lat"))
        assertEquals("lat", chooseLiteStart(listOf(korean, lat), true, false, preparingLatId = "lat"))
    }

    @Test fun lateSwitchWindowBeginsAtFirstFrameAndCannotBeReused() {
        val timing = LiteAudioTiming()
        assertFalse(timing.canSwitch(1_000))
        timing.firstFrame(2_000)
        timing.firstFrame(4_000)
        assertTrue(timing.canSwitch(6_999))
        assertFalse(timing.canSwitch(7_000))
        timing.closeSwitch()
        assertFalse(timing.canSwitch(3_000))
    }

    @Test fun waitsForLatAndFallsBackOnlyAtCompletion() {
        val cast = LiteCandidate("cast", parseLiteLinkName("[A][CAST] Voe"), 1080)
        val lat = LiteCandidate("lat", parseLiteLinkName("[A][LAT] Voe"), 720)
        assertNull(chooseLiteStart(listOf(cast), false, false))
        assertEquals("lat", chooseLiteStart(listOf(cast, lat), false, false))
        assertEquals("cast", chooseLiteStart(listOf(cast), true, false))
        assertNull(chooseLiteStart(listOf(lat), false, true))
        assertNull(chooseLiteStart(listOf(lat), true, true))
        assertNull(chooseLiteStart(emptyList(), false, false))
        assertNull(chooseLiteStart(emptyList(), true, false))
        val sub = LiteCandidate("sub", parseLiteLinkName("[A][SUB] Voe"), 720)
        val unknown = LiteCandidate("unknown", parseLiteLinkName("[A][UNK] Voe"), 1080)
        assertNull(chooseLiteStart(listOf(sub, unknown), false, false))
        assertEquals("unknown", chooseLiteStart(listOf(sub, unknown), true, false))
    }

    @Test fun failedCandidatesAreNeverAutomaticallySelected() {
        val failed = LiteCandidate("failed", parseLiteLinkName("[A][LAT] Voe"), 1080, failed = true)
        val cast = LiteCandidate("cast", parseLiteLinkName("[A][CAST] Voe"), 720)
        repeat(2) {
            assertNull(chooseLiteStart(listOf(failed), false, false))
            assertNull(chooseLiteStart(listOf(failed), true, false))
            assertNull(chooseLiteStart(listOf(failed, cast), false, false))
            assertEquals("cast", chooseLiteStart(listOf(failed, cast), true, false))
        }
    }

    @Test fun animeAv1SubAndDubWaitForCompletionBecauseNeitherIsLatAudio() {
        val sub = LiteCandidate("sub", parseLiteLinkName("[AnimeAv1][SUB] HLS"), 1080)
        val dub = LiteCandidate("dub", parseLiteLinkName("[AnimeAv1][DUB] HLS"), 720)
        listOf(sub, dub).forEach {
            assertNull(chooseLiteStart(listOf(it), false, false))
            assertEquals(it.id, chooseLiteStart(listOf(it), true, false))
        }
        assertEquals("dub", chooseLiteStart(listOf(sub, dub), true, false))
    }

    @Test fun automaticStartUsesTheSameRankingAsTheSelector() {
        val high = LiteCandidate("high", parseLiteLinkName("[A][LAT] Voe"), 1080)
        val degraded = high.copy(id = "degraded", quality = 2160, degraded = true)
        val low = high.copy(id = "low", quality = 720)
        assertEquals("high", chooseLiteStart(listOf(low, degraded, high), false, false))
    }

    @Test fun onlyNexoStreamInSupportedLayoutsUsesLitePlayback() {
        assertTrue(usesLitePlayback(true, "NexoStream"))
        assertFalse(usesLitePlayback(false, "NexoStream"))
        assertFalse(usesLitePlayback(true, "OtherProvider"))
        assertFalse(usesLitePlayback(true, null))
        assertFalse(usesLitePlayback(true, ""))
        assertFalse(usesLitePlayback(true, "content://local/video"))
        assertFalse(usesLitePlayback(true, "file:///local/video.mp4"))
    }
}
