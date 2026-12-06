package com.lagradost.cloudstream3.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.LiveData
import androidx.lifecycle.Observer
import androidx.lifecycle.viewmodel.compose.viewModel
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.mvvm.Resource
import com.lagradost.cloudstream3.ui.lite.LiteColors
import com.lagradost.cloudstream3.ui.lite.LiteEmptyState
import com.lagradost.cloudstream3.ui.lite.LiteHeroCarousel
import com.lagradost.cloudstream3.ui.lite.LiteHeroItem
import com.lagradost.cloudstream3.ui.lite.LiteErrorState
import com.lagradost.cloudstream3.ui.lite.LitePosterCard
import com.lagradost.cloudstream3.ui.lite.LiteRadii
import com.lagradost.cloudstream3.ui.lite.LiteRow
import com.lagradost.cloudstream3.ui.lite.LiteSkeleton
import com.lagradost.cloudstream3.ui.lite.LiteSpacing
import com.lagradost.cloudstream3.ui.lite.LiteLandscapeCard
import com.lagradost.cloudstream3.ui.lite.LiteType
import com.lagradost.cloudstream3.ui.lite.LiteHeader
import com.lagradost.cloudstream3.ui.lite.openLiteSearch
import com.lagradost.cloudstream3.ui.lite.LiteGrid
import com.lagradost.cloudstream3.ui.lite.liteState
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.appcompat.app.AlertDialog
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.lagradost.cloudstream3.plugins.ensureAllowedProvider
import com.lagradost.cloudstream3.plugins.ALLOWED_PLUGIN_API_NAME
import com.lagradost.cloudstream3.ui.lite.LiteWidthClass
import com.lagradost.cloudstream3.ui.lite.rememberLiteBreakpoint
import com.lagradost.cloudstream3.ui.search.SEARCH_ACTION_LOAD
import com.lagradost.cloudstream3.ui.search.SEARCH_ACTION_PLAY_FILE
import com.lagradost.cloudstream3.ui.search.SearchClickCallback
import com.lagradost.cloudstream3.utils.AppContextUtils.isNetworkAvailable
import com.lagradost.cloudstream3.utils.AppContextUtils.getNameFull
import com.lagradost.cloudstream3.utils.AppContextUtils.loadResult
import com.lagradost.cloudstream3.utils.DataStoreHelper
import com.lagradost.cloudstream4.compose.Screen
import kotlin.math.min

/**
 * Lite Home screen (T3.1). Renders the EXISTING [HomeViewModel] homepage data
 * with the Fase-2 Lite components (poster cards + rows + loading/empty/error).
 *
 * Data-driven only: maps the `HomePageList` the provider already produces and
 * never invents model fields. Card click / detail navigation is intentionally
 * out of scope here (F3/F4 own it); this task is the host + navigation wiring.
 *
 * TV/emulator never reaches this screen — [HomeFragment2] proxies the legacy
 * [HomeFragment] on those layouts and only calls [Content] on phone/tablet.
 */
@OptIn(ExperimentalMaterial3Api::class)
object HomeScreen : Screen {

