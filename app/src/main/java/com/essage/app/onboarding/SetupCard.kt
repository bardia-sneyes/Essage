package com.essage.app.onboarding

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.essage.app.R
import com.essage.app.ui.CardRadius
import com.essage.app.ui.cardFill
import com.essage.core.designsystem.component.EssageButton
import com.essage.core.designsystem.component.EssageButtonStyle
import com.essage.core.designsystem.component.Glyph
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.Tag
import com.essage.core.designsystem.component.glow
import com.essage.core.designsystem.component.rememberSweepAngle
import com.essage.core.designsystem.component.sweepBorder
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.localDigits

/**
 * The top of Settings while the tour was skipped with steps left: a ring that fills as steps are
 * done, what is left, and Continue, which opens the tour at the first of them.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SetupCard(
    pending: List<SetupStep>,
    onContinue: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = EssageTheme.colors
    val spacing = EssageTheme.spacing
    val type = EssageTheme.typography
    val shape = RoundedCornerShape(CardRadius)
    val total = SetupStep.entries.size
    val done = total - pending.size
    val angle = rememberSweepAngle(periodMillis = 6_000)

    Column(
        modifier
            .fillMaxWidth()
            .glow(shape, 28.dp, brush = colors.brand, offsetY = 10.dp, alpha = if (colors.isDark) 0.14f else 0.18f)
            .clip(shape)
            .background(cardFill())
            .background(
                Brush.linearGradient(
                    colors.glowColors.map { it.copy(alpha = if (colors.isDark) 0.10f else 0.07f) },
                ),
            )
            .sweepBorder(1.5.dp, shape, colors.glowColors, angle = { angle.value }, alpha = { 0.85f })
            .padding(spacing.cardPadding),
        verticalArrangement = Arrangement.spacedBy(spacing.m),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.m)) {
            ProgressRing(done = done, total = total)
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.setup_card_title), style = type.title)
                Text(
                    stringResource(R.string.setup_card_progress, done, total),
                    style = type.caption,
                    color = colors.contentMuted,
                )
            }
            val hide = stringResource(R.string.setup_card_dismiss)
            Box(
                Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onDismiss)
                    .semantics { contentDescription = hide },
                contentAlignment = Alignment.Center,
            ) {
                Glyph(GlyphType.Close, size = 18.dp, color = colors.contentMuted)
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(spacing.chipGap), verticalArrangement = Arrangement.spacedBy(spacing.chipGap)) {
            pending.forEach { step ->
                Tag(
                    text = stringResource(if (step == SetupStep.Popup) R.string.setup_card_popup else R.string.setup_card_spam),
                    glyph = if (step == SetupStep.Popup) GlyphType.Sparkle else GlyphType.Archive,
                    onClick = onContinue,
                    selectable = false,
                )
            }
        }
        EssageButton(
            text = stringResource(R.string.setup_card_continue),
            onClick = onContinue,
            style = EssageButtonStyle.Accent,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** Done steps as a brand arc that sweeps to its place when the card appears, the count inside. */
@Composable
private fun ProgressRing(done: Int, total: Int) {
    val colors = EssageTheme.colors
    val type = EssageTheme.typography
    val reduced = EssageTheme.reducedMotion
    val target = done.toFloat() / total
    val sweep = remember { Animatable(if (reduced) target else 0f) }
    LaunchedEffect(target) { sweep.animateTo(target, EssageMotion.expressive()) }
    Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(48.dp)) {
            val stroke = 5.dp.toPx()
            val inset = stroke / 2
            val arcSize = Size(size.width - stroke, size.height - stroke)
            drawArc(
                color = colors.content.copy(alpha = 0.12f),
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(stroke),
            )
            drawArc(
                brush = Brush.sweepGradient(colors.glowColors + colors.glowColors.first()),
                startAngle = -90f,
                sweepAngle = 360f * sweep.value,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(stroke, cap = StrokeCap.Round),
            )
        }
        Text(
            localDigits("$done/$total"),
            style = type.caption.copy(fontFamily = type.fonts.semiBold, fontWeight = FontWeight.SemiBold),
        )
    }
}
