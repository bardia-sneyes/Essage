package com.essage.app.ui

import androidx.compose.foundation.lazy.LazyListState

/**
 * Glides to the list's first item. From far off it jumps most of the way first, so the glide stays
 * short; with animations off ([reduced]) it only jumps.
 */
internal suspend fun LazyListState.glideToStart(reduced: Boolean) {
    if (reduced) {
        scrollToItem(0)
    } else {
        if (firstVisibleItemIndex > FAR) scrollToItem(NEAR)
        animateScrollToItem(0)
    }
}

private const val FAR = 24
private const val NEAR = 8
