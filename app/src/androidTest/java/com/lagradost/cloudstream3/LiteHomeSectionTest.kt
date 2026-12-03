package com.lagradost.cloudstream3

import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.navigation.fragment.NavHostFragment
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.preference.PreferenceManager
import com.lagradost.cloudstream3.ui.settings.Globals.updateTv
import org.junit.Assert.*
import org.junit.Test

class LiteHomeSectionTest {
    private class Provider(private val lastPage: Int = 3) : MainAPI() {
        override var name = "NexoStream"
        override var mainUrl = "https://wide-section.invalid"
        override val hasMainPage = true
        override val mainPage = mainPageOf("fixture" to "Wide section")
        val pages = java.util.concurrent.CopyOnWriteArrayList<Int>()
        override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
            pages.add(page)
            val cards=(1..36).map { newMovieSearchResponse("Card $page-$it", "$mainUrl/$page/$it", TvType.Movie) }
            return newHomePageResponse(request.name, cards, hasNext = page < lastPage)
        }
        override suspend fun load(url: String) = newMovieLoadResponse("Section fixture",url,TvType.Movie,"fixture")
    }

    @Test fun backFromDetailsRestoresTheSameSectionAndScroll() {
        val provider = Provider(lastPage = 5)
        com.lagradost.cloudstream3.tv.NexoTvTestEnvironment(provider, layout = 0).use { fixture ->
            val instrumentation = fixture.instrumentation
            val automation = instrumentation.uiAutomation
            fun visibleNodes(): List<AccessibilityNodeInfo> {
                if (Build.VERSION.SDK_INT >= 33) automation.clearCache()
                return LiteUiAutomation.nodes(automation.rootInActiveWindow).filter { it.isVisibleToUser }
            }
            val cardLabel = Regex("^Card [1-5]-[0-9]+$")
            fun viewport(): Pair<Rect, List<Pair<String, Rect>>>? {
                val visible = visibleNodes()
                if (visible.none { it.paneTitle != null }) return null
                val grid = visible.firstOrNull { it.isScrollable } ?: return null
                val bounds = Rect().also(grid::getBoundsInScreen)
                val cards = LiteUiAutomation.nodes(grid).filter { it.isVisibleToUser }.mapNotNull { node ->
                    val title = (node.contentDescription ?: node.text)?.toString() ?: return@mapNotNull null
                    if (!cardLabel.matches(title)) return@mapNotNull null
                    title to Rect().also(node::getBoundsInScreen)
                }.distinctBy { it.first }.sortedWith(compareBy({ it.second.top }, { it.second.left }))
                return (bounds to cards).takeIf { cards.isNotEmpty() }
            }
            fun scrollUntil(condition: () -> Boolean) {
                val deadline = SystemClock.elapsedRealtime() + 18_000
                while (!condition() && SystemClock.elapsedRealtime() < deadline) {
                    visibleNodes().firstOrNull { it.isScrollable }
                        ?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
                    SystemClock.sleep(210)
                }
                assertTrue("Could not scroll to the expected section content", condition())
            }
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scrollUntil { visibleNodes().any { it.text?.toString() == "Wide section" } }
                LiteUiAutomation.clickLabel("Wide section")
                val expand = AccessibilityNodeInfo.AccessibilityAction.ACTION_EXPAND
                val collapse = AccessibilityNodeInfo.AccessibilityAction.ACTION_COLLAPSE
                visibleNodes().firstOrNull { expand in it.actionList }?.let { handle ->
                    assertTrue(handle.performAction(expand.id))
                    LiteUiAutomation.waitFor { visibleNodes().any { collapse in it.actionList } }
                }
                scrollUntil { viewport()?.second?.any { it.first.startsWith("Card 3-") } == true }
                repeat(2) { round ->
                    val before = checkNotNull(viewport())
                    val anchor = before.second.first()
                    val target = before.second.first { before.first.contains(it.second) }
                    val offset = anchor.second.top - before.first.top
                    val pagesBefore = provider.pages.groupingBy { it }.eachCount()
                    LiteUiAutomation.clickLabel(target.first)
                    fixture.await(scenario, "The card did not open mobile Details") { activity ->
                        val host = activity.supportFragmentManager.findFragmentById(R.id.nav_host_fragment) as NavHostFragment
                        host.navController.currentDestination?.id == R.id.navigation_results_phone
                    }
                    if (round == 0) instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                    else {
                        scenario.recreate()
                        var back = ""
                        scenario.onActivity { back = it.getString(R.string.go_back) }
                        LiteUiAutomation.clickLabel(back)
                    }
                    val deadline = SystemClock.elapsedRealtime() + 5_000
                    var returned = viewport()
                    while (SystemClock.elapsedRealtime() < deadline &&
                        (returned?.first != before.first || returned.second.first().first != anchor.first)) {
                        SystemClock.sleep(75)
                        returned = viewport()
                    }
                    val message = "Return ${round + 1}: expected ${anchor.first} at ${before.first}, got " +
                        "${returned?.second?.firstOrNull()} at ${returned?.first}"
                    assertEquals(message, anchor.first, returned?.second?.firstOrNull()?.first)
                    assertEquals(message, before.first, returned?.first)
                    val after = checkNotNull(viewport())
                    assertEquals("The grid returned at the wrong scroll offset", offset, after.second.first().second.top - after.first.top)
                    pagesBefore.forEach { (page, count) -> assertEquals("Page $page was fetched again", count, provider.pages.count { it == page }) }
                }
                scrollUntil { viewport()?.second?.any { it.first.startsWith("Card 5-") } == true }
                repeat(2) {
                    if (visibleNodes().any { it.paneTitle != null }) {
                        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                        instrumentation.waitForIdleSync()
                    }
                }
                LiteUiAutomation.waitFor { visibleNodes().none { it.paneTitle != null } }
            }
        }
    }
    @Test fun expandedSectionUsesWindowWidthAndKeepsPagination() {
        val provider=Provider()
        com.lagradost.cloudstream3.tv.NexoTvTestEnvironment(provider,layout=0).use { fixture ->
        val instrumentation=fixture.instrumentation
        val context=fixture.context
        fun tree(): List<android.view.accessibility.AccessibilityNodeInfo> {
            if(android.os.Build.VERSION.SDK_INT>=33)instrumentation.uiAutomation.clearCache()
            return LiteUiAutomation.nodes(instrumentation.uiAutomation.rootInActiveWindow).filter { it.isVisibleToUser }
        }
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                val deadline=System.currentTimeMillis()+15_000
                while(tree().none { it.text?.toString()=="Wide section" } && System.currentTimeMillis()<deadline) {
                    tree().firstOrNull { it.isScrollable }?.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
                    Thread.sleep(150)
                }
                LiteUiAutomation.clickLabel("Wide section")
                LiteUiAutomation.waitFor { tree().any { it.paneTitle != null } }
                val pane=tree().filter { it.paneTitle != null }.maxBy { Rect().also(it::getBoundsInScreen).width() }
                val bounds=Rect().also(pane::getBoundsInScreen)
                var width=0
                scenario.onActivity { width=it.windowManager.currentWindowMetrics.bounds.width() }
                val prefix=InstrumentationRegistry.getArguments().getString("prefix") ?: "followup"
                instrumentation.uiAutomation.takeScreenshot().let { bitmap ->
                    java.io.File(context.cacheDir,"$prefix-section.png").outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it) };bitmap.recycle()
                }
                assertEquals("Sheet is still capped: $bounds versus window $width",width,bounds.width())
                repeat(12) { tree().firstOrNull { it.isScrollable }?.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_FORWARD);Thread.sleep(120) }
                LiteUiAutomation.waitFor { provider.pages.any { it>=2 } }
                scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            }
        }
    }
}
