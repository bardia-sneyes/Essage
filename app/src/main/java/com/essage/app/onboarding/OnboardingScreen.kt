package com.essage.app.onboarding

import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.essage.core.designsystem.component.EssageButton
import com.essage.core.designsystem.component.EssageButtonStyle
import com.essage.core.designsystem.component.Rule
import com.essage.core.designsystem.theme.EssageMotion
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
    val reducedMotion = EssageTheme.reducedMotion
    val appear = remember { Animatable(if (reducedMotion) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (!reducedMotion) appear.animateTo(1f, EssageMotion.expressive())
    }

    // Each block rises a little further than the one above it, so the page assembles top-down.
    fun Modifier.rise(step: Int): Modifier = graphicsLayer {
        val p = appear.value
        translationY = (1f - p) * 48f * (step + 1)
        alpha = p.coerceIn(0f, 1f)
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(colors.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(spacing.l),
    ) {
        Row(Modifier.rise(0), horizontalArrangement = Arrangement.spacedBy(spacing.s)) {
            Text("00", style = type.label, color = colors.accentText)
            Text("/ SETUP", style = type.label)
        }
        Rule(Modifier.padding(top = spacing.s), thickness = EssageTheme.stroke.hairline)

        Spacer(Modifier.weight(1f))

        LogoSlabs(Modifier.rise(1))
        Spacer(Modifier.height(spacing.xl))
        Text(
            "Make Essage your messages app.",
            style = type.display,
            modifier = Modifier.rise(2),
        )
        Spacer(Modifier.height(spacing.l))
        Text(
            "Android lets only the default SMS app receive and send texts. Your existing messages stay right where they are.",
            style = type.body,
            color = colors.contentMuted,
            modifier = Modifier.rise(3),
        )
        Spacer(Modifier.height(spacing.l))
        Column(
            Modifier.rise(4),
            verticalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            listOf("Receive + send SMS", "One-time codes, instantly", "Nothing leaves the phone").forEach {
                Text("→ ${it.uppercase()}", style = type.label)
            }
        }

        Spacer(Modifier.weight(1f))

        EssageButton(
            text = "Set as default",
            onClick = onMakeDefault,
            style = EssageButtonStyle.Accent,
            modifier = Modifier
                .fillMaxWidth()
                .rise(5),
        )
        if (askedBefore) {
            Spacer(Modifier.height(spacing.m))
            Text(
                "NOT OFFERED? OPEN DEFAULT APPS SETTINGS",
                style = type.label,
                color = colors.contentMuted,
                modifier = Modifier
                    .clickable {
                        try {
                            context.startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
                        } catch (e: ActivityNotFoundException) {
                            context.startActivity(Intent(Settings.ACTION_SETTINGS))
                        }
                    }
                    .padding(vertical = spacing.s),
            )
        }
    }
}

/** The launcher mark at poster size: three slabs, the middle one short. */
@Composable
private fun LogoSlabs(modifier: Modifier = Modifier) {
    val colors = EssageTheme.colors
    val slab = Modifier
        .height(18.dp)
        .background(colors.accent)
        .border(EssageTheme.stroke.regular, colors.line)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(slab.width(96.dp))
        Box(slab.width(72.dp))
        Box(slab.width(96.dp))
    }
}
