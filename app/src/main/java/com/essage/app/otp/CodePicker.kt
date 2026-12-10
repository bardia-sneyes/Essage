package com.essage.app.otp

import androidx.compose.ui.res.stringResource
import com.essage.app.R
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.essage.app.ui.EssageSheetDialog
import com.essage.app.ui.SheetSurface
import com.essage.core.designsystem.component.Tag
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.otp.OtpDetector
import com.essage.core.otp.OtpMatch

/**
 * "That's not the code": the numbers in a message to pick the right one from, or "No code here".
 * Shared by the conversation's sheet ([CodePickSheet]) and the popup card, which shows it in
 * place of the code. [selected] is the index in [numbers] of the number now taken as the code.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CodePickPanel(
    body: String,
    numbers: List<OtpMatch>,
    selected: Int?,
    onPick: (index: Int, number: OtpMatch) -> Unit,
    onNoCode: () -> Unit,
    modifier: Modifier = Modifier,
    /** Quieter type and no message excerpt: the popup card is already short on room. */
    compact: Boolean = false,
) {
    val colors = EssageTheme.colors
    val spacing = EssageTheme.spacing
    val type = EssageTheme.typography
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(spacing.m)) {
        Text(stringResource(R.string.inbox_otp_which_number), style = if (compact) type.bodyStrong else type.title)
        if (!compact) {
            Text(
                text = body,
                style = type.body,
                color = colors.contentMuted,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.content.copy(alpha = 0.06f), RoundedCornerShape(12.dp))
                    .padding(horizontal = spacing.cardPadding, vertical = spacing.m),
            )
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(spacing.chipGap),
            verticalArrangement = Arrangement.spacedBy(spacing.chipGap),
        ) {
            numbers.forEachIndexed { index, number ->
                Tag(text = number.code, selected = index == selected, onClick = { onPick(index, number) })
            }
            Tag(text = stringResource(R.string.inbox_otp_no_code_here), onClick = onNoCode)
        }
        Text(
            text = stringResource(R.string.inbox_otp_remembers),
            style = type.caption,
            color = colors.contentMuted,
        )
    }
}

/** The content of [CodePickSheet] on the sheet's surface (also what the screenshot shows). */
@Composable
internal fun CodePickSheetContent(
    body: String,
    numbers: List<OtpMatch>,
    selected: Int?,
    onPick: (index: Int, number: OtpMatch) -> Unit,
    onNoCode: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SheetSurface(modifier.fillMaxWidth()) {
        CodePickBody(body, numbers, selected, onPick, onNoCode)
    }
}

@Composable
private fun ColumnScope.CodePickBody(
    body: String,
    numbers: List<OtpMatch>,
    selected: Int?,
    onPick: (index: Int, number: OtpMatch) -> Unit,
    onNoCode: () -> Unit,
) {
    Box(Modifier.align(Alignment.CenterHorizontally).padding(top = EssageTheme.spacing.l)) {
        CodePickPanel(body, numbers, selected, onPick, onNoCode)
    }
}

/** "Not the code?": the app's bottom sheet over the conversation, while [visible]. */
@Composable
internal fun CodePickSheet(
    visible: Boolean,
    body: String,
    currentCode: String?,
    onPick: (index: Int, number: OtpMatch) -> Unit,
    onNoCode: () -> Unit,
    onDismiss: () -> Unit,
) {
    val numbers = remember(body) { OtpDetector.numbers(body) }
    val selected = numbers.indexOfFirst { it.code == currentCode }.takeIf { it >= 0 }
    EssageSheetDialog(visible = visible, onDismiss = onDismiss) {
        CodePickBody(body, numbers, selected, onPick, onNoCode)
    }
}
