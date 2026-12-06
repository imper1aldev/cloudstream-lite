package com.lagradost.cloudstream3.ui.search

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.map
import androidx.lifecycle.viewModelScope
import com.lagradost.cloudstream3.APIHolder.apis
import com.lagradost.cloudstream3.CloudStreamApp.Companion.getKey
import com.lagradost.cloudstream3.CloudStreamApp.Companion.getKeys
import com.lagradost.cloudstream3.CloudStreamApp.Companion.removeKey
import com.lagradost.cloudstream3.CloudStreamApp.Companion.removeKeys
import com.lagradost.cloudstream3.CloudStreamApp.Companion.setKey
import com.lagradost.cloudstream3.HomePageList
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.amap
import com.lagradost.cloudstream3.mvvm.Resource
import com.lagradost.cloudstream3.mvvm.debugAssert
import com.lagradost.cloudstream3.mvvm.debugWarning
import com.lagradost.cloudstream3.mvvm.launchSafe
import com.lagradost.cloudstream3.plugins.ALLOWED_PLUGIN_API_NAME
import com.lagradost.cloudstream3.ui.APIRepository
import com.lagradost.cloudstream3.ui.home.HomeViewModel
import com.lagradost.cloudstream3.utils.Coroutines.ioSafe
import com.lagradost.cloudstream3.utils.DataStoreHelper.currentAccount
import com.lagradost.cloudstream3.utils.DataStoreHelper.selectedAccountNumberFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext


data class ExpandableSearchList(
    var list: List<SearchResponse>, var currentPage: Int, var hasNext: Boolean,
)

const val SEARCH_HISTORY_KEY = "search_history"

internal data class AccountSearchHistory(val account: String, val items: List<SearchHistoryItem>)
private val searchHistoryLock = Mutex()

class SearchViewModel : ViewModel() {
    private val _searchResponse: MutableLiveData<Resource<ExpandableSearchList>> =
        MutableLiveData()
    val searchResponse: LiveData<Resource<ExpandableSearchList>> get() = _searchResponse

    private val _currentSearch: MutableLiveData<Map<String, ExpandableSearchList>> =
        MutableLiveData()
    val currentSearch: LiveData<Map<String, ExpandableSearchList>> get() = _currentSearch

    private val _accountHistory = MutableLiveData<AccountSearchHistory>()
    internal val accountHistory: LiveData<AccountSearchHistory> = _accountHistory
    val currentHistory: LiveData<List<SearchHistoryItem>> = accountHistory.map { it.items }

    init {
        viewModelScope.launch {
            selectedAccountNumberFlow.map { currentAccount }.distinctUntilChanged().collect { account ->
                if (_accountHistory.value?.account != account) {
                    _accountHistory.value = AccountSearchHistory(account, emptyList())
                    updateHistory()
                }
            }
        }
    }

    private val _searchSuggestions: MutableLiveData<List<String>> = MutableLiveData()
    val searchSuggestions: LiveData<List<String>> get() = _searchSuggestions

    private var suggestionJob: Job? = null

    private var repos = apis.withLock { apis.map { APIRepository(it) } }

    fun clearSearch() {
        currentSearchIndex++
        onGoingSearch?.cancel()
        lastQuery = null
        _searchResponse.postValue(Resource.Success(ExpandableSearchList(emptyList(), 0, false)))
        _currentSearch.postValue(emptyMap())
        expandableSearches.clear()
    }

    var lastQuery: String? = null

    /** Save which providers can searched again and which search result page they are on.
     * Maps provider name to search list.
     * @see [HomeViewModel.expandable] */
    private val expandableSearches: MutableMap<String, ExpandableSearchList> = mutableMapOf()

    private var currentSearchIndex = 0
    private var onGoingSearch: Job? = null

    fun reloadRepos() {
        repos = apis.withLock { apis.map { APIRepository(it) } }
    }

    fun searchAndCancel(
        query: String,
        providersActive: Set<String> = setOf(),
        ignoreSettings: Boolean = false,
        isQuickSearch: Boolean = false,
    ) {
        replaceSearch(query, providersActive, ignoreSettings, isQuickSearch, currentAccount.takeUnless { isQuickSearch })
    }

