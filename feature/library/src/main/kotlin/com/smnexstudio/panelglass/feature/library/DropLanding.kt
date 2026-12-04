package com.smnexstudio.panelglass.feature.library

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.smnexstudio.panelglass.core.model.LibraryItem
import com.smnexstudio.panelglass.core.model.LibraryItemKey
import kotlin.math.roundToInt

/**
 * A card that was just let go and is still on its way: into a folder's icon ([intoFolder]), or settling into its new
 * place in the list ([slot]). [topLeft] is where it was let go, in root coordinates.
 */
internal class Landing(
    val item: LibraryItem,
    val topLeft: Offset,
    val size: Size,
    val intoFolder: Long?,
    val slot: LibraryItemKey?,
    /** Whether it was already shrunk by hovering a folder, so the flight starts from that look. */
    val intoHover: Boolean,
) {
    val key: LibraryItemKey get() = item.key
}

/** A site or folder drawn as a card (the lifted copy and the landing copy use it). */
@Composable
internal fun ItemVisual(item: LibraryItem, folderCount: (Long) -> Int, modifier: Modifier = Modifier) {
    when (item) {
        is LibraryItem.OfSite -> SiteCard(item.site, onOpen = {}, onFavorite = {}, onSettings = {}, modifier = modifier)
        is LibraryItem.OfFolder -> FolderCard(
            item.folder, count = folderCount(item.folder.id), hover = false, pop = 0, onOpen = {}, onMore = {}, modifier = modifier,
        )
    }
}

/**
 * Plays the landing: into a folder the card shrinks and fades toward the folder icon (about 250 ms, fast-out-slow-in),
 * then [onDone] says it played so the folder can pop; for a reorder it glides to its slot. Both targets are read every
 * frame, since the list is moving as the data lands. With animations off it finishes at once. The write was already
 * started, so this only draws.
 */
@Composable
internal fun LandingCard(landing: Landing, drag: DragState, folderCount: (Long) -> Int, onDone: (played: Boolean) -> Unit) {
    val animate = animationsEnabled()
    val progress = remember(landing) { Animatable(0f) }
    val into = landing.intoFolder != null
    LaunchedEffect(landing) {
        if (animate) progress.animateTo(1f, tween(if (into) 250 else 160, easing = FastOutSlowInEasing))
        onDone(animate)
    }
    if (!animate) return
    val density = LocalDensity.current
    val startScale = if (landing.intoHover) 0.9f else 1f
    val startAlpha = if (landing.intoHover) 0.75f else 0.92f
    val from = landing.topLeft - drag.origin
    ItemVisual(
        landing.item, folderCount,
        Modifier
            .offset {
                val half = Offset(landing.size.width / 2f, landing.size.height / 2f)
                val target = if (into) {
                    drag.folderIcons[landing.intoFolder]?.center?.minus(drag.origin)?.minus(half) ?: from
                } else {
                    landing.slot?.let { drag.cardBounds(it) }?.topLeft?.minus(drag.origin) ?: from
                }
                val p = lerp(from, target, progress.value)
                IntOffset(p.x.roundToInt(), p.y.roundToInt())
            }
            .width(with(density) { landing.size.width.toDp() })
            .graphicsLayer {
                val p = progress.value
                scaleX = if (into) lerp(startScale, 0.15f, p) else lerp(startScale, 1f, p)
                scaleY = scaleX
                alpha = if (into) lerp(startAlpha, 0f, p) else lerp(startAlpha, 1f, p)
                shadowElevation = 12.dp.toPx() * (1f - p)
            },
    )
}
