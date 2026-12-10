package com.essage.core.designsystem.component

import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.ui.Modifier
import com.essage.core.designsystem.theme.EssageMotion

/**
 * The house motion for a lazy-list item: it fades in when inserted, springs to a new slot when
 * the list reorders, and fades out when removed. With [reducedMotion] it just appears and goes.
 * [scope] is the item's own scope (`this` inside `item {}`).
 */
fun Modifier.essageItem(scope: LazyItemScope, reducedMotion: Boolean): Modifier = with(scope) {
    animateItem(
        fadeInSpec = if (reducedMotion) null else EssageMotion.snappy(),
        placementSpec = if (reducedMotion) null else EssageMotion.standard(),
        fadeOutSpec = if (reducedMotion) null else EssageMotion.snappy(),
    )
}
