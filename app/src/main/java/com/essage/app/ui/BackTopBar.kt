package com.essage.app.ui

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
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import com.essage.core.designsystem.component.GlyphButton
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.Rule
import com.essage.core.designsystem.theme.EssageTheme

/**
 * Top bar for pushed screens: back slab, an optional [leading] mark (a thread's monogram), a title
 * and an optional mono subtitle. [titleWrapper] wraps the title text, handing it the modifier to
 * use, so a shared element can land on it.
 */
@Composable
fun BackTopBar(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    leading: (@Composable () -> Unit)? = null,
    titleWrapper: @Composable (title: @Composable (Modifier) -> Unit) -> Unit = { it(Modifier) },
    actions: @Composable RowScope.() -> Unit = {},
) {
    val spacing = EssageTheme.spacing
    Column(
        modifier
            .fillMaxWidth()
            .background(EssageTheme.colors.background)
            .statusBarsPadding(),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.l, vertical = spacing.m),
            horizontalArrangement = Arrangement.spacedBy(spacing.m),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GlyphButton(type = GlyphType.Back, label = "Back", onClick = onBack)
            leading?.invoke()
            Column(Modifier.weight(1f)) {
                titleWrapper { titleModifier ->
                    Text(
                        text = title,
                        style = EssageTheme.typography.title.copy(
                            fontSize = 24.sp,
                            lineHeight = 28.sp,
                            textDirection = TextDirection.ContentOrLtr,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = titleModifier.semantics { heading() },
                    )
                }
                if (subtitle != null) {
                    Text(
                        text = subtitle,
                        // Usually a phone number: keep "+98 912 ..." in order under a right-to-left UI.
                        style = EssageTheme.typography.caption.copy(textDirection = TextDirection.ContentOrLtr),
                        color = EssageTheme.colors.contentMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            actions()
        }
        Rule(thickness = EssageTheme.stroke.heavy)
    }
}
