package com.lagradost.cloudstream3.ui.lite

/** The state owner must atomically confirm the returned identity before starting. */
fun chooseLiteStart(
    candidates: List<LiteCandidate>,
    extractionComplete: Boolean,
    alreadySelected: Boolean,
    fallbackAllowed: Boolean = false,
    preparingLatId: String? = null,
): String? {
    if (alreadySelected) return null
    return rankLiteLinks(candidates.filter { !it.failed }).firstOrNull {
        extractionComplete || it.id != preparingLatId && (fallbackAllowed || it.info.audioCode == "LAT")
    }?.id
}

internal class LiteAudioTiming {
    private val usualWaitMs = 2_000L
    private val extendedWaitMs = 5_000L
    private var fallbackAt: Long? = null
    private var initialWaitMs = usualWaitMs
    val hasFallback: Boolean get() = fallbackAt != null
    private var firstFrameAt: Long? = null
    private var switchClosed = false

    fun startDeadline(
        nowMs: Long,
        hasFallback: Boolean,
        preparingLatSince: Long? = null,
        documentedLat: Boolean = false,
    ): Long? {
        if (!hasFallback) return null
        val first = fallbackAt ?: nowMs.also {
            fallbackAt = it
            initialWaitMs = if (documentedLat) extendedWaitMs else usualWaitMs
        }
        val deadline = first + initialWaitMs
        return if (preparingLatSince != null && preparingLatSince < deadline) first + extendedWaitMs
        else deadline
    }

    fun firstFrame(nowMs: Long) {
        if (firstFrameAt == null) firstFrameAt = nowMs
    }

    fun canSwitch(nowMs: Long): Boolean = !switchClosed &&
        firstFrameAt?.let { nowMs - it in 0 until 5_000 } == true

    fun closeSwitch() {
        switchClosed = true
    }
}

fun usesLitePlayback(supportedLayout: Boolean, apiName: String?): Boolean =
    supportedLayout && apiName == "NexoStream"
