package com.essage.app.settings

import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.essage.app.essageApp
import com.essage.app.ui.BackTopBar
import com.essage.core.data.SpamListsState
import com.essage.core.data.SpamWord
import com.essage.core.designsystem.component.EssageButton
import com.essage.core.designsystem.component.EssageButtonStyle
import com.essage.core.designsystem.component.EssageSnackbarHost
import com.essage.core.designsystem.component.EssageSnackbarHostState
import com.essage.core.designsystem.component.EssageTextField
import com.essage.core.designsystem.component.GlassSurface
import com.essage.core.designsystem.component.Glyph
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.ListRow
import com.essage.core.designsystem.component.SectionHeader
import com.essage.core.designsystem.component.SkeletonRows
import com.essage.core.designsystem.component.SnackbarTone
import com.essage.core.designsystem.component.SwipeAction
import com.essage.core.designsystem.component.SwipeActionsBox
import com.essage.core.designsystem.component.SwipeTone
import com.essage.core.designsystem.component.SwitchRow
import com.essage.core.designsystem.component.Tag
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.intelligence.SenderPattern
import com.essage.core.intelligence.label
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

/** What the spam filters screen can do; all writes go to core:data's spam lists. */
internal class SpamFilterActions(
    val onNotifySpamChange: (Boolean) -> Unit = {},
    val onAddWord: (String) -> Unit = {},
    val onRemoveWord: (SpamWord) -> Unit = {},
    val onRestoreDefaults: () -> Unit = {},
    val onAddSender: (text: String, prefix: Boolean) -> Unit = { _, _ -> },
    val onRemoveSender: (SenderPattern) -> Unit = {},
    val onAddAllowed: (String) -> Unit = {},
    val onRemoveAllowed: (SenderPattern) -> Unit = {},
)

/**
 * The on-device spam lists: words and phrases, spam senders (exact or "starts with") and senders
 * that are never spam, plus whether spam may notify.
 */
@Composable
fun SpamFiltersScreen(onBack: () -> Unit) {
    val app = LocalContext.current.essageApp
    val lists = app.data.spam
    val flow = remember(lists) {
        lists.changes().catch { e ->
            Log.w(TAG, "Could not read the spam lists", e)
            emit(SpamListsState())
        }
    }
    val state by flow.collectAsStateWithLifecycle(initialValue = null)
    val settings by app.settings.settings.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val snackbar = remember { EssageSnackbarHostState() }

    fun run(failure: String, action: suspend () -> Unit) {
        scope.launch {
            try {
                action()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.e(TAG, failure, e)
                snackbar.show(failure, tone = SnackbarTone.Danger)
            }
        }
    }

    SpamFiltersContent(
        state = state,
        notifySpam = settings.notifySpam,
        snackbar = snackbar,
        onBack = onBack,
        actions = SpamFilterActions(
            onNotifySpamChange = { on -> app.settings.update { it.copy(notifySpam = on) } },
            onAddWord = { word -> run("Couldn't add “$word”") { lists.addWord(word) } },
            onRemoveWord = { word ->
                run("Couldn't remove “${word.phrase}”") {
                    lists.removeWord(word.phrase)
                    if (snackbar.show("Removed “${word.phrase}”", "Undo")) lists.addWord(word.phrase)
                }
            },
            onRestoreDefaults = {
                run("Couldn't restore the defaults") {
                    val added = lists.restoreDefaultWords()
                    snackbar.show(if (added == 0) "All defaults are already listed" else "Restored $added default words")
                }
            },
            onAddSender = { text, prefix ->
                val pattern = SenderPattern.parse(text, prefix)
                if (pattern == null) {
                    scope.launch { snackbar.show("That isn't a number or sender name", tone = SnackbarTone.Danger) }
                } else {
                    run("Couldn't add ${pattern.label}") { lists.addSender(pattern) }
                }
            },
            onRemoveSender = { pattern ->
                run("Couldn't remove ${pattern.label}") {
                    lists.removeSender(pattern)
                    if (snackbar.show("Removed ${pattern.label}", "Undo")) lists.addSender(pattern)
                }
            },
            onAddAllowed = { text ->
                val pattern = SenderPattern.parse(text)
                if (pattern == null) {
                    scope.launch { snackbar.show("That isn't a number or sender name", tone = SnackbarTone.Danger) }
                } else {
                    run("Couldn't add ${pattern.label}") { lists.addAllowed(pattern) }
                }
            },
            onRemoveAllowed = { pattern ->
                run("Couldn't remove ${pattern.label}") {
                    lists.removeAllowed(pattern)
                    if (snackbar.show("Removed ${pattern.label}", "Undo")) lists.addAllowed(pattern)
                }
            },
        ),
    )
}

