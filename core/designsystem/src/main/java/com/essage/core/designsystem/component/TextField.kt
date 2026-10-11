package com.essage.core.designsystem.component

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme

/** Bare text on a thick underline that thickens and lights up on focus. */
@Composable
fun EssageTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    singleLine: Boolean = true,
) {
    val colors = EssageTheme.colors
    val stroke = EssageTheme.stroke
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val underline by animateDpAsState(
        targetValue = if (focused) stroke.heavy else stroke.regular,
        animationSpec = EssageMotion.snappy(),
        label = "underline",
    )
    val underlineColor by animateColorAsState(
        targetValue = if (focused) colors.accentText else colors.line,
        animationSpec = EssageMotion.snappy(),
        label = "underlineColor",
    )

    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        textStyle = EssageTheme.typography.body.copy(color = colors.content),
        singleLine = singleLine,
        interactionSource = interaction,
        cursorBrush = SolidColor(colors.accentText),
        decorationBox = { inner ->
            Column {
                Box(Modifier.padding(vertical = EssageTheme.spacing.m)) {
                    if (value.isEmpty()) {
                        Text(placeholder, style = EssageTheme.typography.body, color = colors.contentMuted)
                    }
                    inner()
                }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(underline)
                        .background(underlineColor),
                )
            }
        },
    )
}
