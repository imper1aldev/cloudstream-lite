package com.lagradost.cloudstream3.tv

import android.view.KeyEvent
import android.view.View
import androidx.navigation.fragment.NavHostFragment
import androidx.test.core.app.ActivityScenario
import com.lagradost.cloudstream3.LiteUiAutomation
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainActivity
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.newMovieLoadResponse
import com.lagradost.cloudstream3.ui.result.START_ACTION_RESUME_LATEST
import com.lagradost.cloudstream3.utils.AppContextUtils.loadResult
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.SubtitleFile
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class NexoDetailsLoadingTest {
    private class DelayedTitle(private val failFirst: Boolean = false) : MainAPI() {
        override var name = "NexoStream"
        override var mainUrl = "https://details-loading-${System.nanoTime()}.invalid"
        val requests = AtomicInteger()
        val firstRequestFinished = AtomicBoolean()
        val releaseFirst = CompletableDeferred<Unit>()
        val extractions = AtomicInteger()

        override suspend fun load(url: String): LoadResponse {
            if (requests.incrementAndGet() == 1) {
                try {
                    releaseFirst.await()
                    if (failFirst) throw IOException("Test details failure")
                } finally {
                    firstRequestFinished.set(true)
                }
            }
            return newMovieLoadResponse("Finished details", url, TvType.Movie, "test")
        }

        override suspend fun loadLinks(
            data: String,
            isCasting: Boolean,
            subtitleCallback: (SubtitleFile) -> Unit,
            callback: (ExtractorLink) -> Unit,
        ): Boolean {
            extractions.incrementAndGet()
            return false
        }
    }

    private fun destination(activity: MainActivity): Int? =
        (activity.supportFragmentManager.findFragmentById(R.id.nav_host_fragment) as? NavHostFragment)
            ?.navController?.currentDestination?.id

    @Test fun tvShowsDetailsSkeletonThenRetryAndReadyContent() {
        val provider = DelayedTitle(failFirst = true)
        NexoTvTestEnvironment(provider).use { env ->
            try {
                ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                    env.await(scenario, "Home not ready") { destination(it) == R.id.navigation_home }
                    scenario.onActivity { env.register(); it.loadResult("${provider.mainUrl}/title", provider.name, "Preview title") }
                    env.await(scenario, "Details skeleton missing while the request is suspended") {
                        destination(it) == R.id.navigation_results_tv && provider.requests.get() == 1 &&
                            it.findViewById<View>(env.id("nexo_tv_result_skeleton"))?.isShown == true
                    }
                    scenario.onActivity {
                        assertFalse(it.findViewById<View>(env.id("nexo_tv_result_scroll")).isShown)
                        assertFalse(it.findViewById<View>(env.id("nexo_tv_result_status")).isShown)
                    }
                    env.capture("nexo-tv-details-loading")
                    provider.releaseFirst.complete(Unit)
                    env.await(scenario, "Retry missing after the Details error") {
                        it.findViewById<View>(env.id("nexo_tv_result_retry"))?.isShown == true
                    }
                    scenario.onActivity { it.findViewById<View>(env.id("nexo_tv_result_retry")).performClick() }
                    env.await(scenario, "Details stayed in loading after retry") {
                        provider.requests.get() == 2 &&
                            it.findViewById<View>(env.id("nexo_tv_result_scroll"))?.isShown == true &&
                            it.findViewById<View>(env.id("nexo_tv_result_skeleton"))?.isShown == false
                    }
                }
            } finally {
                provider.releaseFirst.complete(Unit)
            }
        }
    }

    @Test fun mobileShowsDetailsSkeletonAndBackDoesNotAutostart() {
        val provider = DelayedTitle()
        NexoTvTestEnvironment(provider, layout = 0).use { env ->
            try {
                ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                    env.await(scenario, "Home not ready") { destination(it) == R.id.navigation_home }
                    scenario.onActivity {
                        env.register()
                        it.loadResult("${provider.mainUrl}/title", provider.name, "Preview title", START_ACTION_RESUME_LATEST)
                    }
                    env.await(scenario, "Phone Details destination not loaded") {
                        destination(it) == R.id.navigation_results_phone && provider.requests.get() == 1
                    }
                    LiteUiAutomation.waitFor {
                        LiteUiAutomation.nodes(env.instrumentation.uiAutomation.rootInActiveWindow).any {
                            it.viewIdResourceName == "nexo_details_skeleton" && it.isVisibleToUser
                        }
                    }
                    env.capture("nexo-mobile-details-loading")
                    env.key(KeyEvent.KEYCODE_BACK)
                    env.await(scenario, "Back did not return to Home") { destination(it) == R.id.navigation_home }
                    env.await(scenario, "Details request remained active after leaving") { provider.firstRequestFinished.get() }
                    provider.releaseFirst.complete(Unit)
                    env.instrumentation.waitForIdleSync()
                    scenario.onActivity { assertTrue(destination(it) == R.id.navigation_home) }
                    assertTrue(provider.extractions.get() == 0)
                }
            } finally {
                provider.releaseFirst.complete(Unit)
            }
        }
    }
}
