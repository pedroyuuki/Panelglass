package com.smnexstudio.panelglass.feature.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import android.text.format.DateUtils
import androidx.compose.foundation.lazy.LazyColumn
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.smnexstudio.panelglass.core.ui.R as UiR
import com.smnexstudio.panelglass.core.ui.uiName
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.Image
import androidx.compose.ui.res.painterResource
import com.smnexstudio.panelglass.core.model.EngineId
import com.smnexstudio.panelglass.core.model.Folder
import com.smnexstudio.panelglass.core.model.Lang
import com.smnexstudio.panelglass.core.model.Settings
import com.smnexstudio.panelglass.core.model.Site
import com.smnexstudio.panelglass.core.model.WebUrl
import com.smnexstudio.panelglass.core.ui.CardDivider
import com.smnexstudio.panelglass.core.ui.ChoiceSheet
import com.smnexstudio.panelglass.core.ui.DashedRow
import com.smnexstudio.panelglass.core.ui.IconTile
import com.smnexstudio.panelglass.core.ui.Jakarta
import com.smnexstudio.panelglass.core.ui.PrimaryPill
import com.smnexstudio.panelglass.core.ui.SearchField
import com.smnexstudio.panelglass.core.ui.SectionLabel
import com.smnexstudio.panelglass.core.ui.StickerDialog
import com.smnexstudio.panelglass.core.ui.TextAction
import com.smnexstudio.panelglass.core.ui.ToggleCardRow
import com.smnexstudio.panelglass.core.ui.TokenCard
import com.smnexstudio.panelglass.core.ui.Tokens
import com.smnexstudio.panelglass.core.ui.ValueRow

