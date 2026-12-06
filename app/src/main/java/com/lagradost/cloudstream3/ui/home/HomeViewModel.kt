package com.lagradost.cloudstream3.ui.home

import android.os.Build
import android.util.Log
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lagradost.cloudstream3.APIHolder.apis
import com.lagradost.cloudstream3.APIHolder.getApiFromNameNull
import com.lagradost.cloudstream3.CloudStreamApp.Companion.context
import com.lagradost.cloudstream3.CloudStreamApp.Companion.getKey
import com.lagradost.cloudstream3.CloudStreamApp.Companion.setKey
import com.lagradost.cloudstream3.CommonActivity.activity
import com.lagradost.cloudstream3.HomePageList
import com.lagradost.cloudstream3.HomePageResponse
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainActivity
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.amap
import com.lagradost.cloudstream3.mvvm.Resource
import com.lagradost.cloudstream3.mvvm.debugAssert
import com.lagradost.cloudstream3.mvvm.debugWarning
import com.lagradost.cloudstream3.mvvm.launchSafe
import com.lagradost.cloudstream3.mvvm.logError
import com.lagradost.cloudstream3.plugins.PluginManager
import com.lagradost.cloudstream3.plugins.ALLOWED_PLUGIN_API_NAME
import com.lagradost.cloudstream3.ui.APIRepository
import com.lagradost.cloudstream3.ui.APIRepository.Companion.noneApi
import com.lagradost.cloudstream3.ui.APIRepository.Companion.randomApi
import com.lagradost.cloudstream3.ui.WatchType
import com.lagradost.cloudstream3.ui.quicksearch.QuickSearchFragment
import com.lagradost.cloudstream3.ui.search.SEARCH_ACTION_FOCUSED
import com.lagradost.cloudstream3.ui.search.SearchClickCallback
import com.lagradost.cloudstream3.ui.search.SearchHelper
import com.lagradost.cloudstream3.ui.settings.Globals.TV
import com.lagradost.cloudstream3.ui.settings.Globals.EMULATOR
import com.lagradost.cloudstream3.ui.settings.Globals.PHONE
import com.lagradost.cloudstream3.ui.settings.Globals.isLayout
import com.lagradost.cloudstream3.utils.AppContextUtils.addProgramsToContinueWatching
import com.lagradost.cloudstream3.utils.AppContextUtils.filterHomePageListByFilmQuality
import com.lagradost.cloudstream3.utils.AppContextUtils.filterProviderByPreferredMedia
import com.lagradost.cloudstream3.utils.AppContextUtils.filterSearchResultByFilmQuality
import com.lagradost.cloudstream3.utils.AppContextUtils.loadResult
import com.lagradost.cloudstream3.utils.Coroutines.ioSafe
import com.lagradost.cloudstream3.utils.DOWNLOAD_HEADER_CACHE
import com.lagradost.cloudstream3.utils.DOWNLOAD_HEADER_CACHE_BACKUP
import com.lagradost.cloudstream3.utils.DataStoreHelper
import com.lagradost.cloudstream3.utils.DataStoreHelper.deleteAllResumeStateIds
import com.lagradost.cloudstream3.utils.DataStoreHelper.getAllResumeStateIds
import com.lagradost.cloudstream3.utils.DataStoreHelper.getAllWatchStateIds
import com.lagradost.cloudstream3.utils.DataStoreHelper.getBookmarkedData
import com.lagradost.cloudstream3.utils.DataStoreHelper.getCurrentAccount
import com.lagradost.cloudstream3.utils.DataStoreHelper.getLastWatched
import com.lagradost.cloudstream3.utils.DataStoreHelper.getResultWatchState
import com.lagradost.cloudstream3.utils.DataStoreHelper.getViewPos
import com.lagradost.cloudstream3.utils.downloader.DownloadObjects
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import java.util.EnumSet
import java.util.concurrent.CopyOnWriteArrayList

internal enum class NexoHomeSectionState { Loading, Ready, Empty, Failed }
internal data class NexoHomeSection(val name: String, val state: NexoHomeSectionState)
internal data class NexoHomeCatalog(val sections: List<NexoHomeSection>)

