package com.essage.core.designsystem.component

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.orSnap

/**
 * A line or a number that changes in place, for [androidx.compose.animation.AnimatedContent]: the new
 * one rolls in from below and pushes the old one out at the top, or the other way when not [up]. The
 * width follows along. With animations off ([reduced]) it only crossfades.
 */
fun AnimatedContentTransitionScope<*>.roll(up: Boolean, reduced: Boolean): ContentTransform {
    val resize = SizeTransform(clip = false) { _, _ -> EssageMotion.standard<IntSize>().orSnap(reduced) }
    return if (reduced) {
        fadeIn(EssageMotion.snappy()) togetherWith fadeOut(EssageMotion.snappy()) using resize
    } else {
        (slideInVertically(EssageMotion.bouncy<IntOffset>()) { if (up) it / 2 else -it / 2 } + fadeIn(EssageMotion.snappy())) togetherWith
            (slideOutVertically(EssageMotion.snappy<IntOffset>()) { if (up) -it / 2 else it / 2 } + fadeOut(EssageMotion.snappy())) using resize
    }
}
