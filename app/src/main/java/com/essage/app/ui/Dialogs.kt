package com.essage.app.ui

import androidx.compose.ui.res.stringResource
import com.essage.app.R
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.essage.core.designsystem.component.Block
import com.essage.core.designsystem.component.EssageButton
import com.essage.core.designsystem.component.EssageButtonStyle
import com.essage.core.designsystem.component.entrance
import com.essage.core.designsystem.component.gradientBorder
import com.essage.core.designsystem.component.rememberEntrance
import com.essage.core.designsystem.theme.EssageTheme

/**
 * A softly rounded raised card with a title, optional message, optional [content] (a picker, a
 * field) and a row of pill buttons. It springs in from slightly smaller.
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
    val colors = EssageTheme.colors
    val shape = EssageTheme.shapes.xl
    // Own width: the card keeps the screen gutter on both sides on every device, never edge to edge.
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        // In from Compose's spring; out with the window, which fades and shrinks after the dialog leaves composition.
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect { window?.setWindowAnimations(R.style.Animation_Essage_Dialog) }
        val appear = rememberEntrance("dialog", 0, play = true)
        Block(
            modifier = Modifier
                .padding(horizontal = spacing.gutter)
                .widthIn(max = 480.dp)
                .fillMaxWidth()
                .entrance({ appear.value }, distance = 12.dp, scaleFrom = 0.94f)
                .gradientBorder(1.dp, Brush.verticalGradient(listOf(colors.glassHighlight, colors.glassBorder)), shape),
            fill = if (colors.isDark) colors.surfaceRaised else colors.surface,
            border = null,
            shape = shape,
            elevated = true,
            contentPadding = PaddingValues(spacing.xl),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(spacing.m)) {
                Text(title, style = EssageTheme.typography.title)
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
        EssageButton(text = stringResource(R.string.inbox_cancel), onClick = onDismiss, style = EssageButtonStyle.Outline)
        EssageButton(text = confirmLabel, onClick = onConfirm)
    }
}
