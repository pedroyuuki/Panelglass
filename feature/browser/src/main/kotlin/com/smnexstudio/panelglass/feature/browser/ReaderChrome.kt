package com.smnexstudio.panelglass.feature.browser

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemGestures
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.smnexstudio.panelglass.core.ui.R as UiR
import com.smnexstudio.panelglass.core.ui.Tokens

/**
 * The decision behind the eye button. Showing or hiding the bars changes the WebView's height, which lays the page out
 * anew: a reader that centres its page moves the art under patches already drawn. While a screen session is running
 * the patches are therefore dropped and the viewport captured again once the size has settled (the same path a
 * rotation takes). With no session there is nothing on screen to protect, and clean mode never starts one.
 */
internal object ChromeToggle {
    enum class Action { NONE, RECAPTURE, AFTER_SCAN }

    /** Idle: nothing. A running scan is not interrupted (it would lose its patches and leave the page mid-chapter). */
    fun action(sessionActive: Boolean, scanning: Boolean): Action = when {
        !sessionActive -> Action.NONE
        scanning -> Action.AFTER_SCAN
        else -> Action.RECAPTURE
    }
}

/**
 * What a settled scroll does about the viewport. A capture already running is never cancelled for a new one: its
 * engine call is the expensive part, and its patches stay useful (the whole page's are kept). The new viewport is
 * captured once it ends; bubbles it already patched are skipped then.
 */
internal object ScrollCapture {
    enum class Action { NONE, NOW, AFTER_CURRENT }

    fun action(wanted: Boolean, busy: Boolean): Action = when {
        !wanted -> Action.NONE
        busy -> Action.AFTER_CURRENT
        else -> Action.NOW
    }
}

/**
 * The reader's frame: the top bars, the page, the bottom bar, and the eye button that hides everything but the page.
 * [clean] hides the bars (and, through [ImmersiveSystemBars], the system bars). Back in clean mode leaves it first.
 *
 * The bars fade instead of sliding: a slide resizes the WebView on every frame of the animation, and every resize
 * relayouts the page. With a fade the bars keep their size until it ends (and take it back at its start), so the page
 * is resized once per toggle.
 */
@Composable
internal fun ReaderChromeFrame(
    clean: Boolean,
    /** A failure or error the hidden bottom bar would have shown: the eye says so, and a tap brings the bar back. */
    problem: Boolean = false,
    onCleanChange: (Boolean) -> Unit,
    top: @Composable () -> Unit,
    bottom: @Composable () -> Unit,
    page: @Composable BoxScope.() -> Unit,
) {
    BackHandler(enabled = clean) { onCleanChange(false) }
    ImmersiveSystemBars(hidden = clean)
    Column(Modifier.fillMaxSize().background(Tokens.Chrome)) {
        AnimatedVisibility(visible = !clean, enter = fadeIn(tween(CHROME_FADE_MS)), exit = fadeOut(tween(CHROME_FADE_MS))) {
            Column(Modifier.fillMaxWidth()) { top() }
        }
        // In clean mode the page reaches the screen edges: keep it out of a display cutout.
        Box(
            Modifier.weight(1f).fillMaxWidth()
                .then(if (clean) Modifier.windowInsetsPadding(WindowInsets.displayCutout) else Modifier),
        ) {
            page()
            CleanModeButton(
                clean = clean, problem = problem && clean, onClick = { onCleanChange(!clean) },
                modifier = Modifier.align(Alignment.BottomStart)
                    // With the system bars hidden the gesture pill and the back-swipe edge are still there.
                    .then(if (clean) Modifier.windowInsetsPadding(WindowInsets.systemGestures.only(WindowInsetsSides.Start + WindowInsetsSides.Bottom)) else Modifier)
                    .padding(12.dp),
            )
        }
        AnimatedVisibility(visible = !clean, enter = fadeIn(tween(CHROME_FADE_MS)), exit = fadeOut(tween(CHROME_FADE_MS))) {
            Column(Modifier.fillMaxWidth()) { bottom() }
        }
    }
}

private const val CHROME_FADE_MS = 200

/** The semi-transparent eye in the page's bottom-left corner: the same control in both states, naming what a tap does. */
@Composable
private fun CleanModeButton(clean: Boolean, problem: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    IconButton(
        onClick = onClick,
        modifier = modifier.size(44.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.4f)),
    ) {
        Icon(
            if (clean) Icons.Filled.Visibility else Icons.Filled.VisibilityOff,
            contentDescription = stringResource(
                when { problem -> UiR.string.reader_show_bars_error; clean -> UiR.string.reader_show_bars; else -> UiR.string.reader_hide_bars },
            ),
            tint = if (problem) Tokens.Error else Color.White,
        )
    }
}

/**
 * Hides the status and navigation bars while [hidden] (a swipe from the edge shows them briefly) and puts them back
 * when it ends, when the reader leaves composition, and again after the app returns from the background.
 */
@Composable
internal fun ImmersiveSystemBars(hidden: Boolean) {
    val view = LocalView.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val window = view.context.findActivity()?.window
    // Applying a change never shows first: a hide that follows a show in the same frame would flash the bars.
    DisposableEffect(hidden, lifecycle, window) {
        if (window == null) return@DisposableEffect onDispose {}
        val controller = WindowCompat.getInsetsController(window, view)
        fun apply() {
            if (hidden) {
                controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(WindowInsetsCompat.Type.systemBars())
            } else controller.show(WindowInsetsCompat.Type.systemBars())
        }
        apply()
        // The system shows the bars again when the app is brought back: hide them once more.
        val observer = LifecycleEventObserver { _, event -> if (hidden && event == Lifecycle.Event.ON_RESUME) apply() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    // Leaving the reader (or the screen going away) always puts the bars and their behavior back.
    DisposableEffect(window) {
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        val behavior = controller?.systemBarsBehavior
        onDispose {
            if (controller != null && behavior != null) {
                controller.systemBarsBehavior = behavior
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }
}

private fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) { if (c is Activity) return c; c = c.baseContext }
    return null
}
