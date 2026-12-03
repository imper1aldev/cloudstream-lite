package com.lagradost.cloudstream3

import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.preload.PreCacheHelper
import androidx.media3.ui.PlayerView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.lagradost.cloudstream3.ui.lite.LitePlayerProbeActivity
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/** Controlled experiment. Feed this test the local synthetic media server, via adb reverse. */
@OptIn(UnstableApi::class)
class NexoMediaPrecacheProbeTest {
    private enum class Format(val filename: String, val mime: String) {
        HLS("video.m3u8", MimeTypes.APPLICATION_M3U8),
        DASH("video.mpd", MimeTypes.APPLICATION_MPD),
        MP4("video.mp4", MimeTypes.VIDEO_MP4),
    }

    private enum class Interruption { MissingCandidate, Seek }

    private fun waitFor(timeoutMs: Long, ready: () -> Boolean): Boolean {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        do {
            if (ready()) return true
            SystemClock.sleep(25)
        } while (SystemClock.elapsedRealtime() < deadline)
        return false
    }

    private fun media(base: String, variant: String, run: String, format: Format): MediaItem {
        val uri = "$base/$variant/$run/${format.name.lowercase()}"
        val captions = MediaItem.SubtitleConfiguration.Builder(android.net.Uri.parse("$uri/subs.vtt"))
            .setMimeType(MimeTypes.TEXT_VTT).setLanguage("en").setSelectionFlags(C.SELECTION_FLAG_DEFAULT).build()
        return MediaItem.Builder().setUri("$uri/${format.filename}").setMimeType(format.mime)
            .setSubtitleConfigurations(listOf(captions)).build()
    }

    private fun trial(
        scenario: ActivityScenario<LitePlayerProbeActivity>,
        cache: SimpleCache,
        upstream: DefaultDataSource.Factory,
        base: String,
        format: Format,
        round: Int,
        warm: Boolean,
        interruption: Interruption? = null,
    ) {
        val run = SystemClock.elapsedRealtimeNanos().toString()
        val initialItem = media(base, "initial", run, format)
        val candidate = media(base, if (interruption == Interruption.MissingCandidate) "missing" else "replacement", run, format)
        val initialReady = AtomicBoolean()
        val initialFrame = AtomicLong()
        val initialBuffers = AtomicLong()
        val candidateFrame = AtomicLong()
        val candidateAudio = AtomicLong()
        val candidateCaption = AtomicBoolean()
        val bytes = AtomicLong()
        val warmed = AtomicBoolean()
        val failed = AtomicBoolean()
        val displaced = AtomicBoolean()
        val warmedItem = AtomicReference<MediaItem>()
        var preCache: PreCacheHelper? = null
        var old: ExoPlayer? = null
        var replacement: ExoPlayer? = null
        var playerView: PlayerView? = null
        var position = 0L
        var oldFrameAtCut = 0L
        var preparingCandidate = false
        fun newPlayer(activity: LitePlayerProbeActivity): ExoPlayer {
            val data = CacheDataSource.Factory().setCache(cache).setUpstreamDataSourceFactory(upstream)
            return ExoPlayer.Builder(activity).setMediaSourceFactory(DefaultMediaSourceFactory(data)).build().apply {
                volume = 0f
            }
        }
        try {
            scenario.onActivity { activity ->
                playerView = PlayerView(activity).apply { useController = false }
                activity.setContentView(checkNotNull(playerView))
                old = newPlayer(activity).apply {
                    playerView?.player = this
                    setVideoFrameMetadataListener { _, _, _, _ -> initialFrame.set(SystemClock.elapsedRealtime()) }
                    addListener(object : Player.Listener {
                        override fun onRenderedFirstFrame() { initialReady.set(true) }
                        override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
                            if (preparingCandidate && (reason == Player.DISCONTINUITY_REASON_SEEK ||
                                reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT)) displaced.set(true)
                        }
                        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                            if (preparingCandidate && mediaItem != initialItem) displaced.set(true)
                        }
                        override fun onPlaybackStateChanged(playbackState: Int) {
                            if (initialReady.get() && playbackState == Player.STATE_BUFFERING) initialBuffers.incrementAndGet()
                        }
                    })
                    setMediaItem(initialItem, 6_000)
                    prepare()
                    play()
                }
            }
            assertTrue("The initial source did not render", waitFor(10_000) { initialReady.get() && initialFrame.get() > 0 })

