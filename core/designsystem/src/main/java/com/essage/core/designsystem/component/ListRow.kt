package com.essage.core.designsystem.component

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import com.essage.core.designsystem.theme.EssageTheme

/**
 * The one list row of the system: optional leading slot, a title, an optional muted subtitle and
 * an optional trailing slot, over a barely-there hairline. Rows without [onClick] are not focusable.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ListRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    strong: Boolean = true,
    divider: Boolean = true,
    contentPadding: PaddingValues = PaddingValues(vertical = EssageTheme.spacing.m),
    subtitleMaxLines: Int = 2,
) {
    val spacing = EssageTheme.spacing
    val clickable = if (onClick != null) {
        Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick)
    } else {
        Modifier
    }
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .then(clickable)
                .padding(contentPadding),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.m),
        ) {
            leading?.invoke()
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = if (strong) EssageTheme.typography.bodyStrong else EssageTheme.typography.body,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle != null) {
                    Text(
                        text = subtitle,
                        style = EssageTheme.typography.caption.copy(fontSize = 13.sp, lineHeight = 18.sp),
                        color = EssageTheme.colors.contentMuted,
                        maxLines = subtitleMaxLines,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            trailing?.invoke()
        }
        if (divider) HairlineRule()
    }
}

/** A [ListRow] whose trailing slot is a switch; the whole row toggles. */
@Composable
fun SwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    detail: String? = null,
    divider: Boolean = false,
) {
    ListRow(
        title = title,
        subtitle = detail,
        // The row is the switch for touch and TalkBack: one node with the title as its name.
        modifier = modifier.toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange),
        divider = divider,
        contentPadding = PaddingValues(),
        // What a setting does must stay readable in full, even with large system text.
        subtitleMaxLines = Int.MAX_VALUE,
        // The knob still takes its own taps, but is hidden from semantics so it is not announced twice.
        trailing = {
            EssageSwitch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                modifier = Modifier.clearAndSetSemantics { },
            )
        },
    )
}

/** Thin, quiet divider between rows of a list. */
@Composable
fun HairlineRule(modifier: Modifier = Modifier) {
    Rule(modifier, thickness = EssageTheme.stroke.hairline, color = EssageTheme.colors.lineSubtle)
}
