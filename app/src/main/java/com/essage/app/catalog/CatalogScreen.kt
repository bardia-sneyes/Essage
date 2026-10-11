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
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.essage.app.ui.CardLabel
import com.essage.app.ui.CardRadius
import com.essage.app.ui.GroupCard
import com.essage.app.ui.LargeTitleScaffold
import com.essage.app.ui.ScreenGutter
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
import com.essage.core.designsystem.component.GlassSurface
import com.essage.core.designsystem.component.glow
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
    val snackbar = remember { EssageSnackbarHostState() }
    val sections: List<Pair<String, @Composable () -> Unit>> = listOf(
        "Type" to { TypeSamples() },
        "Color" to { ColorSwatches() },
        "Inbox" to { InboxPreview() },
        "Code" to { CodeDemo() },
        "Buttons" to { ButtonSamples() },
        "Tags" to { TagSamples() },
        "Input" to { InputSamples(dynamicColor = dynamicColor, onDynamicColorChange = onDynamicColorChange) },
        "Glyphs" to { GlyphSamples() },
        "Rows" to { RowSamples() },
        "Swipe" to { SwipeDemo(snackbar) },
        "States" to { StateSamples() },
        "Feedback" to { FeedbackSamples(snackbar) },
    )
    LargeTitleScaffold(
        title = "Design system",
        subtitle = "Every token and component, live",
        onBack = null,
        actions = {
            Tag(
                text = themeMode.name,
                selected = true,
                glyph = GlyphType.Sparkle,
                onClick = { onThemeModeChange(themeMode.next()) },
            )
        },
        overlay = { EssageSnackbarHost(state = snackbar) },
    ) { stagger ->
        sections.forEachIndexed { index, (title, content) ->
            item(key = title) {
                Column(
                    with(stagger) { Modifier.enter(title, index + 1) }.padding(horizontal = ScreenGutter),
                    verticalArrangement = Arrangement.spacedBy(EssageTheme.spacing.s),
                ) {
                    CardLabel(title)
                    content()
                }
            }
        }
    }
}

private fun ThemeMode.next(): ThemeMode = ThemeMode.entries[(ordinal + 1) % ThemeMode.entries.size]

@Composable
private fun TypeSamples() {
    val type = EssageTheme.typography
    Column(verticalArrangement = Arrangement.spacedBy(EssageTheme.spacing.s)) {
        Text("Say less", style = type.display)
        Text("Messages, beautifully simple", style = type.headline)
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
        Column(Modifier.width(160.dp)) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(72.dp)
                    .glow(EssageTheme.shapes.m, 18.dp, brush = c.brand, offsetY = 6.dp, alpha = 0.25f)
                    .background(c.brand, EssageTheme.shapes.m),
            )
            Text(
                "Brand sheen",
                style = EssageTheme.typography.caption,
                color = c.contentMuted,
                modifier = Modifier.padding(top = EssageTheme.spacing.xs),
            )
        }
        swatches.forEach { (name, color) ->
            Column(Modifier.width(72.dp)) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .background(color, EssageTheme.shapes.m)
                        .border(1.dp, c.lineSubtle, EssageTheme.shapes.m),
                )
                Text(
                    name.replaceFirstChar { it.uppercase() },
                    style = EssageTheme.typography.caption,
                    color = c.contentMuted,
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
    SampleThread("Bank alert", "Your one-time code is 482913. Do not share it.", "09:38", unread = true, chip = "482913"),
    SampleThread("+1 555 0100", "Your parcel is out for delivery today", "Yesterday", unread = false, chip = "1Z999AA1"),
    SampleThread("Mom", "Call me when you land", "Mon", unread = false),
)

@Composable
private fun InboxPreview() {
    val spacing = EssageTheme.spacing
    GroupCard {
        Column {
            sampleThreads.forEachIndexed { index, thread ->
                if (index > 0) HairlineRule(Modifier.padding(start = 78.dp, end = spacing.l))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {}
                        .padding(horizontal = spacing.l - spacing.xxs, vertical = spacing.m),
                    horizontalArrangement = Arrangement.spacedBy(spacing.m + spacing.xxs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Monogram(name = thread.name, accent = thread.unread, size = 48.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xxs)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                thread.name,
                                style = EssageTheme.typography.bodyStrong,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                thread.time,
                                style = EssageTheme.typography.caption,
                                color = if (thread.unread) EssageTheme.colors.accentText else EssageTheme.colors.contentMuted,
                            )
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
        GlassSurface(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(CardRadius))
                .clickable {
                    copySensitive(context, code)
                    haptics.confirm()
                    copied = true
                }
                .animateContentSize(EssageMotion.standard()),
            shape = RoundedCornerShape(CardRadius),
        ) {
            Column(Modifier.padding(spacing.l), verticalArrangement = Arrangement.spacedBy(spacing.m)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.m)) {
                    Monogram(name = "Bank alert", size = 36.dp)
                    Text("Bank alert", style = EssageTheme.typography.bodyStrong, modifier = Modifier.weight(1f))
                    Text("Now", style = EssageTheme.typography.caption, color = EssageTheme.colors.contentMuted)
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
                        Text("Tap to copy", style = EssageTheme.typography.label, color = EssageTheme.colors.contentMuted)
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
        CardLabel("Pinned", glyph = GlyphType.Pin, trailing = "2")
        ListRow(
            title = "Ada Lovelace",
            subtitle = "+1 555 0100 · Mobile",
            leading = { Monogram(name = "Ada Lovelace") },
            trailing = { Counter(count = 3) },
            onClick = {},
        )
        ListRow(
            title = "Bank alert",
            subtitle = "Short code",
            leading = { Monogram(name = "#", accent = true) },
            trailing = { GlyphButton(type = GlyphType.Plus, label = "Add", onClick = {}) },
            onClick = {},
        )
        SwitchRow(
            title = "Notifications",
            detail = "A muted line of detail under the title",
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
    GroupCard {
        if (deleted) {
            Text(
                "Deleted, waiting on undo",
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
                contentBackground = EssageTheme.colors.surfaceRaised,
            ) {
                ListRow(
                    title = "Swipe me",
                    subtitle = "Right: mark ${if (unread) "read" else "unread"} · Left: delete",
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
        GroupCard { SkeletonRows(count = 2) }
        GroupCard {
            EmptyState(title = "Nothing here", detail = "Texts you send and receive land here")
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
