package com.smnexstudio.panelglass.feature.library

import android.view.MotionEvent
import androidx.compose.ui.input.pointer.motionEventSpy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import com.smnexstudio.panelglass.core.model.LibraryItemKey
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.flow.collectLatest

import kotlin.math.abs

/** Where a lifted card can be dropped: into a folder, or (inside a folder) back to the library root. */
sealed interface DropTarget {
    data class Folder(val id: Long) : DropTarget
    data object Root : DropTarget
}

/** The target whose rectangle contains [point]; when several do, the smallest. Null when none does. */
internal fun dropTarget(point: Offset, targets: Map<DropTarget, Rect>): DropTarget? =
    targets.filterValues { it.contains(point) }.minByOrNull { (_, r) -> r.width * r.height }?.key

/** What letting go would do to the list: put a site into a folder, or place the lifted card at an index among the others. */
internal sealed interface DropDecision {
    data class Into(val folderId: Long) : DropDecision
    /** [index] counts the other items (the lifted one is not among them): 0 is before the first. */
    data class InsertAt(val index: Int) : DropDecision
}

/** The central share of a folder card's height where a lifted site goes into it; the edges reorder. */
internal const val INTO_BAND = 0.6f

/**
 * Decides, from the finger and the rectangles of the other items in list order, whether a lifted card goes into a
 * folder (only a site can, and only when the finger is in the central [INTO_BAND] of that folder card) or is placed
 * among the others: after every item whose centre the finger has passed.
 */
internal fun dropDecision(pointer: Offset, others: List<Pair<LibraryItemKey, Rect>>, lifted: LibraryItemKey): DropDecision {
    if (lifted is LibraryItemKey.OfSite) {
        val margin = (1f - INTO_BAND) / 2f
        for ((key, r) in others) {
            if (key !is LibraryItemKey.OfFolder) continue
            if (pointer.x in r.left..r.right && pointer.y >= r.top + r.height * margin && pointer.y <= r.bottom - r.height * margin) {
                return DropDecision.Into(key.id)
            }
        }
    }
    return DropDecision.InsertAt(others.count { (_, r) -> r.center.y < pointer.y })
}

/** The LazyColumn key of an item (a plain string, so it can be saved). */
internal val LibraryItemKey.lazyKey: String
    get() = when (this) {
        is LibraryItemKey.OfSite -> "a$id"
        is LibraryItemKey.OfFolder -> "f$id"
    }

internal fun libraryKeyOf(lazyKey: Any?): LibraryItemKey? {
    val s = lazyKey as? String ?: return null
    val id = s.drop(1).toLongOrNull() ?: return null
    return when (s.firstOrNull()) {
        'a' -> LibraryItemKey.OfSite(id)
        'f' -> LibraryItemKey.OfFolder(id)
        else -> null
    }
}

/** Where the lifted card ended: what to write, and where it was so the landing can start from there. */
internal class Landed(
    val key: LibraryItemKey,
    val target: DropTarget?,
    /** The full order of the draggable items as the live preview left it. */
    val order: List<LibraryItemKey>,
    /** Top-left of the lifted card, in root coordinates. */
    val topLeft: Offset,
    val size: Size,
    val intoHover: Boolean,
)

/** Everything is in root coordinates, so cards, targets and the finger can be compared. */
@Stable
internal class DragState {
    /** Where the list area sits in the root; the gesture reports positions local to it. */
    var origin by mutableStateOf(Offset.Zero)
    var height by mutableStateOf(0f)
    private val cards = HashMap<LibraryItemKey, Rect>()
    /** Where each folder's icon is, for the landing to fly to (read every frame, not observed). */
    val folderIcons = HashMap<Long, Rect>()
    /** The "take it out of the folder" row, when shown. */
    val targets = mutableStateMapOf<DropTarget, Rect>()

    var draggingKey by mutableStateOf<LibraryItemKey?>(null)
        private set
    var pointer by mutableStateOf(Offset.Zero)
        private set
    /** Where inside the card the finger took hold, so the card does not jump under it. */
    var grab by mutableStateOf(Offset.Zero)
        private set
    var cardSize by mutableStateOf(Size.Zero)
        private set
    /** What dropping now would do (null over the root row, or before the first measurement). */
    var decision by mutableStateOf<DropDecision?>(null)
    /** The draggable items in the order the live preview shows while the card is lifted; null when nothing is lifted. */
    var liveOrder by mutableStateOf<List<LibraryItemKey>?>(null)

    val hover: DropTarget?
        get() = if (draggingKey == null) null else
            dropTarget(pointer, targets) ?: (decision as? DropDecision.Into)?.let { DropTarget.Folder(it.folderId) }

    fun reportCard(key: LibraryItemKey, bounds: Rect?) {
        if (bounds == null) cards.remove(key) else cards[key] = bounds
    }

