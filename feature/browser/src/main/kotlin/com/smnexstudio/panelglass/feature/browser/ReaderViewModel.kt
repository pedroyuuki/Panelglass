package com.smnexstudio.panelglass.feature.browser

import android.content.Context
import android.content.MutableContextWrapper
import android.view.ViewGroup
import android.graphics.Bitmap
import android.os.SystemClock
import android.webkit.WebView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smnexstudio.panelglass.core.data.prefs.SettingsRepository
import com.smnexstudio.panelglass.core.data.repo.HistoryRepository
import com.smnexstudio.panelglass.core.data.repo.SiteRepository
import com.smnexstudio.panelglass.core.engine.EngineRegistry
import com.smnexstudio.panelglass.core.engine.llm.GeminiEngine
import com.smnexstudio.panelglass.core.ui.message
import com.smnexstudio.panelglass.core.engine.local.LocalModelUse
import com.smnexstudio.panelglass.core.engine.mt.LanguagePackStore
import com.smnexstudio.panelglass.core.ui.languageName
import com.smnexstudio.panelglass.core.engine.mt.PageTranslator
import com.smnexstudio.panelglass.core.model.EngineException
import com.smnexstudio.panelglass.core.model.EngineFailure
import com.smnexstudio.panelglass.core.model.EngineId
import com.smnexstudio.panelglass.core.model.ImageSource
import com.smnexstudio.panelglass.core.model.IntRect
import com.smnexstudio.panelglass.core.model.Lang
import androidx.compose.ui.graphics.ImageBitmap
import com.smnexstudio.panelglass.core.pipeline.RegionOfInterest
import com.smnexstudio.panelglass.core.model.Settings
import com.smnexstudio.panelglass.core.model.ReadingSpot
import com.smnexstudio.panelglass.core.model.Site
import com.smnexstudio.panelglass.core.model.TranslateConfig
import com.smnexstudio.panelglass.core.model.WebUrl
import com.smnexstudio.panelglass.core.model.withEngine
import com.smnexstudio.panelglass.core.pipeline.TranslationPipeline
import com.smnexstudio.panelglass.core.ui.R as UiR
import com.smnexstudio.panelglass.core.ui.uiName
import com.smnexstudio.panelglass.feature.browser.block.BlockListRepository
import com.smnexstudio.panelglass.feature.browser.web.MangaWebViewClient
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import com.smnexstudio.panelglass.core.data.repo.GlossaryRepository
import com.smnexstudio.panelglass.core.model.GlossaryEntry
import kotlinx.coroutines.joinAll
import org.json.JSONObject
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import org.json.JSONTokener
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import javax.inject.Inject
import kotlin.coroutines.resume

/**
 * One viewport snapshot with the scroll state it was taken at, so its patches can be pinned to the page, plus the
 * page's own account of where its images are and which controls float over them (view pixels).
 */
class ViewportCapture(
    val bitmap: Bitmap, val scrollX: Int, val scrollY: Int, val scale: Float,
    val images: List<IntRect> = emptyList(), val overlays: List<IntRect> = emptyList(),
    /** What each of [images] is (its URL), in the same order; empty when the page could not say. */
    val imageKeys: List<String> = emptyList(),
    /** Where the page's images are now, and the scroll offset now; null when the page cannot say. */
    val layoutNow: (suspend () -> ImageLayout?)? = null,
    /** On-screen images that were still downloading when this was taken (painted partly or not at all). */
    val pending: Int = 0,
    /** How many on-screen images are still downloading now. */
    val pendingNow: (suspend () -> Int)? = null,
    /** A small picture of the viewport now (see [Thumb]). */
    val thumbNow: (suspend () -> Thumb?)? = null,
)

/**
 * The on-screen page images' rects in the viewport (view pixels at [scale]) with their keys, at a given scroll
 * offset (page pixels at [scale]).
 */
class ImageLayout(val images: List<IntRect>, val keys: List<String>, val scrollX: Int, val scrollY: Int, val scale: Float = 1f)

/**
 * Where a patch stands on the page image it was made from: that image's key and the patch's offset from the
 * image's top-left corner, in CSS pixels (zoom-independent).
 */
class Anchor(val key: String, val dx: Float, val dy: Float)

/**
 * The anchor for a patch at [left],[top] (view pixels at [scale]) whose centre lies on one of [images]; null on
 * none.
 */
internal fun anchorFor(
    left: Int, top: Int, width: Int, height: Int, images: List<IntRect>, keys: List<String>, scale: Float = 1f,
): Anchor? {
    val cx = left + width / 2; val cy = top + height / 2
    val i = images.indices.firstOrNull { images[it].contains(cx, cy) && keys.getOrNull(it).orEmpty().isNotEmpty() } ?: return null
    return Anchor(keys[i], (left - images[i].left) / scale, (top - images[i].top) / scale)
}

/**
 * Position (CSS pixels) of a patch anchored to an image, from where that image is [now]; null when it is not on
 * screen. The patch stays on its art whatever moved it: a reader re-centring its page in its own layer (bilibili,
 * 11 px), scroll anchoring when a lazy image above the viewport finished loading (a Japanese reader site: the art stayed put on
 * screen while the scroll offset jumped 94 px), or a zoom.
 */
internal fun anchoredPosition(anchor: Anchor, now: ImageLayout): Pair<Float, Float>? {
    val i = now.keys.indexOf(anchor.key).takeIf { it >= 0 } ?: return null
    val img = now.images[i]
    return Pair((now.scrollX + img.left) / now.scale + anchor.dx, (now.scrollY + img.top) / now.scale + anchor.dy)
}

/**
 * A rendered, decoded patch placed in CSS pixels (page pixels / zoom), so it stays glued to the art while the page
 * scrolls and while it is zoomed: [rectAt] is where it is drawn at a given zoom. A bitmap made at one zoom is only
 * scaled at another.
 */
class ScreenPatch(val image: ImageBitmap, val left: Float, val top: Float, val width: Float, val height: Float, val anchor: Anchor? = null) {
    val right: Float get() = left + width
    val bottom: Float get() = top + height
    fun at(left: Float, top: Float) = ScreenPatch(image, left, top, width, height, anchor)

    /** Page (content) pixels at [scale], the WebView's zoom. */
    fun rectAt(scale: Float) = IntRect(
        (left * scale).roundToInt(), (top * scale).roundToInt(), (right * scale).roundToInt(), (bottom * scale).roundToInt(),
    )

    fun overlapFraction(o: ScreenPatch): Float {
        val w = (minOf(right, o.right) - maxOf(left, o.left)).coerceAtLeast(0f)
        val h = (minOf(bottom, o.bottom) - maxOf(top, o.top)).coerceAtLeast(0f)
        val area = width * height
        return if (area <= 0f) 0f else w * h / area
    }

    /** The same bubble seen from two viewports: mostly overlapping *and* about the same size. A big crop (a sound effect's) that merely covers a small neighbour is not its duplicate. */
    fun duplicates(o: ScreenPatch, minOverlap: Float): Boolean {
        if (overlapFraction(o) < minOverlap) return false
        val a = width * height; val b = o.width * o.height
        return maxOf(a, b) <= minOf(a, b) * DUPLICATE_SIZE_RATIO
    }

    private companion object { const val DUPLICATE_SIZE_RATIO = 2.5f }
}

/**
 * Continuous screen translation (Start in the reader): the viewport is captured whenever the page settles after a
 * scroll, run through the pipeline, and the patches are kept in page coordinates so they scroll with the content.
 * Nothing is fetched: this works on any reader, whatever it does with its images.
 */
data class ScreenSession(
    val active: Boolean = false,
    val working: Boolean = false,
    val patches: List<ScreenPatch> = emptyList(),
    val regions: Int = 0,
    val error: String? = null,
    /** The typed failure behind [error], when an engine produced it: the bottom bar offers its fix (add key, switch). */
    val failure: EngineFailure? = null,
    /** The progress of a whole-page scan; null when no scan is running. */
    val scan: ScanProgress? = null,
    /** Bubbles being translated now: a ring marks each until its patch arrives or its capture ends. */
    val pending: List<PendingBubble> = emptyList(),
    /** True while the viewport is being captured: the markers are hidden, so OCR never reads them. */
    val capturing: Boolean = false,
)

data class ReaderUiState(
    val url: String = "",
    val title: String = "",
    val blockedCount: Int = 0,
    val adBlockEnabled: Boolean = true,
    val stripDismissed: Boolean = false,
    val site: Site? = null,
    val config: TranslateConfig? = null,
    val canGoBack: Boolean = false,
    /** Page-load progress, 0..100, from the WebView; 100 when nothing is loading. */
    val progress: Int = 100,
)

