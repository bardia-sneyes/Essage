package com.essage.core.designsystem.component

import androidx.compose.ui.res.stringResource
import com.essage.core.designsystem.R
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.PersianFontTransformation
import com.essage.core.designsystem.theme.orSnap
import com.essage.core.designsystem.theme.rememberPersianText

/**
 * A glass pill query box: lens, text, and a clear button once there is text. Focus lights a
 * slowly sweeping brand-gradient ring around it.
 */
@Composable
fun SearchField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = stringResource(R.string.ds_search),
    focusRequester: FocusRequester = remember { FocusRequester() },
) {
    val colors = EssageTheme.colors
    val spacing = EssageTheme.spacing
    val shape = EssageTheme.shapes.pill
    val keyboard = LocalSoftwareKeyboardController.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val ring by animateFloatAsState(
        targetValue = if (focused) 1f else 0f,
        animationSpec = EssageMotion.standard<Float>().orSnap(EssageTheme.reducedMotion),
        label = "searchRing",
    )
    val angle = rememberSweepAngle(active = focused)
    val persian = EssageTheme.typography.fonts.persian
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .glass(shape, colors)
            .sweepBorder(1.5.dp, shape, colors.glowColors, angle = { angle.value }, alpha = { ring })
            // The field itself is only one text line tall; taps on the lens or the pill's padding focus it too.
            .pointerInput(Unit) {
                detectTapGestures {
                    focusRequester.requestFocus()
                    keyboard?.show()
                }
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Glyph(
            GlyphType.Search,
            modifier = Modifier.padding(start = spacing.l, end = spacing.s),
            size = 20.dp,
            color = colors.contentMuted,
        )
        Box(
            Modifier
                .weight(1f)
                .padding(vertical = spacing.m),
        ) {
            if (value.isEmpty()) {
                Text(
                    rememberPersianText(placeholder),
                    style = EssageTheme.typography.body.copy(textDirection = TextDirection.Content),
                    color = colors.contentMuted,
                    // One line like the query itself, also while the field is still growing to its width.
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = EssageTheme.typography.body.copy(color = colors.content, textDirection = TextDirection.Content),
                cursorBrush = SolidColor(colors.accentText),
                visualTransformation = remember(persian) { PersianFontTransformation(persian) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                interactionSource = interaction,
                modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
            )
        }
        if (value.isNotEmpty()) {
            GlyphButton(
                type = GlyphType.Close,
                label = stringResource(R.string.ds_clear_search),
                onClick = { onValueChange("") },
                bordered = false,
                size = 40.dp,
                modifier = Modifier.padding(end = spacing.xs),
            )
        }
    }
}
