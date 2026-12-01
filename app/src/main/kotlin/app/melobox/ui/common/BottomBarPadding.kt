package app.melobox.ui.common

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Height of the glass bottom bar that content scrolls under. Zero when the bars are opaque
 * (then the scaffold already keeps content above them).
 */
val LocalBottomBarPadding = compositionLocalOf { 0.dp }

/**
 * Bottom padding for a scrolling screen (verticalScroll): its end can always be scrolled above the
 * glass mini player and navigation bar, plus [extra] of free room.
 */
@Composable
fun scrollEndPadding(extra: Dp = 24.dp): Dp = extra + LocalBottomBarPadding.current

/** List content padding that keeps the last items clear of a glass bottom bar. */
@Composable
fun listPadding(top: Dp = 0.dp, bottom: Dp = 0.dp, horizontal: Dp = 0.dp): PaddingValues =
    PaddingValues(start = horizontal, end = horizontal, top = top, bottom = bottom + LocalBottomBarPadding.current)
