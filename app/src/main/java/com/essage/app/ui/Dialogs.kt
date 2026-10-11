package com.essage.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.Dialog
import com.essage.core.designsystem.component.Block
import com.essage.core.designsystem.component.EssageButton
import com.essage.core.designsystem.component.EssageButtonStyle
import com.essage.core.designsystem.component.Rule
import com.essage.core.designsystem.theme.EssageTheme

/**
 * A heavy-bordered slab with a title, optional message, optional [content] (a picker, a field)
 * and a row of buttons.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EssageDialog(
    title: String,
    onDismiss: () -> Unit,
    message: String? = null,
    content: (@Composable ColumnScope.() -> Unit)? = null,
    buttons: @Composable () -> Unit,
) {
    val spacing = EssageTheme.spacing
    Dialog(onDismissRequest = onDismiss) {
        Block(
            modifier = Modifier.fillMaxWidth(),
            borderWidth = EssageTheme.stroke.heavy,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(spacing.m)) {
                Text(title, style = EssageTheme.typography.title)
                Rule(thickness = EssageTheme.stroke.hairline)
                if (message != null) {
                    Text(message, style = EssageTheme.typography.body, color = EssageTheme.colors.contentMuted)
                }
                content?.invoke(this)
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(spacing.s, Alignment.End),
                    verticalArrangement = Arrangement.spacedBy(spacing.s),
                ) {
                    buttons()
                }
            }
        }
    }
}

/** Yes/no variant for destructive actions. */
@Composable
fun ConfirmDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    EssageDialog(title = title, message = message, onDismiss = onDismiss) {
        EssageButton(text = "Cancel", onClick = onDismiss, style = EssageButtonStyle.Outline)
        EssageButton(text = confirmLabel, onClick = onConfirm)
    }
}
