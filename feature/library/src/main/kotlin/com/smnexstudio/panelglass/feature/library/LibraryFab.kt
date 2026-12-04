package com.smnexstudio.panelglass.feature.library

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smnexstudio.panelglass.core.model.AppTheme
import com.smnexstudio.panelglass.core.ui.Jakarta
import com.smnexstudio.panelglass.core.ui.LocalAppTheme
import com.smnexstudio.panelglass.core.ui.Tokens
import com.smnexstudio.panelglass.core.ui.R as UiR

/**
 * The "+" button at the bottom-right of the Sites tab. At the root it opens a small speed dial (a scrim and two labelled
 * actions rising above it, the "+" turning into an "x"); inside a folder ([addsDirectly]) it adds a site at once.
 * Hidden while a card is being dragged.
 */
@Composable
internal fun LibraryFab(
    visible: Boolean,
    addsDirectly: Boolean,
    onAddSite: () -> Unit,
    onNewFolder: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var open by remember { mutableStateOf(false) }
    val expanded = open && visible && !addsDirectly
    val animate = animationsEnabled()
    val rotation by animateFloatAsState(if (expanded) 45f else 0f, if (animate) tween(180) else tween(0), label = "fabRotation")
    BackHandler(enabled = expanded) { open = false }
    Box(modifier.fillMaxSize()) {
        AnimatedVisibility(expanded, enter = fadeIn(tween(if (animate) 150 else 0)), exit = fadeOut(tween(if (animate) 120 else 0))) {
            Box(
                Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.32f))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { open = false },
            )
        }
        AnimatedVisibility(
            visible, modifier = Modifier.align(Alignment.BottomEnd),
            enter = scaleIn(tween(if (animate) 160 else 0)) + fadeIn(), exit = scaleOut(tween(if (animate) 120 else 0)) + fadeOut(),
        ) {
            Column(Modifier.padding(end = 16.dp, bottom = 16.dp), horizontalAlignment = Alignment.End) {
                AnimatedVisibility(
                    expanded,
                    enter = fadeIn(tween(if (animate) 160 else 0)) + slideInVertically(tween(if (animate) 200 else 0)) { it / 2 } + scaleIn(tween(if (animate) 200 else 0), 0.8f),
                    exit = fadeOut(tween(if (animate) 100 else 0)) + slideOutVertically(tween(if (animate) 120 else 0)) { it / 2 } + scaleOut(tween(if (animate) 120 else 0), 0.8f),
                ) {
                    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(bottom = 14.dp)) {
                        SpeedDialAction(stringResource(UiR.string.fab_new_folder), Icons.Filled.CreateNewFolder) { open = false; onNewFolder() }
                        SpeedDialAction(stringResource(UiR.string.fab_add_site), Icons.Filled.Add) { open = false; onAddSite() }
                    }
                }
                val theme = LocalAppTheme.current
                FloatingActionButton(
                    onClick = { if (addsDirectly) onAddSite() else open = !open },
                    shape = CircleShape,
                    containerColor = Tokens.Yellow,
                    contentColor = Tokens.OnYellow,
                    modifier = if (theme == AppTheme.PANEL_POP) Modifier.border(2.5.dp, Tokens.Outline, CircleShape) else Modifier,
                ) {
                    Icon(
                        Icons.Filled.Add,
                        contentDescription = stringResource(if (expanded) UiR.string.cd_fab_close else UiR.string.cd_fab_add),
                        modifier = Modifier.rotate(rotation),
                    )
                }
            }
        }
    }
}

/** A labelled mini action of the speed dial: the label in a pill, and a round yellow button with its icon. */
@Composable
private fun SpeedDialAction(label: String, icon: ImageVector, onClick: () -> Unit) {
    Row(
        Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(shape = RoundedCornerShape(50), color = Tokens.Card, border = BorderStroke(1.dp, Tokens.Border), shadowElevation = 2.dp) {
            Text(
                label, fontFamily = Jakarta, fontWeight = FontWeight.W700, fontSize = 14.sp, color = Tokens.Ink,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }
        Spacer(Modifier.width(10.dp))
        Box(
            Modifier.size(44.dp).background(Tokens.Yellow, CircleShape).border(1.dp, Tokens.Border, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            // The label carries the name; this icon is decoration.
            Icon(icon, contentDescription = null, tint = Tokens.OnYellow, modifier = Modifier.size(22.dp))
        }
    }
}
