package com.lagradost.cloudstream3

import android.os.SystemClock
import android.os.Bundle
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

@androidx.annotation.OptIn(UnstableApi::class)
class NexoProgressiveLatHpeTest {
    private enum class Format(val filename: String, val type: ExtractorLinkType) {
        MP4("video.mp4", ExtractorLinkType.VIDEO),
        HLS("video.m3u8", ExtractorLinkType.M3U8),
        DASH("video.mpd", ExtractorLinkType.DASH),
    }

    @Test fun measuresProgressiveLatSwitchFromTheApp() {
        val args = InstrumentationRegistry.getArguments()
        val port = args.getString("precachingProbePort")?.toIntOrNull()
        assumeTrue("Requires the local synthetic media server on an adb reverse port", port != null)
        val rounds = (args.getString("precachingProbeRounds")?.toIntOrNull() ?: 4).coerceIn(1, 8)
        val formats = Format.entries.filter { it.name in (args.getString("progressiveFormats") ?: "MP4,HLS").split(',') }
        val failures = mutableListOf<String>()
        for (format in formats) repeat(rounds) { round ->
            val outcome = runCatching { trial(port!!, format, round + 1) }
            outcome.exceptionOrNull()?.let { failures += "${format.name} ${round + 1}: ${it.message}" }
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    @Test fun lateDashRemainsInSourcesWhileCastellanoKeepsPlaying() {
        val port = InstrumentationRegistry.getArguments().getString("precachingProbePort")?.toIntOrNull()
        assumeTrue("Requires the local synthetic media server on an adb reverse port", port != null)
        val base = "http://127.0.0.1:$port"
        val id = "manual-dash-${SystemClock.elapsedRealtimeNanos()}"
        val oldPath = "/initial/$id/mp4/video.mp4"
        val latUrl = "$base/replacement/$id/dash/video.mpd"
        LiteProgressivePlaybackTest.Fixture(realPlayer = true).use { fixture ->
            fixture.emit("CAST", url = "$base$oldPath")
            fixture.await(8_000) {
                var playing = false
                fixture.scenario.onActivity { playing = fixture.fragment.playerView?.player?.isPlaying == true }
                playing
            }
            fixture.emit("LAT", url = latUrl, type = Format.DASH.type)
            fixture.finish()
            fixture.await(8_000) {
                var keptSource = false
                fixture.scenario.onActivity {
                    val player = fixture.fragment.playerView?.player
                    keptSource = player?.isPlaying == true && player.currentPosition > 5_100 &&
                        player.currentMediaItem?.localConfiguration?.uri?.path == oldPath
                }
                keptSource && fixture.vm.state.links.any { it.first?.url == latUrl }
            }
        }
    }

    @Test fun measuresFallbackBeforeOrAfterExtractionCompletes() {
        val args = InstrumentationRegistry.getArguments()
        val port = args.getString("precachingProbePort")?.toIntOrNull()
        assumeTrue("Requires the local synthetic media server on an adb reverse port", port != null)
        val baseline = args.getString("expectLegacyFallback") == "true"
        val path = "/initial/fallback-${SystemClock.elapsedRealtimeNanos()}/mp4/video.mp4"
        val firstFrame = AtomicLong()
        LiteProgressivePlaybackTest.Fixture(realPlayer = true).use { fixture ->
            val arrived = SystemClock.elapsedRealtime()
            fixture.emit("CAST", url = "http://127.0.0.1:$port$path")
            var monitored: ExoPlayer? = null
            var extractionComplete = false
            fixture.await(10_000) {
                if (!extractionComplete && SystemClock.elapsedRealtime() - arrived >= 4_000) {
                    fixture.finish()
                    extractionComplete = true
                }
                fixture.scenario.onActivity {
                    val player = fixture.fragment.playerView?.player as? ExoPlayer ?: return@onActivity
                    if (player.currentMediaItem?.localConfiguration?.uri?.path != path || player === monitored) return@onActivity
                    monitored = player
                    player.addListener(object : Player.Listener {
                        override fun onRenderedFirstFrame() {
                            firstFrame.compareAndSet(0, SystemClock.elapsedRealtime())
                            player.removeListener(this)
                        }
                    })
                    if (player.isPlaying && player.videoFormat != null) firstFrame.compareAndSet(0, SystemClock.elapsedRealtime())
                }
                firstFrame.get() > 0
            }
            val elapsed = firstFrame.get() - arrived
            val sample = "FALLBACK,${if (baseline) "anterior" else "candidata"},$elapsed"
            InstrumentationRegistry.getInstrumentation().sendStatus(2, Bundle().apply { putString("stream", "\n$sample\n") })
            if (baseline) assertTrue("Legacy start measured at ${elapsed}ms", elapsed >= 4_000)
            else assertTrue("Current start measured at ${elapsed}ms", elapsed in 2_000..3_999)
        }
    }

    @Test fun measuresCatalogWindowWithTheSameLinkSequence() {
        val args = InstrumentationRegistry.getArguments()
        val port = args.getString("precachingProbePort")?.toIntOrNull()
        assumeTrue("Requires the local synthetic media server", port != null)
        val candidate = args.getString("expectDubCatalog") == "true"
        for (test in listOf("late-lat", "no-lat", "unknown", "complete")) {
            val id = "catalog-${SystemClock.elapsedRealtimeNanos()}"
            val oldPath = "/initial/$id/mp4/video.mp4"
            val latPath = "/replacement/$id/mp4/video.mp4"
            val metadataId = if (test == "unknown") "999999999" else "354912"
            LiteProgressivePlaybackTest.Fixture(realPlayer = true, tmdbId = metadataId).use { fixture ->
                // Allow the same time for the optional metadata lookup in both APKs.
                SystemClock.sleep(300)
                val begin = SystemClock.elapsedRealtime()
                fixture.emit("CAST", url = "http://127.0.0.1:$port$oldPath")
                var sent = false
                var playerWithListener: ExoPlayer? = null
                val frame = AtomicReference<Pair<String, Long>?>()
                fixture.await(10_000) {
                    val elapsed = SystemClock.elapsedRealtime() - begin
                    if (!sent && test == "late-lat" && elapsed >= 3_300) {
                        sent = true
                        fixture.emit("LAT", url = "http://127.0.0.1:$port$latPath")
                    } else if (!sent && test == "complete" && elapsed >= 850) {
                        sent = true
                        fixture.finish()
                    }
                    fixture.scenario.onActivity {
                        val player = fixture.fragment.playerView?.player as? ExoPlayer ?: return@onActivity
                        val path = player.currentMediaItem?.localConfiguration?.uri?.path ?: return@onActivity
                        if (player !== playerWithListener) {
                            playerWithListener = player
                            player.addListener(object : Player.Listener {
                                override fun onRenderedFirstFrame() {
                                    val currentPath = player.currentMediaItem?.localConfiguration?.uri?.path ?: return
                                    frame.compareAndSet(null, currentPath to SystemClock.elapsedRealtime())
                                    player.removeListener(this)
                                }
                            })
                        }
                        if (player.isPlaying && player.videoFormat != null) {
                            frame.compareAndSet(null, path to SystemClock.elapsedRealtime())
                        }
                    }
                    frame.get() != null
                }
                val (path, firstFrame) = checkNotNull(frame.get())
                val elapsed = firstFrame - begin
                val audio = if (path == latPath) "LAT" else "CAST"
                val sample = "CATALOG,${if (candidate) "candidate" else "baseline"},$test,$audio,$elapsed"
                InstrumentationRegistry.getInstrumentation().sendStatus(2, Bundle().apply { putString("stream", "\n$sample\n") })
                assertEquals(if (candidate && test == "late-lat") latPath else oldPath, path)
                val expected = when {
                    test == "complete" -> 850L..1_999L
                    candidate && test == "late-lat" -> 3_300L..4_999L
                    candidate && test == "no-lat" -> 5_000L..6_999L
                    else -> 2_000L..3_299L
                }
                assertTrue("Unexpected first frame after ${elapsed}ms for $test", elapsed in expected)
            }
        }
    }

    private fun trial(port: Int, format: Format, round: Int) {
        val id = "nexo-${SystemClock.elapsedRealtimeNanos()}"
        val base = "http://127.0.0.1:$port"
        val path = "/$id/${format.name.lowercase()}/${format.filename}"
        val oldFrame = AtomicLong()
        val oldPosition = AtomicLong()
        val newFrame = AtomicLong()
        val newAudio = AtomicLong()
        var source: ExoPlayer? = null
        var replacement: ExoPlayer? = null
        var reachedMs = 0L
        LiteProgressivePlaybackTest.Fixture(realPlayer = true).use { fixture ->
            val metrics = fixture.fragment.javaClass.getDeclaredField("liteMetrics").apply { isAccessible = true }.get(fixture.fragment)
            val selectedMetric = metrics.javaClass.getDeclaredField("selected").apply { isAccessible = true }
            val metricType = selectedMetric.type
            val selectedAt = metricType.getDeclaredField("selectedAt").apply { isAccessible = true }
            val startupMs = metricType.getDeclaredField("startupMs").apply { isAccessible = true }
            fixture.emit("CAST", quality = 720, url = "$base/initial$path", type = format.type)
            fixture.await(12_000) {
                fixture.scenario.onActivity {
                    val player = fixture.fragment.playerView?.player as? ExoPlayer
                    if (source == null && player?.isPlaying == true && player.videoFormat != null) {
                        source = player
                        player.setVideoFrameMetadataListener { positionUs, releaseTimeNs, _, _ ->
                            oldPosition.set(positionUs / 1_000)
                            oldFrame.set(releaseTimeNs)
                        }
                    }
                }
                oldFrame.get() > 0
            }
            if (round == 1) {
                val alternatePath = "/initial/$id-quality/${format.name.lowercase()}/${format.filename}"
                fixture.emit("CAST", quality = 1080, url = "$base$alternatePath", type = format.type)
            }
            fixture.emit("LAT", url = "$base/replacement$path", type = format.type)
            if (round == 1) fixture.finish()
            fixture.await(8_000) {
                fixture.scenario.onActivity {
                    val player = fixture.fragment.playerView?.player as? ExoPlayer ?: return@onActivity
                    if (player === source || player.currentMediaItem?.localConfiguration?.uri?.path != "/replacement$path") {
                        return@onActivity
                    }
                    if (replacement == null) {
                        replacement = player
                        player.addAnalyticsListener(object : AnalyticsListener {
                            override fun onAudioPositionAdvancing(eventTime: AnalyticsListener.EventTime, playoutStartSystemTimeMs: Long) {
                                newAudio.compareAndSet(0, System.nanoTime())
                                player.removeAnalyticsListener(this)
                            }
                        })
                    }
                    val sample = selectedMetric.get(metrics) ?: return@onActivity
                    val startup = startupMs.get(sample) as? Long ?: return@onActivity
                    // The application's listener is attached before prepare, even if this test's
                    // polling loop discovers the replacement after Media3 rendered the first frame.
                    newFrame.compareAndSet(0, (selectedAt.getLong(sample) + startup) * 1_000_000)
                    if (reachedMs == 0L) reachedMs = player.currentPosition
                }
                newFrame.get() > 0 && newAudio.get() > 0 && reachedMs > 0
            }
            val cutMs = (newFrame.get() - oldFrame.get()) / 1_000_000
            val audioMs = (newAudio.get() - oldFrame.get()) / 1_000_000
            if (round != 1) fixture.finish()
            val sample = "APP,${format.name},$round,$cutMs,${oldPosition.get()},$reachedMs,$audioMs"
            Log.i("NexoSwitchProbe", sample)
            InstrumentationRegistry.getInstrumentation().sendStatus(2, Bundle().apply { putString("stream", "\n$sample\n") })
            assertTrue("${format.name} cut ${cutMs}ms", cutMs in 0..500)
            assertTrue("${format.name} resumed at ${reachedMs}ms from ${oldPosition.get()}ms",
                reachedMs - oldPosition.get() in -150..1_000 && reachedMs >= 500)
        }
    }
}