/** The three lists ([state] null while loading) and the notification switch. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SpamFiltersContent(
    state: SpamListsState?,
    notifySpam: Boolean,
    snackbar: EssageSnackbarHostState,
    onBack: () -> Unit,
    actions: SpamFilterActions,
) {
    val spacing = EssageTheme.spacing
    val colors = EssageTheme.colors
    val navBars = WindowInsets.navigationBars.asPaddingValues()
    var word by rememberSaveable { mutableStateOf("") }
    var sender by rememberSaveable { mutableStateOf("") }
    var senderPrefix by rememberSaveable { mutableStateOf(false) }
    var allowed by rememberSaveable { mutableStateOf("") }

    Box(
        Modifier
            .fillMaxSize()
            .background(colors.background),
    ) {
        Column(Modifier.fillMaxSize()) {
            BackTopBar(title = "Spam filters", onBack = onBack)
            LazyColumn(
                contentPadding = PaddingValues(
                    start = spacing.l,
                    end = spacing.l,
                    top = spacing.l,
                    bottom = spacing.xxxl + navBars.calculateBottomPadding(),
                ),
                verticalArrangement = Arrangement.spacedBy(spacing.m),
            ) {
                item(key = "intro") {
                    GlassSurface(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(horizontal = spacing.l, vertical = spacing.m)) {
                            Text(
                                "Spam goes quietly to the Spam tab. Nothing is blocked or deleted, and it all stays on this phone.",
                                style = EssageTheme.typography.body,
                                color = colors.contentMuted,
                            )
                            SwitchRow(
                                title = "Notify for spam",
                                detail = "Off: spam arrives without a sound or a banner",
                                checked = notifySpam,
                                onCheckedChange = actions.onNotifySpamChange,
                            )
                        }
                    }
                }

                if (state == null) {
                    item(key = "loading") { SkeletonRows(count = 4) }
                    return@LazyColumn
                }

                // ---------------------------------------------------------------- words
                item(key = "words-header") {
                    SectionHeader(index = 1, title = "Words and phrases", trailing = count(state.words.size))
                }
                item(key = "words-add") {
                    AddRow(
                        value = word,
                        onValueChange = { word = it },
                        placeholder = "Word or phrase",
                        onAdd = {
                            actions.onAddWord(word.trim())
                            word = ""
                        },
                        hint = "Whole words, any letter case. Persian and Arabic letter forms count as one.",
                    )
                }
                item(key = "words") {
                    GlassSurface(Modifier.fillMaxWidth()) {
                        Column(
                            Modifier.padding(spacing.m),
                            verticalArrangement = Arrangement.spacedBy(spacing.m),
                        ) {
                            if (state.words.isEmpty()) {
                                Muted("No words yet. Messages are still checked by the built-in rules.")
                            } else {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(spacing.s),
                                    verticalArrangement = Arrangement.spacedBy(spacing.s),
                                ) {
                                    state.words.forEach { w ->
                                        Tag(
                                            text = w.phrase,
                                            glyph = GlyphType.Close,
                                            accent = !w.isDefault,
                                            onClick = { actions.onRemoveWord(w) },
                                            modifier = Modifier.semantics { contentDescription = "Remove ${w.phrase}" },
                                        )
                                    }
                                }
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(spacing.m),
                            ) {
                                Muted(
                                    if (state.removedDefaults.isEmpty()) {
                                        "Tap a word to remove it. Your own words are highlighted."
                                    } else {
                                        "${state.removedDefaults.size} default words removed."
                                    },
                                    Modifier.weight(1f),
                                )
                                EssageButton(
                                    text = "Restore defaults",
                                    style = EssageButtonStyle.Outline,
                                    enabled = state.removedDefaults.isNotEmpty(),
                                    onClick = actions.onRestoreDefaults,
                                )
                            }
                        }
                    }
                }

                // ---------------------------------------------------------------- senders
                item(key = "senders-header") {
                    SectionHeader(index = 2, title = "Spam senders", trailing = count(state.senders.size))
                }
                item(key = "senders-add") {
                    Column(verticalArrangement = Arrangement.spacedBy(spacing.s)) {
                        AddRow(
                            value = sender,
                            onValueChange = { sender = it },
                            placeholder = if (senderPrefix) "Starts with, e.g. +98990" else "Number or sender name",
                            onAdd = {
                                actions.onAddSender(sender.trim(), senderPrefix)
                                sender = ""
                            },
                            hint = null,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(spacing.s),
                        ) {
                            Tag(text = "Exact sender", selected = !senderPrefix, onClick = { senderPrefix = false })
                            Tag(text = "Starts with", selected = senderPrefix, onClick = { senderPrefix = true })
                        }
                    }
                }
                senderRows(
                    key = "sender",
                    entries = state.senders,
                    empty = "No spam senders. “Report spam” on a thread adds its sender here.",
                    onRemove = actions.onRemoveSender,
                )

                // ---------------------------------------------------------------- allow list
                item(key = "allowed-header") {
                    SectionHeader(index = 3, title = "Never spam", trailing = count(state.allowed.size))
                }
                item(key = "allowed-add") {
                    AddRow(
                        value = allowed,
                        onValueChange = { allowed = it },
                        placeholder = "Number or sender name",
                        onAdd = {
                            actions.onAddAllowed(allowed.trim())
                            allowed = ""
                        },
                        hint = "Texts from these senders are never marked as spam, by the rules or by your words.",
                    )
                }
                senderRows(
                    key = "allowed",
                    entries = state.allowed,
                    empty = "Nobody yet. “Not spam” on a thread adds its sender here.",
                    onRemove = actions.onRemoveAllowed,
                    exactGlyph = GlyphType.Check,
                )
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

/** One glass card per list: swipe a row away or tap Remove. */
private fun LazyListScope.senderRows(
    key: String,
    entries: List<SenderPattern>,
    empty: String,
    onRemove: (SenderPattern) -> Unit,
    exactGlyph: GlyphType = GlyphType.Block,
) {
    if (entries.isEmpty()) {
        item(key = "$key-empty") {
            Muted(empty, Modifier.padding(horizontal = EssageTheme.spacing.xs))
        }
        return
    }
    items(entries, key = { "$key:${it.key}" }) { pattern ->
        GlassSurface(
            Modifier
                .fillMaxWidth()
                .animateItem(),
            shape = EssageTheme.shapes.m,
        ) {
            SwipeActionsBox(
                endAction = SwipeAction(
                    label = "Remove",
                    glyph = GlyphType.Trash,
                    onSwipe = { onRemove(pattern) },
                    tone = SwipeTone.Danger,
                    dismisses = true,
                ),
                contentBackground = Color.Transparent,
            ) {
                ListRow(
                    title = pattern.label,
                    subtitle = if (pattern.isPrefix) "Every sender starting with ${pattern.value}" else "This sender only",
                    leading = { Glyph(if (pattern.isPrefix) GlyphType.Search else exactGlyph, size = 20.dp) },
                    trailing = { Tag(text = "Remove", onClick = { onRemove(pattern) }) },
                    divider = false,
                    contentPadding = PaddingValues(horizontal = EssageTheme.spacing.l, vertical = EssageTheme.spacing.m),
                )
            }
        }
    }
}

@Composable
private fun AddRow(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    onAdd: () -> Unit,
    hint: String?,
) {
    val spacing = EssageTheme.spacing
    Column(verticalArrangement = Arrangement.spacedBy(spacing.s)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.s),
        ) {
            EssageTextField(
                value = value,
                onValueChange = onValueChange,
                placeholder = placeholder,
                modifier = Modifier.weight(1f),
            )
            EssageButton(text = "Add", enabled = value.isNotBlank(), onClick = onAdd)
        }
        if (hint != null) Muted(hint)
    }
}

@Composable
private fun Muted(text: String, modifier: Modifier = Modifier) {
    Text(text, style = EssageTheme.typography.caption, color = EssageTheme.colors.contentMuted, modifier = modifier)
}

private fun count(n: Int): String = if (n == 1) "1 entry" else "$n entries"


private const val TAG = "SpamFilters"
