package com.essage.app.settings

import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.essage.app.R
import com.essage.app.conversation.dialOperatorAdsCode
import com.essage.app.conversation.hasOperatorAdsCode
import com.essage.app.essageApp
import com.essage.app.ui.CardLabel
import com.essage.app.ui.CardRow
import com.essage.app.ui.GroupCard
import com.essage.app.ui.IconTile
import com.essage.app.ui.LargeTitleScaffold
import com.essage.app.ui.Stagger
import com.essage.app.ui.cardFill
import com.essage.core.data.SpamListsState
import com.essage.core.data.SpamWord
import com.essage.core.designsystem.component.EssageButton
import com.essage.core.designsystem.component.EssageSnackbarHost
import com.essage.core.designsystem.component.EssageSnackbarHostState
import com.essage.core.designsystem.component.EssageSwitch
import com.essage.core.designsystem.component.EssageTextField
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.SkeletonRows
import com.essage.core.designsystem.component.SnackbarTone
import com.essage.core.designsystem.component.SwipeAction
import com.essage.core.designsystem.component.SwipeActionsBox
import com.essage.core.designsystem.component.SwipeTone
import com.essage.core.designsystem.component.Tag
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.intelligence.AdsFilter
import com.essage.core.intelligence.SenderPattern
import com.essage.core.intelligence.StopAds
import com.essage.core.intelligence.label
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

/** What the spam filters screen can do; all writes go to core:data's spam lists. */
internal class SpamFilterActions(
    val onNotifySpamChange: (Boolean) -> Unit = {},
    val onHideEachChange: (Boolean) -> Unit = {},
    val onCheckContactsChange: (Boolean) -> Unit = {},
    val onAdsChange: (AdsFilter) -> Unit = {},
    /** Drops everything the ad filter learned from the user's reports. */
    val onForgetLearned: () -> Unit = {},
    /** Opens the dialler with the operators' "no ads" code; null where it means nothing. */
    val onOperatorAds: (() -> Unit)? = null,
    /** Each add calls its `onAdded` only once the entry is on the list, so the field is cleared only then. */
    val onAddWord: (String, onAdded: () -> Unit) -> Unit = { _, _ -> },
    val onRemoveWord: (SpamWord) -> Unit = {},
    val onAddSender: (text: String, prefix: Boolean, onAdded: () -> Unit) -> Unit = { _, _, _ -> },
    val onRemoveSender: (SenderPattern) -> Unit = {},
    val onAddAllowed: (String, onAdded: () -> Unit) -> Unit = { _, _ -> },
    val onRemoveAllowed: (SenderPattern) -> Unit = {},
)

/**
 * The on-device spam lists: words and phrases, spam senders (exact or "starts with") and senders
 * that are never spam, plus whether spam may notify, whether a listed word hides just its message,
 * and whether saved contacts are checked.
 */