    @Composable
    override fun Content() {
        val viewModel = viewModel { HomeViewModel() }

        val apiName by viewModel.apiName.observeAsStateCompat(null)
        val page by viewModel.page.observeAsStateCompat(null)
        val catalog by viewModel.nexoCatalog.observeAsStateCompat(null)
        val resumeState by viewModel.resumeWatching.observeAsStateCompat(null)
        val preview by viewModel.preview.observeHeroPreview()
        val composeView = LocalView.current
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        var providerReady by remember {
            mutableStateOf(true.takeIf { (viewModel.page.value as? Resource.Success)?.value?.isNotEmpty() == true })
        }
        var section by rememberSaveable { mutableStateOf<String?>(null) }
        var favorites by remember { mutableStateOf(emptyList<SearchResponse>()) }
        var libraryRevision by remember { mutableStateOf(0) }
        var libraryProfile by remember { mutableStateOf(DataStoreHelper.selectedKeyIndex) }
        DisposableEffect(scope) {
            val observer: (Boolean) -> Unit = { scope.launch { libraryRevision++ } }
            com.lagradost.cloudstream3.MainActivity.bookmarksUpdatedEvent += observer
            com.lagradost.cloudstream3.MainActivity.reloadAccountEvent += observer
            onDispose {
                com.lagradost.cloudstream3.MainActivity.bookmarksUpdatedEvent -= observer
                com.lagradost.cloudstream3.MainActivity.reloadAccountEvent -= observer
            }
        }
        LaunchedEffect(libraryRevision) {
            val profile = DataStoreHelper.selectedKeyIndex
            if (libraryProfile != profile) {
                libraryProfile = profile
                favorites = emptyList()
            }
            val stored = withContext(kotlinx.coroutines.Dispatchers.IO) { DataStoreHelper.getAllFavorites() }
            if (DataStoreHelper.selectedKeyIndex == profile) favorites = stored
        }

        LaunchedEffect(Unit) {
            viewModel.reloadStored()
            providerReady = withContext(kotlinx.coroutines.Dispatchers.IO) {
                com.lagradost.cloudstream3.CommonActivity.activity?.let { ensureAllowedProvider(it) } ?: false
            }
            // Same initial load the legacy HomeFragment issues; the VM de-dupes
            // repeated plugin events (see HomeViewModel.loadAndCancel guards).
            if (providerReady == true) viewModel.loadAndCancel(ALLOWED_PLUGIN_API_NAME, forceReload = false)
        }

        val heroUi = viewModel.heroCandidate()?.let { candidate ->
            val details = preview?.items?.firstOrNull { it.url == candidate.url }
            HeroUi(
                key = candidate.url,
                title = candidate.name,
                imageUrl = details?.backgroundPosterUrl ?: details?.posterUrl ?: candidate.posterUrl,
                metadata = details?.tags?.take(3)?.joinToString(" • "),
                onDetail = { loadResult(candidate.url, candidate.apiName, candidate.name) },
            )
        }
        var extraPreviewAttempts by remember(apiName) { mutableStateOf(0) }
        LaunchedEffect(preview?.revision, apiName) {
            val current = preview
            if (current == null) extraPreviewAttempts = 0
            else if (current.revision > 0 && current.items.size < 5 && current.hasMore && extraPreviewAttempts < 5) {
                // Reuse the original loader, with bounded retries if a candidate fails.
                extraPreviewAttempts++
                viewModel.loadMoreHomeScrollResponses()
            }
        }
        val heroes = (listOfNotNull(heroUi) + preview?.items.orEmpty().map { response ->
            HeroUi(
                key = response.url,
                title = response.name,
                imageUrl = response.backgroundPosterUrl ?: response.posterUrl,
                metadata = response.tags?.take(3)?.joinToString(" • "),
                onDetail = { loadResult(response.url, response.apiName, response.name) },
            )
        }).distinctBy { it.key }.take(5)

        val detailsLabel = stringResource(R.string.lite_hero_details)
        val deleteLabel = stringResource(R.string.delete)
        HomeContent(
            page = when (providerReady) {
                null -> Resource.Loading()
                false -> Resource.Failure(false, "Provider unavailable")
                true -> page
            },
            catalog = catalog.takeIf { providerReady == true },
            heroes = heroes,
            resume = resumeState.orEmpty(),
            bookmarks = favorites,
            onSectionClick = { section = it },
            onResumeLongClick = { card ->
                AlertDialog.Builder(context).setTitle(card.name)
                    .setItems(arrayOf(detailsLabel, deleteLabel)) { _, index ->
                        if (index == 0) loadResult(card.url, card.apiName, card.name)
                        else (card as? DataStoreHelper.ResumeWatchingResult)?.let {
                            DataStoreHelper.removeLastWatched(it.parentId)
                            viewModel.reloadStored()
                        }
                    }.show()
            },
            onResumeClick = { card ->
                viewModel.click(
                    SearchClickCallback(SEARCH_ACTION_PLAY_FILE, composeView, -1, card)
                )
            },
            onBookmarkClick = { card ->
                viewModel.click(
                    SearchClickCallback(SEARCH_ACTION_LOAD, composeView, -1, card)
                )
            },
            onProviderClick = { card ->
                viewModel.click(
                    SearchClickCallback(SEARCH_ACTION_LOAD, composeView, -1, card)
                )
            },
            onProviderLoadMore = { name -> viewModel.expand(name) },
            onSectionRetry = { name -> viewModel.retryNexoHomeSection(name) },
            onRetry = {
                scope.launch {
                    providerReady = null
                    providerReady = withContext(kotlinx.coroutines.Dispatchers.IO) {
                        (com.lagradost.cloudstream3.CommonActivity.activity ?: context as? android.app.Activity)?.let { ensureAllowedProvider(it) } ?: false
                    }
                    if (providerReady == true) viewModel.loadAndCancel(ALLOWED_PLUGIN_API_NAME, forceReload = true, fromUI = true)
                }
            },
        )
        section?.let { name ->
            val loadedRows = (page as? Resource.Success)?.value
            val row = loadedRows?.get(name)
            val sectionLoading = catalog?.sections?.any {
                it.name == name && it.state == NexoHomeSectionState.Loading
            } == true
            key(name) {
                if (loadedRows != null && row?.list?.list.isNullOrEmpty() && !sectionLoading) {
                    LaunchedEffect(name) { section = null }
                }
                SectionSheet(name, row, onDismiss = { section = null }, onLoadMore = { viewModel.expand(name) })
            }
        }
    }

