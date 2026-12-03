package com.lagradost.cloudstream3.ui.lite

import android.view.LayoutInflater
import android.view.View
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.view.isVisible
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.databinding.NexoNextEpisodeBinding
import com.lagradost.cloudstream3.ui.result.ResultEpisode
import com.lagradost.cloudstream3.utils.ImageLoader.loadImage
import kotlin.math.roundToInt

internal class NexoNextEpisodeCard(
    private val parent: ConstraintLayout,
    tv: Boolean,
    private val remoteEntry: View?,
    playNext: () -> Unit,
    keepWatching: () -> Unit,
) {
    private val ui = NexoNextEpisodeBinding.inflate(LayoutInflater.from(parent.context), parent, false)
    private var episodeId: Int? = null
    private var seconds: Int? = null
    private var previousFocus: View? = null
    private var previousRight = View.NO_ID
    private var tookFocus = false
    val hasFocus: Boolean get() = ui.root.hasFocus()
    val isVisible: Boolean get() = ui.root.isVisible

    init {
        val density = parent.resources.displayMetrics.density
        fun dp(value: Int) = (value * density).roundToInt()
        parent.addView(ui.root, ConstraintLayout.LayoutParams(dp(if (tv) 300 else 232), ConstraintLayout.LayoutParams.WRAP_CONTENT).apply {
            topToTop = ConstraintLayout.LayoutParams.PARENT_ID
            endToEnd = ConstraintLayout.LayoutParams.PARENT_ID
            topMargin = dp(if (tv) 48 else 16)
            marginEnd = dp(if (tv) 48 else 12)
        })
        ui.nextEpisodePlay.setOnClickListener { playNext() }
        ui.nextEpisodeDismiss.setOnClickListener { keepWatching() }
    }

    fun show(episode: ResultEpisode, seriesPoster: String?, secondsRemaining: Int?, takeFocus: Boolean) {
        if (episodeId != episode.id) {
            episodeId = episode.id
            ui.nextEpisodeTitle.text = episode.name?.takeIf { it.isNotBlank() }
                ?: parent.context.getString(R.string.nexo_next_episode_number, episode.episode)
            val poster = episode.poster?.takeIf { it.isNotBlank() } ?: seriesPoster?.takeIf { it.isNotBlank() }
            ui.nextEpisodeImage.isVisible = poster != null
            if (poster != null) ui.nextEpisodeImage.loadImage(poster)
        }
        if (seconds != secondsRemaining) {
            seconds = secondsRemaining
            ui.nextEpisodeTimer.isVisible = secondsRemaining != null
            ui.nextEpisodeTimer.text = secondsRemaining?.let {
                parent.resources.getQuantityString(R.plurals.nexo_next_episode_seconds, it, it)
            }
        }
        if (!ui.root.isVisible) {
            previousFocus = parent.findFocus()
            remoteEntry?.let {
                previousRight = it.nextFocusRightId
                it.nextFocusRightId = ui.nextEpisodePlay.id
                ui.nextEpisodePlay.nextFocusDownId = it.id
            }
            ui.root.isVisible = true
        }
        if (takeFocus && !tookFocus && !hasFocus) ui.nextEpisodePlay.requestFocus()
        tookFocus = takeFocus
    }

    fun hide() {
        if (!ui.root.isVisible) return
        val restore = hasFocus
        ui.root.isVisible = false
        remoteEntry?.let { if (it.nextFocusRightId == ui.nextEpisodePlay.id) it.nextFocusRightId = previousRight }
        if (restore) (previousFocus?.takeIf { it.isShown } ?: remoteEntry?.takeIf { it.isShown })?.requestFocus()
        previousFocus = null
        tookFocus = false
    }
}
