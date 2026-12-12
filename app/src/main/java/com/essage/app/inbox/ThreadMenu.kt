package com.essage.app.inbox

import android.icu.text.ListFormatter
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.essage.app.R
import com.essage.app.brands.SenderAvatar
import com.essage.app.conversation.MuteDuration
import com.essage.app.conversation.displayLabel
import com.essage.app.ui.EssageSheetDialog
import com.essage.app.ui.rememberAskFirst
import com.essage.core.designsystem.component.Glyph
import com.essage.core.designsystem.component.GlyphButton
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.GroupMonogram
import com.essage.core.designsystem.component.HairlineRule
import com.essage.core.designsystem.component.glass
import com.essage.core.designsystem.component.roll
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.localDigits
import com.essage.core.designsystem.theme.orSnap
import com.essage.core.designsystem.theme.rememberEssageHaptics
import com.essage.core.designsystem.theme.rememberPersianText
import kotlinx.coroutines.delay

/** The threads a menu is open for: one that was held, or ([bulk]) those that were selected. */
internal class ThreadMenuTarget(val items: List<InboxItem>, val bulk: Boolean) {
    val heldThread: Long? get() = if (bulk) null else items.firstOrNull()?.threadId
}

/**
 * The menu of a held thread, or of all selected ones, as a bottom sheet while [target] is set. It
 * closes before it acts. [onSelect] starts selecting with the held thread; [onActed] runs after
 * any other action.
 */
@Composable
internal fun ThreadMenuSheet(
    target: ThreadMenuTarget?,
    archived: Boolean,
    actions: ThreadActions,
    onDismiss: () -> Unit,
    onSelect: (InboxItem) -> Unit,
    onActed: () -> Unit = {},
) {
    // Sliding away, the sheet still shows what it was open for.
    var shown by remember { mutableStateOf(target) }
    if (target != null && shown !== target) shown = target
    val open by rememberUpdatedState(target != null)
    EssageSheetDialog(visible = target != null, onDismiss = onDismiss) {
        val menu = shown ?: return@EssageSheetDialog
        key(menu) {
            ThreadMenu(
                menu = menu,
                archived = archived,
                actions = actions,
                onSelect = {
                    if (open) {
                        onDismiss()
                        onSelect(it)
                    }
                },
                act = { action ->
                    // Not again by a second tap while it slides away.
                    if (open) {
                        onDismiss()
                        action()
                        onActed()
                    }
                },
            )
        }
    }
}

private enum class MenuPage { Actions, Mute, Block }