class HomeViewModel : ViewModel() {
    companion object {
        suspend fun getResumeWatching(): List<DataStoreHelper.ResumeWatchingResult>? {
            val resumeWatching = withContext(Dispatchers.IO) {
                getAllResumeStateIds()?.mapNotNull { id ->
                    getLastWatched(id)
                }?.sortedBy { -it.updateTime }
            }
            val resumeWatchingResult = withContext(Dispatchers.IO) {
                resumeWatching?.mapNotNull { resume ->
                    val headerCache = getKey<DownloadObjects.DownloadHeaderCached>(
                        DOWNLOAD_HEADER_CACHE,
                        resume.parentId.toString()
                    )

                    val data = if (headerCache == null) {
                        // We store resume watching data in download header cache
                        // Because downloads automatically pruned outdated download headers we
                        // removed resume watching data. We should restore the data for affected users.
                        val oldData = getKey<DownloadObjects.DownloadHeaderCached>(
                            DOWNLOAD_HEADER_CACHE_BACKUP,
                            resume.parentId.toString()
                        ) ?: return@mapNotNull null

                        // Restore data
                        setKey(DOWNLOAD_HEADER_CACHE, resume.parentId.toString(), oldData)
                        oldData
                    } else {
                        headerCache
                    }

                    val watchPos = getViewPos(resume.episodeId)

                    DataStoreHelper.ResumeWatchingResult(
                        data.name,
                        data.url,
                        data.apiName,
                        data.type,
                        data.poster,
                        watchPos,
                        resume.episodeId,
                        resume.parentId,
                        resume.episode,
                        resume.season,
                        resume.isFromDownload
                    )
                }
            }
            return resumeWatchingResult
        }
    }

    fun deleteResumeWatching() {
        deleteAllResumeStateIds()
        loadResumeWatching()
    }

    fun deleteBookmarks(list: List<SearchResponse>) {
        list.forEach { DataStoreHelper.deleteBookmarkedData(it.id) }
        loadStoredData()
    }

    var repo: APIRepository? = null

    private val _apiName = MutableLiveData<String>()
    val apiName: LiveData<String> = _apiName

    private val _currentAccount = MutableLiveData<DataStoreHelper.Account?>()
    val currentAccount: MutableLiveData<DataStoreHelper.Account?> = _currentAccount

    private val _randomItems = MutableLiveData<List<SearchResponse>?>(null)
    val randomItems: LiveData<List<SearchResponse>?> = _randomItems

    private var currentShuffledList: List<SearchResponse> = listOf()

    private fun autoloadRepo(): APIRepository {
        return APIRepository(apis.withLock { apis.first { it.hasMainPage } })
    }

    private val _availableWatchStatusTypes =
        MutableLiveData<Pair<Set<WatchType>, Set<WatchType>>>()
    val availableWatchStatusTypes: LiveData<Pair<Set<WatchType>, Set<WatchType>>> =
        _availableWatchStatusTypes
    private val _bookmarks = MutableLiveData<Pair<Boolean, List<SearchResponse>>>()
    val bookmarks: LiveData<Pair<Boolean, List<SearchResponse>>> = _bookmarks

    private val _resumeWatching = MutableLiveData<List<SearchResponse>>()
    private val _preview = MutableLiveData<Resource<Pair<Boolean, List<LoadResponse>>>>()
    private val previewResponses = CopyOnWriteArrayList<LoadResponse>()
    private val previewResponsesAdded = mutableSetOf<String>()

    val resumeWatching: LiveData<List<SearchResponse>> = _resumeWatching
    val preview: LiveData<Resource<Pair<Boolean, List<LoadResponse>>>> = _preview
    private var resumeWatchingJob: Job? = null
    private var resumeProfile = DataStoreHelper.selectedKeyIndex

    private fun loadResumeWatching() {
        resumeWatchingJob?.cancel()
        val profile = DataStoreHelper.selectedKeyIndex
        if (resumeProfile != profile) {
            resumeProfile = profile
            _resumeWatching.postValue(emptyList())
        }
        resumeWatchingJob = viewModelScope.launchSafe {
            val result = getResumeWatching().orEmpty()
            if (profile != DataStoreHelper.selectedKeyIndex) return@launchSafe
            _resumeWatching.value = result
            if (isLayout(TV) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ioSafe { if (profile == DataStoreHelper.selectedKeyIndex) activity?.addProgramsToContinueWatching(result) }
            }
        }
    }

