package com.lagradost.cloudstream3

import android.view.KeyEvent
import android.view.View
import android.widget.EditText
import androidx.navigation.fragment.NavHostFragment
import androidx.test.core.app.ActivityScenario
import com.lagradost.cloudstream3.CloudStreamApp.Companion.getKey
import com.lagradost.cloudstream3.CloudStreamApp.Companion.getKeys
import com.lagradost.cloudstream3.CloudStreamApp.Companion.removeKeys
import com.lagradost.cloudstream3.CloudStreamApp.Companion.setKey
import com.lagradost.cloudstream3.tv.NexoTvTestEnvironment
import com.lagradost.cloudstream3.ui.search.SEARCH_HISTORY_KEY
import com.lagradost.cloudstream3.ui.search.SearchHistoryItem
import com.lagradost.cloudstream3.utils.DataStoreHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NexoSearchHistoryTest {
    private val latest = SearchHistoryItem(2, "History fixture latest", emptyList(), "latest")
    private val earlier = SearchHistoryItem(1, "History fixture earlier", emptyList(), "earlier")

    private fun inSearch(layout: Int, test: (ActivityScenario<MainActivity>, NexoTvTestEnvironment, String) -> Unit) {
        NexoTvTestEnvironment(layout = layout).use { env ->
            val folder = "${DataStoreHelper.currentAccount}/$SEARCH_HISTORY_KEY"
            setKey(folder, latest.key, latest)
            setKey(folder, earlier.key, earlier)
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    val host = activity.supportFragmentManager.findFragmentById(R.id.nav_host_fragment) as NavHostFragment
                    host.navController.navigate(R.id.navigation_search)
                }
                test(scenario, env, folder)
            }
        }
    }

    @Test fun mobileRemovesOneAndConfirmsClearForOnlyTheCurrentProfile() = inSearch(0) { scenario, env, folder ->
        val otherAccount = generateSequence(-7755000) { it - 1 }.first { id ->
            getKeys(id.toString()).isNullOrEmpty() && DataStoreHelper.accounts.none { it.keyIndex == id }
        }
        val otherFolder = "$otherAccount/$SEARCH_HISTORY_KEY"
        setKey(otherFolder, latest.key, latest)
        var clear = ""
        var confirm = ""
        var cancel = ""
        scenario.onActivity {
            clear = it.getString(R.string.clear_history)
            confirm = it.getString(R.string.sort_clear)
            cancel = it.getString(R.string.cancel)
        }
        fun labels(): List<String> {
            val automation = env.instrumentation.uiAutomation
            if (android.os.Build.VERSION.SDK_INT >= 33) automation.clearCache()
            return LiteUiAutomation.nodes(automation.rootInActiveWindow).filter { it.isVisibleToUser }
                .mapNotNull { (it.contentDescription ?: it.text)?.toString() }
        }
        try {
            LiteUiAutomation.waitFor { latest.searchText in labels() }
            val removal = labels().firstOrNull { it != latest.searchText && it.contains(latest.searchText) }
            assertNotNull("There is no separate action to remove a recent query", removal)
            LiteUiAutomation.clickLabel(checkNotNull(removal))
            LiteUiAutomation.waitFor { latest.searchText !in labels() && earlier.searchText in labels() }
            assertNull(getKey<SearchHistoryItem>(folder, latest.key))

            LiteUiAutomation.clickLabel(clear)
            LiteUiAutomation.clickLabel(cancel)
            assertNotNull(getKey<SearchHistoryItem>(folder, earlier.key))
            LiteUiAutomation.clickLabel(clear)
            LiteUiAutomation.clickLabel(confirm)
            LiteUiAutomation.waitFor { getKeys(folder).isNullOrEmpty() && clear !in labels() }
            scenario.recreate()
            LiteUiAutomation.waitFor { labels().isNotEmpty() }
            assertTrue(labels().none { it == earlier.searchText || it == latest.searchText })
            assertEquals(latest, getKey<SearchHistoryItem>(otherFolder, latest.key))
        } finally {
            removeKeys(otherFolder)
        }
    }

    @Test fun tvRemoteRemovesQueriesAndReturnsToTheFieldWhenTheListIsEmpty() = inSearch(1) { scenario, env, folder ->
        fun focusQuery(value: String) {
            env.await(scenario, "Recent query is not reachable: $value") { activity ->
                val matches = arrayListOf<View>()
                activity.window.decorView.findViewsWithText(matches, value, View.FIND_VIEWS_WITH_TEXT)
                matches.firstOrNull { it.isShown && it.isFocusable }?.requestFocus() == true
            }
        }
        focusQuery(latest.searchText)
        env.key(KeyEvent.KEYCODE_DPAD_RIGHT)
        env.await(scenario, "Right did not focus the remove action") {
            it.currentFocus?.contentDescription?.contains(latest.searchText) == true
        }
        env.key(KeyEvent.KEYCODE_DPAD_CENTER)
        env.await(scenario, "Removal did not focus the remaining query") {
            getKey<SearchHistoryItem>(folder, latest.key) == null && it.currentFocus?.tag == earlier.key
        }
        env.key(KeyEvent.KEYCODE_DPAD_RIGHT)
        env.key(KeyEvent.KEYCODE_DPAD_CENTER)
        env.await(scenario, "Empty history did not return focus to search") {
            getKeys(folder).isNullOrEmpty() && it.currentFocus is EditText
        }
    }

    @Test fun tvProfileSwitchReplacesHistoryAndDismissesThePreviousConfirmation() = inSearch(1) { scenario, env, folder ->
        val previous = DataStoreHelper.accounts.single { it.keyIndex == DataStoreHelper.selectedKeyIndex }
        val otherId = generateSequence(-7755000) { it - 1 }.first { id ->
            getKeys(id.toString()).isNullOrEmpty() && DataStoreHelper.accounts.none { it.keyIndex == id }
        }
        val other = previous.copy(keyIndex = otherId)
        val otherFolder = "$otherId/$SEARCH_HISTORY_KEY"
        val otherQuery = latest.copy(searchText = "Second profile's query")
        DataStoreHelper.accounts += other
        setKey(otherFolder, otherQuery.key, otherQuery)
        fun hasVisibleQuery(activity: MainActivity, query: String): Boolean {
            val views = arrayListOf<View>()
            activity.window.decorView.findViewsWithText(views, query, View.FIND_VIEWS_WITH_TEXT)
            return views.any { it.isShown }
        }
        try {
            env.await(scenario, "First profile's history was not visible") { hasVisibleQuery(it, latest.searchText) }
            scenario.onActivity { it.findViewById<View>(R.id.nexo_tv_search_clear_history).performClick() }
            lateinit var message: String
            scenario.onActivity { message = it.getString(R.string.nexo_clear_search_history_message) }
            fun confirmsClear() = LiteUiAutomation.nodes(env.instrumentation.uiAutomation.rootInActiveWindow)
                .any { it.isVisibleToUser && it.text?.toString() == message }
            LiteUiAutomation.waitFor { confirmsClear() }
            scenario.onActivity { DataStoreHelper.setAccount(other, showToast = false) }
            env.await(scenario, "Switched profile still displayed the previous history") {
                hasVisibleQuery(it, otherQuery.searchText) && !hasVisibleQuery(it, latest.searchText)
            }
            LiteUiAutomation.waitFor { !confirmsClear() }
            assertEquals(latest, getKey<SearchHistoryItem>(folder, latest.key))
            assertEquals(otherQuery, getKey<SearchHistoryItem>(otherFolder, otherQuery.key))
        } finally {
            scenario.onActivity { DataStoreHelper.setAccount(previous, showToast = false) }
            removeKeys(otherFolder)
        }
    }
}
