package com.smnexstudio.panelglass.feature.library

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

/** Where a lifted site can be dropped: a folder, or (inside a folder) back to the library root. */
sealed interface DropTarget {
    data class Folder(val id: Long) : DropTarget
    data object Root : DropTarget
}

/** The target whose rectangle contains [point]; when several do, the smallest. Null when none does. */
internal fun dropTarget(point: Offset, targets: Map<DropTarget, Rect>): DropTarget? =
    targets.filterValues { it.contains(point) }.minByOrNull { (_, r) -> r.width * r.height }?.key

/** Everything is in root coordinates, so cards, targets and the finger can be compared. */
@Stable
internal class DragState {
    /** Where the list area sits in the root; the gesture reports positions local to it. */
    var origin by mutableStateOf(Offset.Zero)
    var height by mutableStateOf(0f)
    private val cards = HashMap<Long, Rect>()
    val targets = mutableStateMapOf<DropTarget, Rect>()

    var draggingId by mutableStateOf<Long?>(null)
        private set
    var pointer by mutableStateOf(Offset.Zero)
        private set
    /** Where inside the card the finger took hold, so the card does not jump under it. */
    var grab by mutableStateOf(Offset.Zero)
        private set
    var cardSize by mutableStateOf(Size.Zero)
        private set

    val hover: DropTarget? get() = if (draggingId == null) null else dropTarget(pointer, targets)

    fun reportCard(id: Long, bounds: Rect?) {
        if (bounds == null) cards.remove(id) else cards[id] = bounds
    }

    /** Whether [at] is in the strip of width [zone] at the card's trailing end (the star and gear), where holding must not lift it. */
    fun inActionStrip(id: Long, at: Offset, zone: Float, rtl: Boolean): Boolean {
        val r = cards[id] ?: return true
        return inTrailingZone(at.x, r.left, r.right, zone, rtl)
    }

    fun cardAt(point: Offset): Long? = cards.entries.firstOrNull { it.value.contains(point) }?.key

    /** False (and nothing lifted) when the card is no longer on screen, e.g. it was removed during the hold. */
    fun start(id: Long, at: Offset): Boolean {
        val r = cards[id] ?: return false
        draggingId = id
        pointer = at
        grab = at - r.topLeft
        cardSize = r.size
        return true
    }

    fun move(to: Offset) { pointer = to }

    /** Ends the lift and says where it landed (null when it was let go outside every target or cancelled). */
    fun end(drop: Boolean): Pair<Long, DropTarget>? {
        val id = draggingId
        val landed = if (drop && id != null) hover?.let { id to it } else null
        draggingId = null
        return landed
    }
}

/** Marks the area that holds the list (and the drag overlay): its place in the root, for the gesture. */
internal fun Modifier.dragArea(state: DragState): Modifier = onGloballyPositioned {
    state.origin = it.positionInRoot()
    state.height = it.size.height.toFloat()
}

/** A site card that can be lifted: remembers where it is while it is on screen. */
@Composable
internal fun Modifier.liftable(state: DragState, siteId: Long): Modifier {
    DisposableEffect(siteId) { onDispose { state.reportCard(siteId, null) } }
    return onGloballyPositioned { state.reportCard(siteId, it.boundsInRoot()) }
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
    onLift: () -> Unit,
    onDrop: (siteId: Long, target: DropTarget) -> Unit,
): Modifier {
    val lift by rememberUpdatedState(onLift)
    val dropped by rememberUpdatedState(onDrop)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    return pointerInput(state, rtl) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val at = down.position + state.origin
            val id = state.cardAt(at) ?: return@awaitEachGesture
            // The star and gear sit at the card's right end: holding them must not lift the card.
            if (state.inActionStrip(id, at, 96.dp.toPx(), rtl)) return@awaitEachGesture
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
            if (!state.start(id, down.position + state.origin)) return@awaitEachGesture
            lift()
            var lifted = false
            try {
                while (true) {
                    val ch = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                    ch.consume()
                    if (ch.changedToUpIgnoreConsumed()) { lifted = true; break }
                    state.move(ch.position + state.origin)
                }
            } finally {
                state.end(lifted)?.let { (siteId, target) -> dropped(siteId, target) }
            }
        }
    }
}

/**
 * While a site is lifted, scrolls [list] when the finger is within 64.dp of the area's top or bottom edge (not
 * while it is over a target), so a folder further down or up can be reached.
 */
@Composable
internal fun AutoScrollWhileDragging(state: DragState, list: LazyListState) {
    if (state.draggingId == null) return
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
