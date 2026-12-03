package com.lagradost.cloudstream3.ui.lite

import com.lagradost.cloudstream3.utils.videoskip.SkipStamp
import com.lagradost.cloudstream3.utils.videoskip.SkipType
import kotlin.math.abs

internal data class NexoCredits(val startMs: Long, val endMs: Long)
private const val CREDIT_TOLERANCE_MS = 5_000L

internal fun nexoNextPreloadPosition(durationMs: Long, credits: NexoCredits?): Long? {
    if (durationMs <= 0) return null
    return if (credits != null) {
        maxOf(durationMs * 65 / 100, credits.startMs - 120_000)
    } else {
        maxOf(durationMs * 80 / 100, durationMs - 300_000)
    }
}

internal fun findNexoCredits(stamps: List<SkipStamp>, durationMs: Long): NexoCredits? {
    if (durationMs <= 0) return null
    val candidates = stamps.filter { stamp ->
        (stamp.type == SkipType.Credits || stamp.type == SkipType.Ending) &&
            stamp.reportedEnd && stamp.startMs in (durationMs * 65 / 100)..<durationMs &&
            stamp.startMs < stamp.endMs && abs(stamp.endMs - durationMs) <= CREDIT_TOLERANCE_MS &&
            stamp.reportedDurationMs?.let { abs(it - durationMs) <= CREDIT_TOLERANCE_MS } != false
    }.map { NexoCredits(it.startMs, minOf(it.endMs, durationMs)) }.distinct()
    val credits = candidates.singleOrNull() ?: return null
    val hasOtherEnding = stamps.any { stamp ->
        stamp.endMs > credits.startMs && stamp.type in setOf(SkipType.Preview, SkipType.MixedEnding)
    }
    return credits.takeUnless { hasOtherEnding }
}

internal suspend fun corroborateNexoCredits(
    stamps: List<SkipStamp>,
    durationMs: Long,
    getAlternateStamps: suspend () -> List<SkipStamp>?,
): List<SkipStamp> {
    val open = stamps.singleOrNull {
        it.type == SkipType.Credits || it.type == SkipType.Ending || it.type == SkipType.MixedEnding
    } ?: return stamps
    if (open.type != SkipType.Credits || open.reportedEnd || open.startMs !in (durationMs * 65 / 100)..<durationMs ||
        stamps.any { it.type == SkipType.Preview && it.endMs > open.startMs }) return stamps

    val alternate = findNexoCredits(getAlternateStamps().orEmpty(), durationMs) ?: return stamps
    if (abs(alternate.startMs - open.startMs) > CREDIT_TOLERANCE_MS) return stamps

    val verified = open.copy(endMs = alternate.endMs, reportedEnd = true)
    val updated = stamps.map { if (it === open) verified else it }
    return if (findNexoCredits(updated, durationMs) != null) updated else stamps
}

internal data class NexoNextEpisodePrompt(val secondsRemaining: Int?, val advance: Boolean = false)

internal class NexoNextEpisodeCountdown {
    private data class Sample(
        val credits: NexoCredits,
        val positionMs: Long,
        val timeMs: Long,
        val playing: Boolean,
        val counting: Boolean,
    )

    private var last: Sample? = null
    private var watchedMs = 0L
    private var remainingMs = 10_000L
    private var dismissed = false

    fun resetTiming() {
        last = null
        watchedMs = 0
        remainingMs = 10_000
    }

    fun dismiss() {
        dismissed = true
        resetTiming()
    }

    fun update(
        credits: NexoCredits?,
        positionMs: Long,
        timeMs: Long,
        playing: Boolean,
        automatic: Boolean,
    ): NexoNextEpisodePrompt? {
        if (dismissed) return null
        if (credits == null || positionMs !in credits.startMs..<credits.endMs) {
            resetTiming()
            return null
        }
        if (last?.credits != credits) resetTiming()
        val previous = last
        val progressed = playing && previous?.playing == true && positionMs > previous.positionMs
        if (progressed && previous != null) watchedMs += positionMs - previous.positionMs
        val show = watchedMs >= 5_000
        val counting = show && automatic
        if (!counting) remainingMs = 10_000
        if (counting && progressed && previous?.counting == true) {
            remainingMs -= (timeMs - previous.timeMs).coerceAtLeast(0)
        }
        last = Sample(credits, positionMs, timeMs, playing, counting)
        if (!show) return null
        if (!counting) return NexoNextEpisodePrompt(secondsRemaining = null)
        if (remainingMs <= 0) {
            dismiss()
            return NexoNextEpisodePrompt(secondsRemaining = null, advance = true)
        }
        return NexoNextEpisodePrompt(secondsRemaining = ((remainingMs + 999) / 1000).toInt())
    }
}
