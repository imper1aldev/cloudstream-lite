package com.lagradost.cloudstream3.ui.player

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Dialog
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.text.Spanned
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.ArrayAdapter
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.MainThread
import androidx.annotation.OptIn
import androidx.core.animation.addListener
import androidx.core.app.NotificationCompat
import androidx.core.app.PendingIntentCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.text.toSpanned
import androidx.core.view.isGone
import androidx.core.view.isVisible
import androidx.lifecycle.Observer
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewModelScope
import androidx.media3.common.Format.NO_VALUE
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerNotificationManager
import androidx.media3.ui.PlayerNotificationManager.EXTRA_INSTANCE_ID
import androidx.media3.ui.PlayerNotificationManager.MediaDescriptionAdapter
import androidx.preference.PreferenceManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.lagradost.cloudstream3.APIHolder.getApiFromNameNull
import com.lagradost.cloudstream3.CloudStreamApp
import com.lagradost.cloudstream3.CommonActivity.showToast
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.LoadResponse.Companion.getAniListId
import com.lagradost.cloudstream3.LoadResponse.Companion.getImdbId
import com.lagradost.cloudstream3.LoadResponse.Companion.getMalId
import com.lagradost.cloudstream3.LoadResponse.Companion.getTMDbId
import com.lagradost.cloudstream3.MainActivity
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.TvSeriesLoadResponse
import com.lagradost.cloudstream3.amap
import com.lagradost.cloudstream3.databinding.DialogOnlineSubtitlesBinding
import com.lagradost.cloudstream3.databinding.FragmentPlayerBinding
import com.lagradost.cloudstream3.databinding.PlayerSelectSourceAndSubsBinding
import com.lagradost.cloudstream3.databinding.PlayerSelectTracksBinding
import com.lagradost.cloudstream3.isAnimeOp
import com.lagradost.cloudstream3.isEpisodeBased
import com.lagradost.cloudstream3.isLiveStream
import com.lagradost.cloudstream3.isMovieType
import com.lagradost.cloudstream3.mvvm.Resource
import com.lagradost.cloudstream3.mvvm.logError
import com.lagradost.cloudstream3.mvvm.observe
import com.lagradost.cloudstream3.mvvm.observeNullable
import com.lagradost.cloudstream3.mvvm.safe
import com.lagradost.cloudstream3.subtitles.AbstractSubtitleEntities
import com.lagradost.cloudstream3.subtitles.AbstractSubtitleEntities.SubtitleSearch
import com.lagradost.cloudstream3.syncproviders.AccountManager.Companion.subtitleProviders
import com.lagradost.cloudstream3.ui.download.DownloadButtonSetup
import com.lagradost.cloudstream3.ui.player.CS3IPlayer.Companion.preferredAudioTrackLanguage
import com.lagradost.cloudstream3.ui.player.CustomDecoder.Companion.updateForcedEncoding
import com.lagradost.cloudstream3.ui.player.PlayerSubtitleHelper.Companion.toSubtitleMimeType
import com.lagradost.cloudstream3.ui.player.source_priority.LinkSource
import com.lagradost.cloudstream3.ui.player.source_priority.ProfileSettings
import com.lagradost.cloudstream3.ui.player.source_priority.QualityDataHelper
import com.lagradost.cloudstream3.ui.player.source_priority.QualityDataHelper.getLinkPriority
import com.lagradost.cloudstream3.ui.player.source_priority.QualityProfileDialog
import com.lagradost.cloudstream3.ui.lite.liteLinkLabel
import com.lagradost.cloudstream3.ui.lite.LiteCandidate
import com.lagradost.cloudstream3.ui.lite.chooseLiteStart
import com.lagradost.cloudstream3.ui.lite.chooseLiteUpgrade
import com.lagradost.cloudstream3.ui.lite.LiteAudioTiming
import com.lagradost.cloudstream3.ui.lite.parseLiteLinkName
import com.lagradost.cloudstream3.ui.lite.rankLiteLinks
import com.lagradost.cloudstream3.ui.lite.LitePlaybackMetrics
import com.lagradost.cloudstream3.ui.lite.LiteStartupDeadline
import com.lagradost.cloudstream3.ui.lite.NexoCredits
import com.lagradost.cloudstream3.ui.lite.NexoNextEpisodeCard
import com.lagradost.cloudstream3.ui.lite.NexoDubCatalog
import com.lagradost.cloudstream3.ui.lite.NexoNextEpisodeCountdown
import com.lagradost.cloudstream3.ui.lite.findNexoCredits
import com.lagradost.cloudstream3.ui.lite.nexoNextPreloadPosition
import com.lagradost.cloudstream3.ui.lite.usesLitePlayback
import com.lagradost.cloudstream3.ui.result.ACTION_CLICK_DEFAULT
import com.lagradost.cloudstream3.ui.result.EpisodeAdapter
import com.lagradost.cloudstream3.ui.result.FOCUS_SELF
import com.lagradost.cloudstream3.ui.result.ResultEpisode
import com.lagradost.cloudstream3.ui.result.ResultFragment
import com.lagradost.cloudstream3.ui.result.ResultFragment.bindLogo
import com.lagradost.cloudstream3.ui.result.ResultViewModel2
import com.lagradost.cloudstream3.ui.result.SyncViewModel
import com.lagradost.cloudstream3.ui.result.setLinearListLayout
import com.lagradost.cloudstream3.ui.setRecycledViewPool
import com.lagradost.cloudstream3.ui.settings.Globals.EMULATOR
import com.lagradost.cloudstream3.ui.settings.Globals.PHONE
import com.lagradost.cloudstream3.ui.settings.Globals.TV
import com.lagradost.cloudstream3.ui.settings.Globals.isLayout
import com.lagradost.cloudstream3.ui.settings.SettingsFragmentScreen.launchSafe
import com.lagradost.cloudstream3.ui.settings.getCurrentLocale
import com.lagradost.cloudstream3.ui.subtitles.SUBTITLE_SELECTION_AUTO
import com.lagradost.cloudstream3.ui.subtitles.SUBTITLE_SELECTION_NONE
import com.lagradost.cloudstream3.ui.subtitles.chooseSubtitleLanguage
import com.lagradost.cloudstream3.ui.subtitles.normalizeSubtitleLanguage
import com.lagradost.cloudstream3.ui.subtitles.subtitleLanguageRank
import com.lagradost.cloudstream3.ui.subtitles.subtitleSelectionPreference
import com.lagradost.cloudstream3.ui.subtitles.SubtitlesFragment
import com.lagradost.cloudstream3.ui.subtitles.SubtitlesFragmentDialog2
import com.lagradost.cloudstream3.utils.AppContextUtils.getShortSeasonText
import com.lagradost.cloudstream3.utils.AppContextUtils.html
import com.lagradost.cloudstream3.utils.AppContextUtils.sortSubs
import com.lagradost.cloudstream3.utils.Coroutines.ioSafe
import com.lagradost.cloudstream3.utils.Coroutines.runOnMainThread
import com.lagradost.cloudstream3.utils.DataStoreHelper
import com.lagradost.cloudstream3.utils.DataStoreHelper.getViewPos
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.SingleSelectionHelper.showDialog
import com.lagradost.cloudstream3.utils.SubtitleHelper.fromTagToEnglishLanguageName
import com.lagradost.cloudstream3.utils.SubtitleHelper.fromTagToLanguageName
import com.lagradost.cloudstream3.utils.SubtitleHelper.languages
import com.lagradost.cloudstream3.utils.UIHelper.clipboardHelper
import com.lagradost.cloudstream3.utils.UIHelper.colorFromAttribute
import com.lagradost.cloudstream3.utils.UIHelper.dismissSafe
import com.lagradost.cloudstream3.utils.UIHelper.fixSystemBarsPadding
import com.lagradost.cloudstream3.utils.UIHelper.hideProgress
import com.lagradost.cloudstream3.utils.UIHelper.hideSystemUI
import com.lagradost.cloudstream3.utils.UIHelper.popCurrentPage
import com.lagradost.cloudstream3.utils.UIHelper.showProgress
import com.lagradost.cloudstream3.utils.UIHelper.toPx
import com.lagradost.cloudstream3.utils.downloader.DownloadUtils.getImageBitmapFromUrl
import com.lagradost.cloudstream3.utils.setText
import com.lagradost.cloudstream3.utils.txt
import com.lagradost.cloudstream3.utils.videoskip.VideoSkipStamp
import com.lagradost.cloudstream3.utils.videoskip.SkipType
import com.lagradost.cloudstream4.AppSettings
import com.lagradost.safefile.SafeFile
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import java.io.Serializable
import java.util.Calendar
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.Duration.Companion.milliseconds

@OptIn(UnstableApi::class)
class GeneratorPlayer : FullScreenPlayer() {
    companion object {
        const val NOTIFICATION_ID = 2326
        const val CHANNEL_ID = 7340
        const val STOP_ACTION = "stopcs3"
        private const val DEFAULT_AUTO_SKIP_COUNTDOWN_SECONDS = 5

        private val generators = ConcurrentHashMap<String, VideoGenerator<*>>()
        fun newInstance(
            generator: VideoGenerator<*>,
            index: Int,
            syncData: HashMap<String, String>? = null
        ): Bundle {
            Log.i(TAG, "newInstance = $syncData")
            val uuid = UUID.randomUUID().toString()
            generators[uuid] = generator
            return Bundle().apply {
                putString("uuid", uuid)
                putInt("index", index)
                if (syncData != null) putSerializable("syncData", syncData)
            }
        }

        val subsProviders = subtitleProviders
        val subsProvidersIsActive
            get() = subsProviders.isNotEmpty()
    }


    private var limitTitle = 0
    private var showTitle = false
    private var showName = false
    private var showResolution = false
    private var showMediaInfo = false

    private lateinit var viewModel: PlayerGeneratorViewModel //by activityViewModels()
    private lateinit var sync: SyncViewModel

    private var currentSelectedLink: Pair<ExtractorLink?, ExtractorUri?>? = null
    private var currentSelectedSubtitles: SubtitleData? = null
    private val liteMetrics = LitePlaybackMetrics()
    private var liteMetricsInstance: Int? = null
    private var liteNetworkEpoch: Long? = null
    private fun isLitePlayback(): Boolean = ::viewModel.isInitialized &&
        usesLitePlayback(isLayout(PHONE or TV), viewModel.state.generatorState?.response?.apiName)
    private var litePlaybackInstance: Int? = null
    private var liteAwaitingRecovery = false
    private var liteManualSource = false
    private var liteFinalChoiceMade = false
    private var liteStartupJob: Job? = null
    private var liteAudioJob: Job? = null
    private var liteAudioTiming = LiteAudioTiming()
    private var liteDubLookup: Job? = null
    private var liteDocumentedLat = false
    private var liteAudioPlayer: Player? = null
    private var liteAudioPreparation: LiteAudioPreparation? = null
    private val litePreparationFailures = mutableSetOf<String>()
    private var litePreviousWorkingLink: VideoLink? = null
    private val liteSlowStarts = mutableSetOf<String>()
    private var liteHandlingError = false

    private class LiteAudioPreparation(val link: VideoLink, val id: String, val sinceMs: Long, val positionMs: Long) {
        var cancel: (() -> Unit)? = null
        var ready: CS3IPlayer.PreparedNexoLink? = null
    }

