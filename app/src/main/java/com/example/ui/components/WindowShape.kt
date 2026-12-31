package com.example.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration

/**
 * True when the app window itself is short: a phone in landscape or half of a split screen.
 * It uses the window size and not the free space, so opening the keyboard does not change the
 * layout and the text field being edited keeps its focus.
 */
@Composable
fun isShortWindow(): Boolean = LocalConfiguration.current.screenHeightDp < 480