    fun loadStoredData(preferredWatchStatus: Set<WatchType>?) = viewModelScope.launchSafe {
        val watchStatusIds = withContext(Dispatchers.IO) {
            getAllWatchStateIds()?.map { id ->
                Pair(id, getResultWatchState(id))
            }
        }?.distinctBy { it.first } ?: return@launchSafe

        val length = WatchType.entries.size
        val currentWatchTypes = mutableSetOf<WatchType>()

        for (watch in watchStatusIds) {
            currentWatchTypes.add(watch.second)
            if (currentWatchTypes.size >= length) {
                break
            }
        }

        currentWatchTypes.remove(WatchType.NONE)

        if (currentWatchTypes.size <= 0) {
            DataStoreHelper.homeBookmarkedList = intArrayOf()
            _availableWatchStatusTypes.postValue(setOf<WatchType>() to setOf())
            _bookmarks.postValue(Pair(false, ArrayList()))
            return@launchSafe
        }

        val watchPrefNotNull = preferredWatchStatus ?: EnumSet.of(currentWatchTypes.first())
        //if (currentWatchTypes.any { watchPrefNotNull.contains(it) }) watchPrefNotNull else listOf(currentWatchTypes.first())

        DataStoreHelper.homeBookmarkedList = watchPrefNotNull.map { it.internalId }.toIntArray()
        _availableWatchStatusTypes.postValue(

            watchPrefNotNull to
                    currentWatchTypes,

            )

        val list = withContext(Dispatchers.IO) {
            watchStatusIds.filter { watchPrefNotNull.contains(it.second) }
                .mapNotNull { getBookmarkedData(it.first) }
                .sortedBy { -it.latestUpdatedTime }
        }
        _bookmarks.postValue(Pair(true, list))
    }

    private var onGoingLoad: Job? = null
    private var isCurrentlyLoadingName: String? = null
    private fun loadAndCancel(api: MainAPI) {
        onGoingLoad?.cancel()
        addJob?.cancel()
        addJob = null
        val repository = APIRepository(api)
        repo = repository
        isCurrentlyLoadingName = api.name
        onGoingLoad = if (api.name == ALLOWED_PLUGIN_API_NAME && isLayout(PHONE or TV or EMULATOR)) {
            viewModelScope.launchSafe { loadNexoCatalog(repository) }
        } else {
            _nexoCatalog.value = null
            load(repository)
        }
    }

    data class ExpandableHomepageList(
        var list: HomePageList,
        var currentPage: Int,
        var hasNext: Boolean,
        var loading: Boolean = false,
        var error: Boolean = false,
    )

    private val expandable: MutableMap<String, ExpandableHomepageList> = mutableMapOf()
    private val _page =
        MutableLiveData<Resource<Map<String, ExpandableHomepageList>>>(Resource.Loading())
    val page: LiveData<Resource<Map<String, ExpandableHomepageList>>> = _page
    private val _nexoCatalog = MutableLiveData<NexoHomeCatalog?>()
    internal val nexoCatalog: LiveData<NexoHomeCatalog?> = _nexoCatalog
    private val nexoSections = linkedMapOf<String, NexoHomeSectionState>()
    private var nexoHero: SearchResponse? = null

    private suspend fun loadNexoCatalog(repository: APIRepository) {
        expandable.clear()
        nexoSections.clear()
        nexoHero = null
        previewResponses.clear()
        previewResponsesAdded.clear()
        currentShuffledList = emptyList()
        repository.mainPage.forEach { nexoSections[it.name] = NexoHomeSectionState.Loading }
        _apiName.value = repository.name
        _randomItems.value = emptyList()
        _preview.value = Resource.Loading()
        _page.value = Resource.Loading()
        publishNexoCatalog()
        try {
            repository.initialHomeSections().collect { (index, response) -> applyNexoSection(repository, index, response) }
            addJob?.join()
            if (repo === repository) seedNexoCarousel(repository)
        } finally {
            if (repo === repository) isCurrentlyLoadingName = null
        }
    }