    @Composable
    private fun SectionSheet(
        name: String,
        row: HomeViewModel.ExpandableHomepageList?,
        onDismiss: () -> Unit,
        onLoadMore: () -> Unit,
    ) {
        var anchorUrl by rememberSaveable { mutableStateOf<String?>(null) }
        var anchorIndex by rememberSaveable { mutableStateOf(0) }
        var anchorOffset by rememberSaveable { mutableStateOf(0) }
        var savedSheetValue by rememberSaveable { mutableStateOf(SheetValue.Hidden) }
        if (row == null || row.list.list.isEmpty()) return
        val items = row.list.list
        val gridState = remember {
            val matchingIndex = items.indexOfFirst { it.url == anchorUrl }
            val initialIndex = if (matchingIndex >= 0) matchingIndex else anchorIndex.coerceIn(items.indices)
            LazyGridState(initialIndex, anchorOffset)
        }
        val density by rememberUpdatedState(LocalDensity.current)
        val sheetState = remember {
            val initialValue = savedSheetValue
            var openingExpanded = initialValue == SheetValue.Expanded
            // Keep the existing modal anchors and gesture thresholds with an explicit initial value.
            @Suppress("DEPRECATION")
            SheetState(
                skipPartiallyExpanded = false,
                positionalThreshold = { with(density) { 56.dp.toPx() } },
                velocityThreshold = { with(density) { 125.dp.toPx() } },
                initialValue = initialValue,
                confirmValueChange = { target ->
                    if (openingExpanded && target != SheetValue.Hidden) {
                        openingExpanded = false
                        // Material calls show() after measuring, even when already expanded.
                        target == SheetValue.Expanded
                    } else {
                        true
                    }
                },
            )
        }

        fun saveGridPosition() {
            val index = gridState.firstVisibleItemIndex
            val visible = gridState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index } ?: return
            val url = visible.key as? String ?: return
            anchorUrl = url
            anchorIndex = index
            anchorOffset = gridState.firstVisibleItemScrollOffset
        }

        LaunchedEffect(gridState) {
            snapshotFlow { gridState.layoutInfo }.collect { saveGridPosition() }
        }
        LaunchedEffect(sheetState) {
            snapshotFlow { sheetState.currentValue }.collect {
                if (it != SheetValue.Hidden) savedSheetValue = it
            }
        }