    fun cardBounds(key: LibraryItemKey): Rect? = cards[key]

    /** Whether [at] is in the strip of width [zone] at the card's trailing end (the buttons), where holding must not lift it. */
    fun inActionStrip(key: LibraryItemKey, at: Offset, zone: Float, rtl: Boolean): Boolean {
        val r = cards[key] ?: return true
        return inTrailingZone(at.x, r.left, r.right, zone, rtl)
    }

    fun cardAt(point: Offset): LibraryItemKey? = cards.entries.firstOrNull { it.value.contains(point) }?.key

    /** False (and nothing lifted) when the card is no longer on screen, e.g. it was removed during the hold. */
    fun start(key: LibraryItemKey, at: Offset, order: List<LibraryItemKey>): Boolean {
        val r = cards[key] ?: return false
        draggingKey = key
        pointer = at
        grab = at - r.topLeft
        cardSize = r.size
        decision = null
        liveOrder = order
        return true
    }

    /** Set by [TrackDropPosition]: re-reads the list and updates [decision] and [liveOrder] for the finger's place. */
    /** The system cancelled the touch (not a lift): whatever follows is no drop. */
    var sawCancel = false

    var recompute: (() -> Unit)? = null

    fun move(to: Offset) {
        pointer = to
        recompute?.invoke()
    }

    /** Ends the lift and says where it landed (null when it was cancelled). */
    fun end(drop: Boolean): Landed? {
        if (drop) recompute?.invoke()
        val key = draggingKey
        val landed = if (drop && key != null) Landed(
            key, hover, liveOrder.orEmpty(), pointer - grab, cardSize, decision is DropDecision.Into,
        ) else null
        draggingKey = null
        decision = null
        liveOrder = null
        return landed
    }
}

/** Marks the area that holds the list (and the drag overlay): its place in the root, for the gesture. */
internal fun Modifier.dragArea(state: DragState): Modifier = onGloballyPositioned {
    state.origin = it.positionInRoot()
    state.height = it.size.height.toFloat()
}

/** A card that can be lifted: remembers where it is while it is on screen. */
@Composable
internal fun Modifier.liftable(state: DragState, key: LibraryItemKey): Modifier {
    DisposableEffect(key) { onDispose { state.reportCard(key, null) } }
    return onGloballyPositioned { state.reportCard(key, it.boundsInRoot()) }
}

/** Remembers where a folder's icon is, so a dropped site can fly to it. */
@Composable
internal fun Modifier.folderIconTarget(state: DragState, folderId: Long): Modifier {
    DisposableEffect(folderId) { onDispose { state.folderIcons.remove(folderId) } }
    return onGloballyPositioned { state.folderIcons[folderId] = it.boundsInRoot() }
}

/** A place a lifted site can land; registers its rectangle while it is on screen. */
@Composable
internal fun Modifier.asDropTarget(state: DragState, target: DropTarget): Modifier {
    DisposableEffect(target) { onDispose { state.targets.remove(target) } }
    return onGloballyPositioned { state.targets[target] = it.boundsInRoot() }
}

/**
 * Lifts a site after a long press on its card and carries it with the finger: the press must hold still for the
 * system long-press time, so a scroll or fling never starts a drag, and the card's tap and its buttons keep working.
 * Once lifted, the moves are taken before the list sees them (initial pass), so the list does not scroll under it.
 * The gesture lives on the list's container, not on the card, so it survives the card scrolling out of view while the
 * list auto-scrolls.
 */
/** The trailing [zone] of a card spanning [left]..[right]: its right end, or its left end in a right-to-left layout. */
internal fun inTrailingZone(x: Float, left: Float, right: Float, zone: Float, rtl: Boolean): Boolean =
    if (rtl) x < left + zone else x > right - zone