    internal fun retryNexoHomeSection(name: String) = viewModelScope.launchSafe {
        val repository = repo ?: return@launchSafe
        val index = repository.mainPage.indexOfFirst { it.name == name }
        if (index < 0 || nexoSections[name] != NexoHomeSectionState.Failed) return@launchSafe
        nexoSections[name] = NexoHomeSectionState.Loading
        publishNexoCatalog()
        repository.initialHomeSections(listOf(index)).collect { (key, response) -> applyNexoSection(repository, key, response) }
        addJob?.join()
        if (repo === repository && nexoSections.none { it.value == NexoHomeSectionState.Loading }) seedNexoCarousel(repository)
    }

    private fun applyNexoSection(repository: APIRepository, index: Int, response: Resource<HomePageResponse?>) {
        if (repo !== repository) return
        val name = repository.mainPage[index].name
        if (nexoSections[name] != NexoHomeSectionState.Loading) return
        val data = (response as? Resource.Success)?.value
        val row = data?.items?.firstOrNull { it.name == name } ?: data?.items?.singleOrNull()?.copy(name = name)
        val filtered = row?.let { context?.filterHomePageListByFilmQuality(it) ?: it }
        nexoSections[name] = when {
            response is Resource.Failure -> NexoHomeSectionState.Failed
            filtered == null || filtered.list.isEmpty() -> NexoHomeSectionState.Empty
            else -> {
                expandable[name] = ExpandableHomepageList(filtered.copy(list = CopyOnWriteArrayList(filtered.list)), 1, data?.hasNext == true)
                NexoHomeSectionState.Ready
            }
        }
        if (nexoHero == null && filtered != null && filtered.list.isNotEmpty()) {
            nexoHero = selectHeroCandidate(listOf(filtered.list), resumeWatching.value.orEmpty().mapTo(mutableSetOf()) { it.url })
        }
        publishNexoCatalog()
        if (nexoHero != null && previewResponsesAdded.isEmpty()) loadNexoPreview(repository, 1)
    }

    private fun publishNexoCatalog() {
        if (expandable.isNotEmpty() || nexoSections.none { it.value == NexoHomeSectionState.Loading }) publishPage(nexo = true)
        _nexoCatalog.value = NexoHomeCatalog(nexoSections.map { (name, state) -> NexoHomeSection(name, state) })
    }

    private fun seedNexoCarousel(repository: APIRepository) {
        currentShuffledList = nexoSections.keys.flatMap { expandable[it]?.list?.list.orEmpty() }.distinctBy { it.url }.shuffled()
        _randomItems.value = currentShuffledList
        loadNexoPreview(repository, (3 - previewResponses.size).coerceAtLeast(1))
    }

    private fun loadNexoPreview(repository: APIRepository, limit: Int) {
        if (addJob?.isActive == true) return
        val available = (listOfNotNull(nexoHero) + currentShuffledList).distinctBy { it.url }
        val batch = available.filterNot { it.url in previewResponsesAdded }.take(limit)
        if (batch.isEmpty()) {
            if (_preview.value is Resource.Loading) _preview.value = Resource.Success(false to emptyList())
            return
        }
        addJob = viewModelScope.launchSafe {
            previewResponsesAdded.addAll(batch.map { it.url })
            val loaded = batch.amap { repository.load(it.url) }.mapNotNull { (it as? Resource.Success)?.value }
            if (repo !== repository) return@launchSafe
            previewResponses.addAll(loaded)
            val hasMore = currentShuffledList.any { it.url !in previewResponsesAdded }
            addJob = null
            _preview.value = Resource.Success(hasMore to previewResponses.toList())
        }
    }

    val lock: MutableSet<String> = mutableSetOf()

