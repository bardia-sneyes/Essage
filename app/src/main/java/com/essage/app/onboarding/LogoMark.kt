package com.essage.app.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.essage.core.designsystem.component.glow
import com.essage.core.designsystem.component.gradientBorder
import com.essage.core.designsystem.theme.EssageTheme

/** The launcher mark at poster size: two slabs, the second short, over three fading dots, on the brand sheen. */
@Composable
internal fun LogoMark(modifier: Modifier = Modifier, size: Dp = 88.dp) {
    val colors = EssageTheme.colors
    // Drawn for 88 dp; every measure scales with [size] so small marks keep the proportions.
    val k = size / 88.dp
    val shape = RoundedCornerShape(26.dp * k)
    Box(
        modifier
            .size(size)
            .glow(shape, 30.dp * k, brush = colors.brand, offsetY = 10.dp * k, alpha = 0.3f)
            .background(colors.brand, shape)
            .gradientBorder(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.4f), Color.Transparent)), shape),
        contentAlignment = Alignment.Center,
    ) {
        val slab = Modifier
            .height(9.dp * k)
            .background(colors.onAccent, CircleShape)
        Column(verticalArrangement = Arrangement.spacedBy(5.dp * k)) {
            Box(slab.width(35.dp * k))
            Box(slab.width(25.dp * k))
            // The last stroke is three dots fading out, like a message still being typed.
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp * k)) {
                for (alpha in floatArrayOf(1f, 0.7f, 0.42f)) {
                    Box(Modifier.size(9.dp * k).background(colors.onAccent.copy(alpha = alpha), CircleShape))
                }
            }
        }
    }
}