            var warmStart = 0L
            if (warm) {
                scenario.onActivity { activity ->
                    warmStart = checkNotNull(old).currentPosition + 700
                    preparingCandidate = true
                    preCache = PreCacheHelper.Factory(activity, cache, upstream, Looper.getMainLooper())
                        .setListener(object : PreCacheHelper.Listener {
                            override fun onPrepared(originalMediaItem: MediaItem, updatedMediaItem: MediaItem) {
                                warmedItem.set(updatedMediaItem)
                            }
                            override fun onPreCacheProgress(mediaItem: MediaItem, contentLength: Long, bytesDownloaded: Long, percentageDownloaded: Float) {
                                bytes.set(bytesDownloaded)
                                if (bytesDownloaded > 8L * 1024 * 1024) failed.set(true)
                                if (percentageDownloaded >= 99.9f || contentLength > 0 && bytesDownloaded >= contentLength) warmed.set(true)
                            }
                            override fun onPrepareError(mediaItem: MediaItem, error: IOException) { failed.set(true) }
                            override fun onDownloadError(mediaItem: MediaItem, error: IOException) { failed.set(true) }
                        }).create(candidate).also { it.preCache(warmStart, 4_000) }
                    if (interruption == Interruption.Seek) checkNotNull(old).seekTo(warmStart + 3_000)
                }
                val finished = waitFor(5_000) { displaced.get() || failed.get() || (warmed.get() && warmedItem.get() != null) }
                if (!finished || failed.get() || displaced.get()) {
                    if (interruption != null) {
                        assertTrue("The initial stream did not survive $interruption", waitFor(5_000) {
                            var playingInitial = false
                            scenario.onActivity { playingInitial = old?.isPlaying == true && old?.currentMediaItem == initialItem }
                            playingInitial
                        })
                        Log.i("NexoSwitchProbe", "Fallback passed: $interruption")
                        return
                    }
                    Log.i("NexoSwitchProbe", "PROBE,${format.name},$round,warm-skipped,${bytes.get()},${initialBuffers.get()}")
                    return
                }
            }
            check(interruption == null) { "The interrupted candidate was unexpectedly eligible" }
            assertTrue("The previous source never reached the handoff", waitFor(2_000) {
                var ready = false
                scenario.onActivity { ready = checkNotNull(old).currentPosition >= maxOf(6_700, warmStart) }
                ready
            })
            scenario.onActivity {
                position = checkNotNull(old).currentPosition
                if (!warm || (!displaced.get() && position < warmStart + 4_000)) {
                    oldFrameAtCut = initialFrame.get()
                    preCache?.release(false)
                    preCache = null
                    playerView?.player = null
                    old?.release()
                    old = null
                    replacement = newPlayer(it).apply {
                        playerView?.player = this
                        addListener(object : Player.Listener {
                            override fun onRenderedFirstFrame() { candidateFrame.compareAndSet(0, SystemClock.elapsedRealtime()) }
                            override fun onCues(cueGroup: CueGroup) {
                                if (cueGroup.cues.any { cue -> cue.text?.toString() == "Fixture caption" }) candidateCaption.set(true)
                            }
                        })
                        addAnalyticsListener(object : AnalyticsListener {
                            override fun onAudioPositionAdvancing(eventTime: AnalyticsListener.EventTime, playoutStartSystemTimeMs: Long) {
                                candidateAudio.compareAndSet(0, SystemClock.elapsedRealtime())
                            }
                        })
                        setMediaItem(warmedItem.get() ?: candidate, position)
                        prepare()
                        play()
                    }
                }
            }
            if (oldFrameAtCut == 0L) {
                Log.i("NexoSwitchProbe", "PROBE,${format.name},$round,warm-missed-window,${bytes.get()},${initialBuffers.get()}")
                return
            }
            assertTrue("The replacement did not render", waitFor(10_000) { candidateFrame.get() > 0 })
            val continuity = waitFor(3_000) { candidateAudio.get() > 0 && candidateCaption.get() }
            var newPosition = 0L
            scenario.onActivity { newPosition = checkNotNull(replacement).currentPosition }
            assertTrue("The replacement restarted before the handoff position", newPosition >= position - 150)
            val treatment = if (warm) "warm" else "cold"
            Log.i("NexoSwitchProbe", "PROBE,${format.name},$round,$treatment,${candidateFrame.get() - oldFrameAtCut},${candidateAudio.get() - oldFrameAtCut},${bytes.get()},${initialBuffers.get()},$continuity")
        } finally {
            scenario.onActivity {
                preCache?.release(false)
                playerView?.player = null
                old?.release()
                replacement?.release()
            }
        }
    }

    @Test fun measuresHlsDashAndSeekableMp4BeforeChangingSources() {
        val args = InstrumentationRegistry.getArguments()
        val port = args.getString("precachingProbePort")?.toIntOrNull()
        assumeTrue("This probe requires a synthetic media server", port != null && port in 1024..65535)
        val rounds = (args.getString("precachingProbeRounds")?.toIntOrNull() ?: 4).coerceIn(1, 20)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val folder = File(context.cacheDir, "switch-probe-${SystemClock.elapsedRealtimeNanos()}")
        val cache = SimpleCache(folder, LeastRecentlyUsedCacheEvictor(64L * 1024 * 1024), StandaloneDatabaseProvider(context))
        try {
            val upstream = DefaultDataSource.Factory(context)
            ActivityScenario.launch(LitePlayerProbeActivity::class.java).use { scenario ->
                val address = "http://127.0.0.1:$port"
                for (format in Format.entries) repeat(rounds) { round ->
                    for (warm in if (round % 2 == 0) listOf(false, true) else listOf(true, false)) {
                        trial(scenario, cache, upstream, address, format, round + 1, warm)
                    }
                }
                for (interruption in Interruption.entries) {
                    trial(scenario, cache, upstream, address, Format.HLS, 0, warm = true, interruption = interruption)
                }
            }
        } finally {
            cache.release()
            folder.deleteRecursively()
        }
    }
}