    suspend fun expandAndReturn(name: String): ExpandableHomepageList? {
        val generation = repo
        val lockKey = "${System.identityHashCode(generation)}/$name"
        if (lock.contains(lockKey) || expandable[name]?.hasNext != true) return null
        lock += lockKey
        val current = expandable[name] ?: return null
        current.loading = true
        current.error = false
        publishPage()
        try {
        generation?.apply {
            waitForHomeDelay()
            if (repo !== generation) return null

            expandable[name]?.let { current ->
                debugAssert({ !current.hasNext }) {
                    "Expand called when not needed"
                }

                val nextPage = current.currentPage + 1
                val next = withContext(Dispatchers.IO) { getMainPage(nextPage, mainPage.indexOfFirst { it.name == name }) }
                if (repo !== generation) return null
                if (com.lagradost.cloudstream3.BuildConfig.DEBUG) Log.d("LitePagination", "Home $name page=$nextPage success=${next is Resource.Success}")
                if (next is Resource.Success) {
                    next.value.filterNotNull().forEach { main ->
                        main.items.forEach { newList ->
                            val key = newList.name
                            expandable[key]?.apply {
                                hasNext = main.hasNext
                                currentPage = nextPage

                                debugWarning({ newList.list.any { outer -> this.list.list.any { it.url == outer.url } } }) {
                                    "Expanded contained an item that was previously already in the list\n${list.name} = ${this.list.list}\n${newList.name} = ${newList.list}"
                                }

                                this.list.list += newList.list
                                this.list.list = this.list.list.distinctBy { it.url } // just to be sure we are not adding the same shit for some reason
                            } ?: debugWarning {
                                "Expanded an item not in main load named $key, current list is ${expandable.keys}"
                            }
                        }
                    }
                } else {
                    current.error = true
                }
            }
        }
        } finally {
            current.loading = false
            lock -= lockKey
            if (repo === generation) publishPage()
        }
        return expandable[name]
    }

    private fun publishPage(nexo: Boolean = _nexoCatalog.value != null) {
        val keys = if (nexo) nexoSections.keys else expandable.keys
        val snapshot = Resource.Success(keys.mapNotNull { name ->
            expandable[name]?.let { row -> name to row.copy(list = row.list.copy(list = row.list.list.toList())) }
        }.toMap())
        if (nexo) _page.value = snapshot else _page.postValue(snapshot)
    }

    // this is soo over engineered, but idk how I can make it clean without making the main api harder to use :pensive:
    fun expand(name: String) = viewModelScope.launchSafe {
        expandAndReturn(name)
    }

    // returns the amount of items added and modifies current
    private suspend fun updatePreviewResponses(
        current: MutableList<LoadResponse>,
        alreadyAdded: MutableSet<String>,
        shuffledList: List<SearchResponse>,
        size: Int
    ): Int {
        var count = 0

        val addItems = arrayListOf<SearchResponse>()
        for (searchResponse in shuffledList) {
            if (!alreadyAdded.contains(searchResponse.url)) {
                addItems.add(searchResponse)
                previewResponsesAdded.add(searchResponse.url)
                if (++count >= size) {
                    break
                }
            }
        }

        val add = addItems.amap { searchResponse ->
            repo?.load(searchResponse.url)
        }.mapNotNull { if (it != null && it is Resource.Success) it.value else null }
        current.addAll(add)
        return add.size
    }

    private var addJob: Job? = null
    fun loadMoreHomeScrollResponses() {
        if (_nexoCatalog.value != null) {
            repo?.let { loadNexoPreview(it, 1) }
            return
        }
        addJob = ioSafe {
            updatePreviewResponses(previewResponses, previewResponsesAdded, currentShuffledList, 1)
            _preview.postValue(Resource.Success((previewResponsesAdded.size < currentShuffledList.size) to previewResponses))
        }
    }

