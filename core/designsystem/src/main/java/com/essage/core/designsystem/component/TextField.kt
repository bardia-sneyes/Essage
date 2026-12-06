package com.essage.core.designsystem.component

import com.essage.core.designsystem.theme.rememberPersianText
import com.essage.core.designsystem.theme.PersianFontTransformation
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.orSnap

/**
 * Text on a rounded glass field. Focus lights a brand-gradient ring that slowly sweeps around it.
 * [framed] false drops the field's own glass (for a field inside another glass surface); the
 * focus ring still shows. [enabled] false greys the text and ignores input; [readOnly] keeps it
 * focusable and selectable but not editable.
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
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    enabled: Boolean = true,
    readOnly: Boolean = false,
) {
    val setup = rememberFieldSetup(textStyle, visualTransformation, enabled)
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        enabled = enabled,
        readOnly = readOnly,
        textStyle = setup.style,
        singleLine = singleLine,
        visualTransformation = setup.transformation,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        interactionSource = setup.interaction,
        cursorBrush = SolidColor(EssageTheme.colors.accentText),
        decorationBox = { inner ->
            FieldFrame(setup, value.isEmpty(), placeholder, shape, framed, contentPadding, inner)
        },
    )
}

/**
 * [EssageTextField] holding a [TextFieldValue], for callers that need the cursor, the selection
 * or the composing region (placing the cursor after inserting text, selecting all on focus).
 */
@Composable
fun EssageTextField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    singleLine: Boolean = true,
    shape: Shape = EssageTheme.shapes.m,
    framed: Boolean = true,
    contentPadding: PaddingValues = PaddingValues(horizontal = EssageTheme.spacing.l, vertical = EssageTheme.spacing.m),
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    textStyle: TextStyle? = null,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    enabled: Boolean = true,
    readOnly: Boolean = false,
) {
    val setup = rememberFieldSetup(textStyle, visualTransformation, enabled)
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        enabled = enabled,
        readOnly = readOnly,
        textStyle = setup.style,
        singleLine = singleLine,
        visualTransformation = setup.transformation,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        interactionSource = setup.interaction,
        cursorBrush = SolidColor(EssageTheme.colors.accentText),
        decorationBox = { inner ->
            FieldFrame(setup, value.text.isEmpty(), placeholder, shape, framed, contentPadding, inner)
        },
    )
}

/** What both [EssageTextField] overloads share: interaction, text style, transformation and the focus ring. */
private class FieldSetup(
    val interaction: MutableInteractionSource,
    val style: TextStyle,
    val transformation: VisualTransformation,
    val ring: State<Float>,
    val angle: State<Float>,
)

@Composable
private fun rememberFieldSetup(
    textStyle: TextStyle?,
    visualTransformation: VisualTransformation,
    enabled: Boolean,
): FieldSetup {
    val colors = EssageTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val ring = animateFloatAsState(
        targetValue = if (focused) 1f else 0f,
        animationSpec = EssageMotion.standard<Float>().orSnap(EssageTheme.reducedMotion),
        label = "fieldRing",
    )
    val angle = rememberSweepAngle(active = focused)
    // What the user types sets its own direction: Persian runs right to left even in an English UI,
    // and English left to right in a Persian one. A caller's explicit direction wins.
    val persian = EssageTheme.typography.fonts.persian
    val base = (textStyle ?: EssageTheme.typography.body).let {
        if (it.textDirection == TextDirection.Unspecified) it.copy(textDirection = TextDirection.Content) else it
    }
    // Persian in Vazirmatn as it is typed, unless the caller transforms the text itself.
    val persianTransformation = remember(persian) { PersianFontTransformation(persian) }
    return FieldSetup(
        interaction = interaction,
        style = base.copy(color = if (enabled) colors.content else colors.contentMuted),
        transformation = if (visualTransformation == VisualTransformation.None) persianTransformation else visualTransformation,
        ring = ring,
        angle = angle,
    )
}

@Composable
private fun FieldFrame(
    setup: FieldSetup,
    empty: Boolean,
    placeholder: String,
    shape: Shape,
    framed: Boolean,
    contentPadding: PaddingValues,
    inner: @Composable () -> Unit,
) {
    val colors = EssageTheme.colors
    Box(
        Modifier
            .then(if (framed) Modifier.glass(shape, colors) else Modifier)
            .sweepBorder(1.5.dp, shape, colors.glowColors, angle = { setup.angle.value }, alpha = { setup.ring.value })
            .heightIn(min = 44.dp)
            .padding(contentPadding),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (empty) {
            Text(rememberPersianText(placeholder), style = setup.style, color = colors.contentMuted)
        }
        // The field's full width, not the text's: a short Persian line starts at the right
        // edge instead of sitting right-aligned inside a box only as wide as itself.
        Box(Modifier.fillMaxWidth(), propagateMinConstraints = true) { inner() }
    }
}
