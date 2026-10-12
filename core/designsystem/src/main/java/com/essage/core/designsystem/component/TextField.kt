package com.essage.core.designsystem.component

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.orSnap

/**
 * Text on a rounded glass field. Focus lights a brand-gradient ring that slowly sweeps around it.
 * [framed] false drops the field's own glass (for a field inside another glass surface); the
 * focus ring still shows.
 */
@Composable
fun EssageTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    singleLine: Boolean = true,
    shape: Shape = EssageTheme.shapes.m,
    framed: Boolean = true,
    contentPadding: PaddingValues = PaddingValues(horizontal = EssageTheme.spacing.l, vertical = EssageTheme.spacing.m),
    /** Masks the text, e.g. a token (PasswordVisualTransformation). */
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    /** Overrides the body style, e.g. monospace for an address. */
    textStyle: TextStyle? = null,
) {
    val colors = EssageTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val ring by animateFloatAsState(
        targetValue = if (focused) 1f else 0f,
        animationSpec = EssageMotion.standard<Float>().orSnap(EssageTheme.reducedMotion),
        label = "fieldRing",
    )
    val angle = rememberSweepAngle(active = focused)

    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        textStyle = (textStyle ?: EssageTheme.typography.body).copy(color = colors.content),
        singleLine = singleLine,
        visualTransformation = visualTransformation,
        keyboardOptions = keyboardOptions,
        interactionSource = interaction,
        cursorBrush = SolidColor(colors.accentText),
        decorationBox = { inner ->
            Box(
                Modifier
                    .then(if (framed) Modifier.glass(shape, colors) else Modifier)
                    .sweepBorder(1.5.dp, shape, colors.glowColors, angle = { angle.value }, alpha = { ring })
                    .heightIn(min = 44.dp)
                    .padding(contentPadding),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (value.isEmpty()) {
                    Text(placeholder, style = textStyle ?: EssageTheme.typography.body, color = colors.contentMuted)
                }
                inner()
            }
        },
    )
}
