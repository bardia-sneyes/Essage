package com.essage.app.onboarding

import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.Settings
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.essage.app.R
import com.essage.app.ui.CardRadius
import com.essage.app.ui.CardRow
import com.essage.app.ui.IconTile
import com.essage.core.designsystem.component.AuroraBackground
import com.essage.core.designsystem.component.EssageButton
import com.essage.core.designsystem.component.EssageButtonStyle
import com.essage.core.designsystem.component.GlassSurface
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.Tag
import com.essage.core.designsystem.component.entrance
import com.essage.core.designsystem.component.glow
import com.essage.core.designsystem.component.gradientBorder
import com.essage.core.designsystem.component.rememberEntrance
import com.essage.core.designsystem.theme.EssageTheme

/** Full-screen ask to become the default SMS app; without the role nothing else works. */
@Composable
fun OnboardingScreen(
    askedBefore: Boolean,
    onMakeDefault: () -> Unit,
) {
    val colors = EssageTheme.colors
    val spacing = EssageTheme.spacing
    val type = EssageTheme.typography
    val context = LocalContext.current

    // The page assembles top-down, each block gliding in a beat after the one above it.
    @Composable
    fun Modifier.rise(step: Int): Modifier {
        val appear = rememberEntrance("onboarding-$step", step, play = true)
        return entrance({ appear.value }, distance = 28.dp)
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(colors.background),
    ) {
        AuroraBackground(Modifier.fillMaxSize(), intensity = 1.2f, drift = true)
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = spacing.gutter, vertical = spacing.l),
        ) {
            // Free text and the mark sit a step in from the gutter; the card and button use it.
            val inset = Modifier.padding(horizontal = spacing.textInset - spacing.gutter)
            // The content scrolls (landscape, large fonts) while the button below stays on screen.
            // It is at least as tall as the area so the weighted spacers still centre it when it fits.
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = maxHeight)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Row(
                        Modifier.rise(0).then(inset),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(spacing.s),
                    ) {
                        Text(
                            stringResource(R.string.set_onb_setup),
                            style = type.label.copy(fontFamily = type.fonts.semiBold, fontWeight = FontWeight.SemiBold),
                            color = colors.contentMuted,
                            modifier = Modifier.weight(1f),
                        )
                        Tag(text = stringResource(R.string.set_onb_one_step))
                    }

                    Spacer(Modifier.weight(1f))

                    LogoMark(Modifier.rise(1).then(inset))
                    Spacer(Modifier.height(spacing.xl))
                    Text(
                        stringResource(R.string.set_onb_title),
                        style = type.display,
                        modifier = Modifier.rise(2).then(inset),
                    )
                    Spacer(Modifier.height(spacing.m))
                    Text(
                        stringResource(R.string.set_onb_body),
                        style = type.body,
                        color = colors.contentMuted,
                        modifier = Modifier.rise(3).then(inset),
                    )
                    Spacer(Modifier.height(spacing.xl))
                    GlassSurface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .rise(4),
                        shape = RoundedCornerShape(CardRadius),
                    ) {
                        Column(Modifier.padding(vertical = spacing.xs)) {
                            Benefits.forEachIndexed { index, benefit ->
                                CardRow(
                                    title = stringResource(benefit.title),
                                    subtitle = stringResource(benefit.detail),
                                    leading = { IconTile(benefit.glyph, hue = index * 0.35f) },
                                    divider = index > 0,
                                )
                            }
                        }
                    }

                    Spacer(Modifier.weight(1f))
                }
            }

            Spacer(Modifier.height(spacing.m))
            EssageButton(
                text = stringResource(R.string.set_make_default),
                onClick = onMakeDefault,
                style = EssageButtonStyle.Accent,
                modifier = Modifier
                    .fillMaxWidth()
                    .rise(5),
            )
            if (askedBefore) {
                Spacer(Modifier.height(spacing.s))
                Text(
                    stringResource(R.string.set_onb_not_offered),
                    style = type.label,
                    color = colors.accentText,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .rise(6)
                        .clip(EssageTheme.shapes.pill)
                        .clickable(role = Role.Button) {
                            try {
                                context.startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
                            } catch (e: ActivityNotFoundException) {
                                context.startActivity(Intent(Settings.ACTION_SETTINGS))
                            }
                        }
                        .padding(vertical = spacing.m),
                )
            }
        }
    }
}

private class Benefit(@StringRes val title: Int, @StringRes val detail: Int, val glyph: GlyphType)

private val Benefits = listOf(
    Benefit(R.string.set_onb_sms, R.string.set_onb_sms_detail, GlyphType.Send),
    Benefit(R.string.set_onb_codes, R.string.set_onb_codes_detail, GlyphType.Sparkle),
    Benefit(R.string.set_onb_private, R.string.set_onb_private_detail, GlyphType.Block),
)

/** The launcher mark at poster size: three slabs, the middle one short, on the brand sheen. */
@Composable
internal fun LogoMark(modifier: Modifier = Modifier, size: Dp = 88.dp) {
    val colors = EssageTheme.colors
    val shape = RoundedCornerShape(26.dp)
    Box(
        modifier
            .size(size)
            .glow(shape, 30.dp, brush = colors.brand, offsetY = 10.dp, alpha = 0.3f)
            .background(colors.brand, shape)
            .gradientBorder(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.4f), Color.Transparent)), shape),
        contentAlignment = Alignment.Center,
    ) {
        val slab = Modifier
            .height(9.dp)
            .background(colors.onAccent, CircleShape)
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Box(slab.width(40.dp))
            Box(slab.width(30.dp))
            Box(slab.width(40.dp))
        }
    }
}