/** What the sheet holds. Mute and Block turn it to a page of their own, and back. */
@Composable
internal fun ColumnScope.ThreadMenu(
    menu: ThreadMenuTarget,
    archived: Boolean,
    actions: ThreadActions,
    onSelect: (InboxItem) -> Unit,
    /** Closes the menu and does the thing. */
    act: (() -> Unit) -> Unit,
) {
    val spacing = EssageTheme.spacing
    val reduced = EssageTheme.reducedMotion
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    var page by remember { mutableStateOf(MenuPage.Actions) }
    // The buttons pop in once, with the sheet; coming back from a page finds them in place.
    var arriving by remember { mutableStateOf(true) }
    val open: (MenuPage) -> Unit = {
        arriving = false
        page = it
    }
    val scroll = rememberScrollState()
    AnimatedContent(
        targetState = page,
        transitionSpec = {
            // Deeper comes in from the end edge, back from the start.
            val deeper = targetState != MenuPage.Actions
            val side = if (deeper != rtl) 1 else -1
            val slide = EssageMotion.transition<IntOffset>().orSnap(reduced)
            val fade = EssageMotion.snappy<Float>().orSnap(reduced)
            (slideInHorizontally(slide) { it / 3 * side } + fadeIn(fade)) togetherWith
                (slideOutHorizontally(slide) { -it / 3 * side } + fadeOut(fade)) using
                SizeTransform(clip = false) { _, _ -> EssageMotion.transition<IntSize>().orSnap(reduced) }
        },
        label = "menuPage",
        modifier = Modifier
            .fillMaxWidth()
            .weight(1f, fill = false)
            // Only when it is taller than the screen: else a drag belongs to the sheet, which it closes.
            .verticalScroll(scroll, enabled = scroll.maxValue in 1 until Int.MAX_VALUE)
            .padding(top = spacing.l),
    ) { current ->
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(spacing.l)) {
            when (current) {
                MenuPage.Actions -> MainPage(menu, archived, actions, arriving, open, onSelect, act)
                MenuPage.Mute -> {
                    PageTitle(stringResource(R.string.conv_mute_title), stringResource(R.string.conv_mute_message)) { open(MenuPage.Actions) }
                    ActionGroup {
                        MuteDuration.entries.forEachIndexed { index, duration ->
                            if (index > 0) ActionRule()
                            ActionRow(
                                glyph = if (duration == MuteDuration.Always) GlyphType.Mute else GlyphType.Clock,
                                label = duration.displayLabel(),
                                order = null,
                            ) { act { actions.mute(menu.items, duration) } }
                        }
                    }
                }
                MenuPage.Block -> {
                    val senders = menu.items.filter { it.sender != null }
                    val count = senders.size
                    PageTitle(
                        title = if (count == 1) {
                            stringResource(R.string.conv_block_title, senders.first().conversation.title)
                        } else {
                            pluralStringResource(R.plurals.inbox_block_many_title, count, count)
                        },
                        message = stringResource(if (count == 1) R.string.conv_block_message else R.string.inbox_block_many_message),
                    ) { open(MenuPage.Actions) }
                    ActionGroup {
                        ActionRow(GlyphType.Block, stringResource(R.string.inbox_block), order = null) { act { actions.block(senders, delete = false) } }
                        ActionRule()
                        ActionRow(GlyphType.Trash, stringResource(R.string.inbox_block_delete), order = null, danger = true) {
                            act { actions.block(senders, delete = true) }
                        }
                    }
                }
            }
        }
    }
    // Back turns back to the actions first; composed after the sheet's own, so it is asked first.
    if (page != MenuPage.Actions) BackHandler { open(MenuPage.Actions) }
}

@Composable
private fun MainPage(
    menu: ThreadMenuTarget,
    archived: Boolean,
    actions: ThreadActions,
    arriving: Boolean,
    open: (MenuPage) -> Unit,
    onSelect: (InboxItem) -> Unit,
    act: (() -> Unit) -> Unit,
) {
    val spacing = EssageTheme.spacing
    val items = menu.items
    val single = items.singleOrNull()?.takeUnless { menu.bulk }
    val unread = items.any { it.conversation.unreadCount > 0 }
    val muted = items.all { it.isMuted }
    val senders = items.filter { it.sender != null }
    val spam = senders.all { it.isSpam }
    var blocked by remember { mutableStateOf(false) }
    if (single != null) LaunchedEffect(single) { blocked = actions.isBlocked(single) }
    // Each button's turn to come in, or null once they are there.
    var next = 0
    fun turn(): Int? = if (arriving) next++ else null

    if (single != null) ThreadHeader(single) else SelectionHeader(items, arriving)

    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(spacing.xs)) {
        val tile = Modifier.weight(1f)
        if (single != null && !archived) {
            val pinned = single.isPinned
            ActionTile(
                if (pinned) GlyphType.Unpin else GlyphType.Pin,
                stringResource(if (pinned) R.string.inbox_unpin else R.string.inbox_pin),
                turn(), tile,
            ) { act { actions.pin(single, !pinned) } }
        }
        ActionTile(
            if (unread) GlyphType.Read else GlyphType.Unread,
            stringResource(if (unread) R.string.inbox_mark_read else R.string.inbox_mark_unread),
            turn(), tile,
        ) { act { actions.markRead(items, read = unread) } }
        ActionTile(
            if (muted) GlyphType.Unmute else GlyphType.Mute,
            stringResource(if (muted) R.string.inbox_unmute else R.string.inbox_mute),
            turn(), tile,
        ) { if (muted) act { actions.unmute(items) } else open(MenuPage.Mute) }
        if (single != null) {
            ActionTile(GlyphType.Select, stringResource(R.string.inbox_select), turn(), tile) { onSelect(single) }
        } else {
            ArchiveTile(archived, turn(), tile) { act { if (archived) actions.unarchive(items) else actions.archive(items) } }
        }
    }

    if (single != null) {
        ActionGroup {
            if (single.code != null) {
                ActionRow(GlyphType.Copy, stringResource(R.string.inbox_copy_code, single.code), turn()) { act { actions.copyCode(single) } }
                ActionRule()
            }
            ActionRow(
                if (archived) GlyphType.Unarchive else GlyphType.Archive,
                stringResource(if (archived) R.string.inbox_unarchive else R.string.inbox_archive),
                turn(),
            ) { act { if (archived) actions.unarchive(items) else actions.archive(items) } }
        }
    }

    ActionGroup {
        if (senders.isNotEmpty()) {
            // Groups have no one sender to report or block: say how many of the selected ones are meant.
            val some = senders.size.takeIf { it < items.size }
            ActionRow(
                if (spam) GlyphType.Check else GlyphType.Flag,
                stringResource(if (spam) R.string.inbox_not_spam else R.string.inbox_report_spam),
                turn(),
                count = some,
            ) { act { actions.judgeSpam(senders, isSpam = !spam) } }
            ActionRule()
            ActionRow(
                GlyphType.Block,
                stringResource(if (blocked) R.string.inbox_unblock else R.string.inbox_block),
                turn(),
                count = some,
            ) { if (blocked && single != null) act { actions.unblock(single) } else open(MenuPage.Block) }
            ActionRule()
        }
        if (single != null) {
            ActionRow(GlyphType.Trash, stringResource(R.string.inbox_delete), turn(), danger = true) { act { actions.delete(items) } }
        } else {
            // Many at once asks first: the row turns into the question, and a second tap answers it.
            val ask = rememberAskFirst()
            ActionRow(
                GlyphType.Trash,
                if (ask.asking) pluralStringResource(R.plurals.inbox_delete_many_ask, items.size, items.size) else stringResource(R.string.inbox_delete),
                turn(),
                danger = true,
                asking = ask.asking,
            ) { ask.tap { act { actions.delete(items) } } }
        }
    }
}

