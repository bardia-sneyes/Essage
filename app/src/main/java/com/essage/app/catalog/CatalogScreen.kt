package com.essage.app.catalog

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.essage.core.designsystem.component.Block
import com.essage.core.designsystem.component.CodeText
import com.essage.core.designsystem.component.EssageButton
import com.essage.core.designsystem.component.EssageButtonStyle
import com.essage.core.designsystem.component.EssageSwitch
import com.essage.core.designsystem.component.EssageTextField
import com.essage.core.designsystem.component.EssageTopBar
import com.essage.core.designsystem.component.Monogram
import com.essage.core.designsystem.component.Rule
import com.essage.core.designsystem.component.SectionHeader
import com.essage.core.designsystem.component.Tag
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.ThemeMode
import com.essage.core.designsystem.theme.rememberEssageHaptics
import kotlinx.coroutines.delay
import kotlin.random.Random

/**
 * M0 showcase: every design token and component on one screen, so the look and motion can be
 * judged on a real phone before the messaging screens exist.
 */
@Composable
fun CatalogScreen(
    themeMode: ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit,
    dynamicColor: Boolean,
    onDynamicColorChange: (Boolean) -> Unit,
) {
    val spacing = EssageTheme.spacing
    val navBars = WindowInsets.navigationBars.asPaddingValues()
    Column(
        Modifier
            .fillMaxSize()
            .background(EssageTheme.colors.background),
    ) {
        EssageTopBar(title = "Essage") {
            Tag(
                text = themeMode.name,
                selected = true,
                onClick = { onThemeModeChange(themeMode.next()) },
            )
        }
        LazyColumn(
            contentPadding = PaddingValues(
                start = spacing.l,
                end = spacing.l,
                top = spacing.l,
                bottom = spacing.xxxl + navBars.calculateBottomPadding(),
            ),
            verticalArrangement = Arrangement.spacedBy(spacing.xl),
        ) {
            item { Section(1, "Type") { TypeSamples() } }
            item { Section(2, "Color") { ColorSwatches() } }
            item { Section(3, "Inbox") { InboxPreview() } }
            item { Section(4, "Code") { CodeDemo() } }
            item { Section(5, "Buttons") { ButtonSamples() } }
            item { Section(6, "Tags") { TagSamples() } }
            item {
                Section(7, "Input") {
                    InputSamples(dynamicColor = dynamicColor, onDynamicColorChange = onDynamicColorChange)
                }
            }
        }
    }
}

private fun ThemeMode.next(): ThemeMode = ThemeMode.entries[(ordinal + 1) % ThemeMode.entries.size]

@Composable
private fun Section(index: Int, title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(EssageTheme.spacing.m)) {
        SectionHeader(index = index, title = title)
        content()
    }
}

@Composable
private fun TypeSamples() {
    val type = EssageTheme.typography
    Column(verticalArrangement = Arrangement.spacedBy(EssageTheme.spacing.s)) {
        Text("Say less.", style = type.display)
        Text("Messages, stripped down", style = type.headline)
        Text("Grotesk for words, mono for machines", style = type.title)
        Text(
            "Body copy sits in Space Grotesk at 16 on 22. Codes, times and numbers use JetBrains Mono.",
            style = type.body,
        )
        Text("LABEL / 12 MONO BOLD", style = type.label)
        Text("09:41 · +1 555 0100 · 2026-10-11", style = type.caption, color = EssageTheme.colors.contentMuted)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColorSwatches() {
    val c = EssageTheme.colors
    val swatches = listOf(
        "background" to c.background,
        "surface" to c.surface,
        "raised" to c.surfaceRaised,
        "content" to c.content,
        "muted" to c.contentMuted,
        "accent" to c.accent,
        "danger" to c.danger,
    )
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(EssageTheme.spacing.s),
        verticalArrangement = Arrangement.spacedBy(EssageTheme.spacing.s),
        maxItemsInEachRow = 4,
    ) {
        swatches.forEach { (name, color) ->
            Column(Modifier.width(72.dp)) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .background(color)
                        .border(EssageTheme.stroke.regular, c.line),
                )
                Text(
                    name.uppercase(),
                    style = EssageTheme.typography.caption,
                    modifier = Modifier.padding(top = EssageTheme.spacing.xs),
                )
            }
        }
    }
}

private data class SampleThread(
    val name: String,
    val snippet: String,
    val time: String,
    val unread: Boolean,
    val chip: String? = null,
)

private val sampleThreads = listOf(
    SampleThread("Ada Lovelace", "Running late, save me a seat", "09:41", unread = true),
    SampleThread("BANK-ALERT", "Your one-time code is 482913. Do not share it.", "09:38", unread = true, chip = "482913"),
    SampleThread("+1 555 0100", "Your parcel is out for delivery today", "Yesterday", unread = false, chip = "1Z999AA1"),
    SampleThread("Mom", "Call me when you land", "Mon", unread = false),
)

