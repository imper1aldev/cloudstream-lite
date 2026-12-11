package com.lagradost.cloudstream3

import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import androidx.lifecycle.ViewModelProvider
import androidx.media3.common.Player
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.lagradost.cloudstream3.tv.NexoTvTestEnvironment
import com.lagradost.cloudstream3.ui.lite.LitePlayerProbeActivity
import com.lagradost.cloudstream3.ui.player.GeneratorPlayer
import com.lagradost.cloudstream3.ui.player.PlayerGeneratorViewModel
import com.lagradost.cloudstream3.ui.player.RepoLinkGenerator
import com.lagradost.cloudstream3.ui.result.buildResultEpisode
import com.lagradost.cloudstream3.utils.DataStoreHelper
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.newExtractorLink
import com.lagradost.cloudstream3.utils.videoskip.SkipStamp
import com.lagradost.cloudstream3.utils.videoskip.SkipType
import com.lagradost.cloudstream3.utils.videoskip.VideoSkipStamp
import com.lagradost.cloudstream4.AppSettings
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

class NexoNextEpisodePlayerTest {
    private class Provider(private val media: LiteRealPlayerSwitchTest.MediaServer) : MainAPI() {
        override var name = "NexoStream"
        override var mainUrl = "https://next-episode-fixture.invalid"
        val extracted = CopyOnWriteArrayList<String>()

        override suspend fun loadLinks(data: String, isCasting: Boolean, subtitleCallback: (SubtitleFile) -> Unit,
            callback: (ExtractorLink) -> Unit): Boolean {
            extracted.add(data)
            callback(newExtractorLink(name, "[Fixture][LAT] Server", media.url(data), ExtractorLinkType.VIDEO) { quality = 1080 })
            return true
        }
    }

    private class Session(val scenario: ActivityScenario<LitePlayerProbeActivity>, val layout: Int) {
        lateinit var fragment: GeneratorPlayer
        lateinit var model: PlayerGeneratorViewModel

        fun await(message: String, timeout: Long = 15_000, check: (LitePlayerProbeActivity, Player?) -> Boolean) {
            val deadline = SystemClock.elapsedRealtime() + timeout
            do {
                var ready = false
                scenario.onActivity { ready = check(it, fragment.playerView?.player) }
                if (ready) return
                SystemClock.sleep(75)
            } while (SystemClock.elapsedRealtime() < deadline)
            throw AssertionError(message)
        }