@Composable
internal fun Modifier.dragToFolder(
    state: DragState,
    enabled: Boolean,
    currentOrder: () -> List<LibraryItemKey>,
    onLift: () -> Unit,
    onEnd: (Landed) -> Unit,
): Modifier {
    val lift by rememberUpdatedState(onLift)
    val ended by rememberUpdatedState(onEnd)
    val order by rememberUpdatedState(currentOrder)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    return motionEventSpy {
        if (it.actionMasked == MotionEvent.ACTION_DOWN) state.sawCancel = false
        if (it.actionMasked == MotionEvent.ACTION_CANCEL) state.sawCancel = true
        false
    }.pointerInput(state, rtl, enabled) {
        if (!enabled) return@pointerInput
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val at = down.position + state.origin
            val key = state.cardAt(at) ?: return@awaitEachGesture
            // The buttons sit at the card's trailing end: holding them must not lift the card.
            val zone = if (key is LibraryItemKey.OfFolder) 72.dp.toPx() else 96.dp.toPx()
            if (state.inActionStrip(key, at, zone, rtl)) return@awaitEachGesture
            // Hold still for the long-press time; moving off, lifting, or a scroll taking the move cancels.
            val held = try {
                withTimeout(viewConfiguration.longPressTimeoutMillis) {
                    var waiting = true
                    while (waiting) {
                        val ch = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                        // The down itself comes back consumed (the card's click takes it); a consumed *move* is a scroll.
                        waiting = ch != null && !ch.changedToUpIgnoreConsumed() &&
                            !(ch.isConsumed && ch.position != ch.previousPosition) &&
                            (ch.position - down.position).getDistance() <= viewConfiguration.touchSlop
                    }
                }
                false
            } catch (_: PointerEventTimeoutCancellationException) {
                true
            }
            if (!held) return@awaitEachGesture
            if (!state.start(key, down.position + state.origin, order())) return@awaitEachGesture
            lift()
            var lifted = false
            try {
                while (true) {
                    val ch = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                    ch.consume()
                    // A system cancel also arrives as "pointer up": it is not a drop.
                    if (state.sawCancel) break
                    if (ch.changedToUpIgnoreConsumed()) { lifted = true; break }
                    state.move(ch.position + state.origin)
                }
            } finally {
                state.end(lifted)?.let(ended)
            }
        }
    }
}

/**
 * Keeps [DragState.decision] and [DragState.liveOrder] up to date while a card is lifted: from the finger and the
 * items' places in the list (their laid-out places, not their animated ones, so the decision does not shake while the
 * others slide), it says "into this folder" or moves the lifted card's slot among the others.
 */
@Composable
internal fun TrackDropPosition(state: DragState, list: LazyListState) {
    DisposableEffect(state, list) {
        state.recompute = {
            val key = state.draggingKey
            val live = state.liveOrder
            if (key != null && live != null) {
                val info = list.layoutInfo
                val pointer = state.pointer
                if (dropTarget(pointer, state.targets) != null) {
                    state.decision = null
                } else {
                    val others = info.visibleItemsInfo.mapNotNull { item ->
                        libraryKeyOf(item.key)?.takeIf { it != key }?.let { k ->
                            k to Rect(
                                state.origin.x, state.origin.y + item.offset,
                                state.origin.x + info.viewportSize.width, state.origin.y + item.offset + item.size,
                            )
                        }
                    }
                    if (others.isNotEmpty()) {
                        val decision = dropDecision(pointer, others, key)
                        state.decision = decision
                        if (decision is DropDecision.InsertAt) {
                            val full = live.filter { it != key }
                            val base = full.indexOf(others.first().first).coerceAtLeast(0)
                            val next = full.toMutableList().apply { add((base + decision.index).coerceIn(0, size), key) }
                            if (next != live) state.liveOrder = next
                        }
                    }
                }
            }
        }
        onDispose { state.recompute = null }
    }
    // The finger moves recompute at once (in the gesture); this covers the list moving under a still finger
    // (auto-scroll, items sliding) and the order the last move just changed.
    LaunchedEffect(state) {
        snapshotFlow {
            if (state.draggingKey == null) null else Triple(list.layoutInfo.visibleItemsInfo.map { it.key to it.offset }, state.pointer, state.liveOrder)
        }.collect { if (it != null) state.recompute?.invoke() }
    }
}

/**
 * While a site is lifted, scrolls [list] when the finger is within 64.dp of the area's top or bottom edge (not
 * while it is over a target), so a folder further down or up can be reached.
 */
@Composable
internal fun AutoScrollWhileDragging(state: DragState, list: LazyListState) {
    if (state.draggingKey == null) return
    val edge = with(androidx.compose.ui.platform.LocalDensity.current) { 64.dp.toPx() }
    val maxStep = with(androidx.compose.ui.platform.LocalDensity.current) { 14.dp.toPx() }
    LaunchedEffect(Unit) {
        fun step(): Float {
            if (state.hover != null) return 0f
            val y = state.pointer.y - state.origin.y
            val s = when {
                y < edge -> -maxStep * ((edge - y) / edge).coerceIn(0f, 1f)
                y > state.height - edge -> maxStep * ((y - (state.height - edge)) / edge).coerceIn(0f, 1f)
                else -> 0f
            }
            // Nothing to do (and no frames to spend) when the list cannot move that way.
            return if ((s > 0f && list.canScrollForward) || (s < 0f && list.canScrollBackward)) s else 0f
        }
        // Frames run only while the finger is at an edge; otherwise this waits for the finger to move.
        snapshotFlow { step() != 0f }.collectLatest { atEdge ->
            while (atEdge && abs(step()) > 0.5f) {
                list.dispatchRawDelta(step())
                withFrameNanos { }
            }
        }
    }
}
