package com.lagradost.cloudstream3

import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ActivityScenario
import com.lagradost.cloudstream3.tv.NexoTvTestEnvironment
import com.lagradost.cloudstream3.utils.DataStoreHelper
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertTrue
import org.junit.Test

class NexoMobileHomeLoadingTest {
    @Test fun showsLocalFavoritesAndReadyCatalogBeforeTheSlowSection() {
        val slow = CompletableDeferred<Unit>()
        val fast = CompletableDeferred<Unit>()
        val provider = object : MainAPI() {
            override var name = "NexoStream"
            override var mainUrl = "https://home-progress-${System.nanoTime()}.invalid"
            override val hasMainPage = true
            override val mainPage = mainPageOf("slow" to "Slow section", "fast" to "Fast section")

            override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
                val slowSection = request.name == "Slow section"
                if (slowSection) slow.await() else fast.await()
                val title = if (slowSection) "Slow movie" else "Fast movie"
                return newHomePageResponse(request.name, listOf(newMovieSearchResponse(
                    title, "$mainUrl/${request.name.substringBefore(' ')}", TvType.Movie,
                )), false)
            }

            override suspend fun load(url: String) = newMovieLoadResponse("Catalog movie", url, TvType.Movie, "fixture")
        }

        NexoTvTestEnvironment(provider, layout = 0).use { env ->
            val automation = env.instrumentation.uiAutomation
            fun nodes(): List<AccessibilityNodeInfo> {
                if (Build.VERSION.SDK_INT >= 33) automation.clearCache()
                return LiteUiAutomation.nodes(automation.rootInActiveWindow).filter { it.isVisibleToUser }
            }
            fun awaitItem(title: String, scroll: Int = AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) {
                val deadline = SystemClock.uptimeMillis() + 12_000
                var action = scroll
                var lastLabels = emptyList<String>()
                while (SystemClock.uptimeMillis() < deadline) {
                    val current = nodes()
                    if (current.any { it.text?.toString() == title || it.contentDescription?.toString() == title }) return
                    lastLabels = current.mapNotNull { (it.text ?: it.contentDescription)?.toString() }
                    val vertical = current.filter { it.isScrollable }.maxByOrNull { node -> Rect().also(node::getBoundsInScreen).height() }
                    if (vertical?.performAction(action) != true) {
                        action = if (action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                            else AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                    }
                    SystemClock.sleep(150)
                }
                throw AssertionError("Home did not show $title; visible fixture nodes: $lastLabels")
            }
            val id = -858402
            DataStoreHelper.setFavoritesData(id, DataStoreHelper.FavoritesData(
                1, id, 1, "Local favorite", "${provider.mainUrl}/favorite", provider.name, TvType.Movie, null, null,
            ))
            try {
                ActivityScenario.launch(MainActivity::class.java).use {
                    awaitItem("Local favorite")
                    fast.complete(Unit)
                    awaitItem("Fast movie")
                    assertTrue(nodes().none { it.contentDescription?.toString() == "Slow movie" })
                    env.capture("nexo-mobile-home-partial")
                    slow.complete(Unit)
                    awaitItem("Slow movie")
                }
            } finally {
                slow.complete(Unit)
                fast.complete(Unit)
            }
        }
    }
}
