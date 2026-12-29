package com.essage.app.money

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.essage.app.R
import com.essage.app.bank.MoneyText
import com.essage.app.settings.SettingsSearch
import com.essage.app.ui.CardRow
import com.essage.app.ui.EssageSheetDialog
import com.essage.app.ui.GroupCard
import com.essage.app.ui.LargeTitleScaffold
import com.essage.app.ui.UNDO_WINDOW_MILLIS
import com.essage.core.designsystem.component.EmptyState
import com.essage.core.designsystem.component.EssageSnackbarHost
import com.essage.core.designsystem.component.EssageSnackbarHostState
import com.essage.core.designsystem.component.Glyph
import com.essage.core.designsystem.component.GlyphButton
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.GlassSurface
import com.essage.core.designsystem.component.SearchField
import com.essage.core.designsystem.component.SkeletonRows
import com.essage.core.designsystem.component.Tag
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.orSnap
import com.essage.core.intelligence.BankCard
import com.essage.core.intelligence.MoneyBook
import com.essage.core.intelligence.MoneyBooks
import com.essage.core.intelligence.MoneyCategory
import com.essage.core.intelligence.MoneyEntry
import com.essage.core.intelligence.MoneyMonth
import com.essage.core.intelligence.MoneyRule
import kotlinx.coroutines.launch

/** Where the newest payment without a label is; from the unlock's card, that is where it leads. */
internal fun newestToLabel(book: MoneyBook): MoneyPlace? =
    book.entries.firstOrNull { !it.incoming && book.needsLabel(it) }?.let { MoneyPlace(book.monthOf(it), book.isBusiness(it)) }

/** In what order payments wait for a label. */
internal enum class ReviewOrder(val label: Int) {
    Alike(R.string.money_sort_alike),
    Largest(R.string.money_sort_largest),
    Newest(R.string.money_sort_newest),
}

/** What has no label yet in one month: pick some, then one label for the lot. With no [month], where the newest one is. */
@Composable
fun MoneyReviewScreen(
    month: String?,
    business: Boolean,
    onBack: () -> Unit,
    onOpenText: (MoneyEntry) -> Unit,
    onOpenContact: (MoneyContact) -> Unit,
) {
    val now = remember { System.currentTimeMillis() }
    val scope = rememberCoroutineScope()
    val snackbar = remember { EssageSnackbarHostState() }
    val context = LocalContext.current
    val resources = LocalResources.current
    val actions = rememberMoneyActions(onOpenText, onOpenContact)
    val state = rememberMoneyState(fresh = month == null)
    // Settled once: the list must not jump to another month as its last movement gets a label.
    var at by rememberSaveable { mutableStateOf(month) }
    var side by rememberSaveable { mutableStateOf(business) }
    LaunchedEffect(state == null) {
        if (at != null || state == null) return@LaunchedEffect
        val place = newestToLabel(state.book) ?: MoneyPlace(state.book.monthOf(now), business)
        at = place.month.toString()
        side = place.business
    }
    val shown = MoneyMonth.parse(at)
    MoneyReviewContent(
        state = state.takeIf { shown != null },
        now = now,
        place = MoneyPlace(shown ?: MoneyBook.EMPTY.monthOf(now), side),
        actions = actions,
        onFile = { entries, category ->
            val keys = entries.map { it.key }
            actions.onLabel(keys, category.id)
            scope.launch {
                val undone = snackbar.show(
                    message = resources.getString(R.string.money_labelled, MoneyNames.category(context, category)),
                    actionLabel = resources.getString(R.string.inbox_undo),
                    durationMillis = UNDO_WINDOW_MILLIS,
                )
                if (undone) actions.onLabel(keys, null)
            }
        },
        onPlace = { side = it.business },
        onBack = onBack,
        snackbar = snackbar,
    )
}

/** Payments to one shop or card, or of one amount; null under those that are like no other. */
private class Alike(val title: String?, val entries: List<MoneyEntry>)

private fun alike(entries: List<MoneyEntry>, title: (MoneyEntry) -> String, sameAmount: String): List<Alike> {
    val cards = ArrayList<String>()
    fun key(entry: MoneyEntry): String = when {
        entry.incoming -> "+" + entry.account + "|" + entry.rials
        entry.payee != null -> MoneyRule.shopKey(entry.payee.orEmpty())
        // One card, written with more digits hidden the one time than the other.
        entry.card != null -> entry.card.orEmpty().let { card -> MoneyRule.cardKey(cards.firstOrNull { BankCard.same(it, card) } ?: card.also(cards::add)) }
        else -> "-" + entry.account + "|" + entry.rials
    }
    val (together, alone) = entries.groupBy(::key).values.partition { it.size > 1 }
    return together.sortedByDescending { ones -> ones.sumOf { it.rials } }.map { ones ->
        Alike(if (ones.first().payee != null || ones.first().card != null) title(ones.first()) else sameAmount, ones)
    } + listOfNotNull(alone.flatten().takeIf { it.isNotEmpty() }?.let { Alike(null, it) })
}