@Composable
fun SpamFiltersScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val app = context.essageApp
    val lists = app.data.spam
    val undo = stringResource(R.string.set_undo)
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

    /** An add that tells its field to clear only when the list took it. */
    fun add(failure: String, onAdded: () -> Unit, action: suspend () -> Boolean) {
        run(failure) {
            if (action()) onAdded() else snackbar.show(failure, tone = SnackbarTone.Danger)
        }
    }

    SpamFiltersContent(
        state = state,
        notifySpam = settings.notifySpam,
        hideEachMessage = settings.spamHideEachMessage,
        checkContacts = settings.spamCheckContacts,
        ads = settings.spamAds,
        snackbar = snackbar,
        onBack = onBack,
        actions = SpamFilterActions(
            onNotifySpamChange = { on -> app.settings.update { it.copy(notifySpam = on) } },
            onHideEachChange = { on -> app.settings.update { it.copy(spamHideEachMessage = on) } },
            onCheckContactsChange = { on -> app.settings.update { it.copy(spamCheckContacts = on) } },
            onAdsChange = { ads -> app.settings.update { it.copy(spamAds = ads) } },
            onForgetLearned = {
                run(resources.getString(R.string.set_ads_couldnt_forget)) {
                    lists.forgetLearned()
                    snackbar.show(resources.getString(R.string.set_ads_forgot))
                }
            },
            onOperatorAds = if (remember { hasOperatorAdsCode(context) }) ({ dialOperatorAdsCode(context) }) else null,
            onAddWord = { word, onAdded -> add(resources.getString(R.string.set_spam_couldnt_add_word, word), onAdded) { lists.addWord(word) } },
            onRemoveWord = { word ->
                run(resources.getString(R.string.set_spam_couldnt_remove_word, word.phrase)) {
                    lists.removeWord(word.phrase)
                    if (snackbar.show(resources.getString(R.string.set_spam_removed_word, word.phrase), undo)) lists.addWord(word.phrase)
                }
            },
            onAddSender = { text, prefix, onAdded ->
                val pattern = SenderPattern.parse(text, prefix)
                if (pattern == null) {
                    scope.launch { snackbar.show(resources.getString(R.string.set_spam_not_sender), tone = SnackbarTone.Danger) }
                } else {
                    add(resources.getString(R.string.set_spam_couldnt_add, pattern.label), onAdded) { lists.addSender(pattern) }
                }
            },
            onRemoveSender = { pattern ->
                run(resources.getString(R.string.set_spam_couldnt_remove, pattern.label)) {
                    lists.removeSender(pattern)
                    if (snackbar.show(resources.getString(R.string.set_spam_removed, pattern.label), undo)) lists.addSender(pattern)
                }
            },
            onAddAllowed = { text, onAdded ->
                val pattern = SenderPattern.parse(text)
                if (pattern == null) {
                    scope.launch { snackbar.show(resources.getString(R.string.set_spam_not_sender), tone = SnackbarTone.Danger) }
                } else {
                    add(resources.getString(R.string.set_spam_couldnt_add, pattern.label), onAdded) { lists.addAllowed(pattern) }
                }
            },
            onRemoveAllowed = { pattern ->
                run(resources.getString(R.string.set_spam_couldnt_remove, pattern.label)) {
                    lists.removeAllowed(pattern)
                    if (snackbar.show(resources.getString(R.string.set_spam_removed, pattern.label), undo)) lists.addAllowed(pattern)
                }
            },
        ),
    )
}