@Composable
private fun InboxPreview() {
    val spacing = EssageTheme.spacing
    Block(contentPadding = PaddingValues(0.dp)) {
        Column {
            sampleThreads.forEachIndexed { index, thread ->
                if (index > 0) Rule(thickness = EssageTheme.stroke.hairline, color = EssageTheme.colors.lineSubtle)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {}
                        .padding(spacing.m),
                    horizontalArrangement = Arrangement.spacedBy(spacing.m),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Monogram(name = thread.name, accent = thread.unread)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xxs)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                thread.name,
                                style = if (thread.unread) EssageTheme.typography.bodyStrong else EssageTheme.typography.body,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text(thread.time, style = EssageTheme.typography.caption, color = EssageTheme.colors.contentMuted)
                        }
                        Text(
                            thread.snippet,
                            style = EssageTheme.typography.body,
                            color = EssageTheme.colors.contentMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (thread.chip != null) {
                            Spacer(Modifier.height(spacing.xs))
                            Tag(text = thread.chip, accent = true)
                        }
                    }
                }
            }
        }
    }
}

/** A taste of the OTP card: sender, the code, tap to copy with a haptic and a "copied" morph. */
@Composable
private fun CodeDemo() {
    val context = LocalContext.current
    val haptics = rememberEssageHaptics()
    val spacing = EssageTheme.spacing
    var code by rememberSaveable { mutableStateOf("482913") }
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1600)
            copied = false
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(spacing.m)) {
        Block(
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    copySensitive(context, code)
                    haptics.confirm()
                    copied = true
                }
                .animateContentSize(EssageMotion.standard()),
            fill = EssageTheme.colors.surface,
            borderWidth = EssageTheme.stroke.heavy,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(spacing.m)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("BANK-ALERT", style = EssageTheme.typography.label, modifier = Modifier.weight(1f))
                    Text("NOW", style = EssageTheme.typography.caption, color = EssageTheme.colors.contentMuted)
                }
                CodeText(code = code)
                AnimatedContent(
                    targetState = copied,
                    transitionSpec = {
                        (fadeIn(EssageMotion.snappy()) + scaleIn(EssageMotion.expressive(), initialScale = 0.8f))
                            .togetherWith(fadeOut(EssageMotion.snappy()))
                    },
                    label = "copied",
                ) { isCopied ->
                    if (isCopied) {
                        Tag(text = "Copied", accent = true)
                    } else {
                        Text("TAP TO COPY", style = EssageTheme.typography.label, color = EssageTheme.colors.contentMuted)
                    }
                }
            }
        }
        EssageButton(
            text = "New code",
            style = EssageButtonStyle.Outline,
            onClick = { code = Random.nextInt(100_000, 1_000_000).toString() },
        )
    }
}

private fun copySensitive(context: Context, text: String) {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
    val clip = ClipData.newPlainText("code", text)
    // Keeps the code out of the clipboard preview on Android 13+.
    val sensitiveKey = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ClipDescription.EXTRA_IS_SENSITIVE
    } else {
        "android.content.extra.IS_SENSITIVE"
    }
    clip.description.extras = PersistableBundle().apply { putBoolean(sensitiveKey, true) }
    clipboard.setPrimaryClip(clip)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ButtonSamples() {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(EssageTheme.spacing.s),
        verticalArrangement = Arrangement.spacedBy(EssageTheme.spacing.s),
    ) {
        EssageButton(text = "Send", onClick = {})
        EssageButton(text = "Copy code", onClick = {}, style = EssageButtonStyle.Accent)
        EssageButton(text = "Later", onClick = {}, style = EssageButtonStyle.Outline)
        EssageButton(text = "Disabled", onClick = {}, enabled = false)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TagSamples() {
    val sections = listOf("All", "Personal", "OTP", "Transactions", "Deliveries", "Promotions")
    var selected by rememberSaveable { mutableStateOf("All") }
    Column(verticalArrangement = Arrangement.spacedBy(EssageTheme.spacing.m)) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(EssageTheme.spacing.s),
            verticalArrangement = Arrangement.spacedBy(EssageTheme.spacing.s),
        ) {
            sections.forEach { name ->
                Tag(text = name, selected = name == selected, onClick = { selected = name })
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(EssageTheme.spacing.s)) {
            Tag(text = "$ 1,250.00", accent = true)
            Tag(text = "Fri 14:00", accent = true)
        }
    }
}

@Composable
private fun InputSamples(dynamicColor: Boolean, onDynamicColorChange: (Boolean) -> Unit) {
    var draft by rememberSaveable { mutableStateOf("") }
    var autoCopy by rememberSaveable { mutableStateOf(true) }
    Column(verticalArrangement = Arrangement.spacedBy(EssageTheme.spacing.m)) {
        EssageTextField(
            value = draft,
            onValueChange = { draft = it },
            placeholder = "Type a message",
            modifier = Modifier.fillMaxWidth(),
        )
        SwitchRow("Auto-copy codes", autoCopy) { autoCopy = it }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            SwitchRow("Wallpaper accent", dynamicColor, onDynamicColorChange)
        }
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = EssageTheme.typography.bodyStrong, modifier = Modifier.weight(1f))
        EssageSwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