        fun seekWithCredits(ended: AtomicBoolean? = null) {
            scenario.onActivity {
                val player = checkNotNull(fragment.playerView?.player)
                assertEquals(60_000, player.duration)
                model.modifyState {
                    set(listOf(VideoSkipStamp(SkipStamp(SkipType.Credits, 41_000, 60_000, reportedEnd = true), true, "fixture")))
                }
                if (ended != null) player.addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(playbackState: Int) {
                        if (playbackState == Player.STATE_ENDED) ended.set(true)
                    }
                })
                player.seekTo(39_300)
            }
        }
    }

    private fun fixture(autoplay: Boolean, test: (Session, Provider, Int) -> Unit) {
        val layout = InstrumentationRegistry.getArguments().getString("nexo_tv_layout")?.toInt() ?: 0
        LiteRealPlayerSwitchTest.MediaServer().use { media ->
            val provider = Provider(media)
            NexoTvTestEnvironment(provider, layout).use { env ->
                val settings = AppSettings(env.context).player
                val previousPause = settings.startPaused.get()
                val previousAuto = settings.autoPlayEnabled.get()
                val previousSkip = settings.skipOpEnabled.get()
                settings.startPaused.set(false)
                settings.autoPlayEnabled.set(autoplay)
                settings.skipOpEnabled.set(false)
                val parentId = -2700100
                val videos = (1..3).map { number ->
                    buildResultEpisode("Fixture", name = "Fixture episode $number", episode = number,
                        season = 1, data = "ep$number", apiName = provider.name, id = parentId - number,
                        index = number - 1, tvType = TvType.TvSeries, parentId = parentId)
                }
                val page = runBlocking { provider.newTvSeriesLoadResponse("Fixture", provider.mainUrl, TvType.TvSeries, emptyList()) }
                val generator = RepoLinkGenerator(videos, page)
                try {
                    ActivityScenario.launch(LitePlayerProbeActivity::class.java).use { scenario ->
                        val session = Session(scenario, layout)
                        scenario.onActivity { activity ->
                            session.fragment = GeneratorPlayer().apply { arguments = GeneratorPlayer.newInstance(generator, 0) }
                            activity.supportFragmentManager.beginTransaction()
                                .add(android.R.id.content, session.fragment, "next-episode-fixture").commitNow()
                            session.model = ViewModelProvider(session.fragment)[PlayerGeneratorViewModel::class.java]
                        }
                        session.await("The first episode did not start") { _, player ->
                            player?.isPlaying == true && player.duration == 60_000L
                        }
                        test(session, provider, parentId)
                    }
                } finally {
                    settings.startPaused.set(previousPause)
                    settings.autoPlayEnabled.set(previousAuto)
                    settings.skipOpEnabled.set(previousSkip)
                    videos.forEach { RepoLinkGenerator.cache.remove(it.apiName to it.id) }
                }
            }
        }
    }

    @Test fun openingCanBeSkippedOrCancelledWithoutChangingEpisode() = fixture(false) { session, _, _ ->
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val settings = AppSettings(context).player
        val enabled = settings.autoSkipEnabled.get()
        val seconds = settings.autoSkipCountdown.get()
        try {
            settings.autoSkipEnabled.set(true)
            settings.autoSkipCountdown.set(2)
            val opening = VideoSkipStamp(SkipStamp(SkipType.Opening, 5_000, 26_000), false, "fixture")
            session.scenario.onActivity { session.model.modifyState { set(listOf(opening)) } }
            session.await("The opening was not skipped on episode one", 12_000) { _, player ->
                player?.currentMediaItem?.localConfiguration?.uri?.path == "/ep1" && player.currentPosition >= 26_000
            }
            session.scenario.onActivity { session.fragment.playerView?.player?.seekTo(2_000) }
            session.await("The opening shortcut did not return after seeking back") { activity, player ->
                player?.currentPosition in 5_000L..8_000L &&
                    activity.findViewById<View>(R.id.skip_chapter_button).isShown
            }
            if (session.layout == 1) {
                InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_DPAD_UP)
            } else {
                session.scenario.onActivity { session.fragment.onSingleTap() }
            }
            session.await("The cancelled countdown skipped the opening") { _, player ->
                player?.currentPosition in 10_000L..20_000L
            }
        } finally {
            settings.autoSkipEnabled.set(enabled)
            settings.autoSkipCountdown.set(seconds)
        }
    }

    @Test fun previousEpisodeReturnsFromTwoToOne() = fixture(false) { session, _, _ ->
        session.scenario.onActivity { session.fragment.nextEpisode() }
        session.await("Episode two did not start") { _, player ->
            player?.isPlaying == true && player.currentMediaItem?.localConfiguration?.uri?.path == "/ep2"
        }
        session.scenario.onActivity { session.fragment.prevEpisode() }
        session.await("Previous opened the wrong episode") { _, player ->
            player?.isPlaying == true && player.currentMediaItem?.localConfiguration?.uri?.path == "/ep1"
        }
    }

    @Test fun precachesBeforeCreditsAndCountdownReusesTheNextLinks() = fixture(true) { session, provider, parentId ->
        val reachedNaturalEnd = AtomicBoolean()
        session.seekWithCredits(reachedNaturalEnd)
        session.await("The next episode was not extracted before credits", timeout = 3_000) { _, player ->
            "ep2" in provider.extracted && (player?.currentPosition ?: Long.MAX_VALUE) < 41_000
        }
        session.await("The countdown did not become visible") { activity, _ ->
            activity.findViewById<View>(R.id.next_episode_timer)?.isShown == true
        }
        session.await("The countdown did not open episode two", timeout = 13_000) { _, player ->
            player?.isPlaying == true && player.currentMediaItem?.localConfiguration?.uri?.path == "/ep2"
        }
        assertFalse("Episode two opened only after the natural end", reachedNaturalEnd.get())
        assertEquals(listOf("ep1", "ep2"), provider.extracted.toList())
        assertEquals(parentId - 2, DataStoreHelper.getLastWatched(parentId)?.episodeId)
    }

    @Test fun creditsCardSupportsExplicitNextWithAutoplayOff() = fixture(false) { session, provider, _ ->
        session.seekWithCredits()
        if (session.layout == 1) {
            session.await("Could not show playback controls just before the card") { _, player ->
                if ((player?.currentPosition ?: 0L) < 44_500) false
                else {
                    if (session.fragment.isUIShowing()) session.fragment.onSingleTap()
                    session.fragment.onSingleTap()
                    session.fragment.isUIShowing()
                }
            }
        }
        session.await("The manual next-episode action is missing") { activity, _ ->
            activity.findViewById<View>(R.id.next_episode_play)?.isShown == true
        }
        session.scenario.onActivity { activity ->
            assertFalse(activity.findViewById<View>(R.id.next_episode_timer).isShown)
            if (session.layout == 1) assertTrue(session.fragment.isUIShowing())
            else assertTrue(activity.findViewById<View>(R.id.next_episode_play).performClick())
        }
        if (session.layout == 1) {
            session.await("Focus did not enter the card when playback controls hid") { activity, _ ->
                !session.fragment.isUIShowing() && activity.currentFocus?.id == R.id.next_episode_play
            }
            InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
        }
        session.await("The next-episode action did not start playback") { _, player ->
            player?.isPlaying == true && player.currentMediaItem?.localConfiguration?.uri?.path == "/ep2"
        }
        assertEquals(listOf("ep1", "ep2"), provider.extracted.toList())
    }

    @Test fun floatingNextStaysHiddenBeforeDuringAndAfterTheCard() = fixture(false) { session, _, _ ->
        val shortcut = if (session.layout == 1) R.id.player_go_forward else R.id.player_skip_episode
        val timedNext = VideoSkipStamp(SkipStamp(SkipType.Credits, 41_000, 60_000, reportedEnd = true), true, "fixture")
        session.seekWithCredits()
        session.await("Playback did not reach the credits") { _, player ->
            (player?.currentPosition ?: 0) >= 44_200
        }
        session.scenario.onActivity { activity ->
            if (session.fragment.isUIShowing()) session.fragment.onSingleTap()
            session.fragment.onSingleTap()
            val oldNext = activity.findViewById<View>(shortcut)
            assertTrue("The manual shortcut must be available before the card", oldNext.isShown)
            session.fragment.onTimestamp(timedNext)
            assertFalse("The floating shortcut preceded the card", activity.findViewById<View>(R.id.skip_chapter_button).isShown)
            if (session.layout == 1) assertTrue(oldNext.requestFocus())
        }
        session.await("The card did not appear") { activity, _ -> activity.findViewById<View>(R.id.next_episode_play)?.isShown == true }
        session.scenario.onActivity { activity ->
            val oldNext = activity.findViewById<View>(shortcut)
            val chapter = activity.findViewById<View>(R.id.skip_chapter_button)
            assertTrue("Controls must still be visible to verify the replacement", session.fragment.isUIShowing())
            assertFalse("The manual shortcut duplicated the card", oldNext.isShown)
            assertFalse("The timed shortcut duplicated the card", chapter.isShown)
            if (session.layout == 1) assertTrue(activity.findViewById<View>(R.id.next_episode_play).hasFocus())

            session.fragment.onTimestamp(timedNext)
            assertFalse("A new timestamp brought back the duplicate", chapter.isShown)
            val recap = VideoSkipStamp(SkipStamp(SkipType.Recap, 43_000, 47_000), false, "fixture")
            session.fragment.onTimestamp(recap)
            assertTrue("The card hid an unrelated skip action", chapter.isShown)

            activity.findViewById<View>(R.id.next_episode_dismiss).performClick()
            assertFalse(activity.findViewById<View>(R.id.next_episode_play).isShown)
            assertTrue("Dismissing the card did not restore the manual shortcut", oldNext.isShown)
            session.fragment.onTimestamp(timedNext)
            assertFalse("The floating shortcut returned after dismissing the card", chapter.isShown)
        }
    }

    @Test fun aMismatchedCreditMarkerFallsBackToAutomaticAdvanceAtTheEnd() = fixture(true) { session, _, _ ->
        session.scenario.onActivity { activity ->
            val mismatched = VideoSkipStamp(SkipStamp(SkipType.Credits, 41_000, 50_000, reportedEnd = true), true, "fixture")
            session.model.modifyState { set(listOf(mismatched)) }
            session.fragment.onTimestamp(mismatched)
            assertFalse("Mismatched credits resurrected the floating shortcut", activity.findViewById<View>(R.id.skip_chapter_button).isShown)
            checkNotNull(session.fragment.playerView?.player).seekTo(54_500)
        }
        session.await("Playback did not finish the current episode before advancing") { activity, player ->
            player?.currentMediaItem?.localConfiguration?.uri?.path == "/ep1" && player.currentPosition >= 58_000 &&
                activity.findViewById<View>(R.id.next_episode_play)?.isShown != true
        }
        session.await("The normal end-of-episode advance stopped working") { _, player ->
            player?.isPlaying == true && player.currentMediaItem?.localConfiguration?.uri?.path == "/ep2"
        }
    }
}
