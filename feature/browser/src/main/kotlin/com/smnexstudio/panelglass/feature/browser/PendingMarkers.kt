package com.smnexstudio.panelglass.feature.browser

import com.smnexstudio.panelglass.core.model.IntRect
import kotlin.math.roundToInt

/**
 * A bubble the pipeline found and is translating, shown as a "translating…" ring until its patch arrives. Placed like
 * a [ScreenPatch]: CSS pixels (page pixels / zoom), with the [anchor] that keeps it on its art when the layout moves.
 * [capture] is the viewport capture that found it: when that capture ends, its markers go.
 */
class PendingBubble(
    val capture: Int,
    val left: Float, val top: Float, val width: Float, val height: Float,
    val anchor: Anchor? = null,
) {
    val right: Float get() = left + width
    val bottom: Float get() = top + height
    fun at(left: Float, top: Float) = PendingBubble(capture, left, top, width, height, anchor)

    /** Page (content) pixels at [scale], the WebView's zoom. */
    fun rectAt(scale: Float) = IntRect(
        (left * scale).roundToInt(), (top * scale).roundToInt(), (right * scale).roundToInt(), (bottom * scale).roundToInt(),
    )

    /** How much of this bubble [patch] covers, 0..1. */
    fun coveredBy(patch: ScreenPatch): Float {
        val w = (minOf(right, patch.right) - maxOf(left, patch.left)).coerceAtLeast(0f)
        val h = (minOf(bottom, patch.bottom) - maxOf(top, patch.top)).coerceAtLeast(0f)
        val area = width * height
        return if (area <= 0f) 0f else w * h / area
    }

    companion object {
        /** A patch covering at least this much of a marker is that bubble's translation. */
        const val RESOLVE_COVERAGE = 0.5f
    }
}

/**
 * The markers [patch] resolves: those it covers for the most part ([PendingBubble.RESOLVE_COVERAGE]). A patch is
 * drawn over the bubble's text box, so the bubble it belongs to is covered almost whole; a neighbour it only grazes
 * keeps its marker.
 */
internal fun resolvedBy(pending: List<PendingBubble>, patch: ScreenPatch): List<PendingBubble> =
    pending.filter { it.coveredBy(patch) >= PendingBubble.RESOLVE_COVERAGE }