@Composable
private fun ArchiveTile(archived: Boolean, order: Int?, modifier: Modifier, onClick: () -> Unit) = ActionTile(
    if (archived) GlyphType.Unarchive else GlyphType.Archive,
    stringResource(if (archived) R.string.inbox_unarchive else R.string.inbox_archive),
    order, modifier, onClick = onClick,
)

/** The held thread: its avatar, name and the start of its last message. */
@Composable
private fun ThreadHeader(item: InboxItem) {
    val spacing = EssageTheme.spacing
    val type = EssageTheme.typography
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.m)) {
        ThreadAvatar(item)
        Column(Modifier.weight(1f)) {
            Text(
                text = rememberPersianText(item.conversation.title),
                style = type.bodyStrong.copy(textDirection = TextDirection.ContentOrLtr),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() },
            )
            val snippet = item.conversation.snippet
            if (snippet.isNotBlank()) {
                Text(
                    text = rememberPersianText(threadPreview(snippet)),
                    style = type.bodySmall,
                    color = EssageTheme.colors.contentMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** The selected threads: their avatars dealt out like cards, how many, and who. */
@Composable
private fun SelectionHeader(items: List<InboxItem>, arriving: Boolean) {
    val colors = EssageTheme.colors
    val spacing = EssageTheme.spacing
    val type = EssageTheme.typography
    val sheet = if (colors.isDark) colors.surfaceRaised else colors.surface
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.m)) {
        Row(horizontalArrangement = Arrangement.spacedBy((-16).dp)) {
            items.take(MAX_AVATARS).forEachIndexed { index, item ->
                val dealt = rememberPop(if (arriving) index * 2 else null)
                Box(
                    Modifier
                        .graphicsLayer {
                            // From the first one's place out to its own.
                            val back = 1f - dealt.value
                            translationX = back * index * 36.dp.toPx() * if (rtl) 1f else -1f
                            rotationZ = back * index * -10f
                        }
                        .background(sheet, CircleShape)
                        .padding(2.dp),
                ) { ThreadAvatar(item) }
            }
        }
        Column(Modifier.weight(1f)) {
            Text(
                text = pluralStringResource(R.plurals.inbox_conversations, items.size, items.size),
                style = type.bodyStrong,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() },
            )
            val names = remember(items) { ListFormatter.getInstance().format(items.map { it.conversation.title }) }
            Text(
                text = rememberPersianText(names),
                style = type.bodySmall,
                color = colors.contentMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private const val MAX_AVATARS = 4

@Composable
private fun ThreadAvatar(item: InboxItem) {
    val conversation = item.conversation
    if (conversation.isGroup) {
        GroupMonogram(count = conversation.recipients.size, size = 48.dp)
    } else {
        SenderAvatar(name = conversation.title, brand = conversation.brand, size = 48.dp)
    }
}

@Composable
private fun PageTitle(title: String, message: String, onBack: () -> Unit) {
    val spacing = EssageTheme.spacing
    Column(verticalArrangement = Arrangement.spacedBy(spacing.s)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.m)) {
            GlyphButton(type = GlyphType.Back, label = stringResource(R.string.inbox_back), onClick = onBack)
            Text(
                text = rememberPersianText(title),
                style = EssageTheme.typography.title,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
        }
        Text(message, style = EssageTheme.typography.bodySmall, color = EssageTheme.colors.contentMuted)
    }
}

/**
 * 0 to 1 with a bounce, [order] steps after the sheet starts to rise; there from the start when null.
 */
@Composable
private fun rememberPop(order: Int?): Animatable<Float, *> {
    val reduced = EssageTheme.reducedMotion
    val pop = remember { Animatable(if (order == null || reduced) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (pop.value < 1f) {
            delay(POP_START_MILLIS + POP_STEP_MILLIS * (order ?: 0))
            pop.animateTo(1f, EssageMotion.expressive())
        }
    }
    return pop
}

/** The first button waits for the sheet to be partly up; each next one a little longer. */
private const val POP_START_MILLIS = 30L
private const val POP_STEP_MILLIS = 16L

/**
 * A round glass button with its name under it. It pops in on its turn ([order]), and its icon moves
 * the way its action does while pressed (see [LiveGlyph]).
 */
@Composable
private fun ActionTile(glyph: GlyphType, label: String, order: Int?, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val colors = EssageTheme.colors
    val spacing = EssageTheme.spacing
    val reduced = EssageTheme.reducedMotion
    val haptics = rememberEssageHaptics()
    val pop = rememberPop(order)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val press by animateFloatAsState(if (pressed) 1f else 0f, EssageMotion.snappy<Float>().orSnap(reduced), label = "tilePress")
    Column(
        modifier
            .clip(EssageTheme.shapes.l)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button) {
                haptics.press()
                onClick()
            }
            .padding(vertical = spacing.xs),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(spacing.s),
    ) {
        Box(
            Modifier
                .size(60.dp)
                .graphicsLayer {
                    val s = (0.5f + 0.5f * pop.value) * (1f - (1f - EssageMotion.ICON_PRESS_SCALE) * press)
                    scaleX = s
                    scaleY = s
                    alpha = (pop.value * 2f).coerceIn(0f, 1f)
                }
                .glass(CircleShape, colors)
                // Filled under the finger, like a key lighting up.
                .drawBehind { drawCircle(colors.content, alpha = press.coerceIn(0f, 1f)) },
            contentAlignment = Alignment.Center,
        ) {
            LiveGlyph(glyph, pressed, lerp(colors.content, colors.background, press.coerceIn(0f, 1f)), arrival = { pop.value })
        }
        Text(
            text = label,
            style = EssageTheme.typography.caption.copy(fontFamily = EssageTheme.typography.fonts.medium, fontWeight = FontWeight.Medium),
            color = colors.content,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.graphicsLayer { alpha = (pop.value * 2f).coerceIn(0f, 1f) },
        )
    }
}

/** Rows that belong together, on one soft card. */
@Composable
private fun ActionGroup(content: @Composable ColumnScope.() -> Unit) {
    val colors = EssageTheme.colors
    Column(
        Modifier
            .fillMaxWidth()
            .clip(EssageTheme.shapes.l)
            .background(colors.content.copy(alpha = if (colors.isDark) 0.05f else 0.035f)),
        content = content,
    )
}

/** Between two rows of a group, starting under their names. */
@Composable
private fun ActionRule() = HairlineRule(Modifier.padding(start = 54.dp))

/**
 * One line of a group: icon and name, with a [count] at the end when it is not for everything
 * selected. [danger] is red; [asking] floods the row with it, from the icon out, for a question.
 */
@Composable
private fun ActionRow(
    glyph: GlyphType,
    label: String,
    order: Int?,
    danger: Boolean = false,
    asking: Boolean = false,
    count: Int? = null,
    onClick: () -> Unit,
) {
    val colors = EssageTheme.colors
    val spacing = EssageTheme.spacing
    val reduced = EssageTheme.reducedMotion
    val haptics = rememberEssageHaptics()
    val pop = rememberPop(order)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val press by animateFloatAsState(if (pressed) 1f else 0f, EssageMotion.snappy<Float>().orSnap(reduced), label = "rowPress")
    val flood by animateFloatAsState(if (asking) 1f else 0f, EssageMotion.standard<Float>().orSnap(reduced), label = "rowFlood")
    val ink = lerp(if (danger) colors.danger else colors.content, colors.onDanger, flood.coerceIn(0f, 1f))
    Row(
        Modifier
            .fillMaxWidth()
            .drawBehind {
                if (press > 0f) drawRect(if (danger) colors.danger else colors.content, alpha = 0.08f * press.coerceIn(0f, 1f))
                if (flood > 0f) {
                    val width = size.width * flood.coerceIn(0f, 1f)
                    val x = if (layoutDirection == LayoutDirection.Rtl) size.width - width else 0f
                    drawRect(colors.danger, topLeft = Offset(x, 0f), size = Size(width, size.height))
                }
            }
            .clickable(interactionSource = interaction, indication = null, role = Role.Button) {
                if (asking) haptics.confirm() else haptics.press()
                onClick()
            }
            .semantics { if (asking) liveRegion = LiveRegionMode.Polite }
            .heightIn(min = 54.dp)
            .padding(horizontal = spacing.l)
            .graphicsLayer {
                alpha = (pop.value * 2f).coerceIn(0f, 1f)
                translationY = (1f - pop.value) * 14.dp.toPx()
            },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.l),
    ) {
        LiveGlyph(glyph, pressed || asking, ink, arrival = { pop.value })
        AnimatedContent(
            targetState = label,
            transitionSpec = { roll(up = true, reduced = reduced) },
            contentAlignment = Alignment.CenterStart,
            label = "rowLabel",
            modifier = Modifier.weight(1f),
        ) { text ->
            Text(
                text = text,
                style = EssageTheme.typography.body.copy(fontFamily = EssageTheme.typography.fonts.medium, fontWeight = FontWeight.Medium),
                color = ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (count != null) Text(localDigits(count), style = EssageTheme.typography.label, color = colors.contentMuted)
    }
}

/**
 * An icon that acts out its action while [pressed], then springs back: the pin sinks in, the bin
 * tips over, the box takes something in. It turns upright as it comes in ([arrival] 0 to 1).
 */
@Composable
private fun LiveGlyph(glyph: GlyphType, pressed: Boolean, color: Color, arrival: () -> Float) {
    val reduced = EssageTheme.reducedMotion
    val move by animateFloatAsState(if (pressed) 1f else 0f, EssageMotion.bouncy<Float>().orSnap(reduced), label = "glyphMove")
    Glyph(
        type = glyph,
        size = 22.dp,
        color = color,
        modifier = Modifier.graphicsLayer {
            rotationZ = (1f - arrival()) * -40f
            when (glyph) {
                GlyphType.Pin -> {
                    rotationZ += 18f * move
                    translationY = 3.dp.toPx() * move
                }
                GlyphType.Unpin, GlyphType.Unarchive -> translationY = -4.dp.toPx() * move
                GlyphType.Archive -> translationY = 4.dp.toPx() * move
                GlyphType.Trash -> rotationZ += -16f * move
                GlyphType.Mute, GlyphType.Unmute, GlyphType.Flag -> rotationZ += 12f * move
                GlyphType.Block -> rotationZ += 90f * move
                GlyphType.Clock -> rotationZ += 45f * move
                else -> {
                    val s = 1f + 0.16f * move
                    scaleX = s
                    scaleY = s
                }
            }
        },
    )
}
