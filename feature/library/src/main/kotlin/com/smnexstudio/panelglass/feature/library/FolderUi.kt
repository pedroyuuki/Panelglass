package com.smnexstudio.panelglass.feature.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.material3.IconButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import android.provider.Settings
import com.smnexstudio.panelglass.core.ui.Radii
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smnexstudio.panelglass.core.data.repo.FolderNameProblem
import com.smnexstudio.panelglass.core.model.AppTheme
import com.smnexstudio.panelglass.core.model.Folder
import com.smnexstudio.panelglass.core.ui.ChoiceSheet
import com.smnexstudio.panelglass.core.ui.Jakarta
import com.smnexstudio.panelglass.core.ui.LocalAppTheme
import com.smnexstudio.panelglass.core.ui.PanelCard
import com.smnexstudio.panelglass.core.ui.PrimaryPill
import com.smnexstudio.panelglass.core.ui.StickerDialog
import com.smnexstudio.panelglass.core.ui.TextAction
import com.smnexstudio.panelglass.core.ui.Tokens
import com.smnexstudio.panelglass.core.ui.ValueRow
import kotlinx.coroutines.launch
import com.smnexstudio.panelglass.core.ui.R as UiR

/** Whether the system plays animations: false when the user set the animator duration scale to 0 (reduced motion). */
@Composable
internal fun animationsEnabled(): Boolean {
    val resolver = LocalContext.current.contentResolver
    return remember(resolver) { Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f }
}

/**
 * A folder in the list: icon, name, how many sites it holds, and a "more" button for rename / delete.
 * While a lifted site is over it ([hover]) it grows a little, takes a yellow tint and border and opens its icon with a
 * wiggle; when a site lands in it ([pop] counts the landings) it gives one bouncy pop.
 */
@Composable
internal fun FolderCard(
    folder: Folder,
    count: Int,
    hover: Boolean,
    pop: Int,
    onOpen: () -> Unit,
    onMore: () -> Unit,
    modifier: Modifier = Modifier,
    iconModifier: Modifier = Modifier,
) {
    val theme = LocalAppTheme.current
    val animate = animationsEnabled()
    val shape = RoundedCornerShape(Radii.card)
    val bouncy = spring<Float>(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium)
    val grow by animateFloatAsState(if (hover) 1.04f else 1f, if (animate) bouncy else snap(), label = "folderGrow")
    val tint by animateFloatAsState(if (hover) 1f else 0f, if (animate) tween(140) else snap(), label = "folderTint")
    val iconGrow by animateFloatAsState(if (hover) 1.18f else 1f, if (animate) bouncy else snap(), label = "folderIconGrow")
    val popScale = remember { Animatable(1f) }
    val wiggle = remember { Animatable(0f) }
    // Only a landing that happens while this card is shown pops: a card entering composition starts "handled".
    var handled by remember { mutableIntStateOf(pop) }
    LaunchedEffect(pop) {
        if (pop > handled) {
            handled = pop
            if (animate) {
            popScale.animateTo(1.08f, tween(90))
            popScale.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium))
            }
        }
    }
    LaunchedEffect(hover) {
        if (hover && animate) {
            wiggle.animateTo(-14f, tween(80))
            wiggle.animateTo(0f, spring(dampingRatio = Spring.DampingRatioHighBouncy, stiffness = Spring.StiffnessLow))
        }
    }
    val inset = if (theme == AppTheme.PAPER_INK) 0.dp else 16.dp
    Box(modifier.graphicsLayer { scaleX = grow * popScale.value; scaleY = grow * popScale.value }) {
        PanelCard(onClick = onOpen) {
            Icon(
                if (hover) Icons.Filled.FolderOpen else Icons.Filled.Folder, contentDescription = null,
                modifier = iconModifier.size(44.dp).padding(6.dp).graphicsLayer { scaleX = iconGrow; scaleY = iconGrow; rotationZ = wiggle.value },
                tint = Tokens.SkyDeep,
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    folder.name,
                    fontFamily = if (theme == AppTheme.PAPER_INK) androidx.compose.ui.text.font.FontFamily.Serif else Jakarta,
                    fontWeight = FontWeight.W700, fontSize = 15.sp, color = Tokens.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    pluralStringResource(UiR.plurals.folder_count, count, count),
                    fontFamily = Jakarta, fontWeight = FontWeight.W500, fontSize = 12.5.sp, color = Tokens.InkSoft,
                )
            }
            IconButton(onClick = onMore, modifier = Modifier.size(40.dp)) {
                Icon(Icons.Filled.MoreVert, contentDescription = stringResource(UiR.string.cd_more), modifier = Modifier.size(20.dp), tint = Tokens.InkFaint)
            }
        }
        // The overlay sits on top of the card and takes no touches.
        if (tint > 0f) Box(
            Modifier.matchParentSize().padding(horizontal = inset, vertical = 4.dp)
                .graphicsLayer { alpha = tint }
                .clip(shape).background(Tokens.YellowTint.copy(alpha = 0.6f)).border(2.dp, Tokens.Yellow, shape),
        )
    }
}