/** The three lists ([state] null while loading) and the switches. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SpamFiltersContent(
    state: SpamListsState?,
    notifySpam: Boolean,
    hideEachMessage: Boolean = false,
    checkContacts: Boolean = false,
    ads: AdsFilter = AdsFilter.Off,
    snackbar: EssageSnackbarHostState,
    onBack: () -> Unit,
    actions: SpamFilterActions,
) {
    val spacing = EssageTheme.spacing
    var word by rememberSaveable { mutableStateOf("") }
    var sender by rememberSaveable { mutableStateOf("") }
    var senderPrefix by rememberSaveable { mutableStateOf(false) }
    var allowed by rememberSaveable { mutableStateOf("") }

    LargeTitleScaffold(
        title = stringResource(R.string.set_spam_filters),
        onBack = onBack,
        imeAware = true,
        overlay = {
            EssageSnackbarHost(state = snackbar)
        },
    ) { stagger ->
        item(key = "notify") {
            Section(stagger, "notify", 1) {
                GroupCard {
                    CardRow(
                        title = stringResource(R.string.set_spam_notify),
                        subtitle = stringResource(R.string.set_spam_notify_detail),
                        leading = { IconTile(GlyphType.Mute) },
                        trailing = { EssageSwitch(checked = notifySpam, onCheckedChange = actions.onNotifySpamChange) },
                        checked = notifySpam,
                        onCheckedChange = actions.onNotifySpamChange,
                    )
                    CardRow(
                        title = stringResource(R.string.set_spam_hide_each),
                        subtitle = stringResource(R.string.set_spam_hide_each_detail),
                        leading = { IconTile(GlyphType.Archive) },
                        trailing = { EssageSwitch(checked = hideEachMessage, onCheckedChange = actions.onHideEachChange) },
                        checked = hideEachMessage,
                        onCheckedChange = actions.onHideEachChange,
                        divider = true,
                    )
                    CardRow(
                        title = stringResource(R.string.set_spam_check_contacts),
                        subtitle = stringResource(R.string.set_spam_check_contacts_detail),
                        leading = { IconTile(GlyphType.Search) },
                        trailing = { EssageSwitch(checked = checkContacts, onCheckedChange = actions.onCheckContactsChange) },
                        checked = checkContacts,
                        onCheckedChange = actions.onCheckContactsChange,
                        divider = true,
                    )
                }
                Muted(
                    stringResource(R.string.set_spam_explainer),
                    Modifier.padding(start = spacing.xs, end = spacing.xs, top = spacing.s),
                )
            }
        }

        item(key = "ads") {
            Section(stagger, "ads", 2) {
                GroupCard {
                    ChoiceCardRow(
                        title = stringResource(R.string.set_ads_title),
                        detail = stringResource(R.string.set_ads_detail),
                        glyph = GlyphType.Sparkle,
                        hue = 0.55f,
                        options = listOf(
                            AdsFilter.Off to stringResource(R.string.set_ads_off),
                            AdsFilter.Balanced to stringResource(R.string.set_ads_balanced),
                            AdsFilter.All to stringResource(R.string.set_ads_all),
                        ),
                        selected = ads,
                        onSelect = actions.onAdsChange,
                    )
                    if (actions.onOperatorAds != null) {
                        CardRow(
                            title = stringResource(R.string.set_ads_operator),
                            subtitle = stringResource(R.string.set_ads_operator_detail, StopAds.OPERATOR_CODE),
                            leading = { IconTile(GlyphType.Block, hue = 0.3f) },
                            onClick = actions.onOperatorAds,
                            divider = true,
                        )
                    }
                    val learned = state?.learned ?: 0
                    if (learned > 0) {
                        CardRow(
                            title = pluralStringResource(R.plurals.set_ads_learned, learned, learned),
                            leading = { IconTile(GlyphType.Undo) },
                            trailing = { Tag(text = stringResource(R.string.set_ads_forget), onClick = actions.onForgetLearned, selectable = false) },
                            divider = true,
                        )
                    }
                }
                Muted(
                    stringResource(R.string.set_ads_explainer),
                    Modifier.padding(start = spacing.xs, end = spacing.xs, top = spacing.s),
                )
            }
        }

        if (state == null) {
            item(key = "loading") { SkeletonRows(count = 4) }
            return@LargeTitleScaffold
        }

        // ---------------------------------------------------------------- words
        item(key = "words") {
            Section(stagger, "words", 3, stringResource(R.string.set_spam_words), count(state.words.size)) {
                AddRow(
                    value = word,
                    onValueChange = { word = it },
                    placeholder = stringResource(R.string.set_spam_word_placeholder),
                    onAdd = {
                        val added = word
                        actions.onAddWord(added.trim()) { if (word == added) word = "" }
                    },
                    hint = stringResource(R.string.set_spam_word_hint),
                )
                GroupCard(Modifier.padding(top = spacing.m)) {
                    Column(
                        Modifier.padding(spacing.cardPadding),
                        verticalArrangement = Arrangement.spacedBy(spacing.m),
                    ) {
                        if (state.words.isEmpty()) {
                            Muted(stringResource(R.string.set_spam_no_words))
                        } else {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(spacing.chipGap),
                                verticalArrangement = Arrangement.spacedBy(spacing.chipGap),
                            ) {
                                state.words.forEach { w ->
                                    val removeLabel = stringResource(R.string.set_spam_remove_cd, w.phrase)
                                    Tag(
                                        text = w.phrase,
                                        glyph = GlyphType.Close,
                                        accent = true,
                                        onClick = { actions.onRemoveWord(w) },
                                        selectable = false,
                                        modifier = Modifier.semantics { contentDescription = removeLabel },
                                    )
                                }
                            }
                        }
                        if (state.words.isNotEmpty()) Muted(stringResource(R.string.set_spam_tap_hint))
                    }
                }
            }
        }

        // ---------------------------------------------------------------- senders
        item(key = "senders") {
            Section(stagger, "senders", 4, stringResource(R.string.set_spam_senders), count(state.senders.size)) {
                AddRow(
                    value = sender,
                    onValueChange = { sender = it },
                    placeholder = stringResource(if (senderPrefix) R.string.set_spam_prefix_placeholder else R.string.set_sender_placeholder),
                    onAdd = {
                        val added = sender
                        actions.onAddSender(added.trim(), senderPrefix) { if (sender == added) sender = "" }
                    },
                    hint = null,
                )
                Row(
                    Modifier.padding(top = spacing.s, bottom = spacing.m),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(spacing.chipGap),
                ) {
                    Tag(text = stringResource(R.string.set_spam_exact), selected = !senderPrefix, onClick = { senderPrefix = false })
                    Tag(text = stringResource(R.string.set_spam_starts_with), selected = senderPrefix, onClick = { senderPrefix = true })
                }
                SenderCard(
                    entries = state.senders,
                    empty = stringResource(R.string.set_spam_senders_empty),
                    onRemove = actions.onRemoveSender,
                )
            }
        }

        // ---------------------------------------------------------------- allow list
        item(key = "allowed") {
            Section(stagger, "allowed", 5, stringResource(R.string.set_spam_never), count(state.allowed.size)) {
                AddRow(
                    value = allowed,
                    onValueChange = { allowed = it },
                    placeholder = stringResource(R.string.set_sender_placeholder),
                    onAdd = {
                        val added = allowed
                        actions.onAddAllowed(added.trim()) { if (allowed == added) allowed = "" }
                    },
                    hint = stringResource(R.string.set_spam_allowed_hint),
                )
                SenderCard(
                    entries = state.allowed,
                    empty = stringResource(R.string.set_spam_allowed_empty),
                    onRemove = actions.onRemoveAllowed,
                    exactGlyph = GlyphType.Check,
                    modifier = Modifier.padding(top = spacing.m),
                )
            }
        }
    }
}

/** One staggered block of the screen: an optional label with its count, then [content]. */
@Composable
private fun Section(
    stagger: Stagger,
    key: String,
    index: Int,
    title: String? = null,
    trailing: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(with(stagger) { Modifier.enter(key, index) }.padding(horizontal = EssageTheme.spacing.gutter)) {
        if (title != null) CardLabel(title, trailing = trailing)
        content()
    }
}