        ModalBottomSheet(
            onDismissRequest = onDismiss,
            containerColor = LiteColors.background,
            sheetState = sheetState,
            sheetMaxWidth = Dp.Unspecified,
        ) {
            Text(name, style = LiteType.rowTitle, modifier = Modifier.padding(LiteSpacing.screenPadding))
            LiteGrid(
                items, onClick = { item ->
                    saveGridPosition()
                    val currentSheetValue = sheetState.currentValue
                    if (currentSheetValue != SheetValue.Hidden) savedSheetValue = currentSheetValue
                    loadResult(item.url, item.apiName, item.name)
                },
                modifier = Modifier.fillMaxWidth().height((LocalConfiguration.current.screenHeightDp * 0.8f).dp),
                hasNext = row.hasNext, loading = row.loading, error = row.error,
                pageKey = row.currentPage, onLoadMore = onLoadMore, state = gridState,
            )
        }
    }

    @Composable
    private fun HomeContent(
        page: Resource<Map<String, HomeViewModel.ExpandableHomepageList>>?,
        catalog: NexoHomeCatalog?,
        heroes: List<HeroUi>,
        resume: List<SearchResponse>,
        bookmarks: List<SearchResponse>,
        onResumeClick: (SearchResponse) -> Unit,
        onBookmarkClick: (SearchResponse) -> Unit,
        onProviderClick: (SearchResponse) -> Unit,
        onProviderLoadMore: (String) -> Unit,
        onSectionRetry: (String) -> Unit,
        onSectionClick: (String) -> Unit,
        onResumeLongClick: (SearchResponse) -> Unit,
        onRetry: () -> Unit,
    ) {
        val metrics = rememberHomeMetrics()
        val context = LocalContext.current
        val state = rememberLazyListState()
        val rows = (page as? Resource.Success)?.value.orEmpty()
        val sections = catalog?.sections ?: rows.keys.map { NexoHomeSection(it, NexoHomeSectionState.Ready) }
        val preparing = catalog == null && (page == null || page is Resource.Loading)
        val pending = preparing || sections.any { it.state == NexoHomeSectionState.Loading }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(LiteColors.background)
        ) {
            val view = LocalView.current
            LiteHeader(stringResource(R.string.app_name), { openLiteSearch(view) })

            LazyColumn(
                modifier = Modifier.weight(1f),
                state = state,
                contentPadding = PaddingValues(vertical = LiteSpacing.rowSpacing),
                verticalArrangement = Arrangement.spacedBy(LiteSpacing.rowSpacing),
            ) {
                if (heroes.isNotEmpty()) {
                    item(key = "lite_hero") {
                        LiteHeroCarousel(
                            items = heroes.map { LiteHeroItem(it.key, it.title, it.imageUrl, it.metadata) },
                            onDetail = { selected -> heroes.firstOrNull { it.key == selected.key }?.onDetail?.invoke() },
                            fixedHeight = metrics.heroHeight,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                } else if (pending) {
                    item(key = "lite_hero") {
                        LiteSkeleton(Modifier.fillMaxWidth().height(metrics.heroHeight),
                            shape = androidx.compose.ui.graphics.RectangleShape)
                    }
                }
                if (resume.isNotEmpty()) {
                    item(key = "lite_continue_watching") {
                        LiteRow(
                            title = stringResource(R.string.continue_watching),
                            items = resume,
                            key = { it.url },
                        ) { card ->
                            LiteLandscapeCard(
                                imageUrl = card.posterUrl,
                                title = card.name,
                                subtitle = (card as? DataStoreHelper.ResumeWatchingResult)?.let {
                                    if ((it.episode ?: 0) > 0) context.getNameFull(null, it.episode, it.season) else null
                                },
                                progress = resumeProgress(card),
                                modifier = Modifier.width(metrics.landscapeWidth),
                                onClick = { onResumeClick(card) },
                                onLongClick = { onResumeLongClick(card) },
                            )
                        }
                    }
                }
                if (bookmarks.isNotEmpty()) {
                    item(key = "lite_bookmarks") {
                        LiteRow(
                            title = stringResource(R.string.favorites_list_name),
                            items = bookmarks,
                            key = { it.url },
                        ) { card ->
                            LitePosterCard(
                                imageUrl = card.posterUrl,
                                contentDescription = card.name,
                                modifier = Modifier.width(metrics.posterWidth),
                                onClick = { onBookmarkClick(card) },
                            )
                        }
                    }
                }
                if (preparing) {
                    items(3, key = { "home-loading-$it" }) { LiteHomeRowSkeleton(metrics, null) }
                }
                items(sections.filter { it.state != NexoHomeSectionState.Empty }, key = { "home-section-${it.name}" }) { (name, status) ->
                    val expand = rows[name]
                    when {
                        status == NexoHomeSectionState.Failed -> LiteErrorState(
                            message = name,
                            onRetry = { onSectionRetry(name) },
                        )
                        status == NexoHomeSectionState.Loading || expand == null -> LiteHomeRowSkeleton(metrics, name)
                        expand.list.list.isNotEmpty() -> LiteRow(
                            title = name,
                            items = expand.list.list,
                            key = { it.url },
                            onTitleClick = { onSectionClick(name) },
                            loading = expand.loading,
                            error = expand.error,
                            pageKey = expand.currentPage,
                            onLoadMore = if (expand.hasNext) {
                                { onProviderLoadMore(name) }
                            } else null,
                        ) { item ->
                            LitePosterCard(
                                imageUrl = item.posterUrl,
                                contentDescription = item.name,
                                modifier = Modifier.width(metrics.posterWidth),
                                onClick = { onProviderClick(item) },
                            )
                        }
                    }
                }
                if (page is Resource.Failure && catalog == null) {
                    item(key = "home-catalog-error") {
                        LiteErrorState(
                            message = stringResource(if (context.isNetworkAvailable()) R.string.error else R.string.no_internet_connection),
                            onRetry = onRetry,
                        )
                    }
                } else if (!pending && heroes.isEmpty() && resume.isEmpty() && bookmarks.isEmpty() &&
                    sections.none { it.state == NexoHomeSectionState.Ready || it.state == NexoHomeSectionState.Failed }
                ) {
                    item(key = "home-empty") { LiteEmptyState(title = stringResource(R.string.no_data)) }
                }
            }
        }
    }

    @Composable
    private fun LiteHomeRowSkeleton(metrics: HomeMetrics, title: String?) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = metrics.screenPadding),
            verticalArrangement = Arrangement.spacedBy(LiteSpacing.small),
        ) {
            if (title == null) LiteSkeleton(Modifier.width(140.dp).height(LiteSpacing.rowTitleHeight), LiteRadii.buttonShape)
            else Box(Modifier.height(LiteSpacing.rowTitleHeight), contentAlignment = androidx.compose.ui.Alignment.CenterStart) {
                Text(title, style = LiteType.rowTitle, color = LiteColors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(LiteSpacing.gridGap)) {
                repeat(5) { LiteSkeleton(Modifier.width(metrics.posterWidth).aspectRatio(2f / 3f)) }
            }
        }
    }
}