    internal fun previewNexoSearch(query: String) {
        val text = query.trim()
        if (text.length < 2) return
        if (lastQuery == text && (onGoingSearch?.isActive == true || _searchResponse.value !is Resource.Failure)) return
        reloadRepos()
        replaceSearch(text, setOf(ALLOWED_PLUGIN_API_NAME), ignoreSettings = false, isQuickSearch = false, historyAccount = null)
    }

    internal fun confirmNexoSearch(query: String, historyKey: String? = null) {
        val text = query.trim()
        if (text.length < 2) return
        val item = searchHistoryItem(text, historyKey ?: text.hashCode().toString())
        updateStoredHistory(currentAccount) { folder -> setKey(folder, item.key, item) }
        previewNexoSearch(text)
    }

    private fun replaceSearch(
        query: String,
        providersActive: Set<String>,
        ignoreSettings: Boolean,
        isQuickSearch: Boolean,
        historyAccount: String?,
    ) {
        currentSearchIndex++
        onGoingSearch?.cancel()
        onGoingSearch = search(query, providersActive, ignoreSettings, isQuickSearch, historyAccount)
    }

    private fun searchHistoryItem(query: String, key: String) =
        SearchHistoryItem(searchedAt = System.currentTimeMillis(), searchText = query, type = emptyList(), key = key)

    fun updateHistory() = updateStoredHistory(currentAccount) {}

    fun removeFromHistory(account: String, key: String) = updateStoredHistory(account) { folder ->
        removeKey(folder, key)
    }

    fun clearHistory(account: String) = updateStoredHistory(account) { folder ->
        removeKeys(folder)
    }

    private fun updateStoredHistory(account: String, change: (String) -> Unit) = viewModelScope.launchSafe {
        // Serialize the mutation and publication so an older read cannot restore deleted rows.
        searchHistoryLock.withLock {
            if (account != currentAccount) return@withLock
            val folder = "$account/$SEARCH_HISTORY_KEY"
            val items = withContext(Dispatchers.IO) {
                change(folder)
                getKeys(folder).orEmpty().mapNotNull { getKey<SearchHistoryItem>(it) }
                    .sortedByDescending { it.searchedAt }
            }
            if (account == currentAccount) _accountHistory.value = AccountSearchHistory(account, items)
        }
    }

    /**
     * Fetches search suggestions with debouncing.
     * Waits 300ms before making the API call to avoid too many requests.
     * 
     * @param query The search query to get suggestions for
     */
    fun fetchSuggestions(query: String) {
        suggestionJob?.cancel()
        
        if (query.isBlank() || query.length < 2) {
            _searchSuggestions.postValue(emptyList())
            return
        }
        
        suggestionJob = ioSafe {
            delay(300) // Debounce
            val suggestions = SearchSuggestionApi.getSuggestions(query)
            _searchSuggestions.postValue(suggestions)
        }
    }

    /**
     * Clears the current search suggestions.
     */
    fun clearSuggestions() {
        suggestionJob?.cancel()
        _searchSuggestions.postValue(emptyList())
    }

    private val lock: MutableSet<String> = mutableSetOf()
    private val _moreError = MutableLiveData(false)
    val moreError: LiveData<Boolean> = _moreError
    private val _moreLoading = MutableLiveData(false)
    val moreLoading: LiveData<Boolean> = _moreLoading

    fun loadMore() = viewModelScope.launchSafe {
        expandableSearches.keys.firstOrNull()?.let { expandAndReturn(it) }
    }