@Composable
internal fun MoneyReviewContent(
    state: MoneyState?,
    now: Long,
    place: MoneyPlace,
    actions: MoneyActions = MoneyActions(),
    onFile: (List<MoneyEntry>, MoneyCategory) -> Unit = { _, _ -> },
    onPlace: (MoneyPlace) -> Unit = {},
    onBack: () -> Unit = {},
    snackbar: EssageSnackbarHostState? = null,
) {
    val context = LocalContext.current
    val sameAmount = stringResource(R.string.money_same_amount)
    val spacing = EssageTheme.spacing
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var bulk by rememberSaveable { mutableStateOf(false) }
    var order by rememberSaveable { mutableStateOf(ReviewOrder.Alike) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var chosen by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val scope = rememberCoroutineScope()
    val left = state?.let { s -> remember(s, place) { s.book.summary(place.month, place.business).toLabel } }
    val found = left?.filter { entry ->
        query.isBlank() || SettingsSearch.matches(
            query,
            MoneyNames.title(context, entry) + " " + MoneyNames.whenAndWhere(context, entry, state.face(entry), now) + " " +
                com.essage.core.intelligence.ShortMoney.exact(entry.rials).let { "$it ${it.replace(",", "")}" },
        )
    }
    // What got a label elsewhere, or is filtered out of sight, isn't picked any more.
    val picked = found.orEmpty().filter { it.key in chosen }
    fun toggle(entries: List<MoneyEntry>) {
        val keys = entries.map { it.key }
        val live = picked.map { it.key }
        chosen = if (live.containsAll(keys)) live - keys.toSet() else (live + keys).distinct()
    }
    // Told which: a reference to a local function looks the same to Compose whatever it holds.
    fun file(entries: List<MoneyEntry>, category: MoneyCategory) {
        onFile(entries, category)
        chosen = emptyList()
        bulk = false
    }
    LargeTitleScaffold(
        title = stringResource(R.string.money_review_title),
        subtitle = left?.takeIf { it.isNotEmpty() }?.let { all ->
            context.resources.getQuantityString(R.plurals.money_to_label, all.size, MoneyText.digits(context, all.size.toString())) +
                " · " + MoneyNames.month(context, place.month)
        },
        onBack = onBack,
        actions = {
            if (!left.isNullOrEmpty()) {
                GlyphButton(if (searching) GlyphType.Close else GlyphType.Search, label = stringResource(if (searching) R.string.inbox_cancel else R.string.inbox_search), onClick = {
                    searching = !searching
                    query = ""
                })
            }
        },
        overlay = {
            Column(verticalArrangement = Arrangement.spacedBy(spacing.s)) {
                if (snackbar != null) EssageSnackbarHost(state = snackbar)
                if (state != null) {
                    PickedCard(
                        picked,
                        state,
                        onPick = { file(picked, it) },
                        onMore = { if (picked.size == 1) editing = picked.single().key else bulk = true },
                    )
                }
            }
        },
    ) { stagger ->
        if (state != null && state.book.hasBusiness && state.book.hasPersonal) {
            item(key = "whose") { Whose(place.business) { onPlace(place.copy(business = it)) } }
        }
        when {
            found == null -> item(key = "loading") { SkeletonRows() }
            left.isEmpty() -> item(key = "empty") {
                EmptyState(
                    title = stringResource(R.string.money_review_done),
                    detail = stringResource(R.string.money_review_done_detail),
                    glyph = GlyphType.Check,
                    modifier = with(stagger) { Modifier.enter("empty", 1) }.padding(top = spacing.xl),
                )
            }
            else -> {
                if (searching) item(key = "search") { SearchField(query, { query = it }, Modifier.gutter().padding(bottom = spacing.s)) }
                item(key = "order") {
                    Row(Modifier.gutter(), horizontalArrangement = Arrangement.spacedBy(spacing.chipGap)) {
                        ReviewOrder.entries.forEach { Tag(stringResource(it.label), selected = it == order, onClick = { order = it }) }
                    }
                }
                if (found.isEmpty()) {
                    item(key = "none") { EmptyState(title = stringResource(R.string.money_find_none), glyph = GlyphType.Search, modifier = Modifier.padding(top = spacing.xl)) }
                }
                val groups = when (order) {
                    ReviewOrder.Alike -> alike(found, { MoneyNames.title(context, it) }, sameAmount)
                    // The book has them largest first.
                    ReviewOrder.Largest -> listOf(Alike(null, found))
                    ReviewOrder.Newest -> listOf(Alike(null, found.sortedByDescending { it.atMillis }))
                }.filter { it.entries.isNotEmpty() }
                groups.forEachIndexed { i, group ->
                    item(key = "group-" + group.entries.first().key + order) {
                        Column(with(stagger) { Modifier.enter(group.entries.first().key, (i + 1).coerceAtMost(6)) }.gutter().padding(top = spacing.m)) {
                            GroupCard {
                                if (group.title != null) {
                                    val all = group.entries.all { it in picked }
                                    CardRow(
                                        title = group.title,
                                        subtitle = MoneyNames.times(context, group.entries.size) + " · " + MoneyNames.money(context, group.entries.sumOf { it.rials }),
                                        leading = { PickMark(all) },
                                        onClick = { toggle(group.entries) },
                                        role = Role.Checkbox,
                                        modifier = Modifier.semantics { selected = all },
                                    )
                                }
                                group.entries.forEachIndexed { j, entry ->
                                    val on = entry in picked
                                    CardRow(
                                        title = MoneyNames.title(context, entry).takeIf { group.title != it } ?: MoneyNames.kind(context, entry),
                                        subtitle = MoneyNames.whenAndWhere(context, entry, state.face(entry), now),
                                        leading = { PickMark(on) },
                                        trailing = { Amount(entry.rials, incoming = entry.incoming) },
                                        onClick = { toggle(listOf(entry)) },
                                        onLongClick = { editing = entry.key },
                                        onLongClickLabel = stringResource(R.string.money_more),
                                        role = Role.Checkbox,
                                        modifier = Modifier.semantics { selected = on },
                                        divider = j > 0 || group.title != null,
                                    )
                                }
                            }
                        }
                    }
                }
                // The card below must not cover the last row.
                if (picked.isNotEmpty()) item(key = "room") { Spacer(Modifier.height(96.dp)) }
            }
        }
    }
    MoneyEditorSheet(
        editing,
        state,
        now,
        actions,
        onDismiss = { editing = null },
    )
    if (state != null) {
        // What it last showed, while it slides away.
        var last by remember { mutableStateOf(picked) }
        if (picked.isNotEmpty()) last = picked
        EssageSheetDialog(visible = bulk && picked.isNotEmpty(), onDismiss = { bulk = false }) {
            val sides = last.map { it.incoming }.distinct()
            BulkEditor(
                last,
                state,
                onPick = { file(picked, it) },
                onNew = if (sides.size != 1) null else { name -> scope.launch { actions.onNewCategory(name, sides.single())?.let { file(picked, it) } } },
            )
        }
    }
}

/** What is picked, and the likeliest labels for it, over the end of the list. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PickedCard(picked: List<MoneyEntry>, state: MoneyState, onPick: (MoneyCategory) -> Unit, onMore: () -> Unit) {
    val context = LocalContext.current
    val spacing = EssageTheme.spacing
    val reduced = EssageTheme.reducedMotion
    // What it last held, while it leaves.
    var last by remember { mutableStateOf(picked) }
    if (picked.isNotEmpty()) last = picked
    AnimatedVisibility(
        picked.isNotEmpty(),
        enter = fadeIn(EssageMotion.snappy<Float>().orSnap(reduced)) + slideInVertically(EssageMotion.standard<IntOffset>().orSnap(reduced)) { it / 2 },
        exit = fadeOut(EssageMotion.snappy<Float>().orSnap(reduced)) + slideOutVertically(EssageMotion.snappy<IntOffset>().orSnap(reduced)) { it / 2 },
    ) {
        val fitting = offeredFor(last, state)
        val suggested = remember(last, state) {
            last.maxByOrNull { it.rials }?.let { MoneyBooks.suggest(it.movement, it.atMillis, state.data) }.orEmpty().filter { it in fitting }.ifEmpty { fitting.take(3) }
        }
        Box(Modifier.background(EssageTheme.colors.background, EssageTheme.shapes.l)) {
            GlassSurface(Modifier.fillMaxWidth(), shape = EssageTheme.shapes.l) {
                Column(Modifier.padding(horizontal = spacing.cardPadding).padding(top = spacing.m, bottom = spacing.xs)) {
                    Text(
                        pluralStringResource(R.plurals.money_picked, last.size, MoneyText.digits(context, last.size.toString())) + " · " +
                            MoneyNames.money(context, last.sumOf { it.rials }),
                        style = EssageTheme.typography.bodyStrong,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(spacing.chipGap)) {
                        suggested.forEach { CategoryTag(it, onClick = { onPick(it) }) }
                        MoreTag(onMore)
                    }
                }
            }
        }
    }
}

@Composable
private fun PickMark(on: Boolean) {
    val colors = EssageTheme.colors
    Box(
        Modifier.size(34.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(24.dp).background(if (on) colors.content else androidx.compose.ui.graphics.Color.Transparent, CircleShape)
                .border(2.dp, if (on) colors.content else quietInk(), CircleShape),
            contentAlignment = Alignment.Center,
        ) { if (on) Glyph(GlyphType.Check, size = 16.dp, color = colors.background) }
    }
}