    private fun load(repository: APIRepository): Job = ioSafe {
        _apiName.postValue(repository.name)
        _randomItems.postValue(listOf())

        if (!repository.hasMainPage) {
            _page.postValue(Resource.Success(emptyMap()))
            _preview.postValue(Resource.Failure(false, "No homepage"))
            return@ioSafe
        }


        _page.postValue(Resource.Loading())
        _preview.postValue(Resource.Loading())
        when (val data = repository.getMainPage(1, null)) {
            is Resource.Success -> {
                try {
                    expandable.clear()
                    data.value.forEach { home ->
                        home?.items?.forEach { list ->
                            val filteredList =
                                context?.filterHomePageListByFilmQuality(list) ?: list
                            expandable[list.name] =
                                ExpandableHomepageList(
                                    filteredList.copy(
                                        list = CopyOnWriteArrayList(
                                            filteredList.list
                                        )
                                    ), 1, home.hasNext
                                )
                        }
                    }

                    val showCatalogBeforePreview = isLayout(TV)
                    if (showCatalogBeforePreview) publishPage()

                    val items = data.value.mapNotNull { it?.items }.flatten()


                    previewResponses.clear()
                    previewResponsesAdded.clear()

                    //val home = data.value
                    if (items.isNotEmpty()) {
                        val currentList =
                            items.shuffled().filter { it.list.isNotEmpty() }
                                .flatMap { it.list }
                                .distinctBy { it.url }.toList()

                        if (currentList.isNotEmpty()) {
                            val randomItems =
                                context?.filterSearchResultByFilmQuality(currentList.shuffled())
                                    ?: currentList.shuffled()

                            updatePreviewResponses(
                                previewResponses,
                                previewResponsesAdded,
                                randomItems,
                                3
                            )

                            _randomItems.postValue(randomItems)
                            currentShuffledList = randomItems
                        }
                    }
                    if (previewResponses.isEmpty()) {
                        _preview.postValue(
                            Resource.Failure(
                                false,
                                "No homepage responses"
                            )
                        )
                    } else {
                        _preview.postValue(Resource.Success((previewResponsesAdded.size < currentShuffledList.size) to previewResponses))
                    }
                    if (!showCatalogBeforePreview) publishPage()
                } catch (e: Exception) {
                    _randomItems.postValue(emptyList())
                    logError(e)
                }
            }

            is Resource.Failure -> {
                @Suppress("UNNECESSARY_NOT_NULL_ASSERTION")
                _page.postValue(data)
                @Suppress("UNNECESSARY_NOT_NULL_ASSERTION")
                _preview.postValue(data)
            }

            else -> Unit
        }
        isCurrentlyLoadingName = null
    }

    fun click(callback: SearchClickCallback) {
        if (callback.action != SEARCH_ACTION_FOCUSED) {
            SearchHelper.handleSearchClickCallback(callback)
        }
    }

    private val _popup = MutableLiveData<Pair<ExpandableHomepageList, (() -> Unit)?>?>(null)
    val popup: LiveData<Pair<ExpandableHomepageList, (() -> Unit)?>?> = _popup

    fun popup(list: ExpandableHomepageList?, deleteCallback: (() -> Unit)? = null) {
        if (list == null)
            _popup.postValue(null)
        else
            _popup.postValue(list to deleteCallback)
    }

    private fun bookmarksUpdated(unused: Boolean) {
        reloadStored()
    }

    private fun afterPluginsLoaded(forceReload: Boolean) {
        loadAndCancel(com.lagradost.cloudstream3.plugins.ALLOWED_PLUGIN_API_NAME, forceReload)
    }

    private fun afterMainPluginsLoaded(unused: Boolean = false) {
        loadAndCancel(com.lagradost.cloudstream3.plugins.ALLOWED_PLUGIN_API_NAME, false)
    }

    private fun reloadHome(unused: Boolean = false) {
        loadAndCancel(com.lagradost.cloudstream3.plugins.ALLOWED_PLUGIN_API_NAME, true)
    }

    private fun reloadAccount(unused: Boolean = false) {
        viewModelScope.launchSafe {
            _currentAccount.value = getCurrentAccount()
            if (resumeProfile != DataStoreHelper.selectedKeyIndex) reloadStored()
        }
    }

    init {
        MainActivity.bookmarksUpdatedEvent += ::bookmarksUpdated
        MainActivity.afterPluginsLoadedEvent += ::afterPluginsLoaded
        MainActivity.mainPluginsLoadedEvent += ::afterMainPluginsLoaded
        MainActivity.reloadHomeEvent += ::reloadHome
        MainActivity.reloadAccountEvent += ::reloadAccount
    }

    override fun onCleared() {
        MainActivity.bookmarksUpdatedEvent -= ::bookmarksUpdated
        MainActivity.afterPluginsLoadedEvent -= ::afterPluginsLoaded
        MainActivity.mainPluginsLoadedEvent -= ::afterMainPluginsLoaded
        MainActivity.reloadHomeEvent -= ::reloadHome
        MainActivity.reloadAccountEvent -= ::reloadAccount
        super.onCleared()
    }

