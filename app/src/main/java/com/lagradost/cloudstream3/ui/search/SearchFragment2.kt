package com.lagradost.cloudstream3.ui.search

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import android.content.res.Configuration
import android.widget.FrameLayout
import com.lagradost.cloudstream3.ui.settings.Globals.TV
import com.lagradost.cloudstream3.ui.settings.Globals.EMULATOR
import com.lagradost.cloudstream3.ui.settings.Globals.isLayout
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.fragment.findNavController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.lagradost.cloudstream3.utils.UIHelper.hideKeyboard
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.mvvm.Resource
import com.lagradost.cloudstream3.ui.lite.*
import com.lagradost.cloudstream3.utils.AppContextUtils.loadResult
import com.lagradost.cloudstream3.utils.BaseComposeFragment
import com.lagradost.cloudstream3.utils.DataStoreHelper.currentAccount
import kotlinx.coroutines.delay

class SearchFragment2 : BaseComposeFragment() {
    override val reserveTopInset = true
    override val composeViewId = R.id.lite_search_compose // Restore Compose state on back/recreation.
    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        if (!isLayout(TV or EMULATOR)) return super.onCreateView(inflater, container, savedInstanceState)
        val host = FrameLayout(inflater.context).apply { id = R.id.nexo_tv_search_host }
        if (childFragmentManager.findFragmentById(host.id) == null) {
            val child = com.lagradost.cloudstream3.ui.tv.NexoTvSearchFragment().apply { arguments = this@SearchFragment2.arguments?.let { Bundle(it) } }
            arguments?.remove("lite_focus_search")
            childFragmentManager.beginTransaction().replace(host.id, child).commit()
        }
        return host
    }
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        if (!isLayout(TV or EMULATOR)) super.onViewCreated(view, savedInstanceState)
    }
    override fun onConfigurationChanged(newConfig: Configuration) {
        if (!isLayout(TV or EMULATOR)) super.onConfigurationChanged(newConfig)
    }

    override fun onDestroyView() {
        hideKeyboard()
        super.onDestroyView()
    }

    @Composable override fun Content() {
        val model = viewModel { SearchViewModel() }
        var query by rememberSaveable { mutableStateOf(arguments?.getString("search_query")?.takeIf { it.isNotBlank() } ?: model.lastQuery.orEmpty()) }
        val gridState = rememberLazyGridState()
        val focusRequester = remember { FocusRequester() }
        val keyboard = LocalSoftwareKeyboardController.current
        var clearHistoryAccount by remember { mutableStateOf<String?>(null) }
        var requestFocus by rememberSaveable { mutableStateOf(arguments?.getBoolean("lite_focus_search") == true) }
        LaunchedEffect(Unit) {
            if (requestFocus) {
                focusRequester.requestFocus()
                keyboard?.show()
                requestFocus = false
                arguments?.remove("lite_focus_search")
            }
        }
        val results by model.searchResponse.liteState()
        val history by model.accountHistory.liteState()
        val moreError by model.moreError.liteState(false)
        val moreLoading by model.moreLoading.liteState(false)
        fun editQuery(text: String) {
            if (text.trim() != query.trim()) {
                model.clearSearch()
                gridState.requestScrollToItem(0)
            }
            query = text
        }
        fun confirmSearch(text: String, historyKey: String? = null) {
            if (text.trim().length < 2) return
            editQuery(text)
            keyboard?.hide()
            model.confirmNexoSearch(text, historyKey)
        }
        val searchQuery = query.trim()
        LaunchedEffect(searchQuery) {
            if (searchQuery.length < 2) {
                model.updateHistory()
            } else if (searchQuery != model.lastQuery) {
                delay(500)
                if (searchQuery == query.trim() && searchQuery != model.lastQuery) {
                    model.previewNexoSearch(searchQuery)
                }
            }
        }
        Column(Modifier.fillMaxSize().background(LiteColors.background)) {
            Row(Modifier.fillMaxWidth().padding(LiteSpacing.screenPadding), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = {
                    keyboard?.hide()
                    val nav = findNavController()
                    if (!nav.popBackStack()) nav.navigate(R.id.navigation_home)
                }, modifier = Modifier.size(48.dp)) {
                    Icon(painterResource(R.drawable.ic_baseline_arrow_back_24), stringResource(R.string.go_back))
                }
                OutlinedTextField(value = query, onValueChange = ::editQuery, singleLine = true,
                    label = { Text(stringResource(R.string.title_search)) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { confirmSearch(query) }),
                    trailingIcon = if (query.isEmpty()) null else ({
                        IconButton(onClick = { editQuery(""); keyboard?.hide() }) {
                            Icon(painterResource(R.drawable.ic_baseline_close_24), stringResource(R.string.nexo_clear_query))
                        }
                    }),
                    modifier = Modifier.weight(1f).focusRequester(focusRequester))
            }
            if (searchQuery.length < 2) {
                val recent = history?.takeIf { it.account == currentAccount }
                if (recent != null && recent.items.isNotEmpty()) {
                    TextButton(onClick = {
                        keyboard?.hide()
                        clearHistoryAccount = recent.account
                    }, modifier = Modifier.align(Alignment.End).padding(horizontal = LiteSpacing.screenPadding)) {
                        Text(stringResource(R.string.clear_history))
                    }
                    LazyColumn(Modifier.padding(horizontal = LiteSpacing.screenPadding)) {
                        items(recent.items, key = { it.key }) { item ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                TextButton(onClick = {
                                    if (recent.account == currentAccount) confirmSearch(item.searchText, item.key)
                                }, modifier = Modifier.weight(1f)) {
                                    Text(item.searchText, Modifier.fillMaxWidth(), maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                                IconButton(onClick = { model.removeFromHistory(recent.account, item.key) }, modifier = Modifier.size(48.dp)) {
                                    Icon(painterResource(R.drawable.ic_baseline_close_24),
                                        stringResource(R.string.nexo_remove_search, item.searchText))
                                }
                            }
                        }
                    }
                }
            } else when (val current = results.takeIf { searchQuery == model.lastQuery }) {
                null, is Resource.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.Center) { CircularProgressIndicator() }
                is Resource.Failure -> LiteErrorState(stringResource(R.string.error), { model.previewNexoSearch(searchQuery) })
                is Resource.Success -> if (current.value.list.isEmpty()) LiteEmptyState(stringResource(R.string.no_data))
                else key(model.lastQuery) {
                    LiteGrid(current.value.list, { loadResult(it.url, it.apiName, it.name) },
                        hasNext = current.value.hasNext, loading = moreLoading == true, error = moreError == true,
                        pageKey = current.value.currentPage, onLoadMore = { model.loadMore() }, state = gridState)
                }
            }
        }
        LaunchedEffect(history?.account) {
            if (clearHistoryAccount != currentAccount) clearHistoryAccount = null
        }
        clearHistoryAccount?.takeIf { it == currentAccount }?.let { account ->
            AlertDialog(
                onDismissRequest = { clearHistoryAccount = null },
                title = { Text(stringResource(R.string.clear_history)) },
                text = { Text(stringResource(R.string.nexo_clear_search_history_message)) },
                confirmButton = {
                    TextButton(onClick = {
                        clearHistoryAccount = null
                        model.clearHistory(account)
                    }) { Text(stringResource(R.string.sort_clear)) }
                },
                dismissButton = {
                    TextButton(onClick = { clearHistoryAccount = null }) { Text(stringResource(R.string.cancel)) }
                },
            )
        }
    }
}
