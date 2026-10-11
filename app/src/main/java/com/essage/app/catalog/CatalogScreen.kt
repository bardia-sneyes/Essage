package com.essage.app.catalog

import android.os.Build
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.essage.app.util.copySensitive
import com.essage.core.designsystem.component.Block
import com.essage.core.designsystem.component.CodeText
import com.essage.core.designsystem.component.Counter
import com.essage.core.designsystem.component.EmptyState
import com.essage.core.designsystem.component.EssageButton
import com.essage.core.designsystem.component.EssageButtonStyle
import com.essage.core.designsystem.component.EssageSnackbarHost
import com.essage.core.designsystem.component.EssageSnackbarHostState
import com.essage.core.designsystem.component.EssageTextField
import com.essage.core.designsystem.component.EssageTopBar
import com.essage.core.designsystem.component.GlyphButton
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.HairlineRule
import com.essage.core.designsystem.component.ListRow
import com.essage.core.designsystem.component.LoadingBar
import com.essage.core.designsystem.component.Monogram
import com.essage.core.designsystem.component.SearchField
import com.essage.core.designsystem.component.SectionHeader
import com.essage.core.designsystem.component.SkeletonRows
import com.essage.core.designsystem.component.SnackbarTone
import com.essage.core.designsystem.component.SwipeAction
import com.essage.core.designsystem.component.SwipeActionsBox
import com.essage.core.designsystem.component.SwipeTone
import com.essage.core.designsystem.component.SwitchRow
import com.essage.core.designsystem.component.Tag
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.ThemeMode
import com.essage.core.designsystem.theme.rememberEssageHaptics
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.random.Random

/**
 * Showcase: every design token and component on one screen, so the look and motion can be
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
    val snackbar = remember { EssageSnackbarHostState() }
    Box(
        Modifier
            .fillMaxSize()
            .background(EssageTheme.colors.background),
    ) {
        Column(Modifier.fillMaxSize()) {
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
                item { Section(8, "Glyphs") { GlyphSamples() } }
                item { Section(9, "Rows") { RowSamples() } }
                item { Section(10, "Swipe") { SwipeDemo(snackbar) } }
                item { Section(11, "States") { StateSamples() } }
                item { Section(12, "Feedback") { FeedbackSamples(snackbar) } }
            }
        }
        EssageSnackbarHost(
            state = snackbar,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(spacing.l),
        )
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
        Text("Inter Display for headlines", style = type.title)
        Text(
            "Body copy sits in Inter at 16 on 22. Codes, times and counts use tabular figures. Persian sets in Vazirmatn.",
            style = type.body,
        )
        Text("Label · 13 medium · 12:45", style = type.label)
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
                if (index > 0) HairlineRule()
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
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                thread.snippet,
                                style = EssageTheme.typography.body,
                                color = EssageTheme.colors.contentMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (thread.unread) Counter(count = 2)
                        }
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
        SwitchRow(title = "Auto-copy codes", checked = autoCopy, onCheckedChange = { autoCopy = it })
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            SwitchRow(title = "Wallpaper accent", checked = dynamicColor, onCheckedChange = onDynamicColorChange)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GlyphSamples() {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(EssageTheme.spacing.s),
        verticalArrangement = Arrangement.spacedBy(EssageTheme.spacing.s),
    ) {
        GlyphType.entries.forEach { type ->
            GlyphButton(type = type, label = type.name, onClick = {}, accent = type == GlyphType.Plus)
        }
    }
}

@Composable
private fun RowSamples() {
    var notify by rememberSaveable { mutableStateOf(true) }
    Column {
        SectionHeader(index = null, title = "Pinned", trailing = "2")
        ListRow(
            title = "Ada Lovelace",
            subtitle = "+1 555 0100 · MOBILE",
            leading = { Monogram(name = "Ada Lovelace") },
            trailing = { Counter(count = 3) },
            onClick = {},
        )
        ListRow(
            title = "BANK-ALERT",
            subtitle = "SHORT CODE",
            leading = { Monogram(name = "#", accent = true) },
            trailing = { GlyphButton(type = GlyphType.Plus, label = "Add", onClick = {}) },
            onClick = {},
        )
        SwitchRow(
            title = "Notifications",
            detail = "One line of mono detail under a grotesk title",
            checked = notify,
            onCheckedChange = { notify = it },
            modifier = Modifier.padding(top = EssageTheme.spacing.m),
        )
    }
}

/** A real swipe row: read toggles in place, delete leaves and offers undo. */
@Composable
private fun SwipeDemo(snackbar: EssageSnackbarHostState) {
    val scope = rememberCoroutineScope()
    var unread by remember { mutableStateOf(true) }
    var deleted by remember { mutableStateOf(false) }
    Block(contentPadding = PaddingValues(0.dp)) {
        if (deleted) {
            Text(
                "DELETED · WAITING ON UNDO",
                style = EssageTheme.typography.label,
                color = EssageTheme.colors.contentMuted,
                modifier = Modifier.padding(EssageTheme.spacing.l),
            )
        } else {
            SwipeActionsBox(
                startAction = SwipeAction(
                    label = if (unread) "Read" else "Unread",
                    glyph = if (unread) GlyphType.Read else GlyphType.Unread,
                    tone = SwipeTone.Accent,
                    onSwipe = { unread = !unread },
                ),
                endAction = SwipeAction(
                    label = "Delete",
                    glyph = GlyphType.Trash,
                    tone = SwipeTone.Danger,
                    dismisses = true,
                    onSwipe = {
                        deleted = true
                        scope.launch {
                            if (snackbar.show("Deleted Ada Lovelace", "Undo", durationMillis = 5_000L)) deleted = false
                        }
                    },
                ),
                contentBackground = EssageTheme.colors.surface,
            ) {
                ListRow(
                    title = "Swipe me",
                    subtitle = "RIGHT: ${if (unread) "READ" else "UNREAD"} · LEFT: DELETE",
                    strong = unread,
                    leading = { Monogram(name = "Ada Lovelace", accent = unread) },
                    divider = false,
                    contentPadding = PaddingValues(EssageTheme.spacing.m),
                )
            }
        }
    }
}

@Composable
private fun StateSamples() {
    var query by rememberSaveable { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(EssageTheme.spacing.m)) {
        SearchField(value = query, onValueChange = { query = it }, placeholder = "Messages, names, numbers")
        LoadingBar()
        Block(contentPadding = PaddingValues(0.dp)) { SkeletonRows(count = 2) }
        Block(contentPadding = PaddingValues(0.dp)) {
            EmptyState(title = "Nothing here.", detail = "Texts you send and receive land here")
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FeedbackSamples(snackbar: EssageSnackbarHostState) {
    val scope = rememberCoroutineScope()
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(EssageTheme.spacing.s),
        verticalArrangement = Arrangement.spacedBy(EssageTheme.spacing.s),
    ) {
        EssageButton(
            text = "Toast",
            style = EssageButtonStyle.Outline,
            onClick = { scope.launch { snackbar.show("Code 482913 copied") } },
        )
        EssageButton(
            text = "Undo",
            style = EssageButtonStyle.Outline,
            onClick = { scope.launch { snackbar.show("Thread deleted", "Undo") } },
        )
        EssageButton(
            text = "Error",
            style = EssageButtonStyle.Outline,
            onClick = { scope.launch { snackbar.show("Couldn't send", tone = SnackbarTone.Danger) } },
        )
    }
}
