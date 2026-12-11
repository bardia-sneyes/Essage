package com.essage.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntOffset
import com.essage.core.designsystem.component.GlyphButton
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.orSnap

/**
 * Search in a glass bar, for a screen whose search field has scrolled away under it: the button
 * springs up into its corner while [shown]. [content] can wrap the button, to give it the modifier of
 * a shared element.
 */
@Composable
internal fun BarSearchButton(
    shown: Boolean,
    label: String,
    onClick: () -> Unit,
    content: @Composable (button: @Composable (Modifier) -> Unit) -> Unit = { button -> button(Modifier) },
) {
    val reduced = EssageTheme.reducedMotion
    AnimatedVisibility(
        visible = shown,
        enter = fadeIn(EssageMotion.snappy<Float>().orSnap(reduced)) +
            scaleIn(EssageMotion.expressive<Float>().orSnap(reduced), initialScale = 0.5f) +
            slideInVertically(EssageMotion.expressive<IntOffset>().orSnap(reduced)) { it / 2 },
        exit = fadeOut(EssageMotion.snappy<Float>().orSnap(reduced)) +
            scaleOut(EssageMotion.snappy<Float>().orSnap(reduced), targetScale = 0.5f) +
            slideOutVertically(EssageMotion.snappy<IntOffset>().orSnap(reduced)) { it / 2 },
    ) {
        content { modifier -> GlyphButton(type = GlyphType.Search, label = label, onClick = onClick, modifier = modifier) }
    }
}
