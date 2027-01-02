package com.example.ui.components

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration

/**
 * True when the app window itself is short: a phone in landscape or half of a split screen.
 * It uses the window size and not the free space, so opening the keyboard does not change the
 * layout and the text field being edited keeps its focus.
 */
@Composable
fun isShortWindow(): Boolean = LocalConfiguration.current.screenHeightDp < 480

/**
 * An on-screen keyboard that really takes room. With a physical keyboard Android still reports
 * the input method as visible for its thin toolbar, and the screen must not rearrange for that.
 */
@Composable
fun isKeyboardTakingRoom(): Boolean {
    val density = LocalDensity.current
    return WindowInsets.ime.getBottom(density) > with(density) { 120.dp.roundToPx() }
}
