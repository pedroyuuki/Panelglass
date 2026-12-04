package com.smnexstudio.panelglass.feature.browser

import com.smnexstudio.panelglass.core.model.Site
import com.smnexstudio.panelglass.core.model.WebUrl
import org.json.JSONObject
import org.json.JSONTokener

/** Which library site a page's reading position belongs to. */
internal object ProgressTarget {
    /**
     * The site to save progress to: only when the reader was opened from a card ([openedSiteId] set), [site] is that
     * card's site and [url] is still on its host (same rule as the reader's `siteFor`); otherwise null.
     */
    fun siteIdToSave(openedSiteId: Long?, site: Site?, url: String): Long? {
        if (openedSiteId == null || site == null || site.id != openedSiteId) return null
        val host = Site.hostOf(url)
        return openedSiteId.takeIf { host == site.host || host.endsWith("." + site.host) }
    }
}

/** What `__mt.readingSpot()` said: the image at the top of the screen, how far into it, and how far down the page. */
internal data class ParsedSpot(val anchorKey: String?, val anchorOffset: Float?, val fraction: Float?)

private const val MAX_KEY = 1024

/** The page's JSON-string reply (as `evaluateJavascript` hands it back: a JSON string holding JSON), or null. */
private fun unwrap(raw: String?): JSONObject? {
    if (raw == null) return null
    val text = runCatching { JSONTokener(raw).nextValue() as? String }.getOrNull() ?: return null
    return runCatching { JSONObject(text) }.getOrNull()
}

/** Null for anything that is not a well-formed spot; a key that does not survive a reload is dropped, not rejected. */
internal fun parseReadingSpot(raw: String?): ParsedSpot? {
    val o = unwrap(raw) ?: return null
    val f = o.optDouble("f", Double.NaN)
    if (f.isNaN() || f < 0.0 || f > 1.0) return null
    var key: String? = if (o.isNull("k")) null else o.optString("k").takeIf { it.isNotEmpty() }
    if (key != null && key.length > MAX_KEY) return null
    if (key != null && (key.startsWith("canvas#") || key.startsWith("blob:") || key.startsWith("data:"))) key = null
    val offset = if (key != null && !o.isNull("o")) o.optDouble("o", Double.NaN).takeIf { !it.isNaN() }?.toFloat() else null
    return ParsedSpot(key, offset, f.toFloat())
}

/** `__mt.findAnchor(key)`'s `y` in CSS px, or null when the image is not in the page yet. */
internal fun parseAnchorY(raw: String?): Float? {
    val o = unwrap(raw) ?: return null
    if (o.isNull("y")) return null
    return o.optDouble("y", Double.NaN).takeIf { !it.isNaN() }?.toFloat()
}

internal sealed interface RestoreStep {
    data class ScrollTo(val y: Float) : RestoreStep
    object Wait : RestoreStep
    object GiveUp : RestoreStep
}

/**
 * Decides, poll by poll, where to scroll to get back to the saved spot. Pure: the caller measures the page and passes
 * the time. All positions are in one unit (the caller uses view pixels); [anchorOffset] must be in that unit too.
 */
internal class RestorePlan(
    private val anchorKey: String?,
    private val anchorOffset: Float?,
    private val fraction: Float?,
    private val deadlineMs: Long = 10_000,
    val pollMs: Long = 300,
) {
    private var fractionScrolls = 0
    /** True once the scroll no longer needs correcting: the loop can stop after the [RestoreStep.ScrollTo] it just got. */
    var done = false
        private set

    fun next(anchorY: Float?, pageHeight: Float, viewportH: Float, elapsedMs: Long): RestoreStep {
        if (anchorY != null && anchorKey != null) {
            done = true
            return RestoreStep.ScrollTo(anchorY + (anchorOffset ?: 0f))
        }
        if (elapsedMs > deadlineMs) return RestoreStep.GiveUp
        if (fractionScrolls > 0) {
            // The fraction was applied; the image may still turn up and correct it, for two more polls.
            fractionScrolls++
            return if (anchorKey != null && fractionScrolls <= 3) RestoreStep.Wait else RestoreStep.GiveUp
        }
        if (fraction != null && pageHeight > viewportH * 2) {
            fractionScrolls = 1
            if (anchorKey == null) done = true
            return RestoreStep.ScrollTo(fraction * (pageHeight - viewportH))
        }
        return if (anchorKey == null && fraction == null) RestoreStep.GiveUp else RestoreStep.Wait
    }
}

/** Whether two addresses are the same page: https-normalised, a trailing '/' ignored. False when either is missing. */
internal fun sameAddress(a: String?, b: String?): Boolean {
    if (a == null || b == null) return false
    val x = (WebUrl.https(a) ?: a).trimEnd('/')
    return x == (WebUrl.https(b) ?: b).trimEnd('/')
}

/** What the first finished page of a reader opened from a card is for. */
internal enum class FirstPage {
    /** The saved spot is on this page: take the reader back to it. */
    RESTORE,
    /** There is a saved spot but the page is another one (a redirect: login, consent, canonical address): leave the saved spot alone. */
    KEEP,
    /** Nothing saved: the page is just a visit. */
    VISIT,
}

internal fun firstPageAction(hasProgress: Boolean, lastUrl: String?, url: String): FirstPage = when {
    !hasProgress -> FirstPage.VISIT
    sameAddress(lastUrl, url) -> FirstPage.RESTORE
    else -> FirstPage.KEEP
}

/**
 * The address to save a position under: the page the WebView shows now ([currentUrl]; a single-page app changes it
 * with no page load), else the last finished one.
 */
internal fun spotUrl(finishedUrl: String, currentUrl: String?): String = currentUrl?.takeIf { it.isNotBlank() } ?: finishedUrl

/**
 * Where a reader opened from a card with a saved spot stands on its way to restoring it. The safety timeout only
 * releases the held translate-on-open: the first page that finishes later is still restored.
 */
internal class RestoreGate {
    private var expected = false
    private var handled = false
    private var holdExpired = false

    /** The card has a saved spot, so a restore may still come (no effect once the first page was looked at). */
    fun expect() { if (!handled) expected = true }
    /** A restore is still to come: nothing is saved meanwhile. */
    val pending: Boolean get() = expected && !handled
    /** Translate-on-open waits for the restore. */
    val holdsAutoStart: Boolean get() = pending && !holdExpired
    /** The page never finished: stop holding the auto-start. True when the hold was released by this call. */
    fun expireHold(): Boolean {
        if (!pending || holdExpired) return false
        holdExpired = true
        return true
    }
    /** The first finished page: true once; later pages are not "first". */
    fun takeFirstPage(): Boolean {
        if (handled) return false
        handled = true
        return true
    }
}
