package com.lagradost.cloudstream3

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.navigation.fragment.NavHostFragment
import androidx.test.core.app.ActivityScenario
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.lagradost.cloudstream3.tv.NexoTvTestEnvironment
import com.lagradost.cloudstream3.ui.player.BasicLink
import com.lagradost.cloudstream3.ui.player.GeneratorPlayer
import com.lagradost.cloudstream3.ui.player.LinkGenerator
import com.lagradost.cloudstream4.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NexoHeadingInsetsTest {
    private fun topOfControl(matches: (AccessibilityNodeInfo) -> Boolean): Int? {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        if (android.os.Build.VERSION.SDK_INT >= 33) automation.clearCache()
        val match = LiteUiAutomation.nodes(automation.rootInActiveWindow).firstOrNull {
            it.isVisibleToUser && matches(it)
        } ?: return null
        val control = generateSequence(match) { it.parent }.firstOrNull { it.isClickable || it.isEditable }
            ?: return null
        return Rect().also { control.getBoundsInScreen(it) }.top
    }

    @Test
    @SdkSuppress(minSdkVersion = 30)
    fun homeSearchButtonKeepsItsSafePositionWhileSystemBarVisibilityChanges() {
        NexoTvTestEnvironment(layout = 0).use { env ->
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                val statusBars = WindowInsetsCompat.Type.statusBars()
                var searchLabel = ""
                scenario.onActivity { searchLabel = it.getString(R.string.lite_search_catalog) }
                val top = Insets.of(0, 96, 0, 0)
                fun dispatchBars(visible: Boolean): Int {
                    var padding = 0
                    scenario.onActivity { activity ->
                        val host = activity.supportFragmentManager.findFragmentById(R.id.nav_host_fragment) as NavHostFragment
                        val home = checkNotNull(host.childFragmentManager.primaryNavigationFragment?.view)
                        val insets = WindowInsetsCompat.Builder()
                            .setInsets(statusBars, if (visible) top else Insets.NONE)
                            .setInsetsIgnoringVisibility(statusBars, top)
                            .setVisible(statusBars, visible)
                            .build()
                        assertEquals(top.top, insets.getInsetsIgnoringVisibility(statusBars).top)
                        home.dispatchApplyWindowInsets(checkNotNull(insets.toWindowInsets()))
                        padding = home.paddingTop
                    }
                    return padding
                }

                LiteUiAutomation.waitFor { topOfControl { it.contentDescription?.toString() == searchLabel } != null }
                val initialTop = dispatchBars(true)
                assertEquals("The Home host must apply the safe area once", top.top, initialTop)
                assertEquals("Search target moved into the status-bar area", initialTop, dispatchBars(false))
                assertEquals("Restoring the bar added another inset", initialTop, dispatchBars(true))
            }
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 35)
    fun homeAndSearchStayBelowTheRealInsetsThroughRotationAndBack() {
        NexoTvTestEnvironment(layout = 0).use { env ->
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                var searchLabel = ""
                scenario.onActivity { searchLabel = it.getString(R.string.lite_search_catalog) }
                fun assertBelowBars(matches: (AccessibilityNodeInfo) -> Boolean) {
                    val safeTypes = WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.displayCutout()
                    LiteUiAutomation.waitFor {
                        var safeY: Int? = null
                        scenario.onActivity { activity ->
                            val decor = activity.window.decorView
                            val insets = ViewCompat.getRootWindowInsets(decor)
                            if (insets != null) {
                                val decorY = IntArray(2).also(decor::getLocationOnScreen)[1]
                                safeY = decorY + insets.getInsetsIgnoringVisibility(safeTypes).top
                            }
                        }
                        val top = topOfControl(matches)
                        safeY?.let { top != null && top >= it } == true
                    }
                }
                fun heading() = assertBelowBars { it.contentDescription?.toString() == searchLabel }
                scenario.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }
                env.await(scenario, "Portrait configuration did not arrive") {
                    it.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
                }
                heading()
                scenario.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
                env.await(scenario, "Landscape configuration did not arrive") {
                    it.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
                }
                heading()
                LiteUiAutomation.clickLabel(searchLabel)
                assertBelowBars { it.isEditable }
                env.await(scenario, "The search keyboard did not open") {
                    ViewCompat.getRootWindowInsets(it.window.decorView)?.isVisible(WindowInsetsCompat.Type.ime()) == true
                }
                assertBelowBars { it.isEditable }
                scenario.onActivity { activity ->
                    val host = activity.supportFragmentManager.findFragmentById(R.id.nav_host_fragment) as NavHostFragment
                    host.navController.popBackStack()
                }
                heading()

                val startPaused = AppSettings(env.context).player.startPaused
                val previousPause = startPaused.get()
                try {
                    startPaused.set(false)
                    LiteRealPlayerSwitchTest.MediaServer().use { media ->
                        scenario.onActivity { activity ->
                            val host = activity.supportFragmentManager.findFragmentById(R.id.nav_host_fragment) as NavHostFragment
                            val source = LinkGenerator(listOf(BasicLink(media.url("insets"), "Status bar fixture")), extract = false, id = null)
                            host.navController.navigate(R.id.navigation_player, GeneratorPlayer.newInstance(source, 0))
                        }
                        env.await(scenario, "The full-screen player did not start") { activity ->
                            val host = activity.supportFragmentManager.findFragmentById(R.id.nav_host_fragment) as NavHostFragment
                            val player = host.childFragmentManager.primaryNavigationFragment as? GeneratorPlayer
                            player?.playerView?.player?.isPlaying == true
                        }
                        scenario.onActivity { activity ->
                            val host = activity.supportFragmentManager.findFragmentById(R.id.nav_host_fragment) as NavHostFragment
                            assertTrue(host.navController.popBackStack())
                        }
                    }
                    heading()
                    scenario.moveToState(Lifecycle.State.CREATED)
                    scenario.moveToState(Lifecycle.State.RESUMED)
                    heading()
                } finally {
                    startPaused.set(previousPause)
                }
            }
        }
    }
}