    fun queryTextSubmit(query: String) {
        QuickSearchFragment.pushSearch(
            query,
            repo?.name?.let { arrayOf(it) })
    }

    fun queryTextChange(newText: String) {
        // do nothing
    }

    fun loadStoredData() {
        val list = EnumSet.noneOf(WatchType::class.java)
        DataStoreHelper.homeBookmarkedList.map { WatchType.fromInternalId(it) }.let {
            list.addAll(it)
        }
        loadStoredData(list)
    }

    fun reloadStored() {
        loadResumeWatching()
        loadStoredData()
    }

    fun click(load: LoadClickCallback) {
        loadResult(load.response.url, load.response.apiName, load.response.name, load.action)
    }

    fun heroCandidate(): SearchResponse? {
        if (_nexoCatalog.value != null) return nexoHero
        val currentPage = page.value
        if (currentPage !is Resource.Success) return null
        val resumeUrls: Set<String> =
            resumeWatching.value?.map { it.url }?.toSet() ?: emptySet()
        return selectHeroCandidate(currentPage.value.values.map { it.list.list }, resumeUrls)
    }

    suspend fun loadHeroBackdrop(url: String): Resource<LoadResponse>? {
        Log.i("HomeViewModel", "heroBackdrop load=$url")
        return repo?.load(url)
    }

    // only save the key if it is from UI, as we don't want internal functions changing the setting
    fun loadAndCancel(
        preferredApiName: String?,
        forceReload: Boolean = true,
        fromUI: Boolean = false
    ) =
        viewModelScope.launchSafe {
            Log.i("HomeViewModel", "loadAndCancel preferred=$preferredApiName forceReload=$forceReload")
            //println("trying to load $preferredApiName")
            // Since plugins are loaded in stages this function can get called multiple times.
            // The issue with this is that the homepage may be fetched multiple times while the first request is loading
            // api?.let { expandable[it.name]?.list?.list?.isNotEmpty() } == true
            val currentPage = page.value

            // if we don't need to reload and we have a valid homepage or currently loading the same thing then return
            val currentLoading = isCurrentlyLoadingName
            if (!forceReload && (currentPage is Resource.Success && currentPage.value.isNotEmpty() || (currentLoading != null && currentLoading == preferredApiName))) {
                return@launchSafe
            }

            val api = getApiFromNameNull(preferredApiName)
            if (preferredApiName == noneApi.name) {
                // just set to random
                if (fromUI) DataStoreHelper.currentHomePage = noneApi.name
                loadAndCancel(noneApi)
            } else if (preferredApiName == randomApi.name) {
                // randomize the api, if none exist like if not loaded or not installed
                // then use nothing
                val validAPIs = context?.filterProviderByPreferredMedia()
                if (validAPIs.isNullOrEmpty()) {
                    loadAndCancel(noneApi)
                } else {
                    val apiRandom = validAPIs.random()
                    loadAndCancel(apiRandom)
                    if (fromUI) DataStoreHelper.currentHomePage = apiRandom.name
                }
            } else if (api == null) {
                // API is not found aka not loaded or removed, post the loading
                // progress if waiting for plugins, otherwise nothing
                if (PluginManager.loadedOnlinePlugins || PluginManager.isSafeMode()) {
                    loadAndCancel(noneApi)
                } else {
                    _page.postValue(Resource.Loading())
                    if (preferredApiName != null)
                        _apiName.postValue(preferredApiName)
                }
            } else {
                // if the api is found, then set it to it and save key
                if (fromUI) DataStoreHelper.currentHomePage = api.name
                loadAndCancel(api)
            }
            reloadAccount()
        }
}

// spec §9.1/AC3: first item not already in Continue Watching, else first item of the first row
internal fun selectHeroCandidate(
    rows: List<List<SearchResponse>>,
    resumeUrls: Set<String>,
): SearchResponse? {
    var firstItem: SearchResponse? = null
    for (items in rows) {
        if (items.isEmpty()) continue
        if (firstItem == null) firstItem = items.first()
        items.firstOrNull { it.url !in resumeUrls }?.let { return it }
    }
    return firstItem
}