/** The "take it out of the folder" target shown at the top while a site from inside a folder is lifted. */
@Composable
internal fun RootDropRow(highlighted: Boolean, modifier: Modifier = Modifier) {
    Box(
        modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).height(54.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (highlighted) Tokens.Yellow else Tokens.YellowTint),
        contentAlignment = Alignment.Center,
    ) {
        Text(stringResource(UiR.string.folder_remove_drop), fontFamily = Jakarta, fontWeight = FontWeight.W700, fontSize = 14.sp, color = if (highlighted) Tokens.OnYellow else Tokens.Ink)
    }
}

private fun FolderNameProblem?.message(taken: String): String? = if (this == FolderNameProblem.TAKEN) taken else null

/** Asks for a name; the folder is created only if [onCreate] reports no problem, otherwise the reason is shown. */
@Composable
internal fun NewFolderDialog(onDismiss: () -> Unit, onCreate: suspend (String) -> FolderNameProblem?) {
    var name by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf<FolderNameProblem?>(null) }
    val scope = rememberCoroutineScope()
    val taken = stringResource(UiR.string.folder_name_taken)
    StickerDialog(onDismiss) {
        Text(stringResource(UiR.string.folder_name), fontFamily = Jakarta, fontWeight = FontWeight.W800, fontSize = 20.sp, color = Tokens.Ink)
        Spacer(Modifier.height(14.dp))
        TokenField(name, { name = it; problem = null }, stringResource(UiR.string.folder_name))
        problem.message(taken)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Tokens.Error, modifier = Modifier.padding(top = 6.dp)) }
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            TextAction(stringResource(UiR.string.action_cancel), Tokens.InkSoft, onDismiss)
            Spacer(Modifier.width(8.dp))
            PrimaryPill(
                stringResource(UiR.string.action_add).uppercase(), enabled = name.isNotBlank(), letterSpaced = true,
                onClick = { scope.launch { problem = onCreate(name); if (problem == null) onDismiss() } },
            )
        }
    }
}

/** Rename or delete [folder]. Deleting asks first; its sites go back to the main list. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FolderSheet(
    folder: Folder,
    onDismiss: () -> Unit,
    onRename: suspend (String) -> FolderNameProblem?,
    onDelete: () -> Unit,
) {
    var name by remember(folder.id) { mutableStateOf(folder.name) }
    var problem by remember(folder.id) { mutableStateOf<FolderNameProblem?>(null) }
    var confirming by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val taken = stringResource(UiR.string.folder_name_taken)
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Tokens.Card) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            Text(stringResource(UiR.string.folder_rename), style = MaterialTheme.typography.titleLarge, color = Tokens.Ink)
            Spacer(Modifier.height(12.dp))
            TokenField(name, { name = it; problem = null }, stringResource(UiR.string.folder_name))
            problem.message(taken)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Tokens.Error, modifier = Modifier.padding(top = 6.dp)) }
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                TextAction(stringResource(UiR.string.folder_delete), Tokens.Error) { confirming = true }
                Spacer(Modifier.width(8.dp))
                PrimaryPill(
                    stringResource(UiR.string.action_save).uppercase(), enabled = name.isNotBlank(), letterSpaced = true,
                    onClick = { scope.launch { problem = onRename(name); if (problem == null) onDismiss() } },
                )
            }
        }
    }
    if (confirming) StickerDialog({ confirming = false }) {
        Text(stringResource(UiR.string.folder_delete), fontFamily = Jakarta, fontWeight = FontWeight.W800, fontSize = 20.sp, color = Tokens.Ink)
        Spacer(Modifier.height(8.dp))
        Text(stringResource(UiR.string.folder_delete_body), style = MaterialTheme.typography.bodyMedium, color = Tokens.InkSoft)
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            TextAction(stringResource(UiR.string.action_cancel), Tokens.InkSoft) { confirming = false }
            Spacer(Modifier.width(8.dp))
            TextAction(stringResource(UiR.string.action_delete), Tokens.Error) { confirming = false; onDelete(); onDismiss() }
        }
    }
}

/** The gear sheet's "Pasta" row: the current folder (or none) and a list to move the site to another. */
@Composable
internal fun FolderPicker(folders: List<Folder>, selected: Long?, onPick: (Long?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val none = stringResource(UiR.string.folder_none)
    val byId = folders.associateBy { it.id }
    ValueRow(stringResource(UiR.string.site_folder), selected?.let { byId[it]?.name } ?: none, onClick = { open = true })
    if (open) ChoiceSheet(
        title = stringResource(UiR.string.site_folder),
        options = listOf<Long?>(null) + folders.map { it.id },
        selected = selected,
        render = { id -> id?.let { byId[it]?.name } ?: none },
        onPick = onPick,
        onDismiss = { open = false },
    )
}