/** One card per list: swipe a row away or tap Remove. */
@Composable
private fun SenderCard(
    entries: List<SenderPattern>,
    empty: String,
    onRemove: (SenderPattern) -> Unit,
    modifier: Modifier = Modifier,
    exactGlyph: GlyphType = GlyphType.Block,
) {
    if (entries.isEmpty()) {
        Muted(empty, modifier.padding(horizontal = EssageTheme.spacing.xs))
        return
    }
    // Opaque, so the swipe action behind a row never shows through the card's faint fill.
    val rowBackground = cardFill().compositeOver(EssageTheme.colors.background)
    val remove = stringResource(R.string.set_remove)
    GroupCard(modifier) {
        entries.forEachIndexed { index, pattern ->
            key("${pattern.key}") {
                SwipeActionsBox(
                    endAction = SwipeAction(
                        label = remove,
                        glyph = GlyphType.Trash,
                        onSwipe = { onRemove(pattern) },
                        tone = SwipeTone.Danger,
                        dismisses = true,
                    ),
                    contentBackground = rowBackground,
                ) {
                    CardRow(
                        title = pattern.label,
                        subtitle = if (pattern.isPrefix) stringResource(R.string.set_spam_prefix_row, pattern.value) else stringResource(R.string.set_spam_exact_row),
                        leading = { IconTile(if (pattern.isPrefix) GlyphType.Search else exactGlyph) },
                        trailing = { Tag(text = remove, onClick = { onRemove(pattern) }, selectable = false) },
                        divider = index > 0,
                    )
                }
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
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (value.isNotBlank()) onAdd() }),
                modifier = Modifier.weight(1f),
            )
            EssageButton(text = stringResource(R.string.set_add), enabled = value.isNotBlank(), onClick = onAdd)
        }
        if (hint != null) Muted(hint, Modifier.padding(horizontal = spacing.xs))
    }
}

@Composable
private fun Muted(text: String, modifier: Modifier = Modifier) {
    Text(text, style = EssageTheme.typography.caption, color = EssageTheme.colors.contentMuted, modifier = modifier)
}

@Composable
private fun count(n: Int): String = pluralStringResource(R.plurals.set_spam_entries, n, n)

private const val TAG = "SpamFilters"