private data class HomeMetrics(
    val screenPadding: Dp,
    val posterWidth: Dp,
    val landscapeWidth: Dp,
    val heroHeight: Dp,
)

/**
 * Lite Home adaptation (spec §3.11/§7): card widths, screen padding and a hero
 * height cap derived from the window width class + orientation. Replaces the old
 * fixed 120/200dp cards so phones and tablets (portrait + landscape) both fit
 * without clipping; the hero cap keeps a 16:9 hero from swallowing the landscape.
 */
@Composable
private fun rememberHomeMetrics(): HomeMetrics {
    val bp = rememberLiteBreakpoint()
    val config = LocalConfiguration.current
    return remember(bp, config.screenWidthDp, config.screenHeightDp) {
        val padding = when (bp.widthClass) {
            LiteWidthClass.Compact -> 16
            LiteWidthClass.Medium -> 22
            LiteWidthClass.Expanded -> 28
        }
        val posterWidth = when (bp.widthClass) {
            LiteWidthClass.Compact -> 120
            LiteWidthClass.Medium -> 130
            LiteWidthClass.Expanded -> 140
        }
        val landscapeWidth = when (bp.widthClass) {
            LiteWidthClass.Compact -> 178
            LiteWidthClass.Medium -> 213
            LiteWidthClass.Expanded -> 213
        }
        val heroFraction = when {
            bp.widthClass == LiteWidthClass.Compact && bp.isLandscape -> 0.55f
            bp.widthClass == LiteWidthClass.Compact -> 0.45f
            bp.widthClass == LiteWidthClass.Medium -> 0.40f
            else -> 0.38f
        }
        val heroByWidth = (config.screenWidthDp - padding * 2) * 9f / 16f
        val heroByHeight = config.screenHeightDp * heroFraction
        HomeMetrics(
            screenPadding = padding.dp,
            posterWidth = posterWidth.dp,
            landscapeWidth = landscapeWidth.dp,
            heroHeight = min(heroByWidth, heroByHeight).coerceAtLeast(if (bp.isLandscape) 180f else 240f).dp,
        )
    }
}

private fun resumeProgress(card: SearchResponse): Float? {
    val pos = (card as? DataStoreHelper.ResumeWatchingResult)?.watchPos ?: return null
    if (pos.duration <= 0L) return null
    return (pos.position.toFloat() / pos.duration.toFloat()).coerceIn(0f, 1f)
}

private data class HeroUi(
    val key: String,
    val title: String,
    val imageUrl: String?,
    val metadata: String?,
    val onDetail: () -> Unit,
)

/** Copy the mutable legacy preview list at each emission so appends invalidate Compose. */
private data class HeroPreview(val hasMore: Boolean, val items: List<LoadResponse>, val revision: Int)

@Composable
private fun LiveData<Resource<Pair<Boolean, List<LoadResponse>>>>.observeHeroPreview(): State<HeroPreview?> {
    fun snapshot(resource: Resource<Pair<Boolean, List<LoadResponse>>>?, revision: Int) =
        (resource as? Resource.Success)?.value?.let { HeroPreview(it.first, it.second.toList(), revision) }
    val state = remember(this) { mutableStateOf(snapshot(value, 0)) }
    DisposableEffect(this) {
        var revision = 0
        val observer = Observer<Resource<Pair<Boolean, List<LoadResponse>>>> { state.value = snapshot(it, ++revision) }
        observeForever(observer)
        onDispose { removeObserver(observer) }
    }
    return state
}

/**
 * Minimal LiveData observer. `runtime-livedata` is not on the classpath, so we
 * drive a [mutableStateOf] from [LiveData.observeForever] and detach on dispose.
 */
@Composable
private fun <T> LiveData<T>.observeAsStateCompat(initial: T?): State<T?> {
    val state = remember { mutableStateOf(value ?: initial) }
    DisposableEffect(this) {
        val observer = Observer<T> { state.value = it }
        observeForever(observer)
        onDispose { removeObserver(observer) }
    }
    return state
}