    // ExpandableHomepageList because the home adapter is reused in the search fragment
    suspend fun expandAndReturn(name: String): HomeViewModel.ExpandableHomepageList? {
        val lockKey = "$currentSearchIndex/$name"
        if (lock.contains(lockKey)) return null
        val query = lastQuery ?: return null
        val repo = repos.find { it.name == name } ?: return null
        val generation = currentSearchIndex
        val current = expandableSearches[name] ?: return null
        if (!current.hasNext) return null

        lock += lockKey
        _moreError.postValue(false)
        _moreLoading.postValue(true)
        try {

        expandableSearches[name]?.let { current ->
            debugAssert({ !current.hasNext }) {
                "Expand called when not needed"
            }

            val nextPage = current.currentPage + 1
            val next = withContext(Dispatchers.IO) { repo.search(query, nextPage) }
            if (generation != currentSearchIndex) return null
            if (com.lagradost.cloudstream3.BuildConfig.DEBUG) android.util.Log.d("LitePagination", "Search page=$nextPage success=${next is Resource.Success}")
            if (next is Resource.Success) {
                val nextValue = next.value
                expandableSearches[name]?.apply {
                    this.hasNext = nextValue.hasNext
                    this.currentPage = nextPage

                    debugWarning({ nextValue.items.any { outer -> this.list.any { it.url == outer.url } } }) {
                        "Expanded search contained an item that was previously already in the list.\nQuery = $query, ${nextValue.items} = ${this.list}"
                    }

                    // just to be sure we are not adding the same shit for some reason
                    // Avoids weird behavior in the recyclerview by recreating the list
                    this.list = (this.list + nextValue.items).distinctBy { it.url }
                } ?: debugWarning {
                    "Expanded an item not in search load named $name, current list is ${expandableSearches.keys}"
                }
            } else {
                _moreError.postValue(true)
            }

            _searchResponse.postValue(Resource.Success(bundleSearch(expandableSearches).copy()))
            _currentSearch.postValue(expandableSearches.mapValues { it.value.copy() })
        }

        } finally {
            lock -= lockKey
            if (generation == currentSearchIndex) _moreLoading.postValue(false)
        }

        val item = expandableSearches[name] ?: return null
        return HomeViewModel.ExpandableHomepageList(
            HomePageList(name, item.list),
            item.currentPage,
            item.hasNext
        )
    }

    private fun bundleSearch(lists: MutableMap<String, ExpandableSearchList>): ExpandableSearchList {
        if (lists.size == 1) {
            return lists.values.first()
        }

        val list = ArrayList<SearchResponse>()
        val nestedList =
            lists.map { it.value.list }

        // I do it this way to move the relevant search results to the top
        var index = 0
        while (true) {
            var added = 0
            for (sublist in nestedList) {
                if (sublist.size > index) {
                    list.add(sublist[index])
                    added++
                }
            }
            if (added == 0) break
            index++
        }

        return ExpandableSearchList(list, 1, false)
    }

    private fun search(
        query: String,
        providersActive: Set<String>,
        ignoreSettings: Boolean,
        isQuickSearch: Boolean,
        historyAccount: String?,
    ) =
        viewModelScope.launchSafe {
            val currentIndex = currentSearchIndex
            if (query.length <= 1) {
                clearSearch()
                return@launchSafe
            }

            if (historyAccount != null) {
                searchHistoryLock.withLock {
                    if (historyAccount != currentAccount) return@withLock
                    val key = query.hashCode().toString()
                    setKey("$historyAccount/$SEARCH_HISTORY_KEY", key, searchHistoryItem(query, key))
                }
            }

            lastQuery = query
            _searchResponse.postValue(Resource.Loading())
            _moreError.postValue(false)
            _moreLoading.postValue(false)
            _currentSearch.postValue(emptyMap())
            expandableSearches.clear()

            repos.filter { a ->
                (ignoreSettings || (providersActive.isEmpty() || providersActive.contains(a.name))) && (!isQuickSearch || a.hasQuickSearch)
            }.amap { a ->
                val search = withContext(Dispatchers.IO) {
                    if (isQuickSearch) a.quickSearch(query) else a.search(query, 1)
                }
                if (currentSearchIndex != currentIndex) return@amap
                if (search is Resource.Success) {
                    val searchValue = search.value
                    expandableSearches[a.name] =
                        ExpandableSearchList(searchValue.items, 1, searchValue.hasNext)
                }

                _currentSearch.postValue(expandableSearches.toMap())
            }

            if (currentSearchIndex != currentIndex) return@launchSafe

            _currentSearch.postValue(expandableSearches.toMap())
            if (expandableSearches.isEmpty()) _searchResponse.postValue(Resource.Failure(false, "Search unavailable"))
            else _searchResponse.postValue(Resource.Success(bundleSearch(expandableSearches).copy()))
        }
}
