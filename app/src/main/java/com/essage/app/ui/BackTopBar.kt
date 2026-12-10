package com.essage.app.ui

import com.essage.core.designsystem.theme.rememberPersianText
import androidx.compose.ui.res.stringResource
import com.essage.app.R
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.essage.core.designsystem.component.GlyphButton
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.theme.EssageTheme

/**
 * Top bar for pushed screens: a round glass back button, an optional [leading] mark (a thread's
 * avatar), a title and an optional muted subtitle. [titleWrapper] wraps the title text, handing
 * it the modifier to use, so a shared element can land on it. [background] is the bar's fill;
 * pass [Color.Transparent] when it floats on a glass surface of its own.
 */
@Composable
fun BackTopBar(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    leading: (@Composable () -> Unit)? = null,
    titleWrapper: @Composable (title: @Composable (Modifier) -> Unit) -> Unit = { it(Modifier) },
    background: Color = EssageTheme.colors.background,
    /** Makes the avatar and title one target (e.g. open the conversation's details). */
    onTitleClick: (() -> Unit)? = null,
    titleClickLabel: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val spacing = EssageTheme.spacing
    Row(
        modifier
            .fillMaxWidth()
            .background(background)
            .statusBarsPadding()
            .padding(start = spacing.gutter, end = spacing.gutter, top = spacing.s, bottom = spacing.s),
        horizontalArrangement = Arrangement.spacedBy(spacing.m - spacing.xxs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GlyphButton(type = GlyphType.Back, label = stringResource(R.string.inbox_back), onClick = onBack)
        Row(
            Modifier
                .weight(1f)
                .then(
                    if (onTitleClick != null) {
                        Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(onClickLabel = titleClickLabel, role = Role.Button, onClick = onTitleClick)
                    } else {
                        Modifier
                    },
                ),
            horizontalArrangement = Arrangement.spacedBy(spacing.m - spacing.xxs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            leading?.invoke()
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                titleWrapper { titleModifier ->
                    Text(
                        text = rememberPersianText(title),
                        style = EssageTheme.typography.title.copy(textDirection = TextDirection.ContentOrLtr),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = titleModifier.semantics { heading() },
                    )
                }
                if (subtitle != null) {
                    Text(
                        text = subtitle,
                        // Usually a phone number: keep "+98 912 ..." in order under a right-to-left UI.
                        style = EssageTheme.typography.caption.copy(
                            fontSize = EssageTheme.typography.label.fontSize,
                            textDirection = TextDirection.ContentOrLtr,
                        ),
                        color = EssageTheme.colors.contentMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        actions()
    }
}