@HiltViewModel
class ReaderViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val pipeline: TranslationPipeline,
    private val sites: SiteRepository,
    private val settingsRepo: SettingsRepository,
    private val blockLists: BlockListRepository,
    private val history: HistoryRepository,
    private val registry: EngineRegistry,
    private val pageTranslator: PageTranslator,
    private val packs: LanguagePackStore,
    val warmup: ReaderWarmup,
    private val glossary: GlossaryRepository,
    private val localModelUse: LocalModelUse,
) : ViewModel(), MangaWebViewClient.Listener {

    private val _ui = MutableStateFlow(ReaderUiState())
    val ui: StateFlow<ReaderUiState> = _ui

    // ---- the series' names, pronouns and notes (⋮ › Glossary & pronouns) ------------------------------------

    private val series = SeriesMemory(
        glossary, viewModelScope,
        seriesKey = _ui.map { it.config?.seriesKey.orEmpty() },
        keyNow = { _ui.value.config?.seriesKey.orEmpty() },
    )
    val seriesTerms: StateFlow<List<GlossaryEntry>> get() = series.terms
    val seriesNotes: StateFlow<String> get() = series.notes

    fun saveTerm(entry: GlossaryEntry) = series.saveTerm(entry)
    fun deleteTerm(entry: GlossaryEntry) = series.deleteTerm(entry)
    fun saveSeriesNotes(text: String) = series.saveNotes(text)

    /** The sheet closed: a running screen session translates the viewport again with what was edited. */
    fun seriesSheetClosed() {
        val writes = series.takeWrites()
        if (writes.isEmpty()) return
        if (_screen.value.active) viewModelScope.launch {
            writes.joinAll()
            clearScreenPatches(); translateViewport()
        }
    }

    private var web: WebView? = null

    /** "Translate page" in the menu: the page's own text, in place (ML Kit). */
    val pageText = PageTextTranslation(
        viewModelScope, pageTranslator,
        eval = { js -> evalInPage(js) },
        onTextChanged = { if (_screen.value.active) { clearScreenPatches(); translateViewport() } },
        saveTarget = { settingsRepo.setPageTranslateTarget(it) },
        fetchPacks = { packs.downloadNow(it) },
    )

    /** Runs [js] in the page; its JSON result, or null without a page or when the reply is over [MAX_BRIDGE_REPLY]. */
    private suspend fun evalInPage(js: String): String? = withContext(Dispatchers.Main) {
        val wv = web ?: return@withContext null
        suspendCancellableCoroutine<String?> { cont ->
            try { wv.evaluateJavascript(js) { v -> if (cont.isActive) cont.resume(v) } }
            catch (e: Exception) { if (cont.isActive) cont.resume(null) }
        }?.takeIf { it.length <= MAX_BRIDGE_REPLY }
    }

    val settings: StateFlow<Settings> = settingsRepo.settings.stateIn(viewModelScope, SharingStarted.Eagerly, Settings())

    // ---- whole-page scan: measuring and moving the page ---------------------------------------

    /** How tall the page is now, in view pixels at the current zoom; null when the page cannot say. */
    @Suppress("DEPRECATION")
    suspend fun measurePage(): PageMetrics? {
        val wv = web ?: return null
        val raw = evalInPage("(function(){var d=document,b=d.body;return JSON.stringify({h:Math.max(d.documentElement.scrollHeight,b?b.scrollHeight:0)})})()") ?: return null
        val text = runCatching { JSONTokener(raw).nextValue() as? String }.getOrNull() ?: return null
        val h = runCatching { JSONObject(text).getDouble("h") }.getOrNull() ?: return null
        return withContext(Dispatchers.Main) { PageMetrics((h * wv.scale).toInt(), wv.height, wv.scrollY) }
    }

    /** Scrolls the page to [y] (page pixels at the current zoom). */
    private suspend fun scrollPageTo(y: Int) = withContext(Dispatchers.Main) { web?.let { it.scrollTo(it.scrollX, y) } }

    /** Where the page is scrolled to now. */
    private suspend fun currentScrollY(): Int = withContext(Dispatchers.Main) { web?.scrollY ?: 0 }

    private val _screen = MutableStateFlow(ScreenSession())
    val screen: StateFlow<ScreenSession> = _screen
    /** Current WebView scroll offset, fed from the view; the overlay subtracts it to place page-space patches. */
    private val _scroll = MutableStateFlow(Pair(0, 0))
    val scroll: StateFlow<Pair<Int, Int>> = _scroll
    /** The WebView's current zoom (`WebView.scale`); the overlay multiplies the patches' CSS pixels by it. */
    private val _zoom = MutableStateFlow(1f)
    val zoom: StateFlow<Float> = _zoom

    private var capture: (suspend () -> ViewportCapture?)? = null
    private var screenJob: Job? = null
    private var settleJob: Job? = null
    private var lastCaptureScroll: Pair<Int, Int>? = null
    private var lastViewport = Pair(0, 0)

    // ---- whole-page scan ---------------------------------------------------------------------
    /** The scan's own coroutine: one capture at a time, from the top of the page to the bottom. */
    private var scanJob: Job? = null
    /** True while the scan is moving the page: the scroll it makes must not start captures of its own. */
    @Volatile private var scanning = false
    /** True while the page is held (its patches are kept whole, under a memory budget instead of a screen count). */
    private var holdPage = false
    /** The page the scan is on; a page change drops the scan and its patches. */
    private var scanPageKey: String? = null
    /**
     * One scan's own state: where it started and whether it scrolls back there when it ends. Each scan has its own,
     * so cancelling a new scan cannot change what one still finishing does.
     */
    private class ScanRun {
        @Volatile var startY = 0
        /** On a normal end and on Cancel scan; not when a touch took over. */
        @Volatile var restore = true
    }
    /** The run [scanJob] belongs to. */
    private var scanRun: ScanRun? = null
    /**
     * Blocks the last capture could not read because its edge cut them, in page pixels at [deferredScale]: they are
     * what a small scroll reveals.
     */
    private var deferred: List<IntRect> = emptyList()
    private var deferredScale = 1f

    /** Start: translate what is on screen now, then keep doing so as the reader scrolls. */
    fun startScreen(capture: suspend () -> ViewportCapture?) {
        this.capture = capture
        _screen.value = ScreenSession(active = true)
        lastCaptureScroll = null
        translateViewport()
    }

    fun stopScreen() {
        cancelScan(restore = false)
        holdPage = false
        loadedJob?.cancel(); loadedJob = null
        gestureJob?.cancel(); gestureJob = null
        settleJob?.cancel(); settleJob = null
        screenJob?.cancel(); screenJob = null
        capturePending = false
        capture = null
        _screen.value = ScreenSession()
    }

    /**
     * From the WebView: every scroll step, with its zoom. Patches move with the page and scale with a zoom (they are
     * kept in CSS pixels); a settled new viewport is translated.
     */
    fun onScroll(x: Int, y: Int, scale: Float) {
        _scroll.value = Pair(x, y)
        val zoomed = abs(scale - _zoom.value) > ZOOM_EPSILON
        _zoom.value = scale
        // Reading progress is tracked whether or not the screen is being translated.
        scheduleProgressSave()
        if (!_screen.value.active) return
        // A scan scrolls the page itself: its captures would collide with the ones the scroll would start.
        if (scanning) return
        // A zoom keeps every patch on its art. Once it settles the viewport is captured again: the bubbles already
        // patched are skipped, so only what zooming out brought into view (or made readable) is read.
        if (zoomed) lastCaptureScroll = null
        settleJob?.cancel()
        settleJob = viewModelScope.launch {
            delay(SETTLE_MS)
            // A scroll the user did not make (scroll anchoring as images above load) leaves the art where it was on
            // screen: the patches follow their images, not the offset.
            reanchor()
            val last = lastCaptureScroll
            val (vw, vh) = lastViewport
            val moved = last == null || abs(y - last.second) >= vh * MIN_MOVE || abs(x - last.first) >= vw * MIN_MOVE
            // A block the last capture had to skip (cut by the edge) is worth a capture on its own once it is whole on screen.
            val k = scale / deferredScale
            val revealed = deferred.any {
                it.top * k >= y + EDGE_MARGIN && it.bottom * k <= y + vh - EDGE_MARGIN && it.left * k >= x && it.right * k <= x + vw
            }
            when (ScrollCapture.action(moved || revealed, busy = screenJob?.isActive == true)) {
                ScrollCapture.Action.NOW -> translateViewport()
                ScrollCapture.Action.AFTER_CURRENT -> capturePending = true
                ScrollCapture.Action.NONE -> Unit
            }
        }
    }

    /** From the WebViewClient: the zoom changed (a pinch need not scroll, and scroll steps can lag the scale). */
    override fun onScaleChanged(scale: Float) = onScroll(_scroll.value.first, _scroll.value.second, scale)

    private fun translateViewport() {
        val cfg = _ui.value.config ?: return
        val cap = capture ?: return
        screenJob?.cancel()
        // This capture covers the viewport as it is now: a scroll that asked for one while the last was running is served.
        capturePending = false
        screenJob = viewModelScope.launch {
            translateViewportOnce(followUps = true)
            if (capturePending) { capturePending = false; viewModelScope.launch { translateViewport() } }
        }
    }

    /** A settled scroll wanted a capture while one was running ([ScrollCapture.Action.AFTER_CURRENT]). */
    private var capturePending = false

    /**
     * What one viewport translation did: whether it captured at all, the failure it hit, and the follow-up the
     * caller may want (images that were still downloading).
     */
    private class StepOutcome(
        val captured: Boolean,
        val failure: EngineFailure? = null,
        val pending: Int = 0,
        val pendingNow: (suspend () -> Int)? = null,
    )

    /**
     * One viewport: capture it, run the pipeline, add the patches. [followUps] starts the two follow-up captures
     * (a page that was still loading, a canvas page with no text); a whole-page scan owns its own capturing and
     * does not want them.
     */
    private suspend fun translateViewportOnce(followUps: Boolean): StepOutcome {
        val cfg = _ui.value.config ?: return StepOutcome(false)
        val cap = capture ?: return StepOutcome(false)
        val id = ++captureSeq
        try {
            return translateViewportOnce(cfg, cap, id, followUps)
        } finally {
            // Success, failure, Stop or a newer capture: this capture's markers go (a patch-less bubble's included).
            _screen.update { s -> if (s.pending.none { it.capture == id }) s else s.copy(pending = s.pending.filterNot { it.capture == id }) }
        }
    }

    /** Numbers the captures, so one capture's ending drops only its own markers. */
    private var captureSeq = 0

    private suspend fun translateViewportOnce(cfg: TranslateConfig, cap: suspend () -> ViewportCapture?, id: Int, followUps: Boolean): StepOutcome {
        val c = withMarkersHidden { cap() }
        if (c == null) {
            _screen.update { it.copy(working = false, error = context.getString(UiR.string.reader_capture_failed)) }
            return StepOutcome(false)
        }
        lastCaptureScroll = Pair(c.scrollX, c.scrollY)
        lastViewport = Pair(c.bitmap.width, c.bitmap.height)
        lastThumb = Thumb.of(c.bitmap); thumbNow = c.thumbNow
        // The zoom the pixels were taken at is the live one (a page that never scrolled has sent no onScroll yet).
        _zoom.value = c.scale
        _screen.update { it.copy(working = true, error = null, failure = null) }
        val w = c.bitmap.width; val h = c.bitmap.height
        // Bubbles an earlier capture already patched (at any zoom) are not read or translated again (the slow
        // part of a scroll).
        val done = _screen.value.patches.map { it.rectAt(c.scale).offset(-c.scrollX, -c.scrollY) }
        val disc = StatusDiscSpec.rectIn(w, context.resources.displayMetrics.density)
        val roi = RegionOfInterest(include = c.images, exclude = c.overlays + disc, done = done)
        val bypass = bypassCacheOnce; bypassCacheOnce = false
        var failure: EngineFailure? = null
        try {
            val onRegions: (List<IntRect>) -> Unit = { rects ->
                val found = rects.map { r ->
                    PendingBubble(
                        id, left = (c.scrollX + r.left) / c.scale, top = (c.scrollY + r.top) / c.scale,
                        width = r.width / c.scale, height = r.height / c.scale,
                        anchor = anchorFor(r.left, r.top, r.width, r.height, c.images, c.imageKeys, c.scale),
                    )
                }
                _screen.update { s -> if (s.active) s.copy(pending = s.pending + found) else s }
            }
            val result = pipeline.translate(ImageSource.Native(c.bitmap), cfg, imageId = "screen", roi = roi, bypassCache = bypass, onRegions = onRegions) { patch ->
                // onPatch runs on the pipeline's worker: decode here, never in composition.
                val img = decodePatch(patch) ?: return@translate
                val vx = (patch.xPct / 100f * w).toInt(); val vy = (patch.yPct / 100f * h).toInt()
                val pw = (patch.wPct / 100f * w).toInt().coerceAtLeast(1); val ph = (patch.hPct / 100f * h).toInt().coerceAtLeast(1)
                val sp = ScreenPatch(
                    img, left = (c.scrollX + vx) / c.scale, top = (c.scrollY + vy) / c.scale,
                    width = pw / c.scale, height = ph / c.scale,
                    anchor = anchorFor(vx, vy, pw, ph, c.images, c.imageKeys, c.scale),
                )
                _screen.update { s ->
                    // Overlapping viewports see the same bubble twice: a patch mostly covered by an existing one
                    // is a duplicate; conversely a fragment (a bubble cut by the last viewport edge) mostly
                    // covered by the new, fuller patch gives way to it.
                    val dup = s.patches.any { sp.duplicates(it, DUPLICATE_OVERLAP) }
                    android.util.Log.d("ScreenSession", "patch ${sp.left},${sp.top} ${sp.width}x${sp.height} scroll=${c.scrollX},${c.scrollY} dup=$dup")
                    // The bubble is translated either way: its marker goes.
                    val resolved = resolvedBy(s.pending, sp)
                    val pending = if (resolved.isEmpty()) s.pending else s.pending - resolved.toSet()
                    if (dup) s.copy(pending = pending)
                    else s.copy(patches = keepPatches(s.patches.filter { !it.duplicates(sp, DUPLICATE_OVERLAP) } + sp, c.scrollY, h, c.scale), pending = pending)
                }
            }
            layoutNow = c.layoutNow ?: layoutNow
            reanchor()
            result.fold(
                onSuccess = { page ->
                    deferred = page.deferred.map { IntRect(c.scrollX + it.left, c.scrollY + it.top, c.scrollX + it.right, c.scrollY + it.bottom) }
                    deferredScale = c.scale
                    _screen.update { it.copy(working = false, regions = it.regions + page.regionCount) }
                    if (followUps) {
                        if (c.pending > 0) recaptureWhenLoaded(c)
                        else if (page.regionCount == 0 && c.imageKeys.any { it.startsWith("canvas#") }) retryEmptyCanvas(c)
                    }
                },
                onFailure = { e ->
                    val f = (e as? EngineException)?.failure
                    failure = f
                    _screen.update { it.copy(working = false, error = screenError(f), failure = f) }
                },
            )
        } finally { c.bitmap.recycle() }
        return StepOutcome(captured = true, failure = failure, pending = c.pending, pendingNow = c.pendingNow)
    }

    /** Whether the overlay's last frame drew "translating" markers (it reports every frame it draws). */
    @Volatile private var markersDrawn = false

    /** From the overlay's draw pass: whether that frame drew markers. */
    fun onOverlayFrame(drewMarkers: Boolean) { markersDrawn = drewMarkers }

    /**
     * Runs [capture] with the markers hidden: the capture reads the screen's pixels (PixelCopy), and OCR must never
     * read a marker as text. When markers were on screen, it waits (bounded) for a frame drawn without them first.
     */
    private suspend fun <T> withMarkersHidden(capture: suspend () -> T): T {
        // A count, not a flag: a capture still finishing (cancelled) must not show the markers under a newer one.
        capturingDepth++
        _screen.update { it.copy(capturing = true) }
        try {
            if (markersDrawn) {
                val until = android.os.SystemClock.uptimeMillis() + MARKER_HIDE_WAIT_MS
                while (markersDrawn && android.os.SystemClock.uptimeMillis() < until) delay(MARKER_FRAME_MS)
                // That frame, recorded without them, still has to reach the window surface PixelCopy reads: two vsyncs.
                repeat(2) { awaitVsync() }
            }
            return capture()
        } finally {
            if (--capturingDepth == 0) _screen.update { it.copy(capturing = false) }
        }
    }

    /** Captures hiding the markers now (all on the main thread). */
    private var capturingDepth = 0

    /** The next display frame (bounded, in case no frame comes: the app is in the background). */
    private suspend fun awaitVsync() = withContext(Dispatchers.Main) {
        withTimeoutOrNull(MARKER_HIDE_WAIT_MS) {
            suspendCancellableCoroutine<Unit> { cont ->
                val cb = android.view.Choreographer.FrameCallback { if (cont.isActive) cont.resume(Unit) }
                android.view.Choreographer.getInstance().postFrameCallback(cb)
                cont.invokeOnCancellation { android.view.Choreographer.getInstance().removeFrameCallback(cb) }
            }
        }
    }

    // ---- whole-page scan ------------------------------------------------------------------------

    /**
     * Translates the whole page: the page is scrolled from the top to the bottom and every stop is translated
     * with the same machinery as the continuous mode. The patches stay while the user stays on the page.
     */
    fun startFullPage(capture: suspend () -> ViewportCapture?) {
        if (_ui.value.config == null) return
        if (scanRunning) return
        if (!_screen.value.active) {
            this.capture = capture
            _screen.value = ScreenSession(active = true)
            lastCaptureScroll = null
        }
        holdPage = true
        scanPageKey = PageScanPlan.pageKey(_ui.value.url)
        // The scan does its own capturing: the ones the screen would start on its own are dropped.
        settleJob?.cancel(); settleJob = null
        screenJob?.cancel(); screenJob = null
        loadedJob?.cancel(); loadedJob = null
        gestureJob?.cancel(); gestureJob = null
        // A scan cancelled a moment ago may still be scrolling back: it finishes first, so its restore cannot land
        // in the middle of this one.
        val previous = scanJob
        val run = ScanRun()
        scanRun = run
        scanJob = viewModelScope.launch {
            previous?.join()
            runScan(run)
        }
    }

    /** Whether a scan is running and has not been asked to stop. */
    private val scanRunning: Boolean get() = scanJob?.let { it.isActive && !it.isCancelled } == true

    /**
     * Stops a running scan. [restore] scrolls the page back to where the scan started (the Cancel button does;
     * a touch on the page does not, because the user took over).
     */
    fun cancelScan(restore: Boolean = true) {
        if (!scanRunning) return
        scanRun?.restore = restore
        scanJob?.cancel()
    }

    /** A touch on the page during a scan: the user took over, so the page is not scrolled back. */
    fun onUserTouch() {
        cancelScan(restore = false)
        // The reader took over: a restore under way (or still waiting for the page) must not move the page.
        if (restoreGate.pending || restoreJob?.isActive == true) { restoreCancelled = true; restoreJob?.cancel() }
    }

    /**
     * The scan itself: scroll, settle, translate, next. One capture at a time, from the top of the page to the
     * bottom, and back to where it started.
     */
    private suspend fun runScan(run: ScanRun) {
        scanning = true
        withContext(Dispatchers.Main) { web?.keepScreenOn = true }
        run.startY = withContext(Dispatchers.Main) { web?.scrollY ?: 0 }
        var gaps = 0
        try {
            val first = measurePage()
            if (first == null) {
                _screen.update { it.copy(error = context.getString(UiR.string.reader_capture_failed)) }
                return
            }
            // A page that does not scroll as a window: only what is on screen can be translated.
            if (PageScanPlan.maxScrollY(first.pageHeight, first.viewportHeight) == 0) {
                scanStep()
                _screen.update { it.copy(error = context.getString(UiR.string.reader_scan_no_scroll)) }
                return
            }
            var y = 0
            var step = 0
            var metrics: PageMetrics = first
            while (step < PageScanPlan.MAX_STEPS) {
                scrollPageTo(y)
                delay(SCAN_SETTLE_MS)
                // The first move away from the top did not happen: the page scrolls inside an element, not as a
                // window. The top, already translated, is all the scan can do (without this, every stop captured
                // the same screen again).
                if (step == 1 && !PageScanPlan.moved(y, currentScrollY())) {
                    _screen.update { it.copy(error = context.getString(UiR.string.reader_scan_no_scroll)) }
                    return
                }
                metrics = measurePage() ?: metrics
                _screen.update { it.copy(scan = ScanProgress(step + 1, PageScanPlan.steps(metrics.pageHeight, metrics.viewportHeight), gaps)) }
                val outcome = scanStep()
                val f = outcome.failure
                // These end the scan at once: the bottom bar already offers their fix.
                if (PageScanPlan.endsScan(f)) return
                // No capture at all: the app is not on screen (PixelCopy needs it).
                if (!outcome.captured) {
                    _screen.update { it.copy(error = context.getString(UiR.string.reader_scan_paused)) }
                    return
                }
                if (f != null) gaps++
                val max = PageScanPlan.maxScrollY(metrics.pageHeight, metrics.viewportHeight)
                if (y >= max) {
                    // The bottom of the page: a lazy page may still grow, so it is measured once more.
                    delay(SCAN_BOTTOM_WAIT_MS)
                    val again = measurePage()
                    val newMax = if (again == null) max else PageScanPlan.maxScrollY(again.pageHeight, again.viewportHeight)
                    if (!PageScanPlan.grew(y, newMax)) break
                    metrics = again ?: metrics
                    y = PageScanPlan.nextStop(y, newMax, metrics.viewportHeight)
                } else {
                    y = PageScanPlan.nextStop(y, max, metrics.viewportHeight)
                }
                step++
            }
            if (gaps > 0) {
                _screen.update { it.copy(error = context.getString(UiR.string.reader_scan_gaps, gaps)) }
            }
        } finally {
            scanning = false
            withContext(NonCancellable) {
                withContext(Dispatchers.Main) { web?.keepScreenOn = false }
                _screen.update { it.copy(scan = null, working = false) }
                // The page goes back to where the scan started: on a normal end, and on a cancel by the button.
                // A cancel by a touch keeps the place the user took over at (this run's restore is false then).
                if (run.restore) scrollPageTo(run.startY)
                if (chromeToggledDuringScan) {
                    chromeToggledDuringScan = false
                    if (_screen.value.active) {
                        // Patches are kept (a bubble already patched is skipped); only what moved is read again.
                        lastCaptureScroll = null
                        settleJob?.cancel()
                        settleJob = viewModelScope.launch { delay(RESIZE_SETTLE_MS); translateViewport() }
                    }
                }
            }
        }
    }

    /**
     * One stop of the scan: capture and translate what is on screen. A capture that did not come back (the app is
     * not on screen) and a transient failure are both tried again; the rest is left to the caller.
     */
    private suspend fun scanStep(): StepOutcome {
        var o = translateViewportOnce(followUps = false)
        var tries = 0
        while (!o.captured && tries < 2) { delay(1_000L); o = translateViewportOnce(false); tries++ }
        tries = 0
        while (PageScanPlan.isTransient(o.failure) && tries < 2) { delay(2_000L * (tries + 1)); o = translateViewportOnce(false); tries++ }
        if (o.captured && o.failure == null && o.pending > 0) {
            // Images were still downloading: wait for them (bounded), then capture the same place again (the
            // bubbles already patched are skipped).
            val until = now() + SCAN_LOAD_WAIT_MS
            while (now() < until && (o.pendingNow?.invoke() ?: 0) > 0) delay(500L)
            o = translateViewportOnce(false)
        }
        return o
    }

    /** The clock of the scan's waits; a seam for tests. */
    internal var now: () -> Long = System::currentTimeMillis

    private var loadedJob: Job? = null

    /**
     * A capture that went ahead while pages were still downloading (a slow image host) read only what was painted.
     * Once those pages finish, the same viewport is captured again; the bubbles already patched are skipped, so
     * only what appeared since is read. A scroll in the meantime starts its own capture and ends this wait.
     */
    private fun recaptureWhenLoaded(c: ViewportCapture) {
        val pendingNow = c.pendingNow ?: return
        loadedJob?.cancel()
        loadedJob = viewModelScope.launch {
            val deadline = System.currentTimeMillis() + LOAD_FOLLOW_UP_MS
            while (System.currentTimeMillis() < deadline) {
                delay(LOAD_POLL_MS)
                if (lastCaptureScroll != Pair(c.scrollX, c.scrollY) || !_screen.value.active) return@launch
                if (pendingNow() == 0) {
                    android.util.Log.d("ScreenSession", "pages finished loading: capturing again")
                    translateViewport(); return@launch
                }
            }
        }
    }

    private var lastThumb: Thumb? = null
    private var thumbNow: (suspend () -> Thumb?)? = null
    private var gestureJob: Job? = null

    /**
     * From the WebView: a touch gesture ended. A scroll is handled by [onScroll]; this catches the gesture that
     * changed the page without scrolling it — a paged reader turning its page (bilibili), whose old patches would
     * otherwise stay over the new page. The viewport is compared with the last capture outside the patches; if it
     * shows something else, the patches on screen are dropped and it is translated again.
     */
    fun onGestureEnd() {
        // A scan moves the page itself: a gesture of its own would be compared against the wrong viewport.
        if (scanning) return
        if (!_screen.value.active) return
        gestureJob?.cancel()
        gestureJob = viewModelScope.launch {
            delay(GESTURE_SETTLE_MS)
            val at = lastCaptureScroll ?: return@launch
            if (_scroll.value != at) return@launch
            val before = lastThumb ?: return@launch
            val now = thumbNow?.invoke() ?: return@launch
            val (vw, vh) = lastViewport
            val view = IntRect(at.first, at.second, at.first + vw, at.second + vh)
            val zoom = _zoom.value
            // "Translating" markers may be in the picture now: masked like the patches (with their ring and badge).
            val ring = MarkerSpec.outsetPx(context.resources.displayMetrics.density)
            val patched = _screen.value.patches.map { it.rectAt(zoom).offset(-at.first, -at.second) } +
                _screen.value.pending.map { it.rectAt(zoom).offset(-at.first, -at.second).inflate(ring) }
            if (contentChanged(before, now, patched) != true) return@launch
            android.util.Log.d("ScreenSession", "page changed without a scroll: translating it again")
            _screen.update { s -> s.copy(patches = s.patches.filterNot { it.rectAt(zoom).intersects(view) }, pending = emptyList()) }
            emptyRetriedAt = null
            translateViewport()
        }
    }

    /** From the WebView: its width changed (rotation). The page is laid out anew, so the patches are dropped and the new viewport translated once it settles. */
    fun onViewportResized() = dropPatchesAndCaptureAgain()

    /**
     * From the screen: the bars were shown or hidden (clean reading), so the WebView's height changed and the page was
     * laid out anew. A running session captures again once that has settled (see [ChromeToggle]).
     */
    fun onChromeToggled() {
        when (ChromeToggle.action(_screen.value.active, scanning)) {
            ChromeToggle.Action.NONE -> Unit
            ChromeToggle.Action.RECAPTURE -> dropPatchesAndCaptureAgain()
            // The scan relayouts itself at every stop and keeps its patches: one capture once it has ended.
            ChromeToggle.Action.AFTER_SCAN -> chromeToggledDuringScan = true
        }
    }

    @Volatile private var chromeToggledDuringScan = false

    private fun dropPatchesAndCaptureAgain() {
        if (!_screen.value.active) return
        cancelScan(restore = false)
        holdPage = false
        screenJob?.cancel(); loadedJob?.cancel(); gestureJob?.cancel()
        _screen.update { it.copy(patches = emptyList(), pending = emptyList(), working = false) }
        lastCaptureScroll = null; lastThumb = null; emptyRetriedAt = null
        settleJob?.cancel()
        settleJob = viewModelScope.launch { delay(RESIZE_SETTLE_MS); translateViewport() }
    }

    /** The scroll offset an empty canvas capture was already retried at: one retry per place. */
    private var emptyRetriedAt: Pair<Int, Int>? = null

    /**
     * A reader that draws its pages on a canvas (bilibili) shows a loading picture there until the page arrives,
     * and nothing in the DOM says when it has: a capture that found no text there is tried once more, shortly after.
     */
    private fun retryEmptyCanvas(c: ViewportCapture) {
        val at = Pair(c.scrollX, c.scrollY)
        if (emptyRetriedAt == at) return
        emptyRetriedAt = at
        loadedJob?.cancel()
        loadedJob = viewModelScope.launch {
            delay(EMPTY_CANVAS_RETRY_MS)
            if (lastCaptureScroll != at || !_screen.value.active) return@launch
            android.util.Log.d("ScreenSession", "canvas page had no text: capturing again")
            translateViewport()
        }
    }

    /** Asks the page where its images are now (from the latest capture's WebView). */
    private var layoutNow: (suspend () -> ImageLayout?)? = null

    /** Puts every patch whose page image is on screen back onto that image, wherever the layout has moved it. */
    private suspend fun reanchor() {
        if (_screen.value.patches.none { it.anchor != null } && _screen.value.pending.none { it.anchor != null }) return
        val now = layoutNow?.invoke() ?: return
        var moved = 0
        // Under a pixel at the current zoom is rounding in the image rects, not a move.
        fun stays(pos: Pair<Float, Float>, left: Float, top: Float) = abs(pos.first - left) * now.scale < 1f && abs(pos.second - top) * now.scale < 1f
        _screen.update { s ->
            s.copy(
                patches = s.patches.map { p ->
                    val pos = p.anchor?.let { anchoredPosition(it, now) } ?: return@map p
                    if (stays(pos, p.left, p.top)) p else { moved++; p.at(pos.first, pos.second) }
                },
                pending = s.pending.map { m ->
                    val pos = m.anchor?.let { anchoredPosition(it, now) } ?: return@map m
                    if (stays(pos, m.left, m.top)) m else m.at(pos.first, pos.second)
                },
            )
        }
        if (moved > 0) android.util.Log.d("ScreenSession", "layout moved: $moved patches back on their images")
    }

    /** The status line for a failed viewport: say what went wrong, not just which engine. */
    private fun screenError(f: EngineFailure?): String =
        f?.message(context, ::packNames, inReader = true) ?: context.getString(UiR.string.error_translation_failed)

    /** The bar's failure line, same words as the status line but with the actions beside it (so no "scroll to retry"). */
    fun failureMessage(f: EngineFailure): String = f.message(context, ::packNames)

    /**
     * A Gemini model to offer instead of the one that just failed, or null. It sends no request (the key's last model
     * list and what this app's own calls saw are enough), so suggesting costs no quota.
     */
    suspend fun alternativeModel(): String? {
        val gemini = registry[EngineId.GEMINI] as? GeminiEngine ?: return null
        val cfg = _ui.value.config
        val current = cfg?.model?.takeIf { cfg.engineId == EngineId.GEMINI } ?: settingsRepo.current().modelFor(EngineId.GEMINI)
        return gemini.alternativeTo(current)
    }

    /**
     * The bar's "Try <model>": save it as Gemini's model (the user tapped it) and translate the screen again. On a
     * saved site it is the site's model; otherwise the global one.
     */
    fun useModel(model: String, capture: suspend () -> ViewportCapture?) {
        viewModelScope.launch {
            val site = _ui.value.site
            if (SiteEngineChoice.target(site) == SiteEngineChoice.Target.SITE && site != null) {
                // Equal to the global default is "no override", as in the library's sheet.
                val (storedEngine, storedModel) = settings.value.siteChoice(EngineId.GEMINI, model)
                sites.setEngine(site.id, storedEngine, storedModel)
                _ui.update { ui ->
                    val cfg = ui.config?.withEngine(EngineId.GEMINI, settings.value, model)
                    ui.copy(site = site.copy(engineId = storedEngine, model = storedModel), config = cfg ?: ui.config)
                }
            } else {
                settingsRepo.setModel(EngineId.GEMINI, model)
                _ui.update { ui -> ui.copy(config = ui.config?.copy(model = model)) }
            }
            knownModel = EngineId.GEMINI to model
            startScreen(capture)
        }
    }

    /** ML Kit tags named in the UI's language ("Hindi, Arabic"). */
    fun packNames(tags: List<String>): String = tags.joinToString(", ") { languageName(it) }

    /**
     * Which patches to keep: the whole page's, under a memory budget, the ones farthest from the viewport going first.
     * Scrolling back shows what was already translated instead of reading and translating it again (a few screens
     * away was the old cut, and the on-device model then spent seconds per screen on the way back).
     */
    private fun keepPatches(patches: List<ScreenPatch>, scrollY: Int, viewportH: Int, scale: Float): List<ScreenPatch> {
        val viewportCentre = scrollY + viewportH / 2
        return PageScanPlan.evictFarthest(
            patches,
            PAGE_PATCH_BUDGET_BYTES,
            bytes = { it.image.width.toLong() * it.image.height * 4L },
            distance = { p ->
                val r = p.rectAt(scale)
                abs((r.top + r.height / 2) - viewportCentre)
            },
        )
    }

    private var bypassCacheOnce = false

    /** Set once at attach when the site or the settings ask for translation on open; consumed by the screen. */
    private val _autoStart = MutableStateFlow(false)
    val autoStart: StateFlow<Boolean> = _autoStart
    fun consumeAutoStart() { _autoStart.value = false }

    /** Asks for translate-on-open; held back while the saved reading spot is being restored, so the top of the page is not translated for nothing. */
    private fun requestAutoStart() {
        if (restoreJob?.isActive == true || restoreGate.holdsAutoStart) heldAutoStart = true else _autoStart.value = true
    }

    private fun releaseAutoStart() {
        if (heldAutoStart) { heldAutoStart = false; _autoStart.value = true }
    }

    private val languages = SessionLanguages()

    /** Languages from the launch intent (`src`/`tgt` extras): this reader session only, never saved to the site or Settings. */
    fun overrideLanguages(src: Lang?, tgt: Lang?, start: Boolean) {
        languages.override(src, tgt)
        _ui.update { s -> s.copy(config = s.config?.let { withOverride(it, s.site) }) }
        if (start) requestAutoStart()
    }

    private fun withOverride(cfg: TranslateConfig, site: Site?): TranslateConfig = languages.apply(cfg, site, _ui.value.url)

    /**
     * After a page loads: ML Kit's language identification on its visible text (and `<html lang>`). A page in another
     * of the comic source languages than the one configured switches this session to it, unless the site or the
     * launch intent set the source; the bar's "KO → EN" shows it. The screen is translated again if it was on.
     */
    private fun detectPageLanguage(url: String) {
        if (languages.sourceOverridden) return
        viewModelScope.launch {
            val sample = evalInPage("window.__pt ? __pt.sample() : null")?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return@launch
            val tag = pageTranslator.detect(sample.optString("text"), sample.optString("lang").ifEmpty { null }) ?: return@launch
            val cfg = _ui.value.config ?: return@launch
            val lang = SessionLanguages.sourceFor(tag, cfg.src) ?: return@launch
            if (_ui.value.url != url || _ui.value.site?.sourceLang != null) return@launch
            languages.pageIs(url, lang)
            if (lang == cfg.src) return@launch
            android.util.Log.i("ReaderViewModel", "page language ${lang.name}: source ${cfg.src.name} -> ${lang.name} for this session")
            val next = cfg.copy(src = lang)
            _ui.update { it.copy(config = next) }
            prewarm(next)
            if (_screen.value.active) {
                // A scan started before the language was known starts again in the right language, rather than
                // being stopped without a word.
                val rescan = scanRunning
                clearScreenPatches()
                val cap = capture
                if (rescan && cap != null) startFullPage(cap) else translateViewport()
            }
        }
    }

    /** Re-translate what is on screen: fresh OCR and a fresh engine call (the patch cache is skipped), same engine or a new one. */
    fun retranslateScreen(capture: suspend () -> ViewportCapture?) {
        cancelScan(restore = false)
        if (!_screen.value.active) { startScreen(capture); bypassCacheOnce = true; translateViewport(); return }
        screenJob?.cancel()
        _screen.update { it.copy(patches = emptyList(), pending = emptyList(), regions = 0, error = null, failure = null) }
        bypassCacheOnce = true
        translateViewport()
    }

    /** Layout changed underneath (new page): forget page-space patches; the next settle re-translates. */
    fun clearScreenPatches() {
        cancelScan(restore = false)
        holdPage = false
        screenJob?.cancel()
        lastCaptureScroll = null
        _screen.update { if (it.active) it.copy(patches = emptyList(), pending = emptyList(), working = false, regions = 0, error = null, failure = null) else it }
    }

    lateinit var client: MangaWebViewClient
        private set

    private var siteAdBlockOverride: Boolean? = null

    init {
        viewModelScope.launch { pageText.setTarget(settingsRepo.pageTranslateTarget()) }
        blockLists.ensureLoaded()
        viewModelScope.launch { blockLists.list.collect { list -> if (::client.isInitialized) client.blockList = list } }
        // A Studio run on an on-device model waits while the screen is translated with one (one model at a time).
        viewModelScope.launch {
            combine(_screen, _ui) { screen, ui -> screen.active && ui.config?.engineId?.isLocalLlm == true }
                .distinctUntilChanged().collect { localModelUse.reader.value = it }
        }
    }

    /**
     * The library site that opened this reader. It owns the session while the page stays on its host, so chapter
     * links keep its languages even when another saved site shares the host; off the host, [SiteRepository.forUrl] decides.
     */
    private var pinnedSiteId: Long? = null

    // ---- reading progress: saving where the reader is, and going back there -----------------------

    private var progressJob: Job? = null
    private var flushJob: Job? = null
    private var pendingSpot: Pair<Long, ReadingSpot>? = null
    private var lastWriteAt = Long.MIN_VALUE / 2
    /** The page whose load finished last; the title and position saved belong to it. Null while a page loads. */
    private var finishedUrl: String? = null
    /** The page whose spot is already saved or known this session: a repeated finish for it must not reset the position. */
    private var knownUrl: String? = null
    /** The page a restore is running on. */
    private var restoreUrl: String? = null

    /** Whether the first finished page is still to come for a card with a saved spot (and the auto-start hold's timeout). */
    private val restoreGate = RestoreGate()
    private var restoreCancelled = false
    private var restoreJob: Job? = null
    private var heldAutoStart = false
    /** True while a restore runs or is still to come: nothing is saved then (it would overwrite the saved spot with the top of the page). */
    private val restoring: Boolean get() = restoreJob?.isActive == true || restoreGate.pending

    private val _resumed = MutableStateFlow(false)
    /** True after a restore moved the page: the screen tells the reader once ("Continuing where you left off"). */
    val resumed: StateFlow<Boolean> = _resumed
    fun consumeResumed() { _resumed.value = false }

    /** The app is going to the background: the last position is written now, not at the next throttle tick. */
    fun onHidden() {
        flushProgress(viewModelScope)
        viewModelScope.launch {
            // Scrolled in the last moments and not settled yet: read the position once more (the page may not answer).
            if (progressJob?.isActive == true) {
                progressJob?.cancel()
                withTimeoutOrNull(PROGRESS_HIDE_WAIT_MS) { captureProgress(immediate = true) }
            }
        }
    }

    private fun scheduleProgressSave() {
        if (pinnedSiteId == null || scanning || restoring) return
        progressJob?.cancel()
        progressJob = viewModelScope.launch { delay(SETTLE_MS); captureProgress() }
    }

    /** Reads the position and queues it; [immediate] writes it at once (the app is leaving), past the write throttle. */
    private suspend fun captureProgress(immediate: Boolean = false) {
        if (scanning || restoring) return
        val finished = finishedUrl ?: return
        // A single-page app changes the address without a page load: the position belongs to where the WebView is now.
        val url = spotUrl(finished, withContext(Dispatchers.Main) { web?.url })
        val id = ProgressTarget.siteIdToSave(pinnedSiteId, _ui.value.site, url) ?: return
        val spot = parseReadingSpot(evalInPage("window.__mt ? __mt.readingSpot() : null")) ?: return
        if (finishedUrl != finished) return
        knownUrl = url
        queueProgress(id, ReadingSpot(url, _ui.value.title, System.currentTimeMillis(), spot.anchorKey, spot.anchorOffset, spot.fraction), immediate)
    }

    /** A page just finished (not restored): its address and title become the "continue" point, at the top. */
    private suspend fun saveVisit(url: String, title: String) {
        if (sameAddress(knownUrl, url)) return
        val site = withContext(Dispatchers.IO) { siteFor(url) }
        val id = ProgressTarget.siteIdToSave(pinnedSiteId, site, url) ?: return
        knownUrl = url
        queueProgress(id, ReadingSpot(url, title, System.currentTimeMillis(), null, null, 0f))
    }

    /** At most one database write per [PROGRESS_WRITE_MS]: the newest spot waits for its turn (and goes out at once on [onHidden]). */
    private fun queueProgress(id: Long, spot: ReadingSpot, immediate: Boolean = false) {
        pendingSpot = id to spot
        if (immediate) { flushProgress(viewModelScope); return }
        val wait = lastWriteAt + PROGRESS_WRITE_MS - SystemClock.elapsedRealtime()
        if (wait <= 0) { flushProgress(viewModelScope); return }
        if (flushJob?.isActive != true) flushJob = viewModelScope.launch { delay(wait); flushProgress(this) }
    }

    private fun flushProgress(scope: CoroutineScope) {
        val (id, spot) = pendingSpot ?: return
        pendingSpot = null
        lastWriteAt = SystemClock.elapsedRealtime()
        // NonCancellable: leaving the reader cancels viewModelScope in the same frame; the write must still happen.
        scope.launch(Dispatchers.IO + NonCancellable) { runCatching { sites.saveProgress(id, spot) } }
    }

    /**
     * Takes the page back to the saved spot: waits for the saved image to exist (or the page to be tall enough for the
     * saved fraction), then scrolls. Only for the first finished page of a reader opened from a card, and only when it
     * is the page the spot was saved on. False when there was no saved spot (the caller saves the visit); true when the page was handled, restored or left alone.
     */
    @Suppress("DEPRECATION")
    private suspend fun tryRestore(url: String): Boolean {
        val id = pinnedSiteId ?: return false
        val site = withContext(Dispatchers.IO) { sites.byId(id) } ?: return false
        when (firstPageAction(site.hasProgress, site.lastUrl, url)) {
            FirstPage.VISIT -> return false
            // A redirect (login, consent, canonical address): the saved chapter stays; the user's own scrolling here saves normally.
            FirstPage.KEEP -> return true
            FirstPage.RESTORE -> Unit
        }
        if (restoreCancelled) return true
        val key = site.lastAnchorKey
        var plan: RestorePlan? = null
        val start = SystemClock.elapsedRealtime()
        while (true) {
            val scale = withContext(Dispatchers.Main) { web?.scale } ?: return true
            // The saved offset is in CSS px, like the anchor's position from the page; the plan and the WebView work in
            // view px (CSS x zoom), the unit measurePage and scrollPageTo use.
            val p = plan ?: RestorePlan(key, site.lastAnchorOffset?.times(scale), site.lastScrollFraction).also { plan = it }
            val anchorY = key?.let { parseAnchorY(evalInPage("window.__mt ? __mt.findAnchor(${JSONObject.quote(it)}) : null")) }?.times(scale)
            val m = measurePage()
            val step = p.next(anchorY, (m?.pageHeight ?: 0).toFloat(), (m?.viewportHeight ?: 0).toFloat(), SystemClock.elapsedRealtime() - start)
            when (step) {
                is RestoreStep.ScrollTo -> {
                    scrollPageTo(step.y.roundToInt().coerceAtLeast(0))
                    _resumed.value = true
                    if (p.done) return true
                }
                RestoreStep.Wait -> Unit
                RestoreStep.GiveUp -> return true
            }
            delay(p.pollMs)
        }
    }

    private suspend fun siteFor(url: String): Site? {
        val pinned = pinnedSiteId?.let { sites.byId(it) }
        if (pinned != null) {
            val host = Site.hostOf(url)
            if (host == pinned.host || host.endsWith("." + pinned.host)) return pinned
        }
        return sites.forUrl(url)
    }

    /**
     * The page this reader already shows, for a composition that comes back (from Settings): the WebView lives here,
     * not in the composition, so the page, its scroll position and the patches over it survive the trip instead of
     * reloading. It sits on a [MutableContextWrapper] that is pointed at the activity hosting it now, so it never
     * keeps a destroyed activity alive. Null before [attach].
     */
    fun hostedWebView(host: Context): WebView? {
        val wv = web ?: return null
        (wv.context as? MutableContextWrapper)?.let { if (it.baseContext !== host) it.baseContext = host }
        (wv.parent as? ViewGroup)?.removeView(wv)
        wv.onResume()
        viewModelScope.launch { reloadConfig() }
        return wv
    }

    /**
     * The engine the session uses and the model it was last seen with (as saved), to notice a model changed in
     * Settings. Kept with its engine: a model only counts as changed for the engine it belonged to, so switching
     * engine is never mistaken for it.
     */
    @Volatile private var knownModel: Pair<EngineId, String>? = null

    /**
     * Settings may have changed the engine or the languages while the reader was off screen, and there was no page
     * load to pick them up: re-resolve, and re-translate what is on screen when the result would differ.
     */
    private suspend fun reloadConfig() {
        val url = _ui.value.url
        val (s, site) = withContext(Dispatchers.IO) { settingsRepo.current() to siteFor(url) }
        val cfg = withOverride(s.resolve(site).copy(seriesKey = Site.seriesKeyFor(site, url)), site)
        val old = _ui.value.config
        _ui.update { it.copy(site = site, config = cfg) }
        // A different model was saved in Settings for the same engine while a translation ran: what it is waiting on
        // (and what it already drew) belongs to the old model. Stop it and leave the Start button, which translates
        // with the new one. A different engine is not this: it falls through to the usual re-translate below.
        val model = cfg.model.orEmpty()
        val before = knownModel
        val modelChanged = cfg.engineId.hasModel && before != null && before.first == cfg.engineId && before.second != model
        knownModel = cfg.engineId to model
        if (modelChanged && _screen.value.active) { stopScreen(); return }
        if (old == null || old == cfg) return
        if (old.engineId != cfg.engineId) prewarm(cfg)
        if (_screen.value.active) { clearScreenPatches(); translateViewport() }
    }

    /**
     * [external]: [requestedUrl] came from another app's intent. Such a page is never translated on open, whatever
     * translate-on-open says, or any installed app could spend the user's provider quota on a page of its choosing.
     */
    fun attach(webView: WebView, requestedUrl: String, siteId: Long? = null, external: Boolean = false) {
        pinnedSiteId = siteId
        web?.takeIf { it !== webView }?.destroy()
        web = webView
        client = MangaWebViewClient(context, warmup.bridgeScript, this).also { it.blockList = blockLists.list.value }
        webView.webViewClient = client
        // The bridge goes in before any page script runs, so a page cannot define `__mt`/`__pt` first and have the
        // app talk to its fake. The onPageStarted/onPageFinished injections stay as the fallback (a no-op once there).
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            runCatching { WebViewCompat.addDocumentStartJavaScript(webView, warmup.bridgeScript, setOf("*")) }
        }

        // Kick off web navigation immediately — never block behind DataStore/Room reads
        // The URL can come from another app's intent: https pages only (http upgraded), never javascript:, file: or content:.
        val initialUrl = WebUrl.https(requestedUrl).orEmpty()
        if (initialUrl.isNotEmpty()) {
            _ui.update { it.copy(url = initialUrl) }
            webView.loadUrl(initialUrl)
        }

        viewModelScope.launch {
            // Main.immediate runs this inline until the first suspension: keep the DataStore/Room reads off the
            // composition that is building the reader.
            val (s, site) = withContext(Dispatchers.IO) { settingsRepo.current() to siteFor(initialUrl) }
            val opened = siteId?.let { withContext(Dispatchers.IO) { sites.byId(it) } }
            if (opened?.hasProgress == true) {
                restoreGate.expect()
                // A page that never finishes must not hold translate-on-open back for good. Only the hold ends: a page
                // that finishes later is still restored.
                if (restoreGate.pending) viewModelScope.launch { delay(RESTORE_PAGE_WAIT_MS); if (restoreGate.expireHold()) releaseAutoStart() }
            }
            val adBlock = site?.adBlockEnabled ?: s.adBlockDefault
            client.adBlockEnabled = adBlock
            var cfg = withOverride(s.resolve(site).copy(seriesKey = Site.seriesKeyFor(site, initialUrl)), site)
            pendingEngine?.let { picked -> cfg = cfg.withEngine(picked, s, site?.takeIf { it.engineId == picked }?.model); pendingEngine = null }
            knownModel = cfg.engineId to cfg.model.orEmpty()
            _ui.update { it.copy(site = site, adBlockEnabled = adBlock, config = cfg) }
            prewarm(cfg)
            // Translate-on-open: the screen starts it (it owns the capture), once, when it sees this flag.
            if (!external && (s.translateOnOpen || site?.autoTranslate == true)) requestAutoStart()
        }
    }

    fun load(url: String) {
        val target = normalise(url)
        _ui.update { it.copy(url = target) }
        web?.loadUrl(target)
    }

    /** A typed address as an https URL (http upgraded); anything that is not one becomes a search. */
    private fun normalise(input: String): String =
        WebUrl.https(input) ?: ("https://duckduckgo.com/?q=" + android.net.Uri.encode(input.trim()))

    fun goBack(): Boolean {
        val wv = web ?: return false
        if (wv.canGoBack()) { wv.goBack(); return true }
        return false
    }

    fun reload() { web?.reload() }

    fun toggleAdBlock() {
        val next = !_ui.value.adBlockEnabled
        siteAdBlockOverride = next
        client.adBlockEnabled = next
        _ui.update { it.copy(adBlockEnabled = next) }
        // Only this column: a copy of the whole row would undo progress or folder written since this one was read.
        viewModelScope.launch { _ui.value.site?.let { sites.setAdBlock(it.id, next) } }
        reload()
    }

    fun dismissStrip() = _ui.update { it.copy(stripDismissed = true) }


    /** Error-row action: keep reading with Google Translate (ML Kit, on-device, no key). Explicit user choice, never automatic. */
    /**
     * The bar's "Download" on [EngineFailure.PackMissing]: fetch the language packs the user just agreed to, then
     * translate the screen again. A failed download says so in the bar; nothing switches engines.
     */
    fun downloadPacksAndRetry(tags: List<String>, capture: suspend () -> ViewportCapture?) {
        viewModelScope.launch {
            _screen.update { it.copy(working = true, failure = null, error = context.getString(UiR.string.pack_downloading)) }
            if (packs.downloadNow(tags)) startScreen(capture)
            else _screen.update {
                it.copy(working = false, error = context.getString(UiR.string.pack_failed),
                    failure = EngineFailure.Unavailable(EngineId.GOOGLE, context.getString(UiR.string.pack_failed)))
            }
        }
    }

    fun switchToOnDevice(capture: suspend () -> ViewportCapture?) {
        val cfg = _ui.value.config?.withEngine(EngineId.GOOGLE, settings.value) ?: return
        _ui.update { it.copy(config = cfg) }
        knownModel = EngineId.GOOGLE to ""
        startScreen(capture)
    }

    /** An engine chosen before [attach] built the config (the launch intent's `engine` extra) waits here. */
    private var pendingEngine: EngineId? = null

    fun selectEngine(id: EngineId) {
        val site = _ui.value.site
        val toSite = SiteEngineChoice.target(site) == SiteEngineChoice.Target.SITE && site != null
        // On a saved site the pick is the site's (its model follows the global one for that engine); else global.
        val (storedEngine, storedModel) = settings.value.siteChoice(id, null)
        viewModelScope.launch { if (toSite && site != null) sites.setEngine(site.id, storedEngine, storedModel) else settingsRepo.setEngine(id) }
        val cfg = _ui.value.config?.withEngine(id, settings.value)
        if (cfg == null) { pendingEngine = id; return }
        _ui.update { ui -> ui.copy(config = cfg, site = if (toSite && site != null) site.copy(engineId = storedEngine, model = storedModel) else ui.site) }
        knownModel = cfg.engineId to cfg.model.orEmpty()
        prewarm(cfg)
    }

    /**
     * Load the detector, the recognizers and the engine (TLS session, or the on-device model's load and first
     * generation) while the page is still loading, so the first Start is not paying for them on its own clock.
     */
    private fun prewarm(cfg: TranslateConfig) {
        viewModelScope.launch(Dispatchers.Default) { runCatching { pipeline.warmUp(cfg) } }
    }

    fun engineLabel(): String {
        val cfg = _ui.value.config ?: return ""
        // The model too, for engines that have one: after a change in Settings this shows which one Start will use.
        // Only the model that belongs to this engine: after a switch it is never another engine's.
        val model = cfg.model?.takeIf { cfg.engineId.hasModel && it.isNotBlank() }
        val engine = cfg.engineId.uiName(context) + (model?.let { " ($it)" } ?: "")
        return engine + " · " + cfg.src.code.uppercase() + " → " + cfg.tgt.code.uppercase()
    }


    suspend fun addCurrentSite(): Site? {
        val url = _ui.value.url
        if (url.isBlank()) return null
        val host = Site.hostOf(url)
        val existing = sites.forUrl(url)
        if (existing != null) return existing
        val site = Site(name = host.substringBefore('.').replaceFirstChar { it.uppercase() }, url = "https://$host", adBlockEnabled = settings.value.adBlockDefault)
        val id = sites.add(site)
        return site.copy(id = id).also { s -> _ui.update { it.copy(site = s) } }
    }

    // ---- MangaWebViewClient.Listener -------------------------------------------------------

    override fun onPageStarted(url: String) {
        finishedUrl = null
        // The page went somewhere else by itself (redirect, script): the restore is for a page that is gone.
        if (restoreJob?.isActive == true && !sameAddress(restoreUrl, url)) restoreJob?.cancel()
        clearScreenPatches()
        pageText.onPageStarted()
        _ui.update { it.copy(url = url, stripDismissed = false, canGoBack = web?.canGoBack() == true, progress = minOf(it.progress, 10)) }
        viewModelScope.launch {
            val site = siteFor(url)
            val s = settingsRepo.current()
            val adBlock = siteAdBlockOverride ?: site?.adBlockEnabled ?: s.adBlockDefault
            client.adBlockEnabled = adBlock
            // Keep the session's engine: a page load must not undo a pick made in the reader.
            val previous = _ui.value.config
            var cfg = withOverride(s.resolve(site).copy(seriesKey = Site.seriesKeyFor(site, url)), site)
            if (previous != null) cfg = cfg.copy(engineId = previous.engineId, model = previous.model)
            _ui.update { it.copy(site = site, adBlockEnabled = adBlock, config = cfg) }
        }
    }

    override fun onPageFinished(url: String, title: String?) {
        _ui.update { it.copy(title = title.orEmpty(), canGoBack = web?.canGoBack() == true, progress = 100) }
        viewModelScope.launch { history.record(url, title.orEmpty()) }
        pageText.onPageFinished()
        detectPageLanguage(url)
        finishedUrl = url
        val first = restoreGate.takeFirstPage()
        if (first) {
            restoreJob = viewModelScope.launch {
                try {
                    // A page with nothing to restore is just a visit: its address and title are saved.
                    restoreUrl = url
                    if (tryRestore(url)) knownUrl = url else saveVisit(url, title.orEmpty())
                } finally { releaseAutoStart() }
            }
        } else if (!restoring) {
            viewModelScope.launch { saveVisit(url, title.orEmpty()) }
        }
        if (_screen.value.active) onScroll(_scroll.value.first, _scroll.value.second, _zoom.value)
    }

    override fun onBlockedCountChanged(count: Int) = _ui.update { it.copy(blockedCount = count) }

    /** From the WebChromeClient: drives the load bar under the URL field. */
    fun onProgress(percent: Int) = _ui.update { it.copy(progress = percent.coerceIn(0, 100)) }

    override fun onProgressUrl(url: String) {
        // A single-page-app chapter change with no page load: the patches of the old chapter are void.
        if (holdPage && PageScanPlan.pageKey(url) != scanPageKey) clearScreenPatches()
        // The whole page's patches are kept now, so another chapter must not inherit them.
        else if (_screen.value.patches.isNotEmpty() && PageScanPlan.chapterKey(url) != PageScanPlan.chapterKey(_ui.value.url)) clearScreenPatches()
        _ui.update { it.copy(url = url, canGoBack = web?.canGoBack() == true) }
    }

    override fun onCleared() {
        // viewModelScope is already cancelled here: the last spot goes out on a scope that outlives the reader.
        @OptIn(DelicateCoroutinesApi::class) flushProgress(GlobalScope)
        localModelUse.reader.value = false
        web?.let { (it.parent as? ViewGroup)?.removeView(it); it.destroy() }
        web = null
    }

    suspend fun blockListAge(): Long = settingsRepo.settings.first().blockListUpdatedAt

    private companion object {
        /** Quiet time after the last scroll event before the viewport counts as settled. */
        const val SETTLE_MS = 300L
        /** Longest a capture waits for the overlay to draw a frame without the "translating" markers. */
        const val MARKER_HIDE_WAIT_MS = 150L
        /** About one frame. */
        const val MARKER_FRAME_MS = 16L
        /** The reading position goes to the database at most this often (the last one always goes out when the reader is left). */
        const val PROGRESS_WRITE_MS = 2_000L
        /** How long going to the background waits for the page to report its position. */
        const val PROGRESS_HIDE_WAIT_MS = 1_000L
        /** How long translate-on-open waits for the first page to finish when a restore is due. */
        const val RESTORE_PAGE_WAIT_MS = 20_000L
        /** Zoom steps smaller than this are the same zoom (WebView reports the scale as a float). */
        const val ZOOM_EPSILON = 0.001f
        /** Fraction of the viewport the page must have moved before a settled viewport is captured again. */
        const val MIN_MOVE = 0.12f
        const val DUPLICATE_OVERLAP = 0.5f
        /** Pixels a deferred block must clear the viewport edge by before it counts as whole (the pipeline's own cut margin plus slack). */
        const val EDGE_MARGIN = 8
        /**
         * How long a capture taken over still-downloading pages waits for them to finish, and how often it asks.
         * A chapter that requests all its pages at once can take over a minute per page on mobile data (one site:
         * 70-78 s); the wait ends as soon as the reader scrolls or stops.
         */
        const val LOAD_FOLLOW_UP_MS = 180_000L
        const val LOAD_POLL_MS = 1_000L
        const val EMPTY_CANVAS_RETRY_MS = 2_000L
        /** After a gesture, time for a page-turn animation to finish before the viewport is compared. */
        const val GESTURE_SETTLE_MS = 800L
        /** After a rotation, time for the page to lay itself out again before it is captured. */
        const val RESIZE_SETTLE_MS = 1_200L
        // ---- whole-page scan ---------------------------------------------------------------------
        /** Time the page is given to settle after a scroll before it is captured. */
        const val SCAN_SETTLE_MS = 700L
        /** Time at the bottom of the page, to see whether a lazy page grew. */
        const val SCAN_BOTTOM_WAIT_MS = 1_500L
        /** How long a scan waits for images that were still downloading. */
        const val SCAN_LOAD_WAIT_MS = 15_000L
        /** Memory the page's patches may take (continuous reading and a scan alike); the farthest from the viewport go first. */
        const val PAGE_PATCH_BUDGET_BYTES = 96L * 1024 * 1024
    }
}
