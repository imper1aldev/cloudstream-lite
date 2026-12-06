package com.lagradost.cloudstream3

import android.content.Context
import android.os.Bundle
import androidx.test.platform.app.InstrumentationRegistry
import com.lagradost.cloudstream3.LoadResponse.Companion.getImdbId
import com.lagradost.cloudstream3.ui.lite.parseLiteLinkName
import dalvik.system.PathClassLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** Provider observations for the dubbing pilot, with exact titles and no retained media URLs. */
class NexoDubPilotTest {
    @Test fun observesProviderAudioLabels() = runBlocking(Dispatchers.IO) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val cases = InstrumentationRegistry.getArguments().getString("nexoPilotCases").orEmpty()
        assumeTrue("Requires a list of IMDb:TMDB:movie or IMDb:TMDB:tv cases", cases.isNotBlank())
        val context = instrumentation.targetContext
        val plugin = File(context.cacheDir, "nexo-dub-pilot.cs3")
        check(plugin.isFile) { "Missing NexoStream provider for the pilot" }
        val loader = PathClassLoader(plugin.absolutePath, context.classLoader)
        val entry = loader.loadClass("com.lagradost.NexoStreamProviderPlugin").getDeclaredConstructor().newInstance()
        entry.javaClass.getMethod("load", Context::class.java).invoke(entry, context)
        val provider = loader.loadClass("com.lagradost.NexoStreamProvider").getDeclaredConstructor().newInstance() as MainAPI
        for (item in cases.split(',').take(12)) {
            val (imdb, tmdb, kind) = requireNotNull(Regex("(tt[0-9]+):([0-9]+):(movie|tv)").matchEntire(item)).destructured
            val identity = if (kind == "tv") "$imdb/S1E1" else imdb
            val tracks = ConcurrentHashMap.newKeySet<String>()
            val stage = try {
                val detail = withTimeoutOrNull(15_000) { provider.load("""{"id":$tmdb,"type":"$kind"}""") }
                if (detail?.getImdbId() != imdb) {
                    "identity-unavailable"
                } else {
                    val data = when (detail) {
                        is MovieLoadResponse -> detail.dataUrl
                        is TvSeriesLoadResponse -> detail.episodes.singleOrNull { it.season == 1 && it.episode == 1 }?.data
                        else -> null
                    }
                    if (data == null) "episode-unavailable" else {
                        val complete = withTimeoutOrNull(16_000) {
                            provider.loadLinks(data, false, {}) { link -> tracks.add(parseLiteLinkName(link.name).audioCode ?: "UNK") }
                        }
                        if (complete != null) "complete" else "partial"
                    }
                }
            } catch (_: Exception) {
                "provider-error"
            }
            val observation = "NEXO,$identity,$stage,${tracks.sorted().joinToString("|")}"
            instrumentation.sendStatus(2, Bundle().apply { putString("stream", "\n$observation\n") })
        }
    }
}
