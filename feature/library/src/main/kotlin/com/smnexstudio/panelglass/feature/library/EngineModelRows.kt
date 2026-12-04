package com.smnexstudio.panelglass.feature.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.smnexstudio.panelglass.core.model.EngineFailure
import com.smnexstudio.panelglass.core.model.EngineId
import com.smnexstudio.panelglass.core.model.NetworkKind
import com.smnexstudio.panelglass.core.model.Settings
import com.smnexstudio.panelglass.core.ui.CardDivider
import com.smnexstudio.panelglass.core.ui.CheckDisc
import com.smnexstudio.panelglass.core.ui.ChoiceSheet
import com.smnexstudio.panelglass.core.ui.Radii
import com.smnexstudio.panelglass.core.ui.TextAction
import com.smnexstudio.panelglass.core.ui.TokenCard
import com.smnexstudio.panelglass.core.ui.Tokens
import com.smnexstudio.panelglass.core.ui.ValueRow
import com.smnexstudio.panelglass.core.ui.R as UiR

/**
 * The Engine and Model rows of a site (the add dialog and the settings sheet). A null [engineId] or [model] means "follow
 * Settings" and shows as "Default (...)"; picking the Settings value again stores null, and changing the engine clears
 * the model (it belongs to the engine). An engine without a saved key shows a hint but stays selectable.
 */
@Composable
fun EngineModelRows(
    engineId: EngineId?,
    model: String?,
    settings: Settings,
    keys: Set<EngineId>,
    choices: ModelChoices,
    onEngine: (EngineId?) -> Unit,
    onModel: (String?) -> Unit,
    onLoadModels: (EngineId) -> Unit,
) {
    val effective = engineId ?: settings.engineId
    var pickEngine by remember { mutableStateOf(false) }
    var pickModel by remember { mutableStateOf(false) }

    TokenCard {
        ValueRow(
            stringResource(UiR.string.site_engine),
            engineId?.displayName ?: stringResource(UiR.string.site_default_value, settings.engineId.displayName),
            onClick = { pickEngine = true },
        )
        if (effective.hasModel) {
            CardDivider()
            ValueRow(
                stringResource(UiR.string.site_model),
                model ?: stringResource(UiR.string.site_default_value, settings.modelFor(effective)),
                onClick = { onLoadModels(effective); pickModel = true },
            )
        }
    }
    if (effective.needsKey && effective !in keys) {
        Text(
            stringResource(UiR.string.site_engine_needs_key),
            style = MaterialTheme.typography.bodySmall, color = Tokens.Error,
            modifier = Modifier.padding(start = 4.dp, top = 6.dp),
        )
    }

    if (pickEngine) {
        val options = listOf<EngineId?>(null) + EngineId.entries.filter { it.offered }
        val defaultLabel = stringResource(UiR.string.site_default_value, settings.engineId.displayName)
        ChoiceSheet(
            stringResource(UiR.string.site_engine), options, engineId, { it?.displayName ?: defaultLabel },
            // The model belongs to the engine: a new engine starts on its own default.
            onPick = { picked ->
                val next = picked?.takeIf { it != settings.engineId }
                if (next != engineId) { onEngine(next); onModel(null) }
            },
            onDismiss = { pickEngine = false },
        )
    }
    if (pickModel) {
        ModelSheet(
            selected = model,
            default = settings.modelFor(effective),
            choices = choices,
            onPick = { picked -> onModel(picked?.takeIf { it != settings.modelFor(effective) }) },
            onDismiss = { pickModel = false },
        )
    }
}

/**
 * The models to choose from for one engine: "Default (...)" first, the one saved (even when no list has it), then the
 * listed ids (a Gemini list can fail), and a field for any other id typed by hand.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModelSheet(
    selected: String?,
    default: String,
    choices: ModelChoices,
    onPick: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Tokens.Card) {
        LazyColumn(Modifier.padding(horizontal = 16.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp)) {
            item {
                Text(
                    stringResource(UiR.string.site_model), style = MaterialTheme.typography.titleLarge, color = Tokens.Ink,
                    modifier = Modifier.padding(start = 4.dp, bottom = 8.dp),
                )
            }
            item { ModelOption(stringResource(UiR.string.site_default_value, default), selected == null) { onPick(null); onDismiss() } }
            if (choices.loading) item { Note(stringResource(UiR.string.key_models_loading), Tokens.InkSoft) }
            choices.error?.let { item { Note(modelsErrorText(it), Tokens.Error) } }
            val listed = (listOfNotNull(selected) + choices.models).distinct().filter { it != default }
            items(listed) { id ->
                ModelOption(id, id == selected) { onPick(id); onDismiss() }
            }
            item { TypedModel(selected.orEmpty()) { onPick(it); onDismiss() } }
        }
    }
}

/** A model id typed by hand: the same free field Settings has. Blank is ignored. */
@Composable
private fun TypedModel(initial: String, onUse: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    val use = { text.trim().takeIf { it.isNotEmpty() }?.let(onUse); Unit }
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = text, onValueChange = { text = it }, label = { Text(stringResource(UiR.string.site_model)) }, singleLine = true,
            modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done, autoCorrectEnabled = false),
            keyboardActions = KeyboardActions(onDone = { use() }),
        )
        TextAction(stringResource(UiR.string.action_save), if (text.isBlank()) Tokens.InkFaint else Tokens.SkyDeep, onClick = { use() })
    }
}

@Composable
private fun ModelOption(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(Radii.row))
            .background(if (selected) Tokens.YellowTint else Color.Transparent)
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, color = Tokens.Ink, modifier = Modifier.weight(1f))
        CheckDisc(selected)
    }
}

@Composable
private fun Note(text: String, color: Color) =
    Text(text, style = MaterialTheme.typography.bodySmall, color = color, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp))

@Composable
private fun modelsErrorText(f: EngineFailure): String = when {
    f is EngineFailure.MissingKey -> stringResource(UiR.string.key_models_error_key)
    f is EngineFailure.Network && f.kind == NetworkKind.UNREACHABLE -> stringResource(UiR.string.key_models_error_network, EngineId.GEMINI.displayName)
    else -> stringResource(UiR.string.key_models_error)
}