    private val liteAudioListener = object : Player.Listener {
        override fun onRenderedFirstFrame() {
            liteAudioTiming.firstFrame(SystemClock.elapsedRealtime())
            reevaluateLiteAudio()
        }

        override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
            if (reason == Player.DISCONTINUITY_REASON_SEEK) closeLiteAudioWindow()
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (!playWhenReady) closeLiteAudioWindow()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) reevaluateLiteAudio()
        }
    }
    private var nextEpisodeCard: NexoNextEpisodeCard? = null
    private var nextEpisodeJob: Job? = null
    private var nextEpisodePlayer: Player? = null
    private var countdownEpisodeId: Int? = null
    private var nextEpisodeCountdown = NexoNextEpisodeCountdown()
    private var advancingEpisode = false
    private var resumeOnEpisodeId: Int? = null
    private val nextEpisodeSeekListener = object : Player.Listener {
        override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
            if (reason == Player.DISCONTINUITY_REASON_SEEK || reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT) {
                resetNextEpisodeTiming()
            }
        }
    }

    private fun resetNextEpisodeTiming() {
        nextEpisodeCountdown.resetTiming()
        hideNextEpisodeCard()
    }

    private fun hideNextEpisodeCard() {
        val card = nextEpisodeCard?.takeIf { it.isVisible } ?: return
        updateNextEpisodeShortcut(cardVisible = false)
        card.hide()
    }

    private fun updateNextEpisodeShortcut(cardVisible: Boolean = nextEpisodeCard?.isVisible == true) {
        playerBinding?.apply {
            val show = !cardVisible && viewModel.hasNextEpisode() == true
            if (isLayout(PHONE)) {
                playerSkipEpisode.isVisible = show && !playerSkipOp.isVisible
            } else {
                playerGoForward.isVisible = show
                playerGoForwardRoot.isVisible = show
            }
        }
    }

    private fun observeNextEpisode(native: Player?) {
        nextEpisodeJob?.cancel()
        nextEpisodePlayer?.removeListener(nextEpisodeSeekListener)
        nextEpisodePlayer = null
        resetNextEpisodeTiming()
        if (native == null || !isLitePlayback()) return
        val root = binding?.root ?: return
        val video = viewModel.state.generatorState ?: return
        val current = video.meta as? ResultEpisode ?: return
        val next = video.nextMeta as? ResultEpisode ?: return
        if (current.id == next.id || current.tvType.isLiveStream()) return
        val instance = viewModel.state.instance
        if (countdownEpisodeId != current.id) {
            countdownEpisodeId = current.id
            nextEpisodeCountdown = NexoNextEpisodeCountdown()
        }
        nextEpisodePlayer = native
        native.addListener(nextEpisodeSeekListener)
        val prefs = PreferenceManager.getDefaultSharedPreferences(root.context)
        val autoplayKey = root.context.getString(R.string.autoplay_next_key)
        nextEpisodeJob = viewLifecycleOwner.lifecycleScope.launch {
            var lastStamps: List<VideoSkipStamp>? = null
            var lastDuration = 0L
            var credits: NexoCredits? = null
            while (isActive && nextEpisodePlayer === native && viewModel.state.instance == instance) {
                val active = isResumed && root.hasWindowFocus() && !isLocked &&
                    (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || activity?.isInPictureInPictureMode != true) &&
                    playerBinding?.playerEpisodeOverlay?.isVisible != true && selectSourceDialog?.isShowing != true
                if (active) {
                    val duration = native.duration
                    val position = native.currentPosition
                    val stamps = viewModel.state.stamps
                    if (stamps !== lastStamps || duration != lastDuration) {
                        lastStamps = stamps
                        lastDuration = duration
                        credits = findNexoCredits(stamps.map { it.timestamp }, duration)
                    }
                    val start = nexoNextPreloadPosition(duration, credits)
                    if (native.isPlaying && start != null && position >= start && viewModel.state.loading !is Resource.Loading) {
                        viewModel.preLoadNextLinks()
                    }
                    // Early autoplay stays in debug until real credit timing is verified by content type.
                    val automatic = com.lagradost.cloudstream3.BuildConfig.DEBUG && credits != null &&
                        prefs.getBoolean(autoplayKey, true) && viewModel.hasFreshPlayableNextLinks(currentQualityProfile)
                    val prompt = nextEpisodeCountdown.update(
                        credits, position, android.os.SystemClock.elapsedRealtime(), native.isPlaying, automatic
                    )
                    if (prompt?.advance == true) {
                        nextEpisode()
                        return@launch
                    }
                    if (prompt != null) {
                        val tv = isLayout(TV)
                        val card = nextEpisodeCard ?: NexoNextEpisodeCard(
                            root, tv, playerBinding?.playerRestart?.takeIf { tv },
                            playNext = ::nextEpisode,
                            keepWatching = {
                                nextEpisodeCountdown.dismiss()
                                hideNextEpisodeCard()
                            },
                        ).also { nextEpisodeCard = it }
                        val opening = !card.isVisible
                        val replaceFocusedShortcut = opening && playerBinding?.playerGoForward?.hasFocus() == true
                        card.show(next, video.response?.posterUrl, prompt.secondsRemaining,
                            takeFocus = tv && (!isShowing || replaceFocusedShortcut))
                        if (opening) updateNextEpisodeShortcut()
                    } else hideNextEpisodeCard()
                } else resetNextEpisodeTiming()
                delay(250)
            }
        }
    }

    override fun playerActionHasFocus(): Boolean = nextEpisodeCard?.hasFocus == true

    private fun watchLiteStartup(link: VideoLink) {
        val id = linkIdentity(link)
        val instance = viewModel.state.instance
        val deadline = LiteStartupDeadline(android.os.SystemClock.elapsedRealtime())
        liteStartupJob = viewLifecycleOwner.lifecycleScope.launch {
            while (isActive && instance == viewModel.state.instance &&
                currentSelectedLink?.let(::linkIdentity) == id) {
                delay(250)
                if (instance != viewModel.state.instance || currentSelectedLink?.let(::linkIdentity) != id) return@launch
                val native = playerView?.player
                val active = viewLifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
                    native?.playWhenReady == true && native.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE &&
                    selectSourceDialog?.isShowing != true
                val expired = deadline.update(android.os.SystemClock.elapsedRealtime(), active,
                    native?.isPlaying == true || liteMetrics.hasPlayed(id),
                    native?.bufferedPosition ?: 0)
                if (deadline.started) {
                    liteSlowStarts.remove(id)
                    val switched = litePreviousWorkingLink != null
                    litePreviousWorkingLink = null
                    if (switched) reevaluateLiteAudio()
                    return@launch
                }
                if (!expired) continue
                // A soft timeout never hides a source from the user's manual selector.
                liteSlowStarts.add(id)
                if (restorePreviousLiteSource()) return@launch
                val next = orderedPlaybackLinks().firstOrNull {
                    it.shouldUseLink && it.link !in viewModel.state.erroredLinks &&
                        linkIdentity(it.link) != id && linkIdentity(it.link) !in liteSlowStarts
                } ?: continue // Keep this attempt alive while more links are extracted.
                loadLink(next.link, true, preservePlaybackState = true, automaticStartup = true)
                return@launch
            }
        }
    }

    private fun linkIdentity(link: VideoLink): String = link.first?.let {
        listOf(it.url, it.type, it.referer, it.headers.toSortedMap(), it.source, it.name, it.quality).toString()
    } ?: link.second.toString()

    private fun updateLiteMetricsSession() {
        val network = (context?.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager)
            ?.activeNetwork?.hashCode()?.toLong() ?: 0L
        if (liteMetricsInstance != viewModel.state.instance || liteNetworkEpoch != network) {
            liteMetrics.reset(network)
            liteMetricsInstance = viewModel.state.instance
            liteNetworkEpoch = network
        }
    }

    private fun prepareLitePlaybackInstance() {
        val state = viewModel.state
        if (litePlaybackInstance == state.instance) return
        litePlaybackInstance = state.instance
        liteAudioPlayer?.removeListener(liteAudioListener)
        liteAudioPlayer = null
        closeLiteAudioWindow()
        liteAudioTiming = LiteAudioTiming()
        litePreparationFailures.clear()
        litePreviousWorkingLink = null
        liteManualSource = false
        liteFinalChoiceMade = false
        liteAwaitingRecovery = false
        liteStartupJob?.cancel()
        liteSlowStarts.clear()
        releasePlayer()
        updateLiteMetricsSession()

        liteDubLookup?.cancel()
        liteDocumentedLat = false
        val generator = state.generatorState ?: return
        val response = generator.response ?: return
        val tmdbId = response.getTMDbId()?.toIntOrNull() ?: return
        val movie = response.type.isMovieType()
        val episode = if (movie) null else generator.meta as? ResultEpisode
        val season = episode?.seasonIndex
        if (!movie) {
            val number = episode?.episode ?: return
            // The episode builder can substitute its list index for a missing provider number.
            val exact = (response as? TvSeriesLoadResponse)?.episodes?.any {
                it.season == season && it.episode == number && it.data == episode.data
            } == true
            if (season == null || !exact) return
        }
        liteDubLookup = viewLifecycleOwner.lifecycleScope.launch {
            val hasLat = NexoDubCatalog.bundled.hasLat(tmdbId, season, episode?.episode)
            if (viewModel.state.instance == state.instance) liteDocumentedLat = hasLat
        }
    }

    private fun liteCandidate(display: DisplayLink): LiteCandidate {
        val link = display.link
        val id = linkIdentity(link)
        return LiteCandidate(id, parseLiteLinkName(link.first?.name ?: link.second?.name.orEmpty()),
            link.first?.quality, failed = link in viewModel.state.erroredLinks,
            startupMs = liteMetrics.snapshot(id)?.startupMs)
    }

    private fun orderedPlaybackLinks(): List<DisplayLink> {
        val links = viewModel.state.sortLinks(currentQualityProfile)
        if (!isLitePlayback()) return links
        updateLiteMetricsSession()
        val byIdentity = links.associateBy { linkIdentity(it.link) }
        return rankLiteLinks(links.map(::liteCandidate)).mapNotNull { byIdentity[it.id] }
    }

    @MainThread
    private fun maybeStartLitePlayback(extractionComplete: Boolean) {
        if (!isResumed) return
        prepareLitePlaybackInstance()
        val links = orderedPlaybackLinks()
        if (liteAwaitingRecovery) {
            val next = getNextLink()
            if (next != null) {
                liteAwaitingRecovery = false
                loadLink(next.link, true, automaticStartup = true)
            } else if (extractionComplete) noLinksFound()
            return
        }
        if (liteManualSource) return
        val eligible = links.filter {
            it.shouldUseLink && it.link !in viewModel.state.erroredLinks && linkIdentity(it.link) !in liteSlowStarts
        }
        val now = SystemClock.elapsedRealtime()
        if (isPlayerActive.get()) {
            val latCandidates = eligible.filter {
                // These formats met the handoff budget repeatedly in the app on HPE.
                val source = it.link.first ?: return@filter false
                val measuredFormat = source.type == ExtractorLinkType.M3U8 ||
                    (source.type == ExtractorLinkType.VIDEO && android.net.Uri.parse(source.url).lastPathSegment
                        ?.endsWith(".mp4", ignoreCase = true) == true)
                measuredFormat && liteAudioCode(it.link) == "LAT" && linkIdentity(it.link) !in litePreparationFailures
            }
            val preparedId = liteAudioPreparation?.id
            val lat = latCandidates.firstOrNull { linkIdentity(it.link) == preparedId } ?: latCandidates.firstOrNull()
            maybeSwitchToPreparedLat(lat?.link, now)
            if (extractionComplete && liteAudioPreparation == null && litePreviousWorkingLink == null) {
                maybeUpgradeLiteQuality(eligible)
            }
            return
        }
        val lat = eligible.firstOrNull { liteAudioCode(it.link) == "LAT" }
        val fallback = eligible.firstOrNull { liteAudioCode(it.link) != "LAT" }
        val fallbackAudio = fallback?.link?.let(::liteAudioCode)
        val foreignFallback = fallbackAudio != null && fallbackAudio != "CAST" && fallbackAudio != "SPA"
        val hadFallback = liteAudioTiming.hasFallback
        val initialDeadline = liteAudioTiming.startDeadline(now, fallback != null, documentedLat = liteDocumentedLat)
        if (lat != null && !extractionComplete && hadFallback && initialDeadline != null &&
            now < initialDeadline && foreignFallback
        ) prepareLiteAudio(lat.link, now, if (isNextEpisode) 0L else getPos())
        val preparation = liteAudioPreparation
        val waiting = preparation?.takeIf { it.ready == null && foreignFallback }
        val deadline = liteAudioTiming.startDeadline(now, fallback != null, waiting?.sinceMs)
        val startCandidates = if (fallback == null) eligible else eligible.filter { linkIdentity(it.link) !in litePreparationFailures }
        val id = chooseLiteStart(startCandidates.map(::liteCandidate), extractionComplete, alreadySelected = false,
            fallbackAllowed = deadline != null && now >= deadline, preparingLatId = waiting?.id)
        if (id == null) {
            if (extractionComplete) noLinksFound()
            else if (deadline != null) scheduleLiteAudioCheck(deadline - now)
            return
        }
        val chosen = eligible.firstOrNull { linkIdentity(it.link) == id } ?: return
        if (!isPlayerActive.compareAndSet(false, true)) return
        if (preparation?.id == id) preparation.ready?.let { (player as? CS3IPlayer)?.usePreparedNexoLink(it) }
        loadLink(chosen.link, false, automaticStartup = true)
        showPlayerMetadata()
    }

    private fun maybeUpgradeLiteQuality(eligible: List<DisplayLink>) {
        if (liteFinalChoiceMade || viewModel.state.loading !is Resource.Success || liteHandlingError) return
        liteFinalChoiceMade = true
        if (selectSourceDialog?.isShowing == true || selectTrackDialog?.isShowing == true) return
        val current = currentSelectedLink ?: return
        val upgrade = chooseLiteUpgrade(eligible.map(::liteCandidate), linkIdentity(current)) ?: return
        val next = eligible.firstOrNull { linkIdentity(it.link) == upgrade } ?: return
        litePreviousWorkingLink = current
        loadLink(next.link, true, preservePlaybackState = true, automaticStartup = true)
    }

    private fun liteAudioCode(link: VideoLink): String? = parseLiteLinkName(link.first?.name.orEmpty()).audioCode

    private fun reevaluateLiteAudio() {
        if (isLitePlayback() && view != null && viewLifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            maybeStartLitePlayback(viewModel.state.loading !is Resource.Loading)
        }
    }

    private fun scheduleLiteAudioCheck(delayMs: Long) {
        liteAudioJob?.cancel()
        val instance = viewModel.state.instance
        liteAudioJob = viewLifecycleOwner.lifecycleScope.launch {
            delay(delayMs.coerceAtLeast(1L))
            liteAudioJob = null
            if (instance == viewModel.state.instance) reevaluateLiteAudio()
        }
    }

    private fun clearLiteAudioPreparation() {
        liteAudioJob?.cancel()
        liteAudioJob = null
        val preparation = liteAudioPreparation
        liteAudioPreparation = null
        preparation?.cancel?.invoke()
    }

    private fun closeLiteAudioWindow() {
        liteAudioTiming.closeSwitch()
        clearLiteAudioPreparation()
    }

    private fun prepareLiteAudio(link: VideoLink, now: Long, positionMs: Long) {
        val id = linkIdentity(link)
        if (id in litePreparationFailures || liteAudioPreparation != null) return
        val context = context ?: return
        val media = link.first ?: return
        val native = player as? CS3IPlayer ?: return
        val preparation = LiteAudioPreparation(link, id, now, positionMs)
        liteAudioPreparation = preparation
        preparation.cancel = native.prepareNexoLink(context, media, positionMs) { result ->
            if (liteAudioPreparation !== preparation) return@prepareNexoLink
            if (result == null) {
                litePreparationFailures.add(id)
                clearLiteAudioPreparation()
            } else {
                preparation.ready = result
            }
            scheduleLiteAudioCheck(1)
        }
        if (preparation.cancel == null) {
            liteAudioPreparation = null
        }
    }

    private fun maybeSwitchToPreparedLat(lat: VideoLink?, now: Long) {
        val native = playerView?.player ?: return
        val activeLink = currentSelectedLink ?: return
        if (!liteAudioTiming.canSwitch(now) || liteAudioCode(activeLink) == "LAT") {
            clearLiteAudioPreparation()
            return
        }
        if (lat == null || !native.isPlaying || native.isCurrentMediaItemLive ||
            selectSourceDialog?.isShowing == true || selectTrackDialog?.isShowing == true
        ) {
            if (lat == null) clearLiteAudioPreparation()
            else if (liteAudioPreparation != null) scheduleLiteAudioCheck(80)
            return
        }
        if (liteAudioPreparation?.id?.let { it != linkIdentity(lat) } == true) clearLiteAudioPreparation()
        prepareLiteAudio(lat, now, native.currentPosition + 700)
        val preparation = liteAudioPreparation ?: return
        val ready = preparation.ready
        val position = native.currentPosition
        if (ready != null && position in preparation.positionMs..(preparation.positionMs + 3_000)) {
            (player as? CS3IPlayer)?.usePreparedNexoLink(ready)
            closeLiteAudioWindow()
            litePreviousWorkingLink = activeLink
            loadLink(preparation.link, true, preservePlaybackState = true, automaticStartup = true)
        } else {
            scheduleLiteAudioCheck(80)
        }
    }

    private fun restorePreviousLiteSource(): Boolean {
        val previous = litePreviousWorkingLink ?: return false
        litePreviousWorkingLink = null
        if (previous in viewModel.state.erroredLinks) return false
        loadLink(previous, true, preservePlaybackState = true, automaticStartup = true)
        return true
    }

    private val currentMeta: Any? get() = viewModel.state.generatorState?.meta
    private val nextMeta: Any? get() = viewModel.state.generatorState?.nextMeta

    private var isPlayerActive: AtomicBoolean = AtomicBoolean(false)
    private var isNextEpisode: Boolean = false // this is used to reset the watch time

    private var subtitleSelection = SUBTITLE_SELECTION_AUTO
    private var subtitleReevaluationPending = false
    private var manuallySelectedSubtitle: SubtitleData? = null
    private val allMeta: List<ResultEpisode>?
        get() = viewModel.state.generatorState?.allMeta?.filterIsInstance<ResultEpisode>()
            ?.map { episode ->
                // Refresh all the episodes watch duration
                getViewPos(episode.id)?.let { data ->
                    episode.copy(position = data.position, duration = data.duration)
                } ?: episode
            }

    private fun setSubtitles(subtitle: SubtitleData?, userInitiated: Boolean): Boolean {
        if (userInitiated) {
            manuallySelectedSubtitle = subtitle
            val language = if (subtitle == null) SUBTITLE_SELECTION_NONE else
                normalizeSubtitleLanguage(subtitle.languageCode) ?: subtitle.getIETF_tag()
            if (language != null) {
                subtitleSelection = language
                context?.subtitleSelectionPreference()?.set(language)
            }
        }

        currentSelectedSubtitles = subtitle
        //Log.i(TAG, "setSubtitles = $subtitle")
        return player.setPreferredSubtitles(subtitle)
    }

    override fun embeddedSubtitlesFetched(subtitles: List<SubtitleData>) {
        viewModel.addSubtitles(subtitles.toSet())
    }

    override fun onTracksInfoChanged() {
        val tracks = player.getVideoTracks()
        playerBinding?.playerTracksBtt?.isVisible =
            tracks.allVideoTracks.size > 1 || tracks.allAudioTracks.size > 1
        // Only set the preferred language if it is available.
        // Otherwise, it may give some users audio track init failed!
        if (tracks.allAudioTracks.any { it.language == preferredAudioTrackLanguage }) {
            player.setPreferredAudioTrack(preferredAudioTrackLanguage)
        }
        updatePlayerInfo()
        scheduleSubtitleSelection()
    }

    override fun playerStatusChanged() {
        super.playerStatusChanged()
        if (player.getIsPlaying()) {
            viewModel.forceClearCache = false
            val episode = currentMeta as? ResultEpisode
            if (episode != null && episode.id == resumeOnEpisodeId) {
                resumeOnEpisodeId = null
                DataStoreHelper.setLastWatched(episode.parentId, episode.id, episode.episode, episode.season)
            }
        } else if (currentPlayerStatus == CSPlayerLoading.IsPaused) {
            if (autoSkipJob?.isActive == true) {
                declinedTimestamp = shownTimestamp
                cancelAutoSkipCountdown()
                // The countdown no longer hides the button, so schedule it
                scheduleHideSkipButton(4000L)
            }
        }
    }

    private fun noSubtitles(): Boolean {
        return setSubtitles(null, true)
    }

    private fun getPos(): Long {
        val durPos = getViewPos(viewModel.state.generatorState?.id) ?: return 0L
        if (durPos.duration == 0L) return 0L
        if (durPos.position * 100L / durPos.duration > 95L) {
            return 0L
        }
        return durPos.position
    }

    private var currentVerifyLink: Job? = null

    private fun loadExtractorJob(extractorLink: ExtractorLink?) {
        currentVerifyLink?.cancel()

        extractorLink?.let { link ->
            currentVerifyLink = ioSafe {
                if (link.extractorData != null) {
                    getApiFromNameNull(link.source)?.extractorVerifierJob(link.extractorData)
                }
            }
        }
    }

    // https://github.com/androidx/media/blob/main/libraries/ui/src/main/java/androidx/media3/ui/PlayerNotificationManager.java#L1517
    private fun createBroadcastIntent(
        action: String,
        context: Context,
        instanceId: Int
    ): PendingIntent {
        val intent: Intent = Intent(action).setPackage(context.packageName)
        intent.putExtra(EXTRA_INSTANCE_ID, instanceId)
        val pendingFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        } else PendingIntent.FLAG_UPDATE_CURRENT

        return PendingIntent.getBroadcast(context, instanceId, intent, pendingFlags)
    }

    private var cachedPlayerNotificationManager: PlayerNotificationManager? = null

    private fun getMediaNotification(context: Context): PlayerNotificationManager {
        val cache = cachedPlayerNotificationManager
        if (cache != null) return cache
        return PlayerNotificationManager.Builder(
            context,
            NOTIFICATION_ID,
            CHANNEL_ID.toString()
        )
            .setChannelNameResourceId(R.string.player_notification_channel_name)
            .setChannelDescriptionResourceId(R.string.player_notification_channel_description)
            .setMediaDescriptionAdapter(object : MediaDescriptionAdapter {
                override fun getCurrentContentTitle(player: Player): CharSequence {
                    return when (val meta = currentMeta) {
                        is ResultEpisode -> {
                            meta.headerName
                        }

                        is ExtractorUri -> {
                            meta.headerName ?: meta.name
                        }

                        else -> null
                    } ?: "Unknown"
                }

                override fun createCurrentContentIntent(player: Player): PendingIntent? {
                    // Open the app without creating a new task to resume playback seamlessly
                    return PendingIntentCompat.getActivity(
                        context,
                        0,
                        Intent(context, MainActivity::class.java),
                        0,
                        false
                    )
                }

                override fun getCurrentContentText(player: Player): CharSequence? {
                    return when (val meta = currentMeta) {
                        is ResultEpisode -> {
                            meta.name
                        }

                        is ExtractorUri -> {
                            if (meta.headerName == null) {
                                null
                            } else {
                                meta.name
                            }
                        }

                        else -> null
                    }
                }

                override fun getCurrentLargeIcon(
                    player: Player,
                    callback: PlayerNotificationManager.BitmapCallback
                ): Bitmap? {
                    ioSafe {
                        val url = when (val meta = currentMeta) {
                            is ResultEpisode -> {
                                meta.poster
                            }

                            else -> null
                        }
                        // if we have a poster url try with it first
                        if (url != null) {
                            val urlBitmap = context.getImageBitmapFromUrl(url)
                            if (urlBitmap != null) {
                                callback.onBitmap(urlBitmap)
                                return@ioSafe
                            }
                        }

                        // retry several times with a preview in case the preview generator is slow
                        repeat(10) {
                            val preview = this@GeneratorPlayer.player.getPreview(0.5f)
                            if (preview != null) {
                                callback.onBitmap(preview)
                                return@repeat
                            }
                            delay(1000L)
                        }
                    }

                    // return null as we want to use the callback
                    return null
                }
            }).setCustomActionReceiver(object : PlayerNotificationManager.CustomActionReceiver {
                // we have to use a custom action for stop if we want to exit the player instead of just stopping playback
                override fun createCustomActions(
                    context: Context,
                    instanceId: Int
                ): MutableMap<String, NotificationCompat.Action> {
                    return mutableMapOf(
                        STOP_ACTION to NotificationCompat.Action(
                            R.drawable.baseline_stop_24,
                            @SuppressLint("PrivateResource")
                            context.getString(androidx.media3.ui.R.string.exo_controls_stop_description),
                            createBroadcastIntent(STOP_ACTION, context, instanceId)
                        )
                    )
                }

                override fun getCustomActions(player: Player): MutableList<String> {
                    return mutableListOf(STOP_ACTION)
                }

                override fun onCustomAction(player: Player, action: String, intent: Intent) {
                    when (action) {
                        STOP_ACTION -> {
                            exitPlayer()
                        }
                    }
                }
            })
            .setPlayActionIconResourceId(R.drawable.ic_baseline_play_arrow_24)
            .setPauseActionIconResourceId(R.drawable.netflix_pause)
            .setSmallIconResourceId(R.drawable.baseline_headphones_24)
            .setStopActionIconResourceId(R.drawable.baseline_stop_24)
            .setRewindActionIconResourceId(R.drawable.go_back_30)
            .setFastForwardActionIconResourceId(R.drawable.go_forward_30)
            .setNextActionIconResourceId(R.drawable.ic_baseline_skip_next_24)
            .setPreviousActionIconResourceId(R.drawable.baseline_skip_previous_24)
            .build().apply {
                setColorized(true) // Color
                setUseChronometer(true) // Seekbar

                // Don't show the prev episode button
                setUsePreviousAction(false)
                setUsePreviousActionInCompactView(false)

                // Don't show the next episode button
                setUseNextAction(false)
                setUseNextActionInCompactView(false)

                // Show the skip 30s in both modes
                setUseFastForwardAction(true)
                setUseFastForwardActionInCompactView(true)

                // Only show rewind in expanded
                setUseRewindAction(true)
                setUseFastForwardActionInCompactView(false)

                // Use custom stop action
                setUseStopAction(false)
            }
            .also { cachedPlayerNotificationManager = it }
    }

    override fun playerUpdated(player: Any?) {
        super.playerUpdated(player)
        liteAudioPlayer?.removeListener(liteAudioListener)
        liteAudioPlayer = (player as? Player)?.takeIf { isLitePlayback() }
        liteAudioPlayer?.addListener(liteAudioListener)
        liteMetrics.attach(if (isLitePlayback()) player else null)
        if (player != null) {
            advancingEpisode = false
            if (isLitePlayback()) {
                // The old player has finished saving its position. Read stamps for the new rendition.
                viewModel.clearStamps()
                hasRequestedStamps = false
            }
        }
        observeNextEpisode(player as? Player)

        // Cancel the notification when released
        if (player == null) {
            cachedPlayerNotificationManager?.setPlayer(null)
            cachedPlayerNotificationManager = null
            return
        }

        // setup the notification when starting the player
        if (player is ExoPlayer) {
            val ctx = context ?: return
            getMediaNotification(ctx).apply {
                setPlayer(player)
                mMediaSession?.platformToken?.let {
                    setMediaSessionToken(it)
                }
            }
        }
    }

    override fun onDownload(event: DownloadEvent) {
        super.onDownload(event)
        showDownloadProgress(event)
    }

    private fun showDownloadProgress(event: DownloadEvent) {
        activity?.runOnUiThread {
            playerBinding?.downloadedProgress?.apply {
                val indeterminate = event.totalBytes <= 0 || event.downloadedBytes <= 0
                isIndeterminate = indeterminate
                if (!indeterminate) {
                    max = (event.totalBytes / 1000).toInt()
                    progress = (event.downloadedBytes / 1000).toInt()
                }
            }
            playerBinding?.downloadedProgressText.setText(
                txt(
                    R.string.download_size_format,
                    android.text.format.Formatter.formatShortFileSize(
                        context,
                        event.downloadedBytes
                    ),
                    android.text.format.Formatter.formatShortFileSize(context, event.totalBytes)
                )
            )
            val downloadSpeed =
                android.text.format.Formatter.formatShortFileSize(context, event.downloadSpeed)
            playerBinding?.downloadedProgressSpeedText?.text =
                    // todo string fmt
                event.connections?.let { connections ->
                    "%s/s - %d Connections".format(downloadSpeed, connections)
                } ?: downloadSpeed

            // don't display when done
            playerBinding?.downloadedProgressSpeedText?.isGone =
                event.downloadedBytes != 0L && event.downloadedBytes - 1024 >= event.totalBytes
        }
    }

    private fun loadLink(link: VideoLink?, sameEpisode: Boolean, preservePlaybackState: Boolean = false, automaticStartup: Boolean = false) {
        if (link == null) return
        liteStartupJob?.cancel()
        clearLiteAudioPreparation()
        if (isLitePlayback()) prepareLitePlaybackInstance()
        // Buffering is not a user pause. Snapshot intent before detaching the old player.
        val shouldPlay = if (preservePlaybackState) playerView?.player?.playWhenReady ?: player.getIsPlaying() else true
        liteAwaitingRecovery = false
        isPlayerActive.set(true)
        // manage UI
        binding?.playerLoadingOverlay?.isVisible = false
        val isTorrent =
            link.first?.type == ExtractorLinkType.MAGNET || link.first?.type == ExtractorLinkType.TORRENT

        playerBinding?.downloadHeader?.isVisible = false
        playerBinding?.downloadHeaderToggle?.isVisible = isTorrent
        if (!isLayout(PHONE)) {
            playerBinding?.downloadBothHeader?.isVisible = isTorrent
        }

        showDownloadProgress(DownloadEvent(0, 0, 0, null))

        // uiReset() // Removed due to UX

        currentSelectedLink = link
        if (isLitePlayback()) {
            updateLiteMetricsSession()
            liteMetrics.select(
                linkIdentity(link),
                android.net.Uri.parse(link.first?.url ?: link.second?.uri.toString()).host.orEmpty(),
                link.first?.type?.name ?: "LOCAL", System.nanoTime() / 1_000_000
            )
        }
        //  setEpisodes(viewModel.getAllMeta() ?: emptyList())
        setPlayerDimen(null)
        setTitle()
        if (!sameEpisode) hasRequestedStamps = false

        loadExtractorJob(link.first)
        // load player
        context?.let { ctx ->
            val (url, uri) = link
            val subtitles = viewModel.state.subtitles
            if (!sameEpisode) manuallySelectedSubtitle = null
            val langCode = subtitleLanguageForAudio(null)
            val externalSubtitles = subtitles.filter { it.origin != SubtitleOrigin.EMBEDDED_IN_VIDEO }
            val preferredSubtitle = manuallySelectedSubtitle?.takeIf { it in externalSubtitles }
                ?: getAutoSelectSubtitle(externalSubtitles, langCode)
            currentSelectedSubtitles = preferredSubtitle
            player.loadPlayer(
                ctx,
                sameEpisode,
                url,
                uri,
                startPosition = if (sameEpisode) null else {
                    if (isNextEpisode) 0L else getPos()
                },
                subtitles,
                preferredSubtitle,
                autoPlay = shouldPlay,
                preview = true
            )
        }

        if (!sameEpisode) {
            player.addTimeStamps(emptyList()) // clear stamps
            resetSkipButton()
            // Resets subtitle delay, as we watch some other content
            player.setSubtitleOffset(0)
        }
        if (isLitePlayback() && automaticStartup && link.first?.type in setOf(
                ExtractorLinkType.VIDEO, ExtractorLinkType.M3U8, ExtractorLinkType.DASH)) {
            watchLiteStartup(link)
        }
    }

    data class TempMetaData(
        var episode: Int? = null,
        var season: Int? = null,
        var name: String? = null,
        var imdbId: String? = null,
    )

    private fun getMetaData(): TempMetaData {
        val meta = TempMetaData()

        when (val newMeta = currentMeta) {
            is ResultEpisode -> {
                if (!newMeta.tvType.isMovieType()) {
                    meta.episode = newMeta.episode
                    meta.season = newMeta.season
                }
                meta.name = newMeta.headerName
            }

            is ExtractorUri -> {
                if (newMeta.tvType?.isMovieType() == false) {
                    meta.episode = newMeta.episode
                    meta.season = newMeta.season
                }
                meta.name = newMeta.headerName
            }
        }
        return meta
    }

    fun getName(entry: AbstractSubtitleEntities.SubtitleEntity, withLanguage: Boolean): String {
        if (entry.lang.isBlank() || !withLanguage) {
            return entry.name
        }
        val language = fromTagToLanguageName(entry.lang.trim()) ?: entry.lang
        return "$language ${entry.name}"
    }

    override fun openOnlineSubPicker(
        context: Context, loadResponse: LoadResponse?, dismissCallback: (() -> Unit)
    ) {
        onPlayerInteraction()
        val providers = subsProviders.toList()
        val isSingleProvider = subsProviders.size == 1

        val dialog = Dialog(context, R.style.DialogFullscreenPlayer)
        val binding =
            DialogOnlineSubtitlesBinding.inflate(LayoutInflater.from(context), null, false)
        dialog.setContentView(binding.root)
        fixSystemBarsPadding(binding.root)

        var currentSubtitles: List<AbstractSubtitleEntities.SubtitleEntity> = emptyList()
        var currentSubtitle: AbstractSubtitleEntities.SubtitleEntity? = null

        val layout = R.layout.sort_bottom_single_choice_double_text
        val arrayAdapter =
            object : ArrayAdapter<AbstractSubtitleEntities.SubtitleEntity>(dialog.context, layout) {
                fun setHearingImpairedIcon(
                    imageViewEnd: ImageView?, position: Int
                ) {
                    if (imageViewEnd == null) return
                    val isHearingImpaired =
                        currentSubtitles.getOrNull(position)?.isHearingImpaired ?: false

                    val drawableEnd = if (isHearingImpaired) {
                        ContextCompat.getDrawable(
                            context, R.drawable.ic_baseline_hearing_24
                        )?.apply {
                            setTint(
                                ContextCompat.getColor(
                                    context, R.color.textColor
                                )
                            )
                        }
                    } else null

                    imageViewEnd.setImageDrawable(drawableEnd)
                }

                override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                    val view = convertView ?: LayoutInflater.from(context).inflate(layout, null)

                    val item = getItem(position)

                    val mainTextView = view.findViewById<TextView>(R.id.main_text)
                    val secondaryTextView = view.findViewById<TextView>(R.id.secondary_text)
                    val drawableEnd = view.findViewById<ImageView>(R.id.drawable_end)

                    mainTextView?.text = item?.let { getName(it, false) }

                    val language =
                        item?.let { fromTagToLanguageName(it.lang) ?: it.lang } ?: ""
                    val providerSuffix =
                        if (isSingleProvider || item == null) "" else " · ${item.source}"
                    @SuppressLint("SetTextI18n")
                    secondaryTextView?.text = language + providerSuffix

                    setHearingImpairedIcon(drawableEnd, position)
                    return view
                }
            }

        dialog.show()
        binding.cancelBtt.setOnClickListener {
            dialog.dismissSafe()
        }

        binding.subtitleAdapter.choiceMode = AbsListView.CHOICE_MODE_SINGLE
        binding.subtitleAdapter.adapter = arrayAdapter

        binding.subtitleAdapter.setOnItemClickListener { _, _, position, _ ->
            currentSubtitle = currentSubtitles.getOrNull(position) ?: return@setOnItemClickListener
        }

        var currentLanguageTagIETF: String = preferredSubtitleSearchLanguage(context)


        fun setSubtitlesList(list: List<AbstractSubtitleEntities.SubtitleEntity>) {
            currentSubtitles = list
            arrayAdapter.clear()
            arrayAdapter.addAll(currentSubtitles)
        }

        val currentTempMeta = getMetaData()

        // bruh idk why it is not correct
        val color =
            ColorStateList.valueOf(context.colorFromAttribute(androidx.appcompat.R.attr.colorAccent))
        binding.searchLoadingBar.progressTintList = color
        binding.searchLoadingBar.indeterminateTintList = color

        observeNullable(viewModel.currentSubtitleYear) {
            // When year is changed search again
            binding.subtitlesSearch.setQuery(binding.subtitlesSearch.query, true)
            binding.yearBtt.text = it?.toString() ?: txt(R.string.none).asString(context)
        }

        binding.yearBtt.setOnClickListener {
            val none = txt(R.string.none).asString(context)
            val currentYear = Calendar.getInstance().get(Calendar.YEAR)
            val earliestYear = 1900

            val years = (currentYear downTo earliestYear).toList()
            val options = listOf(none) + years.map {
                it.toString()
            }

            val selectedIndex = viewModel.currentSubtitleYear.value
                ?.let {
                    // + 1 since none also takes a space
                    years.indexOf(it) + 1
                }
                ?.takeIf { it >= 0 } ?: 0

            activity?.showDialog(
                options,
                selectedIndex,
                txt(R.string.year).asString(context),
                true, {
                }, { index ->
                    viewModel.setSubtitleYear(years.getOrNull(index - 1))
                }
            )
        }

        binding.subtitlesSearch.setOnQueryTextListener(object :
            androidx.appcompat.widget.SearchView.OnQueryTextListener {
            override fun onQueryTextSubmit(query: String?): Boolean {
                binding.searchLoadingBar.show()
                ioSafe {
                    val search =
                        SubtitleSearch(
                            query = query ?: return@ioSafe,
                            imdbId = loadResponse?.getImdbId(),
                            tmdbId = loadResponse?.getTMDbId()?.toIntOrNull(),
                            malId = loadResponse?.getMalId()?.toIntOrNull(),
                            aniListId = loadResponse?.getAniListId()?.toIntOrNull(),
                            epNumber = currentTempMeta.episode,
                            seasonNumber = currentTempMeta.season,
                            lang = currentLanguageTagIETF.ifBlank { null },
                            year = viewModel.currentSubtitleYear.value
                        )

                    // TODO Make ui a lot better, like search with tabs
                    val results = providers.amap {
                        when (val response = Resource.fromResult(it.search(search))) {
                            is Resource.Success -> {
                                response.value
                            }

                            is Resource.Loading -> {
                                emptyList()
                            }

                            is Resource.Failure -> {
                                showToast(response.errorString)
                                emptyList()
                            }
                        }
                    }
                    val max = results.maxOfOrNull { it.size } ?: return@ioSafe

                    // very ugly
                    val items = ArrayList<AbstractSubtitleEntities.SubtitleEntity>()
                    val arrays = results.size
                    for (index in 0 until max) {
                        for (i in 0 until arrays) {
                            items.add(results[i].getOrNull(index) ?: continue)
                        }
                    }

                    // ugly ik
                    activity?.runOnUiThread {
                        setSubtitlesList(items)
                        binding.searchLoadingBar.hide()
                    }
                }

                return true
            }

            override fun onQueryTextChange(newText: String?): Boolean {
                return true
            }
        })

        binding.searchFilter.setOnClickListener { view ->
            val languagesTagName =
                languages
                    .map { Pair(it.IETF_tag, it.nameNextToFlagEmoji()) }
                    .sortedBy {
                        it.second.substringAfter("\u00a0").lowercase()
                    } // name ignoring flag emoji
            val (langTagsIETF, langNames) = languagesTagName.unzip()

            activity?.showDialog(
                langNames,
                langTagsIETF.indexOf(currentLanguageTagIETF),
                view?.context?.getString(R.string.subs_subtitle_languages)
                    ?: return@setOnClickListener,
                true,
                { }) { index ->
                currentLanguageTagIETF = langTagsIETF[index]
                binding.subtitlesSearch.setQuery(binding.subtitlesSearch.query, true)
            }
        }

        binding.applyBtt.setOnClickListener {
            val currentSubtitle = currentSubtitle
            if (currentSubtitle == null) {
                dialog.dismissSafe()
                return@setOnClickListener
            }

            val api = providers.firstOrNull { it.idPrefix == currentSubtitle.idPrefix }
            if (api == null) {
                dialog.dismissSafe()
                return@setOnClickListener
            }

            binding.applyBtt.showProgress()
            ioSafe {
                val apiResource =
                    Resource.fromResult(api.resource(currentSubtitle))
                binding.applyBtt.hideProgress()
                when (apiResource) {
                    is Resource.Success -> {
                        val subtitles = apiResource.value.getSubtitles().map { resource ->
                            SubtitleData(
                                originalName = resource.name ?: getName(
                                    currentSubtitle,
                                    true
                                ),
                                nameSuffix = "",
                                url = resource.url,
                                origin = resource.origin,
                                mimeType = resource.url.toSubtitleMimeType(),
                                headers = currentSubtitle.headers,
                                languageCode = currentSubtitle.lang
                            )
                        }
                        if (subtitles.isEmpty()) {
                            showToast(R.string.no_subtitles)
                            return@ioSafe
                        }
                        dialog.dismissSafe()
                        runOnMainThread {
                            addAndSelectSubtitles(*subtitles.toTypedArray())
                        }
                    }

                    is Resource.Failure -> {
                        showToast(apiResource.errorString)
                    }

                    is Resource.Loading -> {
                        // not possible
                    }
                }
            }
        }

        dialog.setOnDismissListener {
            dismissCallback.invoke()
        }

        dialog.show()
        binding.subtitlesSearch.setQuery(currentTempMeta.name, true)
        //TODO: Set year text from currently loaded movie on Player
        //dialog.subtitles_search_year?.setText(currentTempMeta.year)
    }

    private fun openSubPicker() {
        subsPathPicker.launchSafe(
            arrayOf(
                "text/plain",
                "text/str",
                "application/octet-stream",
                MimeTypes.TEXT_UNKNOWN,
                MimeTypes.TEXT_VTT,
                MimeTypes.TEXT_SSA,
                MimeTypes.APPLICATION_TTML,
                MimeTypes.APPLICATION_MP4VTT,
                MimeTypes.APPLICATION_SUBRIP,
            )
        )
    }

    @MainThread
    private fun addAndSelectSubtitles(
        vararg subtitleData: SubtitleData
    ) {
        if (subtitleData.isEmpty()) return
        val ctx = context ?: return
        val selectedSubtitle = subtitleData.first()
        manuallySelectedSubtitle = selectedSubtitle
        viewModel.addSubtitles(subtitleData.toSet())

        // this is used instead of observe(viewModel._currentSubs), because observe is too slow
        player.setActiveSubtitles(viewModel.state.subtitles)

        // Save current time as to not reset player to 00:00
        player.saveData()
        player.reloadPlayer(ctx)

        setSubtitles(selectedSubtitle, false)

        selectSourceDialog?.dismissSafe()
        selectSourceDialog = null

        showToast(
            String.format(ctx.getString(R.string.player_loaded_subtitles), selectedSubtitle.name),
            Toast.LENGTH_LONG
        )
    }

    // Open file picker
    private val subsPathPicker =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            safe {
                // It lies, it can be null if file manager quits.
                if (uri == null) return@safe
                val ctx = context ?: CloudStreamApp.context ?: return@safe
                // RW perms for the path
                ctx.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )

                val file = SafeFile.fromUri(ctx, uri)
                val fileName = file?.name()
                println("Loaded subtitle file. Selected URI path: $uri - Name: $fileName")
                // DO NOT REMOVE THE FILE EXTENSION FROM NAME, IT'S NEEDED FOR MIME TYPES
                val name = fileName ?: uri.toString()

                val subtitleData = SubtitleData(
                    name,
                    "",
                    uri.toString(),
                    SubtitleOrigin.DOWNLOADED_FILE,
                    name.toSubtitleMimeType(),
                    emptyMap(),
                    null
                )

                addAndSelectSubtitles(subtitleData)
            }
        }

    /** Will toast both when an error is found and when a subtitle is selected,
     * so only use from a user click and not a background process */
    private fun addFirstSub(query: SubtitleSearch) =
        viewModel.viewModelScope.launch {
            // async should not have a race condition if they are on the same group
            var hasSelectASubtitle = false

            // first come first served with these subtitles
            // we might want to change it to prefer different sources when used multiple times,
            // however caching might make this random after the first click too
            subsProviders.toList().amap { provider ->
                val success = when (val result = Resource.fromResult(
                    provider.search(
                        query = query
                    )
                )) {
                    is Resource.Failure -> {
                        // scope might cancel, so we do an extra check
                        if (this.isActive) {
                            showToast("${provider.idPrefix}${result.errorString}")
                        }
                        return@amap
                    }

                    is Resource.Loading -> {
                        // unreachable
                        return@amap
                    }

                    is Resource.Success -> {
                        result.value
                    }
                }

                // try to add every subtitle until we have added a new subtitle file
                for (subtitleEntry in success) {
                    if (hasSelectASubtitle || !this.isActive) {
                        break
                    }

                    val subtitleResources = provider.resource(subtitleEntry).getOrNull() ?: continue

                    val subtitles = subtitleResources.getSubtitles().map { resource ->
                        SubtitleData(
                            originalName = resource.name ?: getName(subtitleEntry, true),
                            nameSuffix = "",
                            url = resource.url,
                            origin = resource.origin,
                            mimeType = resource.url.toSubtitleMimeType(),
                            headers = subtitleEntry.headers,
                            languageCode = subtitleEntry.lang,
                        )
                    }

                    // checks for both a race condition and if any of the subs generated is new
                    if (this.isActive && !viewModel.state.subtitles.containsAll(subtitles) && !hasSelectASubtitle) {
                        hasSelectASubtitle = true
                        runOnMainThread {
                            addAndSelectSubtitles(*subtitles.toTypedArray())
                        }
                        break
                    }
                }
            }
            // maybe better error here?
            if (!hasSelectASubtitle && this.isActive) {
                showToast(R.string.no_subtitles)
            }
        }


    override fun showMirrorsDialogue() {
        onPlayerInteraction()
        try {
            currentSelectedSubtitles = player.getCurrentPreferredSubtitle()
            //println("CURRENT SELECTED :$currentSelectedSubtitles of $currentSubs")
            context?.let { ctx ->
                val isPlaying = player.getIsPlaying()
                player.handleEvent(CSPlayerEvent.Pause, PlayerEventSource.UI)
                val currentSubtitles = sortSubs(viewModel.state.subtitles)

                val sourceDialog = Dialog(ctx, R.style.DialogFullscreenPlayer)
                val binding =
                    PlayerSelectSourceAndSubsBinding.inflate(LayoutInflater.from(ctx), null, false)
                sourceDialog.setContentView(binding.root)

                fixSystemBarsPadding(binding.root)
                selectSourceDialog = sourceDialog

                sourceDialog.show()
                val providerList = binding.sortProviders
                val subtitleList = binding.sortSubtitles
                val subtitleOptionList = binding.sortSubtitlesOptions

                val loadFromFileFooter: TextView =
                    layoutInflater.inflate(R.layout.sort_bottom_footer_add_choice, null) as TextView

                loadFromFileFooter.text = ctx.getString(R.string.player_load_subtitles)
                loadFromFileFooter.setOnClickListener {
                    openSubPicker()
                }
                subtitleList.addFooterView(loadFromFileFooter)

                var shouldDismiss = true

                binding.subtitleSettingsBtt.setOnClickListener {
                    safe {
                        val subtitlesFragment = SubtitlesFragmentDialog2()
                        subtitlesFragment.systemBarsAddPadding = true
                        subtitlesFragment.show(this.parentFragmentManager, "SubtitleSettings")
                    }
                }

                fun dismiss() {
                    if (isPlaying) {
                        player.handleEvent(CSPlayerEvent.Play)
                    }
                    activity?.hideSystemUI()
                }

                if (subsProvidersIsActive) {
                    val currentLoadResponse = viewModel.state.generatorState?.response

                    val loadFromOpenSubsFooter: TextView = layoutInflater.inflate(
                        R.layout.sort_bottom_footer_add_choice, null
                    ) as TextView

                    loadFromOpenSubsFooter.text =
                        ctx.getString(R.string.player_load_subtitles_online)

                    loadFromOpenSubsFooter.setOnClickListener {
                        shouldDismiss = false
                        sourceDialog.dismissSafe(activity)
                        selectSourceDialog = null
                        openOnlineSubPicker(it.context, currentLoadResponse) {
                            dismiss()
                        }
                    }
                    subtitleList.addFooterView(loadFromOpenSubsFooter)

                    // subs from 1 button here
                    val metadata = getMetaData()
                    val queryName = metadata.name ?: currentLoadResponse?.name
                    if (queryName != null) {
                        val currentLanguageTagIETF = preferredSubtitleSearchLanguage(ctx)
                        val loadFromFirstSubsFooter: TextView = layoutInflater.inflate(
                            R.layout.sort_bottom_footer_add_choice, null
                        ) as TextView

                        loadFromFirstSubsFooter.text =
                            ctx.getString(R.string.player_load_one_subtitle_online)

                        loadFromFirstSubsFooter.setOnClickListener {
                            sourceDialog.dismissSafe(activity)
                            selectSourceDialog = null
                            showToast(R.string.loading)
                            addFirstSub(
                                SubtitleSearch(
                                    query = queryName,
                                    imdbId = currentLoadResponse?.getImdbId(),
                                    tmdbId = currentLoadResponse?.getTMDbId()?.toIntOrNull(),
                                    malId = currentLoadResponse?.getMalId()?.toIntOrNull(),
                                    aniListId = currentLoadResponse?.getAniListId()?.toIntOrNull(),
                                    epNumber = metadata.episode,
                                    seasonNumber = metadata.season,
                                    lang = currentLanguageTagIETF.ifBlank { null },
                                    year = viewModel.currentSubtitleYear.value
                                )
                            )
                        }
                        subtitleList.addFooterView(loadFromFirstSubsFooter)
                    }
                }

                val liteDialog = isLitePlayback()
                val dialogInstance = viewModel.state.instance
                var selectedSourceId = currentSelectedLink?.let(::linkIdentity)
                var sourceIndex = 0
                var startSource = 0
                val liveSourcesAdapter = ArrayAdapter<String>(ctx, R.layout.sort_bottom_single_choice)
                val searchingFooter = if (liteDialog) {
                    (layoutInflater.inflate(R.layout.sort_bottom_footer_add_choice, null) as TextView).apply {
                        setText(R.string.lite_searching_servers)
                        setCompoundDrawables(null, null, null, null)
                        providerList.addFooterView(this, null, false)
                    }
                } else null
                if (liteDialog) {
                    providerList.choiceMode = AbsListView.CHOICE_MODE_SINGLE
                    providerList.adapter = liveSourcesAdapter
                }
                // Filtered and sorted links
                var currentHiddenFooter: View? = null
                var filteredLinks: List<DisplayLink> = emptyList()

                fun refreshLinks(qualityProfile: Int) {
                    val currentLinkUsed = currentSelectedLink
                    val previousFirstId = filteredLinks.getOrNull(providerList.firstVisiblePosition)?.link?.let(::linkIdentity)
                    val previousTop = providerList.getChildAt(0)?.top ?: 0
                    val focusedId = filteredLinks.getOrNull(providerList.selectedItemPosition)?.link?.let(::linkIdentity)
                    val hadFocus = providerList.hasFocus()
                    // Always display current linkFooter
                    val sortedLinks = if (isLitePlayback()) orderedPlaybackLinks() else viewModel.state.sortLinks(qualityProfile)

                    filteredLinks =
                        sortedLinks.filter { it.shouldUseLink || it.link == currentLinkUsed }

                    searchingFooter?.isVisible = viewModel.state.loading is Resource.Loading
                    sourceDialog.findViewById<LinearLayout>(R.id.sort_sources_holder)?.isGone =
                        sortedLinks.isEmpty() && !liteDialog
                    if (sortedLinks.isNotEmpty() || liteDialog) {
                        startSource = filteredLinks.indexOfFirst { it.link == currentLinkUsed }
                        if (liteDialog && selectedSourceId == null) selectedSourceId = currentLinkUsed?.let(::linkIdentity)
                        sourceIndex = if (liteDialog) filteredLinks.indexOfFirst { linkIdentity(it.link) == selectedSourceId } else startSource

                        val sourcesArrayAdapter = if (liteDialog) liveSourcesAdapter else
                            ArrayAdapter<String>(ctx, R.layout.sort_bottom_single_choice)
                        sourcesArrayAdapter.setNotifyOnChange(false)
                        sourcesArrayAdapter.clear()
                        sourcesArrayAdapter.addAll(filteredLinks.map { displayLink ->
                            val (link, uri) = displayLink.link
                            val name = link?.name ?: uri?.name ?: "NULL"
                            if (liteDialog) {
                                val info = parseLiteLinkName(name)
                                val secondary = listOfNotNull(info.source.takeIf { it.isNotBlank() },
                                    ctx.getString(R.string.lite_server_playing).takeIf { displayLink.link == currentLinkUsed }).joinToString(" · ")
                                liteLinkLabel(info, link?.quality) + if (secondary.isEmpty()) "" else "\n$secondary"
                            } else "$name ${Qualities.getStringByInt(link?.quality)}"
                        })
                        sourcesArrayAdapter.notifyDataSetChanged()

                        providerList.choiceMode = AbsListView.CHOICE_MODE_SINGLE
                        if (!liteDialog) providerList.adapter = sourcesArrayAdapter
                        providerList.clearChoices()
                        if (sourceIndex >= 0) providerList.setItemChecked(sourceIndex, true)
                        if (liteDialog) {
                            val first = filteredLinks.indexOfFirst { linkIdentity(it.link) == previousFirstId }
                            providerList.setSelectionFromTop(if (first >= 0) first else sourceIndex.coerceAtLeast(0), previousTop)
                            if (hadFocus) {
                                val focus = filteredLinks.indexOfFirst { linkIdentity(it.link) == focusedId }
                                if (focus >= 0 && providerList.isInTouchMode.not()) providerList.setSelection(focus)
                                providerList.requestFocus()
                            }
                        } else providerList.setSelection(sourceIndex)

                        providerList.setOnItemClickListener { _, _, which, _ ->
                            if (liteDialog) {
                                selectedSourceId = filteredLinks.getOrNull(which)?.link?.let(::linkIdentity)
                                    ?: return@setOnItemClickListener
                            }
                            sourceIndex = which
                            providerList.setItemChecked(which, true)
                        }

                        providerList.setOnItemLongClickListener { _, _, position, _ ->
                            filteredLinks.getOrNull(position)?.link?.first?.url?.let {
                                clipboardHelper(
                                    txt(R.string.video_source),
                                    it
                                )
                            }
                            true
                        }

                        val hiddenLinks = sortedLinks.size - filteredLinks.size
                        providerList.removeFooterView(currentHiddenFooter)

                        if (hiddenLinks > 0) {
                            val hiddenLinksFooter: TextView = layoutInflater.inflate(
                                R.layout.sort_bottom_footer_add_choice, null
                            ) as TextView

                            providerList.addFooterView(hiddenLinksFooter, null, false)
                            currentHiddenFooter = hiddenLinksFooter

                            val hiddenLinksText =
                                ctx.resources.getQuantityString(R.plurals.links_hidden, hiddenLinks)
                                    .format(hiddenLinks)
                            hiddenLinksFooter.text = hiddenLinksText
                            hiddenLinksFooter.setCompoundDrawables(null, null, null, null)
                            hiddenLinksFooter.setTypeface(null, Typeface.ITALIC)
                        }
                    }
                }

                refreshLinks(currentQualityProfile)

                fun refreshLiveSources() {
                    if (viewModel.state.instance != dialogInstance) sourceDialog.dismissSafe(activity)
                    else refreshLinks(currentQualityProfile)
                }
                val linksObserver = Observer<VideoLive<Set<VideoLink>>> { refreshLiveSources() }
                val loadingObserver = Observer<VideoLive<Resource<Unit>>> { refreshLiveSources() }
                sourceDialog.setOnDismissListener {
                    viewModel.currentLinks.removeObserver(linksObserver)
                    viewModel.loadingLinks.removeObserver(loadingObserver)
                    if (shouldDismiss) dismiss()
                    if (selectSourceDialog === sourceDialog) selectSourceDialog = null
                }
                if (liteDialog) {
                    viewModel.currentLinks.observe(viewLifecycleOwner, linksObserver)
                    viewModel.loadingLinks.observe(viewLifecycleOwner, loadingObserver)
                }


                val subsArrayAdapter =
                    ArrayAdapter<Spanned>(ctx, R.layout.sort_bottom_single_choice)
                subsArrayAdapter.add(ctx.getString(R.string.no_subtitles).html())

                val subtitlesGrouped =
                    currentSubtitles.groupBy { it.originalName }.map { (key, value) ->
                        key to value.sortedBy { it.nameSuffix.toIntOrNull() ?: 0 }
                    }.toMap()
                val subtitlesGroupedList = subtitlesGrouped.entries.toList()

                val subtitles = subtitlesGrouped.map { it.key.html() }

                val subtitleGroupIndexStart =
                    subtitlesGrouped.keys.indexOf(currentSelectedSubtitles?.originalName) + 1
                var subtitleGroupIndex = subtitleGroupIndexStart

                val subtitleOptionIndexStart =
                    subtitlesGrouped[currentSelectedSubtitles?.originalName]?.indexOfFirst { it.nameSuffix == currentSelectedSubtitles?.nameSuffix }
                        ?: 0
                var subtitleOptionIndex = subtitleOptionIndexStart

                subsArrayAdapter.addAll(subtitles)

                subtitleList.adapter = subsArrayAdapter
                subtitleList.choiceMode = AbsListView.CHOICE_MODE_SINGLE

                subtitleList.setSelection(subtitleGroupIndex)
                subtitleList.setItemChecked(subtitleGroupIndex, true)

                val subsOptionsArrayAdapter =
                    ArrayAdapter<Spanned>(ctx, R.layout.sort_bottom_single_choice)

                subtitleOptionList.adapter = subsOptionsArrayAdapter
                subtitleOptionList.choiceMode = AbsListView.CHOICE_MODE_SINGLE

                fun updateSubtitleOptionList() {
                    subsOptionsArrayAdapter.clear()

                    val subtitleOptions =
                        subtitlesGroupedList
                            .getOrNull(subtitleGroupIndex - 1)?.value?.map { subtitle ->
                                val nameSuffix = subtitle.nameSuffix.html()
                                nameSuffix.ifBlank {
                                    when (subtitle.origin) {
                                        SubtitleOrigin.URL -> txt(R.string.subtitles_from_online)
                                        SubtitleOrigin.DOWNLOADED_FILE -> txt(R.string.downloaded)
                                        SubtitleOrigin.EMBEDDED_IN_VIDEO -> txt(R.string.subtitles_from_embedded)
                                    }.asString(ctx).toSpanned()
                                }
                            }
                            ?: emptyList()

                    // Show nothing if there is nothing to select
                    val shouldHide = subtitleOptions.size < 2
                    subtitleOptionList.isGone = shouldHide // Make it easier to click
                    if (shouldHide) return

                    subsOptionsArrayAdapter.addAll(subtitleOptions)

                    subtitleOptionList.setSelection(subtitleOptionIndex)
                    subtitleOptionList.setItemChecked(subtitleOptionIndex, true)
                }

                updateSubtitleOptionList()

                var subtitlePicked = false
                subtitleList.setOnItemClickListener { _, _, which, _ ->
                    if (which > subtitlesGrouped.size) {
                        // Since android TV is funky the setOnItemClickListener will be triggered
                        // instead of setOnClickListener when selecting. To override this we programmatically
                        // click the view when selecting an item outside the list.

                        // Cheeky way of getting the view at that position to click it
                        // to avoid keeping track of the various footers.
                        // getChildAt() gives null :(
                        val child = subtitleList.adapter.getView(which, null, subtitleList)
                        child?.performClick()
                    } else {
                        subtitlePicked = true
                        if (subtitleGroupIndex != which) {
                            subtitleGroupIndex = which
                            subtitleOptionIndex =
                                if (subtitleGroupIndex == subtitleGroupIndexStart) {
                                    subtitleOptionIndexStart
                                } else {
                                    0
                                }
                        }
                        subtitleList.setItemChecked(which, true)
                        updateSubtitleOptionList()
                    }
                }

                subtitleOptionList.setOnItemClickListener { _, _, which, _ ->
                    if (which >= (subtitlesGroupedList.getOrNull(subtitleGroupIndex - 1)?.value?.size
                            ?: -1)
                    ) {
                        val child = subtitleOptionList.adapter.getView(which, null, subtitleList)
                        child?.performClick()
                    } else {
                        subtitleOptionIndex = which
                        subtitleOptionList.setItemChecked(which, true)
                    }
                }

                binding.cancelBtt.setOnClickListener {
                    sourceDialog.dismissSafe(activity)
                    this.selectSourceDialog = null
                }

                fun setProfileName(profile: Int) {
                    binding.sourceSettingsBtt.setText(
                        QualityDataHelper.getProfileName(
                            profile
                        )
                    )
                }
                setProfileName(currentQualityProfile)

                binding.profilesClickSettings.setOnClickListener {
                    val activity = activity ?: return@setOnClickListener
                    val dialog = QualityProfileDialog(
                        activity,
                        R.style.DialogFullscreenPlayer,
                        viewModel.state.links.mapNotNull {
                            it.first?.let { extractorLink ->
                                LinkSource(
                                    extractorLink
                                )
                            }
                        },
                        currentQualityProfile
                    ) { profile ->
                        currentQualityProfile = profile.id
                        setProfileName(profile.id)
                    }

                    dialog.setOnDismissListener {
                        viewModel.state.clearSortedLinksCache()
                        refreshLinks(currentQualityProfile)
                    }

                    dialog.show()
                }

                binding.subtitlesEncodingFormat.apply {
                    val settingsManager = PreferenceManager.getDefaultSharedPreferences(ctx)

                    val prefNames = ctx.resources.getStringArray(R.array.subtitles_encoding_list)
                    val prefValues = ctx.resources.getStringArray(R.array.subtitles_encoding_values)

                    val value = settingsManager.getString(
                        ctx.getString(R.string.subtitles_encoding_key), null
                    )
                    val index = prefValues.indexOf(value)
                    text = prefNames[if (index == -1) 0 else index]
                }

                binding.subtitlesEncodingFormat.setOnClickListener {
                    val settingsManager = PreferenceManager.getDefaultSharedPreferences(ctx)

                    val prefNames = ctx.resources.getStringArray(R.array.subtitles_encoding_list)
                    val prefValues = ctx.resources.getStringArray(R.array.subtitles_encoding_values)

                    val currentPrefMedia = settingsManager.getString(
                        ctx.getString(R.string.subtitles_encoding_key), null
                    )

                    shouldDismiss = false
                    sourceDialog.dismissSafe(activity)
                    selectSourceDialog = null

                    val index = prefValues.indexOf(currentPrefMedia)
                    activity?.showDialog(
                        prefNames.toList(),
                        if (index == -1) 0 else index,
                        ctx.getString(R.string.subtitles_encoding),
                        true,
                        {}) {
                        settingsManager.edit {
                            putString(
                                ctx.getString(R.string.subtitles_encoding_key), prefValues[it]
                            )
                        }
                        updateForcedEncoding(ctx)
                        dismiss()
                        player.seekTime(-1) // to update subtitles, a dirty trick
                    }
                }

                binding.applyBtt.setOnClickListener {
                    val selectedLink = if (liteDialog) orderedPlaybackLinks().firstOrNull {
                        linkIdentity(it.link) == selectedSourceId && (it.shouldUseLink || it.link == currentSelectedLink)
                    } else filteredLinks.getOrNull(sourceIndex)
                    if (liteDialog && selectedSourceId != null && selectedLink == null) {
                        showToast(R.string.no_links_found_toast, Toast.LENGTH_SHORT)
                        return@setOnClickListener
                    }
                    if (liteDialog) {
                        liteManualSource = true
                        litePreviousWorkingLink = null
                        closeLiteAudioWindow()
                        liteStartupJob?.cancel()
                    }
                    var init = if (liteDialog) selectedLink?.link?.let(::linkIdentity) != currentSelectedLink?.let(::linkIdentity)
                        else sourceIndex != startSource
                    if (subtitlePicked || subtitleGroupIndex != subtitleGroupIndexStart || subtitleOptionIndex != subtitleOptionIndexStart) {
                        init = init or if (subtitleGroupIndex <= 0) {
                            noSubtitles()
                        } else {
                            subtitlesGroupedList.getOrNull(subtitleGroupIndex - 1)?.value?.getOrNull(
                                subtitleOptionIndex
                            )?.let {
                                setSubtitles(it, true)
                            } ?: false
                        }
                    }
                    if (init) {
                        selectedLink?.let { loadLink(it.link, true) }
                    }
                    sourceDialog.dismissSafe(activity)
                    selectSourceDialog = null
                }
            }
        } catch (e: Exception) {
            logError(e)
        }
    }

    override fun showTracksDialogue() {
        onPlayerInteraction()
        try {
            //println("CURRENT SELECTED :$currentSelectedSubtitles of $currentSubs")
            context?.let { ctx ->
                val tracks = player.getVideoTracks()

                val isPlaying = player.getIsPlaying()
                player.handleEvent(CSPlayerEvent.Pause)

                val currentVideoTracks = tracks.allVideoTracks.sortedBy {
                    it.height?.times(-1)
                }
                val currentAudioTracks = tracks.allAudioTracks
                val binding: PlayerSelectTracksBinding =
                    PlayerSelectTracksBinding.inflate(LayoutInflater.from(ctx), null, false)
                val trackDialog = Dialog(ctx, R.style.DialogFullscreenPlayer)
                this.selectTrackDialog = trackDialog
                trackDialog.setContentView(binding.root)
                trackDialog.show()

                fixSystemBarsPadding(binding.root)

                // selectTracksDialog = tracksDialog

                val videosList = binding.videoTracksList
                val audioList = binding.autoTracksList

                binding.videoTracksHolder.isVisible = currentVideoTracks.size > 1
                binding.audioTracksHolder.isVisible = currentAudioTracks.size > 1

                fun dismiss() {
                    if (isPlaying) {
                        player.handleEvent(CSPlayerEvent.Play)
                    }
                    activity?.hideSystemUI()
                }

                val videosArrayAdapter =
                    ArrayAdapter<String>(ctx, R.layout.sort_bottom_single_choice)

                videosArrayAdapter.addAll(currentVideoTracks.mapIndexed { index, format ->
                    format.label
                        ?: (if (format.height == NO_VALUE || format.width == NO_VALUE) index else "${format.width}x${format.height}").toString()
                })

                videosList.choiceMode = AbsListView.CHOICE_MODE_SINGLE
                videosList.adapter = videosArrayAdapter

                // Sometimes the data is not the same because some data gets resolved at different stages i think
                var videoIndex = currentVideoTracks.indexOf(tracks.currentVideoTrack).takeIf {
                    it != -1
                } ?: currentVideoTracks.indexOfFirst {
                    tracks.currentVideoTrack?.id == it.id
                }

                videosList.setSelection(videoIndex)
                videosList.setItemChecked(videoIndex, true)

                videosList.setOnItemClickListener { _, _, which, _ ->
                    videoIndex = which
                    videosList.setItemChecked(which, true)
                }

                trackDialog.setOnDismissListener {
                    dismiss()
                    // selectTracksDialog = null
                }

                var audioIndexStart = currentAudioTracks.indexOfFirst { track ->
                    track.id == tracks.currentAudioTrack?.id &&
                            track.formatIndex == tracks.currentAudioTrack?.formatIndex
                }.coerceAtLeast(0)

                val audioArrayAdapter =
                    ArrayAdapter<String>(ctx, R.layout.sort_bottom_single_choice)

                audioArrayAdapter.addAll(
                    currentAudioTracks.mapIndexed { _, track ->

                        val language = (
                                track.language?.trim()?.let { raw ->
                                    fromTagToLanguageName(raw)
                                        ?: fromTagToLanguageName(
                                            raw.replace('_', '-').substringBefore('-').lowercase()
                                        )
                                        ?: raw
                                }
                                    ?: track.label
                                    ?: "Audio"
                                ).replaceFirstChar { it.uppercaseChar() }

                        val codec = audioCodecName(track.sampleMimeType)

                        val channelCount = track.channelCount

                        val channels = when {
                            // May be below 1 or null when unknown
                            channelCount == null || channelCount <= 0 -> ""
                            channelCount == 1 -> "Mono"
                            channelCount == 2 -> "Stereo"
                            channelCount == 6 -> "5.1"
                            channelCount == 8 -> "7.1"
                            else -> "${channelCount}ch"
                        }

                        listOfNotNull(
                            language.takeIf { it.isNotBlank() }
                                ?.replaceFirstChar { it.uppercaseChar() },
                            channels.takeIf { it.isNotBlank() },
                            codec.takeIf { it.isNotBlank() }?.uppercase()
                        ).joinToString(" • ")


                    }
                )

                audioList.adapter = audioArrayAdapter
                audioList.choiceMode = AbsListView.CHOICE_MODE_SINGLE

                audioList.setSelection(audioIndexStart)
                audioList.setItemChecked(audioIndexStart, true)

                audioList.setOnItemClickListener { _, _, which, _ ->
                    audioIndexStart = which
                    audioList.setItemChecked(which, true)
                }

                binding.cancelBtt.setOnClickListener {
                    trackDialog.dismissSafe(activity)
                    this.selectTrackDialog = null
                }

                binding.applyBtt.setOnClickListener {
                    val currentTrack = currentAudioTracks.getOrNull(audioIndexStart)
                    if (isLitePlayback() && currentTrack != tracks.currentAudioTrack) {
                        liteFinalChoiceMade = true
                        closeLiteAudioWindow()
                    }
                    player.setPreferredAudioTrack(
                        currentTrack?.language,
                        currentTrack?.id,
                        currentTrack?.formatIndex,
                    )

                    val currentVideo = currentVideoTracks.getOrNull(videoIndex)
                    val width = currentVideo?.width ?: NO_VALUE
                    val height = currentVideo?.height ?: NO_VALUE
                    if (width != NO_VALUE && height != NO_VALUE) {
                        if (isLitePlayback() && currentVideo != tracks.currentVideoTrack) liteFinalChoiceMade = true
                        player.setMaxVideoSize(width, height, currentVideo?.id)
                    }
                    trackDialog.dismissSafe(activity)
                    this.selectTrackDialog = null
                }
            }
        } catch (e: Exception) {
            logError(e)
        }
    }

    override fun playerError(exception: Throwable) {
        liteStartupJob?.cancel()
        currentSelectedLink?.let { link ->
            viewModel.modifyState { this.addError(link) }
        }

        Log.w(TAG, "Playback error ${(exception as? androidx.media3.common.PlaybackException)?.errorCodeName ?: exception.javaClass.simpleName}")

        if (isLitePlayback() && restorePreviousLiteSource()) return

        if (isLitePlayback() && !hasNextMirror() && viewModel.state.loading is Resource.Loading) {
            liteAwaitingRecovery = true
            return
        }
        if (!hasNextMirror()) {
            viewModel.forceClearCache = true
        }
        liteHandlingError = isLitePlayback()
        try {
            super.playerError(exception)
        } finally {
            liteHandlingError = false
        }
    }

    private fun noLinksFound() {
        viewModel.forceClearCache = true
        val hiddenLinks = orderedPlaybackLinks().count { !it.shouldUseLink }

        context?.let { ctx ->
            // Display that there are hidden links to the user.
            if (hiddenLinks > 0) {
                val noLinksString = ctx.getString(R.string.no_links_found_toast)
                val hiddenString =
                    ctx.resources.getQuantityString(R.plurals.links_hidden, hiddenLinks)
                        .format(hiddenLinks)
                val toastText = "$noLinksString\n($hiddenString)"
                showToast(toastText, Toast.LENGTH_SHORT)
            } else {
                showToast(R.string.no_links_found_toast, Toast.LENGTH_SHORT)
            }
        }

        activity?.popCurrentPage()
    }

    private fun startPlayer() {
        if (isLitePlayback()) {
            prepareLitePlaybackInstance()
            liteManualSource = true
            litePreviousWorkingLink = null
            closeLiteAudioWindow()
            liteStartupJob?.cancel()
        }
        // We don't want double load when you skip loading
        if (isPlayerActive.get()) {
            return
        }

        val links = orderedPlaybackLinks()

        val firstAvailableLink = links.firstOrNull { it.shouldUseLink && (!isLitePlayback() || it.link !in viewModel.state.erroredLinks) }?.link
        if (firstAvailableLink == null) {
            noLinksFound()
            return
        }
        // Atomic operation to prevent double loading
        if (!isPlayerActive.compareAndSet(false, true)) {
            return
        }
        loadLink(firstAvailableLink, false)
        showPlayerMetadata()
    }

    private fun showPlayerMetadata() {
        val overlay = playerBinding?.playerMetadataScrim ?: return

        val titleView = overlay.findViewById<TextView>(R.id.player_movie_title)
        val logoView = overlay.findViewById<ImageView>(R.id.player_movie_logo)
        val metaView = overlay.findViewById<TextView>(R.id.player_movie_meta)
        val descView = overlay.findViewById<TextView>(R.id.player_movie_overview)

        val load = viewModel.state.generatorState?.response ?: return
        val episode = currentMeta as? ResultEpisode
        titleView.text = load.name

        bindLogo(
            url = load.logoUrl,
            headers = load.posterHeaders,
            titleView = titleView,
            logoView = logoView
        )

        val meta = arrayOf(
            load.tags?.takeIf { it.isNotEmpty() }?.take(6)?.joinToString(", "),
            load.year?.toString(),
            if (!load.type.isMovieType())
                context?.getShortSeasonText(
                    episode = episode?.episode,
                    season = episode?.season
                )
            else null,
            load.score?.let { "⭐ $it" }
        ).filterNotNull()
            .joinToString(" • ")

        metaView.text = meta
        metaView.isVisible = meta.isNotBlank()


        val description = load.plot

        if (!description.isNullOrBlank()) {
            descView.isVisible = true
            descView.text = description.html()
        } else {
            descView.isVisible = false

        }
    }

    override fun nextEpisode() {
        if (viewModel.hasNextEpisode() == true && !advancingEpisode) {
            advancingEpisode = isLitePlayback()
            if (advancingEpisode) resumeOnEpisodeId = (nextMeta as? ResultEpisode)?.id
            hideNextEpisodeCard()
            isNextEpisode = true
            releasePlayer()
            viewModel.loadLinksNext()
        }
    }

    override fun prevEpisode() {
        if (viewModel.hasPrevEpisode() == true) {
            isNextEpisode = true
            releasePlayer()
            viewModel.loadLinksPrev()
        }
    }

    private fun getNextLink(): DisplayLink? {
        val links = orderedPlaybackLinks()
        if (isLitePlayback()) return links.firstOrNull {
            it.shouldUseLink && it.link !in viewModel.state.erroredLinks &&
                linkIdentity(it.link) !in liteSlowStarts &&
                linkIdentity(it.link) != currentSelectedLink?.let(::linkIdentity)
        }
        val currentIndex = links.indexOfFirst { it.link == currentSelectedLink }
        val nextPotentialLink =
            links.withIndex().firstOrNull { it.index > currentIndex && it.value.shouldUseLink }
        return nextPotentialLink?.value
    }

    override fun hasNextMirror(): Boolean {
        return getNextLink() != null
    }

    override fun nextMirror() {
        if (isLitePlayback() && !liteHandlingError) {
            liteManualSource = true
            litePreviousWorkingLink = null
            closeLiteAudioWindow()
        }
        val nextLink = getNextLink()
        if (nextLink == null) {
            if (isLitePlayback() && viewModel.state.loading is Resource.Loading) {
                liteAwaitingRecovery = true
                return
            }
            noLinksFound()
            return
        }

        loadLink(nextLink.link, true, automaticStartup = liteHandlingError)
    }

    override fun onDestroyView() {
        resetSkipButton()
        liteStartupJob?.cancel()
        liteDubLookup?.cancel()
        liteAudioPlayer?.removeListener(liteAudioListener)
        liteAudioPlayer = null
        closeLiteAudioWindow()
        observeNextEpisode(null)
        nextEpisodeCard = null
        selectSourceDialog?.dismissSafe(activity)
        super.onDestroyView()
    }

    override fun onPause() {
        onPlayerInteraction()
        resetNextEpisodeTiming()
        if (isLitePlayback()) {
            closeLiteAudioWindow()
            viewModel.cancelNextLinks()
        }
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        view?.post { reevaluateLiteAudio() }
    }

    override fun onDestroy() {
        liteMetrics.close()
        ResultFragment.updateUI()
        currentVerifyLink?.cancel()
        super.onDestroy()
    }

    var maxEpisodeSet: Int? = null
    var hasRequestedStamps: Boolean = false
    private var lastRecordedPosition: Long = 0L

    override fun playerPositionChanged(position: Long, duration: Long) {
        shownTimestamp?.let { shown ->
            if (position >= shown.timestamp.endMs || position < shown.timestamp.startMs) {
                cancelHideSkipButton()
                cancelAutoSkipCountdown()
                displayTimeStamp(false)
                shownTimestamp = null
            }
        }

        if (position < lastRecordedPosition - 1000L) {
            // User sought backwards: allow auto-skip to trigger again
            declinedTimestamp = null
            shownTimestamp = null
        } else {
            declinedTimestamp?.let { declined ->
                if (position >= declined.timestamp.endMs || position < declined.timestamp.startMs) {
                    declinedTimestamp = null
                }
            }
        }
        lastRecordedPosition = position

        // Don't save livestream data
        if ((currentMeta as? ResultEpisode)?.tvType?.isLiveStream() == true) return

        // Don't save NSFW data
        if ((currentMeta as? ResultEpisode)?.tvType == TvType.NSFW) return

        if (duration <= 0L) return // idk how you achieved this, but div by zero crash
        if (!hasRequestedStamps) {
            hasRequestedStamps = true
            val fetchStamps = context?.let { ctx ->
                val settingsManager = PreferenceManager.getDefaultSharedPreferences(ctx)
                settingsManager.getBoolean(
                    ctx.getString(R.string.enable_skip_op_from_database),
                    true
                )
            } ?: true
            if (fetchStamps)
                viewModel.loadStamps(duration, corroborateCredits = isLitePlayback())
        }

        val percentage = position * 100L / duration

        DataStoreHelper.setViewPosAndResume(
            viewModel.state.generatorState?.id,
            position,
            duration,
            currentMeta,
            nextMeta
        )

        var isOpVisible = false
        when (val meta = currentMeta) {
            is ResultEpisode -> {
                if (percentage >= UPDATE_SYNC_PROGRESS_PERCENTAGE && (maxEpisodeSet
                        ?: -1) < meta.episode
                ) {
                    context?.let { ctx ->
                        val settingsManager = PreferenceManager.getDefaultSharedPreferences(ctx)
                        if (settingsManager.getBoolean(
                                ctx.getString(R.string.episode_sync_enabled_key), true
                            )
                        ) {
                            maxEpisodeSet = meta.episode
                            sync.modifyMaxEpisode(meta.totalEpisodeIndex ?: meta.episode)
                        }
                    }
                }

                if (meta.tvType.isAnimeOp()) isOpVisible = percentage < SKIP_OP_VIDEO_PERCENTAGE
            }
        }

        playerBinding?.playerSkipOp?.isVisible = isOpVisible

        updateNextEpisodeShortcut()

        if (!isLitePlayback() && percentage >= PRELOAD_NEXT_EPISODE_PERCENTAGE) {
            viewModel.preLoadNextLinks()
        }
    }

    private fun subtitleLanguageForAudio(audioLanguage: String?): String? {
        val ctx = context ?: return null
        return chooseSubtitleLanguage(subtitleSelection, getCurrentLocale(ctx), audioLanguage,
            currentSelectedLink?.let(::liteAudioCode))
    }

    private fun preferredSubtitleSearchLanguage(ctx: Context): String = when (subtitleSelection) {
        SUBTITLE_SELECTION_AUTO -> getCurrentLocale(ctx)
        SUBTITLE_SELECTION_NONE -> ""
        else -> subtitleSelection
    }

    private fun getAutoSelectSubtitle(subtitles: Collection<SubtitleData>, langCode: String?): SubtitleData? {
        langCode ?: return null
        return sortSubs(subtitles.toSet()).mapNotNull { subtitle ->
            val language = normalizeSubtitleLanguage(subtitle.languageCode) ?: subtitle.getIETF_tag()
            val rank = subtitleLanguageRank(language, langCode)
                .takeIf { it > 0 } ?: return@mapNotNull null
            subtitle to (rank * 2 + if (subtitle.origin == SubtitleOrigin.DOWNLOADED_FILE) 1 else 0)
        }.maxByOrNull { it.second }?.first
    }

    private fun scheduleSubtitleSelection() {
        val owner = view ?: return
        if (subtitleReevaluationPending) return
        subtitleReevaluationPending = true
        owner.post {
            subtitleReevaluationPending = false
            if (view !== owner || currentSelectedLink == null) return@post
            val ctx = context ?: return@post
            val tracks = player.getVideoTracks()
            val allTextIds = tracks.allTextTracks.mapTo(mutableSetOf()) { it.id }
            val candidates = viewModel.state.subtitles.filter {
                it.origin != SubtitleOrigin.EMBEDDED_IN_VIDEO || it.getId() in allTextIds
            }
            val chosen = manuallySelectedSubtitle?.takeIf { it in candidates }
                ?: getAutoSelectSubtitle(candidates, subtitleLanguageForAudio(tracks.currentAudioTrack?.language))
            if (chosen == currentSelectedSubtitles && player.getCurrentPreferredSubtitle()?.let { it != chosen } != true) {
                return@post
            }
            val native = playerView?.player
            val shouldPlay = native?.playWhenReady ?: player.getIsPlaying()
            if (setSubtitles(chosen, false)) {
                player.saveData()
                player.reloadPlayer(ctx)
                player.handleEvent(if (shouldPlay) CSPlayerEvent.Play else CSPlayerEvent.Pause)
            }
        }
    }

    private fun getHeaderName(): String? {
        return when (val meta = currentMeta) {
            is ResultEpisode -> meta.headerName
            is ExtractorUri -> meta.headerName
            else -> null
        }
    }

    private fun getPlayerVideoTitle(): String {
        var headerName: String? = null
        var subName: String? = null
        var episode: Int? = null
        var season: Int? = null
        var tvType: TvType? = null

        when (val meta = currentMeta) {
            is ResultEpisode -> {
                headerName = meta.headerName
                subName = meta.name
                episode = meta.episode
                season = meta.season
                tvType = meta.tvType
            }

            is ExtractorUri -> {
                headerName = meta.headerName
                subName = meta.name
                episode = meta.episode
                season = meta.season
                tvType = meta.tvType
            }
        }
        context?.let { ctx ->
            //Generate video title
            val playerVideoTitle = if (headerName != null) {
                (headerName + if (tvType.isEpisodeBased() && episode != null) if (season == null) " - ${
                    ctx.getString(
                        R.string.episode
                    )
                } $episode"
                else " \"${ctx.getString(R.string.season_short)}${season}:${
                    ctx.getString(
                        R.string.episode_short
                    )
                }${episode}\""
                else "") + if (subName.isNullOrBlank() || subName == headerName) "" else " - $subName"
            } else {
                ""
            }
            return playerVideoTitle
        }
        return ""
    }

    fun setTitle() {
        var playerVideoTitle = getPlayerVideoTitle()

        //Hide title, if set in setting
        if (limitTitle < 0) {
            playerBinding?.playerVideoTitle?.visibility = View.GONE
        } else {
            //Truncate video title if it exceeds limit
            val differenceInLength = playerVideoTitle.length - limitTitle
            val margin = 3 //If the difference is smaller than or equal to this value, ignore it
            if (limitTitle > 0 && differenceInLength > margin) {
                playerVideoTitle = playerVideoTitle.substring(0, limitTitle - 1) + "..."
            }
        }
        val isFiller: Boolean? = (currentMeta as? ResultEpisode)?.isFiller

        playerBinding?.playerEpisodeFillerHolder?.isVisible = isFiller ?: false
        playerBinding?.playerVideoTitle?.text = playerVideoTitle
        playerBinding?.offlinePin?.isVisible = viewModel.generator is DownloadFileGenerator
    }

    fun setPlayerDimen(widthHeight: Pair<Int, Int>?) {
        val resolution = widthHeight?.let { "${it.first}x${it.second}" }
        val name = currentSelectedLink?.first?.name ?: currentSelectedLink?.second?.name
        val title = getHeaderName()

        val result = listOfNotNull(
            title?.takeIf { showTitle && it.isNotBlank() },
            name?.takeIf { showName && it.isNotBlank() },
            resolution?.takeIf { showResolution && it.isNotBlank() },
        ).joinToString(" - ")

        playerBinding?.playerVideoTitleRez?.apply {
            text = result
            isVisible = result.isNotBlank()
        }
    }


    private fun videoCodecName(mime: String?): String? {
        val m = mime?.lowercase() ?: return null
        return when {
            m.contains("avc") || m.contains("h264") -> "AVC"
            m.contains("hevc") || m.contains("h265") -> "HEVC"
            m.contains("av1") -> "AV1"
            m.contains("vp9") -> "VP9"
            m.contains("vp8") -> "VP8"
            "/" in m -> m.substringAfter("/").uppercase()
            else -> m.uppercase()
        }
    }

    private fun audioCodecName(mime: String?): String {
        val m = mime?.lowercase()?.trim().orEmpty()
        if (m.isBlank()) return ""
        return when {
            m.contains("eac3-joc") -> "Dolby Atmos"
            m.contains("truehd") -> "TrueHD"
            m.contains("eac3") -> "E-AC3"
            m.contains("ac-3") || m.contains("ac3") -> "AC3"
            m.contains("aac") || m.contains("mp4a") -> "AAC"
            m.contains("opus") -> "Opus"
            m.contains("vorbis") -> "Vorbis"
            m.contains("mp3") -> "MP3"
            m.contains("flac") -> "FLAC"
            m.contains("dts") -> "DTS"
            m.contains("pcm") -> "PCM"
            m.contains("alac") -> "ALAC"
            m.contains("amr") -> "AMR"
            m.contains("/") -> m.substringAfter("/").uppercase().takeIf { it.isNotBlank() } ?: ""
            else -> ""
        }
    }

    private fun updatePlayerInfo() {
        val tracks = player.getVideoTracks()

        val videoTrack = tracks.currentVideoTrack
        val audioTrack = tracks.currentAudioTrack

        val ctx = context ?: return
        val prefs = PreferenceManager.getDefaultSharedPreferences(ctx)
        showMediaInfo = prefs.getBoolean(ctx.getString(R.string.show_media_info_key), false)

        val videoCodec = videoCodecName(videoTrack?.sampleMimeType)
        val audioCodec = audioCodecName(audioTrack?.sampleMimeType)
        val languageName = fromTagToLanguageName(audioTrack?.language)
        val label = audioTrack?.label

        val channelCount = audioTrack?.channelCount

        val channels = when {
            // May be below 1 or null when unknown
            channelCount == null || channelCount <= 0 -> ""
            channelCount == 1 -> "Mono"
            channelCount == 2 -> "Stereo"
            channelCount == 6 -> "5.1"
            channelCount == 8 -> "7.1"
            else -> "${channelCount}ch"
        }

        val language = languageName?.takeIf { it.isNotBlank() }?.let { lang ->
            label?.takeIf { it.isNotBlank() && !it.equals(lang, true) }
                ?.let { lang }
                ?: lang
        } ?: label?.takeIf { it.isNotBlank() }

        val stats = arrayOf(
            videoCodec,
            language,
            channels,
            audioCodec
        ).filter { !it.isNullOrBlank() }.joinToString(" • ")

        playerBinding?.playerVideoInfo?.apply {
            text = stats
            isVisible = showMediaInfo && stats.isNotBlank()
        }
    }

    override fun playerDimensionsLoaded(width: Int, height: Int) {
        super.playerDimensionsLoaded(width, height)
        setPlayerDimen(width to height)
    }

    private fun unwrapBundle(savedInstanceState: Bundle?) {
        Log.i(TAG, "unwrapBundle = $savedInstanceState")
        savedInstanceState?.let { bundle ->
            sync.addSyncs(bundle.getSafeSerializable<HashMap<String, String>>("syncData"))
        }
    }

    /**
     * This is used instead of layout-television to follow the
     * settings and some TV devices are not classified as TV
     * for some reason.
     */
    override fun pickLayout(): Int =
        if (isLayout(TV or EMULATOR)) R.layout.fragment_player_tv else R.layout.fragment_player

    var skipAnimator: ValueAnimator? = null
    var skipIndex = 0
    private var autoSkipJob: Job? = null

    /**
     * Timestamp the user declined by interacting with the player during its
     * countdown. Never auto-skip it again.
     */
    private var declinedTimestamp: VideoSkipStamp? = null

    private fun isAutoSkipEnabled(timestamp: VideoSkipStamp): Boolean {
        val ctx = context ?: return false
        val playerSettings = AppSettings(ctx).player

        if (!playerSettings.autoSkipEnabled.get()) return false

        return !timestamp.skipToNextEpisode &&
            (timestamp.timestamp.type == SkipType.Opening || timestamp.timestamp.type == SkipType.Intro)
    }

    private fun getAutoSkipCountdownSeconds(): Int {
        val ctx = context ?: return DEFAULT_AUTO_SKIP_COUNTDOWN_SECONDS
        return AppSettings(ctx).player.autoSkipCountdown.get().coerceIn(1, 10)
    }

    private fun cancelAutoSkipCountdown() {
        autoSkipJob?.cancel()
        autoSkipJob = null
    }

    private var hideSkipButtonRunnable: Runnable? = null

    private fun scheduleHideSkipButton(delayMs: Long) {
        cancelHideSkipButton()
        val runnable = Runnable {
            displayTimeStamp(false)
        }
        hideSkipButtonRunnable = runnable
        playerBinding?.skipChapterButton?.postDelayed(runnable, delayMs)
    }

    private fun cancelHideSkipButton() {
        hideSkipButtonRunnable?.let {
            playerBinding?.skipChapterButton?.removeCallbacks(it)
        }
        hideSkipButtonRunnable = null
    }

    /** Instantly hides the skip button and clears all state related to it */
    private fun resetSkipButton() {
        cancelHideSkipButton()
        cancelAutoSkipCountdown()
        shownTimestamp = null
        declinedTimestamp = null
        skipIndex++
        timestampShowState = false
        // Remove the listeners first, as cancel() would invoke onEnd and move the focus
        skipAnimator?.removeAllListeners()
        skipAnimator?.cancel()
        skipAnimator = null
        playerBinding?.skipChapterButton?.isVisible = false
    }

    private fun startAutoSkipCountdown(timestamp: VideoSkipStamp, currentIndex: Int): Boolean {
        cancelAutoSkipCountdown()
        if (!isAutoSkipEnabled(timestamp)) return false
        if (timestamp == declinedTimestamp) return false
        if (currentPlayerStatus == CSPlayerLoading.IsPaused) return false
        declinedTimestamp = null

        val countdownSeconds = getAutoSkipCountdownSeconds()
        autoSkipJob = viewLifecycleOwner.lifecycleScope.launch {
            try {
                yield()
                for (secondsRemaining in countdownSeconds downTo 1) {
                    if (skipIndex != currentIndex) return@launch
                    if (currentPlayerStatus == CSPlayerLoading.IsPaused) {
                        cancelAutoSkipCountdown()
                        declinedTimestamp = shownTimestamp
                        scheduleHideSkipButton(4000L)
                        return@launch
                    }

                    playerBinding?.skipChapterButton?.setText(
                        txt(
                            R.string.skip_chapter_countdown_format,
                            timestamp.uiText,
                            secondsRemaining
                        )
                    )
                    delay(1000.milliseconds)
                }

                val position = player.getPosition()
                if (skipIndex == currentIndex && shownTimestamp == timestamp && isResumed &&
                    player.getIsPlaying() && position != null &&
                    position in timestamp.timestamp.startMs..<timestamp.timestamp.endMs) {
                    player.handleEvent(CSPlayerEvent.SkipCurrentChapter)
                }

                if (skipIndex == currentIndex) {
                    displayTimeStamp(false)
                }
            } finally {
                // Restore the plain label no matter how the countdown ended
                // (fired, cancelled or replaced by a new timestamp)
                if (skipIndex == currentIndex && timestampShowState) {
                    playerBinding?.skipChapterButton?.setText(timestamp.uiText)
                }
            }
        }
        return true
    }

    override fun onPlayerInteraction() {
        // The user wants manual control: stop the countdown and decline
        // the currently shown timestamp if the countdown was active
        if (autoSkipJob?.isActive == true) {
            declinedTimestamp = shownTimestamp
            cancelAutoSkipCountdown()
            scheduleHideSkipButton(4000L)
        }
    }

    private fun displayTimeStamp(show: Boolean) {
        if (timestampShowState == show) return
        skipIndex++
        timestampShowState = show
        playerBinding?.skipChapterButton?.apply {
            val showWidth = 170.toPx
            val noShowWidth = 10.toPx
            //if((show && width == showWidth) || (!show && width == noShowWidth)) {
            //    return
            //}
            val to = if (show) showWidth else noShowWidth
            val from = if (!show) showWidth else noShowWidth

            skipAnimator?.cancel()
            isVisible = true

            /** Focus instantly to make the focus color appear instantly */
            if (show && !isShowing) {
                // Automatically request focus if the menu is not opened
                playerBinding?.skipChapterButton?.requestFocus()
            }

            // just in case
            val lay = layoutParams
            lay.width = from
            layoutParams = lay
            skipAnimator = ValueAnimator.ofInt(
                from, to
            ).apply {
                addListener(onEnd = {
                    if (!show) {
                        playerBinding?.skipChapterButton?.isVisible = false
                        if (!isShowing && nextEpisodeCard?.hasFocus != true) {
                            // Automatically return focus to play pause
                            playerBinding?.playerPausePlay?.requestFocus()
                        }
                    }
                })
                addUpdateListener { valueAnimator ->
                    val value = valueAnimator.animatedValue as Int
                    val layoutParams: ViewGroup.LayoutParams = layoutParams
                    layoutParams.width = value
                    setLayoutParams(layoutParams)
                }
                duration = 500
                start()
            }
        }
    }

    override fun onTimestampSkipped(timestamp: VideoSkipStamp) {
        cancelHideSkipButton()
        cancelAutoSkipCountdown()
        displayTimeStamp(false)
        shownTimestamp = null
        declinedTimestamp = null
    }

    /** Timestamp currently shown on the skip button */
    private var shownTimestamp: VideoSkipStamp? = null

    override fun onTimestamp(timestamp: VideoSkipStamp?) {
        if (timestamp != null) {
            if (timestamp.skipToNextEpisode && isLitePlayback()) {
                resetSkipButton()
                return
            }
            // The player re-invokes the current timestamp on seeks and
            // buffering transitions, so ignore it while the skip button is
            // already showing it, otherwise the countdown restarts endlessly
            if (timestamp == shownTimestamp && timestampShowState) return

            cancelHideSkipButton()
            shownTimestamp = timestamp
            playerBinding?.skipChapterButton?.setText(timestamp.uiText)
            displayTimeStamp(true)
            val currentIndex = skipIndex

            val started = startAutoSkipCountdown(timestamp, currentIndex)
            if (!started) {
                scheduleHideSkipButton(6000L)
            }
        } else {
            cancelHideSkipButton()
            shownTimestamp = null
            declinedTimestamp = null
            cancelAutoSkipCountdown()
            displayTimeStamp(false)
        }
    }

    override fun isThereEpisodes(): Boolean {
        // Checks if there is a second episode of type ResultEpisode
        // => There exists more than 1 episode, and they are all ResultEpisode
        return viewModel.state.generatorState?.allMeta?.getOrNull(1) as? ResultEpisode != null
    }

    override fun showEpisodesOverlay() {
        onPlayerInteraction()
        try {
            playerBinding?.apply {
                playerEpisodeList.setRecycledViewPool(EpisodeAdapter.sharedPool)
                playerEpisodeList.adapter = EpisodeAdapter(
                    false,
                    { episodeClick ->
                        if (episodeClick.action == ACTION_CLICK_DEFAULT) {
                            isNextEpisode = false
                            releasePlayer()
                            playerEpisodeOverlay.isGone = true
                            episodeClick.position?.let { viewModel.loadThisEpisode(it) }
                        }
                    },
                    { downloadClickEvent ->
                        DownloadButtonSetup.handleDownloadClick(downloadClickEvent)
                    }
                )
                playerEpisodeList.setLinearListLayout(
                    isHorizontal = false,
                    nextUp = FOCUS_SELF,
                    nextDown = FOCUS_SELF,
                    nextRight = FOCUS_SELF,
                )
                val episodes = allMeta ?: emptyList()
                (playerEpisodeList.adapter as? EpisodeAdapter)?.submitList(episodes)

                // Scroll to current episode
                viewModel.state.generatorState?.index?.let { index ->
                    playerEpisodeList.scrollToPosition(index)
                    // Ensure focus on tv
                    if (isLayout(TV)) {
                        playerEpisodeList.post {
                            val viewHolder =
                                playerEpisodeList.findViewHolderForAdapterPosition(index)
                            viewHolder?.itemView?.requestFocus()
                            viewHolder?.itemView?.let { itemView ->
                                itemView.isFocusableInTouchMode = true
                                itemView.requestFocus()
                            }
                        }
                    }
                }

                // update overlay season title
                var lastTopIndex = -1
                playerEpisodeList.addOnScrollListener(object : RecyclerView.OnScrollListener() {
                    override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                        val layoutManager =
                            recyclerView.layoutManager as? LinearLayoutManager ?: return
                        val topIndex = layoutManager.findFirstCompletelyVisibleItemPosition()
                        if (topIndex != RecyclerView.NO_POSITION && topIndex != lastTopIndex) {
                            @Suppress("AssignedValueIsNeverRead")
                            lastTopIndex = topIndex
                            val topItem = episodes.getOrNull(topIndex)
                            topItem?.let {
                                playerEpisodeOverlayTitle.setText(
                                    ResultViewModel2.seasonToTxt(
                                        topItem.seasonData,
                                        topItem.seasonIndex
                                    )
                                )
                            }
                        }
                    }
                })
            }
        } catch (e: Exception) {
            logError(e)
        }
    }

    @MainThread
    fun releasePlayer() {
        player.release()
        resetSkipButton()
        lastRecordedPosition = 0L
        currentSelectedSubtitles = null
        currentSelectedLink = null
        isPlayerActive.set(false)
        binding?.overlayLoadingSkipButton?.isVisible = false
        binding?.playerLoadingOverlay?.isVisible = true
        viewModel.modifyState { setError(emptyList()) }
        uiReset()
    }

    fun exitPlayer() {
        playerHostView?.exitFullscreen()
        player.release()
        activity?.popCurrentPage()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("index", viewModel.episodeIndex)
        super.onSaveInstanceState(outState)
    }

    override fun onBindingCreated(binding: FragmentPlayerBinding, savedInstanceState: Bundle?) {
        viewModel = ViewModelProvider(this)[PlayerGeneratorViewModel::class.java]
        sync = ViewModelProvider(this)[SyncViewModel::class.java]

        val uuid = savedInstanceState?.getString("uuid") ?: arguments?.getString("uuid")
        val index = savedInstanceState?.getInt("index") ?: arguments?.getInt("index")
        val generator = generators[uuid]

        unwrapBundle(savedInstanceState)
        unwrapBundle(arguments)

        super.onBindingCreated(binding, savedInstanceState)

        // Avoid showing no links found
        if (generator == null || index == null) {
            exitPlayer()
            return
        }
        viewModel.attachGenerator(generator, index)

        context?.let { ctx ->
            val settingsManager = PreferenceManager.getDefaultSharedPreferences(ctx)
            showName = settingsManager.getBoolean(ctx.getString(R.string.show_name_key), true)
            showResolution =
                settingsManager.getBoolean(ctx.getString(R.string.show_resolution_key), true)
            showMediaInfo =
                settingsManager.getBoolean(ctx.getString(R.string.show_media_info_key), false)
            limitTitle = settingsManager.getInt(ctx.getString(R.string.prefer_title_limit_key), 0)
            updateForcedEncoding(ctx)
            viewModel.filterSubByLang =
                settingsManager.getBoolean(getString(R.string.filter_sub_lang_key), false)
            if (viewModel.filterSubByLang) {
                val langFromPrefMedia = settingsManager.getStringSet(
                    this.getString(R.string.provider_lang_key), mutableSetOf("en")
                )
                viewModel.langFilterList = langFromPrefMedia?.mapNotNull {
                    fromTagToEnglishLanguageName(it)?.lowercase() ?: return@mapNotNull null
                } ?: listOf()
            }

            // Set up TV clock visibility
            if (isLayout(TV)) {
                val showTvClock =
                    settingsManager.getBoolean(ctx.getString(R.string.tv_layout_clock_key), false)
                playerBinding?.playerVideoClock?.isVisible = showTvClock
            } else {
                playerBinding?.playerVideoClock?.isVisible = false
            }
        }

        unwrapBundle(savedInstanceState)
        unwrapBundle(arguments)

        sync.updateUserData()

        subtitleSelection = requireContext().subtitleSelectionPreference().get()

        val selectedLink = currentSelectedLink
        if (selectedLink == null) {
            viewModel.loadLinks()
        } else {
            // Recreated view, so we need to recreate the
            loadLink(selectedLink, true)
        }

        binding.overlayLoadingSkipButton.setOnClickListener {
            if (isLitePlayback()) startPlayer() else {
                // Legacy skip-loading behavior.
                viewModel.modifyState { copy(loading = Resource.Success(Unit)) }
            }
        }

        binding.playerLoadingGoBack.setOnClickListener {
            exitPlayer()
        }

        playerBinding?.downloadHeader?.setOnClickListener {
            it?.isVisible = false
        }

        playerBinding?.downloadHeaderToggle?.setOnClickListener {
            playerBinding?.downloadHeader?.let {
                it.isVisible = !it.isVisible
            }
        }

        observe(viewModel.currentStamps) { (stamps, instance) ->
            if (instance != viewModel.state.instance) return@observe // Outdated observe
            player.addTimeStamps(stamps)
        }

        observe(viewModel.currentSubtitles) { (subtitles, instance) ->
            if (instance != viewModel.state.instance) return@observe // Outdated observe
            player.setActiveSubtitles(subtitles)

            scheduleSubtitleSelection()
        }
        observe(viewModel.loadingLinks) { (loading, instance) ->
            if (instance != viewModel.state.instance) return@observe // Outdated observe

            if (isLitePlayback()) {
                prepareLitePlaybackInstance()
                // Other LiveData deliveries may already reflect a newer value of this same instance.
                val currentLoading = viewModel.state.loading
                if (currentLoading is Resource.Failure && loading is Resource.Failure) {
                    showToast(currentLoading.errorString, Toast.LENGTH_LONG)
                }
                maybeStartLitePlayback(currentLoading !is Resource.Loading)
                return@observe
            }
            when (loading) {
                is Resource.Loading -> {
                    releasePlayer()
                }

                is Resource.Success -> {
                    // provider returned false
                    //if (it.value != true) {
                    //    showToast(activity, R.string.unexpected_error, Toast.LENGTH_SHORT)
                    //}
                    startPlayer()
                }

                is Resource.Failure -> {
                    showToast(loading.errorString, Toast.LENGTH_LONG)
                    startPlayer()
                }
            }
        }

        observe(viewModel.currentLinks) { (_, instance) ->
            if (instance != viewModel.state.instance) return@observe // Outdated observe

            val sortedLinks = orderedPlaybackLinks()
            val usableLinks = sortedLinks.count { link -> link.shouldUseLink }

            val turnVisible = usableLinks > 0 && viewModel.generator?.canSkipLoading == true
            val wasGone = binding.overlayLoadingSkipButton.isGone

            binding.overlayLoadingSkipButton.apply {
                isVisible = turnVisible

                if (usableLinks == 0) {
                    setText(R.string.skip_loading)
                } else {
                    @SuppressLint("SetTextI18n")
                    text = "${context.getString(R.string.skip_loading)} (${usableLinks})"
                }
            }

            safe {
                if (isLitePlayback()) {
                    maybeStartLitePlayback(viewModel.state.loading !is Resource.Loading)
                } else if (!isPlayerActive.get() && viewModel.state.links.any { link ->
                        getLinkPriority(currentQualityProfile, link.first) >=
                                QualityDataHelper.AUTO_SKIP_PRIORITY
                    }
                ) {
                    startPlayer()
                }
            }

            if (turnVisible && wasGone && binding.overlayLoadingSkipButton.isShown) {
                binding.overlayLoadingSkipButton.requestFocus()
            }
        }
    }
}

@Suppress("DEPRECATION")
inline fun <reified T : Serializable> Bundle.getSafeSerializable(key: String): T? =
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) getSerializable(key) as? T else getSerializable(
        key,
        T::class.java
    )