import com.smnexstudio.panelglass.core.ui.LocalAppTheme
import com.smnexstudio.panelglass.core.ui.PanelCard
import com.smnexstudio.panelglass.core.ui.themeBackground
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.graphics.Color

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    onOpen: (url: String) -> Unit,
    /** A saved site: the reader opens where it left off (or at the site's address) with that site's settings. */
    onOpenSite: (Site) -> Unit,
    vm: LibraryViewModel = hiltViewModel(),
) {
    val sites by vm.siteList.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val theme = LocalAppTheme.current
    var query by remember { mutableStateOf("") }
    var adding by remember { mutableStateOf(false) }
    var configuring by remember { mutableStateOf<Site?>(null) }
    val keys by vm.keys.collectAsStateWithLifecycle()
    val choices by vm.modelChoices.collectAsStateWithLifecycle()

    val folders by vm.folders.collectAsStateWithLifecycle()
    val openId by vm.openFolderId.collectAsStateWithLifecycle()
    var newFolder by remember { mutableStateOf(false) }
    var editingFolder by remember { mutableStateOf<Folder?>(null) }
    val drag = remember { DragState() }
    val list = rememberLazyListState()
    val haptic = LocalHapticFeedback.current
    val searching = query.isNotBlank()
    val openFolder = openId?.let { id -> folders.firstOrNull { it.id == id } }
    BackHandler(enabled = openId != null && !searching) { vm.openFolder(null) }

    val filtered = if (query.isBlank()) sites else sites.filter { it.name.contains(query, true) || it.host.contains(query, true) }

    // A search lists matching sites from every folder; otherwise the open folder's sites, or those outside any folder.
    val visible = when {
        searching -> filtered
        openId != null -> sites.filter { it.folderId == openId }
        else -> sites.filter { it.folderId == null }
    }

    Column(Modifier.fillMaxSize().themeBackground(theme)) {
        when (theme) {
            com.smnexstudio.panelglass.core.model.AppTheme.PAPER_INK -> {
                Row(
                    Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Image(
                        painter = painterResource(com.smnexstudio.panelglass.core.ui.R.drawable.ic_panelglass_logo),
                        contentDescription = stringResource(UiR.string.cd_logo),
                        modifier = Modifier.size(40.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            "Panelglass",
                            fontFamily = androidx.compose.ui.text.font.FontFamily.Serif,
                            fontWeight = FontWeight.W800,
                            fontSize = 26.sp,
                            color = Tokens.Ink,
                        )
                        Text(
                            stringResource(UiR.string.library_subtitle),
                            fontFamily = Jakarta,
                            fontSize = 13.sp,
                            color = Tokens.InkFaint,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }
            }
            else -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Image(
                        painter = painterResource(com.smnexstudio.panelglass.core.ui.R.drawable.ic_panelglass_logo),
                        contentDescription = stringResource(UiR.string.cd_logo),
                        modifier = Modifier.size(36.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        "Panelglass",
                        fontFamily = Jakarta,
                        fontWeight = FontWeight.W800,
                        fontSize = 22.sp,
                        color = Tokens.Ink,
                    )
                }
            }
        }
        SearchField(
            value = query, onValueChange = { query = it }, placeholder = stringResource(UiR.string.library_search),
            onGo = { if (looksLikeUrl(query)) onOpen(query) },
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
        Box(
            Modifier.fillMaxSize().dragArea(drag).dragToFolder(
                drag,
                onLift = { haptic.performHapticFeedback(HapticFeedbackType.LongPress) },
                onDrop = { siteId, target -> vm.moveToFolder(siteId, (target as? DropTarget.Folder)?.id) },
            ),
        ) {
            LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp)) {
                if (openId != null && !searching) {
                    item(key = "header") { FolderHeader(openFolder?.name.orEmpty(), onBack = { vm.openFolder(null) }) }
                } else {
                    item(key = "label") { SectionLabel(stringResource(UiR.string.library_all_sites)) }
                }
                if (openId == null && !searching) {
                    items(folders, key = { "f" + it.id }) { f ->
                        FolderCard(
                            f, count = sites.count { it.folderId == f.id }, highlighted = drag.hover == DropTarget.Folder(f.id),
                            onOpen = { vm.openFolder(f.id) }, onLong = { editingFolder = f },
                            modifier = Modifier.asDropTarget(drag, DropTarget.Folder(f.id)),
                        )
                    }
                    item(key = "newFolder") { DashedRow(stringResource(UiR.string.folder_new), onClick = { newFolder = true }, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
                }
                item(key = "add") { DashedRow(stringResource(UiR.string.library_add_site_row), onClick = { adding = true }, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
                items(visible, key = { "a" + it.id }) { s ->
                    SiteCard(
                        s, onOpen = { onOpenSite(s) }, onFavorite = { vm.toggleFavorite(s) }, onSettings = { configuring = s },
                        modifier = Modifier.liftable(drag, s.id).alpha(if (drag.draggingId == s.id) 0.35f else 1f),
                    )
                }
                if (sites.isEmpty()) item(key = "empty") {
                    Text(
                        stringResource(UiR.string.library_empty),
                        style = MaterialTheme.typography.bodySmall, color = Tokens.InkSoft,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
            AutoScrollWhileDragging(drag, list)
            if (drag.draggingId != null && openId != null && !searching) RootDropRow(drag.hover == DropTarget.Root, Modifier.align(Alignment.TopCenter).asDropTarget(drag, DropTarget.Root))
            val lifted = sites.firstOrNull { it.id == drag.draggingId }
            if (lifted != null) {
                val density = LocalDensity.current
                SiteCard(
                    lifted, onOpen = {}, onFavorite = {}, onSettings = {},
                    modifier = Modifier
                        .offset { IntOffset((drag.pointer.x - drag.origin.x - drag.grab.x).roundToInt(), (drag.pointer.y - drag.origin.y - drag.grab.y).roundToInt()) }
                        .width(with(density) { drag.cardSize.width.toDp() })
                        .graphicsLayer { alpha = 0.92f; shadowElevation = 12.dp.toPx() },
                )
            }
        }
    }

    if (newFolder) NewFolderDialog(onDismiss = { newFolder = false }, onCreate = vm::createFolder)
    editingFolder?.let { f ->
        FolderSheet(f, onDismiss = { editingFolder = null }, onRename = { vm.renameFolder(f.id, it) }, onDelete = { vm.deleteFolder(f.id) })
    }

    if (adding) AddSiteDialog(
        initialUrl = if (looksLikeUrl(query)) query else "",
        settings = settings,
        keys = keys,
        choices = choices,
        onLoadModels = vm::loadModels,
        onDismiss = { adding = false },
    ) { n, u, src, tgt, engine, model ->
        // Only what differs from Settings is pinned to the site; otherwise it follows Settings.
        vm.add(n, u, src.takeIf { it != settings.defaultSourceLang }, tgt.takeIf { it != settings.defaultTargetLang }, engine, model, folderId = openId)
        adding = false
    }

    configuring?.let { site -> SiteSettingsSheet(site, vm, onDismiss = { configuring = null }) }
}

/** The per-site settings in a bottom sheet, wired to [vm]; shared by the Sites and Favorites screens. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SiteSettingsSheet(site: Site, vm: LibraryViewModel, onDismiss: () -> Unit) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val keys by vm.keys.collectAsStateWithLifecycle()
    val choices by vm.modelChoices.collectAsStateWithLifecycle()
    val folders by vm.folders.collectAsStateWithLifecycle()
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Tokens.Card) {
        SiteConfigSheet(
            site = site,
            settings = settings,
            keys = keys,
            choices = choices,
            folders = folders,
            onMoveToFolder = { vm.moveToFolder(site.id, it) },
            onLoadModels = vm::loadModels,
            onSave = { vm.saveFromSheet(it); onDismiss() },
            onRestart = { vm.restartReading(site); onDismiss() },
            onDelete = { vm.delete(site); onDismiss() },
        )
    }
}

internal fun looksLikeUrl(s: String) = WebUrl.https(s) != null

/** Theme-styled site row/card. */
@Composable
internal fun SiteCard(site: Site, onOpen: () -> Unit, onFavorite: () -> Unit, onSettings: () -> Unit, modifier: Modifier = Modifier) {
    val theme = LocalAppTheme.current
    PanelCard(modifier = modifier, onClick = onOpen) {
        IconTile(site.name, size = 44, radius = 12)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                site.name,
                fontFamily = if (theme == com.smnexstudio.panelglass.core.model.AppTheme.PAPER_INK) androidx.compose.ui.text.font.FontFamily.Serif else Jakarta,
                fontWeight = FontWeight.W700,
                fontSize = 15.sp,
                color = Tokens.Ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                site.host,
                fontFamily = Jakarta,
                fontWeight = FontWeight.W500,
                fontSize = 12.5.sp,
                color = Tokens.InkSoft,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            site.lastTitle?.let { saved -> saved.ifBlank { Site.hostOf(site.lastUrl.orEmpty()) }.takeIf { it.isNotBlank() } }?.let { title ->
                Text(
                    site.lastReadAt?.let { stringResource(UiR.string.site_last_read, title, relativeTime(it)) } ?: title,
                    fontFamily = Jakarta,
                    fontWeight = FontWeight.W500,
                    fontSize = 12.sp,
                    color = Tokens.InkFaint,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (theme == com.smnexstudio.panelglass.core.model.AppTheme.PAPER_INK && site.favorite) {
            Box(
                Modifier
                    .padding(end = 4.dp)
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF3A4562)),
            )
        }
        IconButton(onClick = onFavorite, modifier = Modifier.size(40.dp)) {
            Icon(
                if (site.favorite) Icons.Filled.Star else Icons.Outlined.StarBorder,
                contentDescription = stringResource(if (site.favorite) UiR.string.cd_unfavorite else UiR.string.cd_favorite),
                modifier = Modifier.size(20.dp),
                tint = if (site.favorite) {
                    if (theme == com.smnexstudio.panelglass.core.model.AppTheme.PAPER_INK) Color(0xFF3A4562) else Tokens.Orange
                } else Tokens.InkFaint,
            )
        }
        IconButton(onClick = onSettings, modifier = Modifier.size(40.dp)) {
            Icon(
                Icons.Outlined.Settings,
                contentDescription = stringResource(UiR.string.cd_site_settings),
                modifier = Modifier.size(20.dp),
                tint = Tokens.InkFaint,
            )
        }
    }
}

private fun relativeTime(at: Long): String =
    DateUtils.getRelativeTimeSpanString(at, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()

/** Kept for History, which shows the host's initial next to each visit. */
@Composable
fun InitialsTile(name: String, size: Int = 36) = IconTile(name, size = size, radius = 10)

@Composable
private fun AddSiteDialog(
    initialUrl: String,
    settings: Settings,
    keys: Set<EngineId>,
    choices: ModelChoices,
    onLoadModels: (EngineId) -> Unit,
    onDismiss: () -> Unit,
    onAdd: (String, String, Lang, Lang, EngineId?, String?) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf(initialUrl) }
    var src by remember { mutableStateOf(settings.defaultSourceLang) }
    var tgt by remember { mutableStateOf(settings.defaultTargetLang) }
    var engine by remember { mutableStateOf<EngineId?>(null) }
    var model by remember { mutableStateOf<String?>(null) }
    var pickSrc by remember { mutableStateOf(false) }
    var pickTgt by remember { mutableStateOf(false) }

    StickerDialog(onDismiss) {
        Text(stringResource(UiR.string.site_add_title), fontFamily = Jakarta, fontWeight = FontWeight.W800, fontSize = 20.sp, color = Tokens.Ink)
        Spacer(Modifier.height(14.dp))
        TokenField(url, { url = it }, stringResource(UiR.string.site_url))
        Spacer(Modifier.height(8.dp))
        TokenField(name, { name = it }, stringResource(UiR.string.site_name_optional))
        Spacer(Modifier.height(10.dp))
        SectionLabel(stringResource(UiR.string.section_translation), Modifier.padding(bottom = 4.dp), inset = 0.dp)
        TokenCard {
            ValueRow(stringResource(UiR.string.lang_translate_from), src.uiName(), onClick = { pickSrc = true })
            CardDivider()
            ValueRow(stringResource(UiR.string.lang_translate_to), tgt.uiName(), onClick = { pickTgt = true })
        }
        Spacer(Modifier.height(8.dp))
        EngineModelRows(engine, model, settings, keys, choices, onEngine = { engine = it }, onModel = { model = it }, onLoadModels = onLoadModels)
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            TextAction(stringResource(UiR.string.action_cancel), Tokens.InkSoft, onDismiss)
            Spacer(Modifier.width(8.dp))
            PrimaryPill(stringResource(UiR.string.action_add).uppercase(), enabled = looksLikeUrl(url), letterSpaced = true, onClick = { onAdd(name, url, src, tgt, engine, model) })
        }
    }

    if (pickSrc) ChoiceSheet(stringResource(UiR.string.lang_source), Lang.sourceChoices, src, { it.uiName() }, onPick = { src = it }, onDismiss = { pickSrc = false })
    if (pickTgt) ChoiceSheet(stringResource(UiR.string.lang_target), Lang.targetChoices, tgt, { it.uiName() }, onPick = { tgt = it }, onDismiss = { pickTgt = false })
}

@Composable
internal fun TokenField(value: String, onChange: (String) -> Unit, label: String) {
    OutlinedTextField(
        value = value, onValueChange = onChange, label = { Text(label) }, singleLine = true,
        shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth(),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Tokens.Ink, unfocusedBorderColor = Tokens.Border, focusedTextColor = Tokens.Ink, unfocusedTextColor = Tokens.Ink,
            cursorColor = Tokens.Ink, focusedLabelColor = Tokens.InkSoft, unfocusedLabelColor = Tokens.InkFaint,
        ),
    )
}

/** Per-site settings: name, url, languages, engine and model, favorite, ad-block; restart reading and delete. */
@Composable
fun SiteConfigSheet(
    site: Site,
    settings: Settings,
    keys: Set<EngineId>,
    choices: ModelChoices,
    folders: List<Folder>,
    onMoveToFolder: (Long?) -> Unit,
    onLoadModels: (EngineId) -> Unit,
    onSave: (Site) -> Unit,
    onRestart: () -> Unit,
    onDelete: () -> Unit,
) {
    var draft by remember(site) { mutableStateOf(site) }
    var name by remember(site) { mutableStateOf(site.name) }
    var url by remember(site) { mutableStateOf(site.url) }
    // Moving is immediate (not part of Save), so the row keeps its own copy of where the site is.
    var folderId by remember(site) { mutableStateOf(site.folderId) }
    var pickSrc by remember { mutableStateOf(false) }
    var pickTgt by remember { mutableStateOf(false) }

    val srcDisplay = draft.sourceLang?.uiName() ?: stringResource(UiR.string.lang_default, settings.defaultSourceLang.uiName())
    val tgtDisplay = draft.targetLang?.uiName() ?: stringResource(UiR.string.lang_default, settings.defaultTargetLang.uiName())

    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
        Text(stringResource(UiR.string.site_settings), style = MaterialTheme.typography.titleLarge, color = Tokens.Ink)
        Text(site.host, style = MaterialTheme.typography.bodySmall, color = Tokens.InkSoft)
        Spacer(Modifier.height(12.dp))
        TokenField(name, { name = it }, stringResource(UiR.string.site_name))
        Spacer(Modifier.height(8.dp))
        TokenField(url, { url = it }, stringResource(UiR.string.site_url))
        SectionLabel(stringResource(UiR.string.section_translation), inset = 0.dp)
        TokenCard {
            ValueRow(stringResource(UiR.string.lang_translate_from), srcDisplay, onClick = { pickSrc = true })
            CardDivider()
            ValueRow(stringResource(UiR.string.lang_translate_to), tgtDisplay, onClick = { pickTgt = true })
        }
        Spacer(Modifier.height(8.dp))
        EngineModelRows(
            draft.engineId, draft.model, settings, keys, choices,
            onEngine = { draft = draft.copy(engineId = it) },
            onModel = { draft = draft.copy(model = it) },
            onLoadModels = onLoadModels,
        )
        SectionLabel(stringResource(UiR.string.section_browsing), inset = 0.dp)
        TokenCard {
            FolderPicker(folders, folderId) { folderId = it; onMoveToFolder(it) }
            CardDivider()
            ToggleCardRow(stringResource(UiR.string.site_favorite), draft.favorite) { draft = draft.copy(favorite = it) }
            CardDivider()
            ToggleCardRow(stringResource(UiR.string.block_ads), draft.adBlockEnabled) { draft = draft.copy(adBlockEnabled = it) }
        }
        if (site.hasProgress) {
            Spacer(Modifier.height(8.dp))
            TextAction(stringResource(UiR.string.site_restart), Tokens.SkyDeep, onRestart)
        }
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            TextAction(stringResource(UiR.string.action_delete), Tokens.Error, onDelete)
            Spacer(Modifier.width(8.dp))
            PrimaryPill(stringResource(UiR.string.action_save).uppercase(), letterSpaced = true, onClick = { onSave(draft.copy(name = name.trim().ifEmpty { site.name }, url = WebUrl.https(url) ?: site.url)) })
        }
    }

    if (pickSrc) ChoiceSheet(stringResource(UiR.string.lang_source), Lang.sourceChoices, draft.sourceLang ?: settings.defaultSourceLang, { it.uiName() }, onPick = { draft = draft.copy(sourceLang = it.takeIf { l -> l != settings.defaultSourceLang }) }, onDismiss = { pickSrc = false })
    if (pickTgt) ChoiceSheet(stringResource(UiR.string.lang_target), Lang.targetChoices, draft.targetLang ?: settings.defaultTargetLang, { it.uiName() }, onPick = { draft = draft.copy(targetLang = it.takeIf { l -> l != settings.defaultTargetLang }) }, onDismiss = { pickTgt = false })
}

/** The open folder's heading: "‹ Name", back to the library root. */
@Composable
private fun FolderHeader(name: String, onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 16.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(UiR.string.cd_back), tint = Tokens.Ink)
        }
        Text(name, style = MaterialTheme.typography.titleLarge, color = Tokens.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
