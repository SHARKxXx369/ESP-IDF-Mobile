package com.example.ui.components

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity

/**
 * Keeps a log list pinned to its newest line. Only a user gesture stops following, never our own
 * programmatic scroll; it resumes when the user comes back to the end or sets [following] to true.
 *
 * Apply [connection] with Modifier.nestedScroll on a parent of the list.
 */
class FollowTailState internal constructor(
    private val followingState: MutableState<Boolean>,
    val connection: NestedScrollConnection
) {
    var following: Boolean
        get() = followingState.value
        set(value) { followingState.value = value }
}

@Composable
fun rememberFollowTail(
    listState: LazyListState,
    items: List<*>,
    enabled: Boolean = true
): FollowTailState {
    val following = remember { mutableStateOf(true) }
    val state = remember(listState) {
        FollowTailState(
            followingState = following,
            connection = object : NestedScrollConnection {
                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    if (source == NestedScrollSource.UserInput && available.y > 0f) following.value = false
                    return Offset.Zero
                }

                // Leftover scroll and fling would otherwise drag and bounce a parent bottom sheet.
                override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
                    Offset(0f, available.y)

                override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity =
                    Velocity(0f, available.y)
            }
        )
    }

    LaunchedEffect(listState) {
        snapshotFlow {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index
            !listState.isScrollInProgress && last != null && last >= info.totalItemsCount - 2
        }.collect { restingAtEnd -> if (restingAtEnd) following.value = true }
    }

    // Keyed by the list, not its size: the size stops changing once the log reaches its line cap.
    LaunchedEffect(items, following.value, enabled) {
        if (enabled && following.value && items.isNotEmpty()) listState.scrollToItem(items.lastIndex)
    }
    return state
}
