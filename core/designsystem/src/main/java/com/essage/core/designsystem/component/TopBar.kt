package com.essage.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.essage.core.designsystem.theme.EssageTheme

/** Big flush-left title over a heavy rule. Sits under the status bar (edge to edge). */
@Composable
fun EssageTopBar(
    title: String,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val spacing = EssageTheme.spacing
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(EssageTheme.colors.background)
            .statusBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.l, vertical = spacing.m),
            horizontalArrangement = Arrangement.spacedBy(spacing.s),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title.uppercase(),
                style = EssageTheme.typography.headline,
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() },
            )
            actions()
        }
        Rule(thickness = EssageTheme.stroke.heavy)
    }
}

/**
 * Section header, e.g. "01 / TYPE", over a thin rule. [index] null drops the number;
 * [trailing] is a mono note flush right, such as a count.
 */
@Composable
fun SectionHeader(
    index: Int?,
    title: String,
    modifier: Modifier = Modifier,
    trailing: String? = null,
) {
    val spacing = EssageTheme.spacing
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = spacing.s),
            horizontalArrangement = Arrangement.spacedBy(spacing.s),
        ) {
            if (index != null) {
                Text(
                    text = index.toString().padStart(2, '0'),
                    style = EssageTheme.typography.label,
                    color = EssageTheme.colors.accentText,
                )
            }
            Text(
                text = if (index != null) "/ ${title.uppercase()}" else title.uppercase(),
                style = EssageTheme.typography.label,
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() },
            )
            if (trailing != null) {
                Text(
                    text = trailing.uppercase(),
                    style = EssageTheme.typography.caption,
                    color = EssageTheme.colors.contentMuted,
                )
            }
        }
        Rule(thickness = EssageTheme.stroke.hairline)
    }
}
