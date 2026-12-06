package com.lagradost.cloudstream3

import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.navigation.fragment.NavHostFragment
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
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

    @Test fun expandedSectionReturnsWithoutResizing() = verifySectionReturn(expanded = true)

    @Test fun partiallyExpandedSectionReturnsWithoutResizing() = verifySectionReturn(expanded = false)

    private data class SectionViewport(
        val sheet: Rect,
        val grid: Rect,
        val cards: List<Pair<String, Rect>>,
    )

    private fun verifySectionReturn(expanded: Boolean) {
        val provider = Provider(lastPage = 5)
        com.lagradost.cloudstream3.tv.NexoTvTestEnvironment(provider, layout = 0).use { fixture ->
            val instrumentation = fixture.instrumentation
            val automation = instrumentation.uiAutomation
            fun visibleNodes(): List<AccessibilityNodeInfo> {
                if (Build.VERSION.SDK_INT >= 33) automation.clearCache()
                return LiteUiAutomation.nodes(automation.rootInActiveWindow).filter { it.isVisibleToUser }
            }
            val cardLabel = Regex("^Card [1-5]-[0-9]+$")
            fun sectionPane() = visibleNodes().firstOrNull { it.paneTitle != null }
            fun viewport(pane: AccessibilityNodeInfo? = sectionPane()): SectionViewport? {
                if (pane == null) return null
                val grid = LiteUiAutomation.nodes(pane).firstOrNull { it.isVisibleToUser && it.isScrollable }
                    ?: return null
                val cards = LiteUiAutomation.nodes(grid).filter { it.isVisibleToUser }.mapNotNull { node ->
                    val title = (node.contentDescription ?: node.text)?.toString() ?: return@mapNotNull null
                    if (!cardLabel.matches(title)) return@mapNotNull null
                    title to Rect().also(node::getBoundsInScreen)
                }.distinctBy { it.first }.sortedWith(compareBy({ it.second.top }, { it.second.left }))
                if (cards.isEmpty()) return null
                return SectionViewport(Rect().also(pane::getBoundsInScreen), Rect().also(grid::getBoundsInScreen), cards)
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
            val expand = AccessibilityNodeInfo.AccessibilityAction.ACTION_EXPAND
            val collapse = AccessibilityNodeInfo.AccessibilityAction.ACTION_COLLAPSE
            fun sheetHandle(pane: AccessibilityNodeInfo? = sectionPane()) =
                LiteUiAutomation.nodes(pane).firstOrNull { it.isVisibleToUser && (expand in it.actionList || collapse in it.actionList) }

            fun settleSheet(expanded: Boolean) {
                val action = if (expanded) expand else collapse
                val settledAction = if (expanded) collapse else expand
                val deadline = SystemClock.uptimeMillis() + 8_000
                var nextAttempt = SystemClock.uptimeMillis()
                var lastBounds: Rect? = null
                var stableSince = 0L
                while (SystemClock.uptimeMillis() < deadline) {
                    val pane = sectionPane()
                    val handle = sheetHandle(pane)
                    val bounds = pane?.let { viewport(it)?.sheet }
                    val now = SystemClock.uptimeMillis()
                    if (handle != null && bounds != null && settledAction in handle.actionList) {
                        // Actions change before the sheet animation and accessibility bounds settle.
                        if (bounds != lastBounds) stableSince = now
                        if (now - stableSince >= 400) return
                    } else {
                        stableSince = now
                        if (handle != null && bounds != null && action in handle.actionList && now >= nextAttempt) {
                            handle.performAction(action.id)
                            nextAttempt = now + 700
                        }
                    }
                    lastBounds = bounds
                    SystemClock.sleep(80)
                }
                fail("The section did not reach the requested height (expanded=$expanded, bounds=${viewport()?.sheet})")
            }
            fun assertSheetDidNotMove(before: SectionViewport, anchor: Pair<String, Rect>, round: Int) {
                val deadline = SystemClock.uptimeMillis() + 5_000
                val observed = linkedSetOf<Rect>()
                var first: SectionViewport? = null
                var measureUntil = deadline
                while (SystemClock.uptimeMillis() < measureUntil) {
                    viewport()?.let { sample ->
                        if (first == null) {
                            first = sample
                            measureUntil = SystemClock.uptimeMillis() + 600
                        }
                        observed += sample.sheet
                    }
                    SystemClock.sleep(16)
                }
                val returned = checkNotNull(first) { "Return $round: the section did not reappear" }
                assertEquals("Return $round: the sheet changed size during return", setOf(before.sheet), observed)
                assertEquals("Return $round: the grid bounds changed", before.grid, returned.grid)
                val firstCard = returned.cards.first()
                assertEquals("Return $round: the grid restored a different card", anchor.first, firstCard.first)
                assertEquals("Return $round: the grid restored a different scroll offset",
                    anchor.second.top - before.grid.top, firstCard.second.top - returned.grid.top)
            }
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                fun awaitDetails() = fixture.await(scenario, "The card did not open mobile Details") { activity ->
                    val host = activity.supportFragmentManager.findFragmentById(R.id.nav_host_fragment) as NavHostFragment
                    host.navController.currentDestination?.id == R.id.navigation_results_phone
                }
                scrollUntil { visibleNodes().any { it.text?.toString() == "Wide section" } }
                LiteUiAutomation.clickLabel("Wide section")
                settleSheet(expanded = true)
                scrollUntil { viewport()?.cards?.any { it.first.startsWith("Card 3-") } == true }
                settleSheet(expanded)
                repeat(2) { round ->
                    val before = checkNotNull(viewport())
                    val anchor = before.cards.first()
                    val target = before.cards.first { before.grid.contains(it.second) }
                    val pagesBefore = provider.pages.groupingBy { it }.eachCount()
                    LiteUiAutomation.clickLabel(target.first)
                    awaitDetails()
                    if (round == 1) {
                        scenario.recreate()
                        awaitDetails()
                    }
                    instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                    assertSheetDidNotMove(before, anchor, round + 1)
                    pagesBefore.forEach { (page, count) -> assertEquals("Page $page was fetched again", count, provider.pages.count { it == page }) }
                }
                settleSheet(!expanded)
                settleSheet(expanded = true)
                scrollUntil { viewport()?.cards?.any { it.first.startsWith("Card 5-") } == true }
                settleSheet(expanded = false)
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                LiteUiAutomation.waitFor { sectionPane() == null }
                if (expanded) {
                    scrollUntil { visibleNodes().any { it.text?.toString() == "Wide section" } }
                    LiteUiAutomation.clickLabel("Wide section")
                    LiteUiAutomation.waitFor { sheetHandle()?.actionList?.contains(expand) == true }
                }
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
