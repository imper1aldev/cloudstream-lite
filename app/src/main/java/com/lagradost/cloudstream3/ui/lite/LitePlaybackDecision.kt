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
    private var fallbackAt: Long? = null
    val hasFallback: Boolean get() = fallbackAt != null
    private var firstFrameAt: Long? = null
    private var switchClosed = false

    fun startDeadline(nowMs: Long, hasFallback: Boolean, preparingLatSince: Long? = null): Long? {
        if (!hasFallback) return null
        val first = fallbackAt ?: nowMs.also { fallbackAt = it }
        val normalDeadline = first + 2_000
        return if (preparingLatSince != null && preparingLatSince < normalDeadline) first + 5_000
        else normalDeadline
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
