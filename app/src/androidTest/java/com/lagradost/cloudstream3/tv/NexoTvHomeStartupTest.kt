package com.lagradost.cloudstream3.tv

import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.widget.TextView
import androidx.lifecycle.ViewModelProvider
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainActivity
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.mainPageOf
import com.lagradost.cloudstream3.mvvm.Resource
import com.lagradost.cloudstream3.newHomePageResponse
import com.lagradost.cloudstream3.newMovieLoadResponse
import com.lagradost.cloudstream3.newMovieSearchResponse
import com.lagradost.cloudstream3.ui.home.HomeViewModel
import com.lagradost.cloudstream3.ui.tv.NexoTvHomeAdapter
import com.lagradost.cloudstream3.utils.DOWNLOAD_HEADER_CACHE
import com.lagradost.cloudstream3.utils.DataStoreHelper
import com.lagradost.cloudstream3.utils.downloader.DownloadObjects
import com.lagradost.cloudstream3.CloudStreamApp
import kotlinx.coroutines.CompletableDeferred
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.Test

class NexoTvHomeStartupTest {
    @Test fun personalRowsAndReadySectionsKeepTheOtherSectionsLoading() {
        val first = CompletableDeferred<Unit>()
        val last = CompletableDeferred<Unit>()
        val rejectLast = AtomicBoolean(true)
        val provider = object : MainAPI() {
            override var name = "NexoStream"
            override var mainUrl = "https://nexo-partial-fixture-${System.nanoTime()}.invalid"
            override val hasMainPage = true
            override val mainPage = mainPageOf("first" to "First catalog", "empty" to "Empty catalog", "last" to "Last catalog")
            override suspend fun getMainPage(page: Int, request: MainPageRequest): com.lagradost.cloudstream3.HomePageResponse {
                if (request.name == "Empty catalog") return newHomePageResponse(request.name, emptyList(), false)
                if (request.name == "First catalog") first.await() else last.await()
                if (request.name == "Last catalog" && rejectLast.get()) throw java.io.IOException("Fixture failure")
                return newHomePageResponse(request.name, listOf(newMovieSearchResponse(
                    request.name, "$mainUrl/${request.data}", TvType.Movie
                )), false)
            }
            override suspend fun load(url: String) = newMovieLoadResponse("Catalog title", url, TvType.Movie, "fixture")
        }
        NexoTvTestEnvironment(provider).use { env ->
            val favoriteId = -7214102
            DataStoreHelper.setFavoritesData(favoriteId, DataStoreHelper.FavoritesData(
                1, favoriteId, 1, "Saved favorite", "${provider.mainUrl}/favorite", provider.name, TvType.Movie, null, null,
            ))
            val resumeId = -7214103
            CloudStreamApp.setKey(DOWNLOAD_HEADER_CACHE, resumeId.toString(), DownloadObjects.DownloadHeaderCached(
                provider.name, "${provider.mainUrl}/resume", TvType.Movie, "Saved progress", null,
                System.currentTimeMillis(), resumeId,
            ))
            DataStoreHelper.setLastWatched(resumeId, resumeId, 0, null)
            DataStoreHelper.setViewPos(resumeId, 9_000, 60_000)
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                fun homeRows(activity: MainActivity) =
                    (activity.findViewById<RecyclerView>(R.id.nexo_tv_home_list)?.adapter as? NexoTvHomeAdapter)
                        ?.currentList.orEmpty()
                try {
                    env.await(scenario, "Favorite and featured skeleton must coexist") { activity ->
                        activity.findViewById<View>(R.id.nexo_tv_home_skeleton)?.isShown == true &&
                            homeRows(activity).any { it.key == "@favorites" && it.items.isNotEmpty() } &&
                            homeRows(activity).any { it.key == "@resume" && it.items.isNotEmpty() }
                    }
                    // Capture after the platform splash finishes fading out.
                    SystemClock.sleep(750)
                    env.capture("nexo-tv-home-partial")
                    first.complete(Unit)
                    env.await(scenario, "The ready catalog section is blocked by the pending section") { activity ->
                        val rows = homeRows(activity)
                        rows.any { it.key == "First catalog" && it.items.isNotEmpty() } &&
                            rows.any { it.key == "Last catalog" && it.items.isEmpty() } &&
                            rows.none { it.key == "Empty catalog" } &&
                            activity.findViewById<View>(R.id.nexo_tv_hero_action)?.isShown == true
                    }
                    last.complete(Unit)
                    env.await(scenario, "One catalog failure replaced content already ready") { activity ->
                        homeRows(activity).any { it.key == "Last catalog" && it.retry } &&
                            homeRows(activity).any { it.key == "First catalog" && it.items.isNotEmpty() }
                    }
                    rejectLast.set(false)
                    scenario.onActivity { ViewModelProvider(it)[HomeViewModel::class.java].retryNexoHomeSection("Last catalog") }
                    env.await(scenario, "Pending section did not become available") { activity ->
                        homeRows(activity).any { it.key == "Last catalog" && it.items.isNotEmpty() }
                    }
                } finally {
                    first.complete(Unit)
                    last.complete(Unit)
                    CloudStreamApp.removeKey(DOWNLOAD_HEADER_CACHE, resumeId.toString())
                }
            }
        }
    }

    private class Provider : MainAPI() {
        override var name = "NexoStream"
        override var mainUrl = "https://nexo-startup-fixture-${System.nanoTime()}.invalid"
        override val hasMainPage = true
        override val mainPage = mainPageOf("trending" to "Startup catalog")
        val rejectCatalog = AtomicBoolean()
        val startedMetadata = AtomicBoolean()
        val releaseMetadata = CompletableDeferred<Unit>()

        override suspend fun getMainPage(page: Int, request: MainPageRequest): com.lagradost.cloudstream3.HomePageResponse {
            if (rejectCatalog.get()) throw java.io.IOException("Fixture offline")
            return newHomePageResponse(request.name, listOf(newMovieSearchResponse(
                "Startup title", "$mainUrl/title", TvType.Movie
            )), false)
        }

        override suspend fun load(url: String) = newMovieLoadResponse(
            "Startup title", url, TvType.Movie, "fixture"
        ) {
            year = 2024
        }.also {
            startedMetadata.set(true)
            releaseMetadata.await()
        }
    }

    @Test fun catalogIsUsableWhileFeaturedMetadataIsStillLoading() {
        val provider = Provider()
        NexoTvTestEnvironment(provider).use { env ->
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                try {
                    env.await(scenario, "Featured metadata was never requested") { provider.startedMetadata.get() }
                    env.await(scenario, "The catalog waited for featured metadata") { activity ->
                        val model = ViewModelProvider(activity)[HomeViewModel::class.java]
                        (model.page.value as? Resource.Success)?.value?.containsKey("Startup catalog") == true &&
                            activity.findViewById<View>(R.id.nexo_tv_home_list)?.isShown == true &&
                            activity.findViewById<View>(R.id.nexo_tv_hero_action)?.isShown == true
                    }
                    env.key(KeyEvent.KEYCODE_DPAD_DOWN)
                    env.await(scenario, "Remote focus did not reach the first poster") {
                        it.currentFocus?.tag?.toString()?.endsWith("/title") == true
                    }
                    provider.releaseMetadata.complete(Unit)
                    env.await(scenario, "Featured metadata did not arrive after the catalog") { activity ->
                        activity.findViewById<TextView>(R.id.nexo_tv_hero_metadata)?.text?.contains("2024") == true &&
                            activity.currentFocus?.tag?.toString()?.endsWith("/title") == true
                    }
                } finally {
                    provider.releaseMetadata.complete(Unit)
                }
            }
        }
    }

    @Test fun catalogCanRecoverFromAnOfflineLaunch() {
        val provider = Provider()
        provider.rejectCatalog.set(true)
        provider.releaseMetadata.complete(Unit)
        NexoTvTestEnvironment(provider).use { env ->
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                env.await(scenario, "Offline startup did not show Retry") {
                    it.findViewById<View>(R.id.nexo_tv_home_retry)?.isShown == true
                }
                provider.rejectCatalog.set(false)
                scenario.onActivity {
                    it.findViewById<View>(R.id.nexo_tv_home_retry).performClick()
                }
                env.await(scenario, "Home did not recover when the provider became reachable") {
                    it.findViewById<View>(R.id.nexo_tv_home_list)?.isShown == true &&
                        it.findViewById<View>(R.id.nexo_tv_home_retry)?.isShown == false
                }
            }
        }
    }
}
