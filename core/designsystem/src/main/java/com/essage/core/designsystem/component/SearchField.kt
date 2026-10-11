package com.essage.core.designsystem.component

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.essage.core.designsystem.theme.EssageTheme

/** A heavy-framed single-line query box: lens, text, and a clear button once there is text. */
@Composable
fun SearchField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "Search",
) {
    val colors = EssageTheme.colors
    val spacing = EssageTheme.spacing
    val keyboard = LocalSoftwareKeyboardController.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .border(EssageTheme.stroke.regular, colors.line),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Glyph(GlyphType.Search, modifier = Modifier.padding(start = spacing.m, end = spacing.s), size = 20.dp)
        Box(
            Modifier
                .weight(1f)
                .padding(vertical = spacing.m),
        ) {
            if (value.isEmpty()) {
                Text(placeholder, style = EssageTheme.typography.body, color = colors.contentMuted)
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = EssageTheme.typography.body.copy(color = colors.content),
                cursorBrush = SolidColor(colors.accentText),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (value.isNotEmpty()) {
            GlyphButton(type = GlyphType.Close, label = "Clear search", onClick = { onValueChange("") }, bordered = false)
        }
    }
}
