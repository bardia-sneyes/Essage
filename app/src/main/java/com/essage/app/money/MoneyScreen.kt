package com.essage.app.money

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.essage.app.R
import com.essage.app.bank.BankFace
import com.essage.app.bank.BankIcon
import com.essage.app.bank.MoneyText
import com.essage.app.ui.CardLabel
import com.essage.app.ui.CardRow
import com.essage.app.ui.CardRowTextStart
import com.essage.app.ui.GroupCard
import com.essage.app.ui.LargeTitleScaffold
import com.essage.app.ui.Stagger
import com.essage.core.designsystem.component.EmptyState
import com.essage.core.designsystem.component.EssageButton
import com.essage.core.designsystem.component.GlyphButton
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.SkeletonRows
import com.essage.core.designsystem.component.Tag
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.intelligence.MoneyBook
import com.essage.core.intelligence.MoneyCategory
import com.essage.core.intelligence.MoneyEntry
import com.essage.core.intelligence.MoneyGroup
import com.essage.core.intelligence.MoneyMonth
import com.essage.core.intelligence.MoneySummary
import com.essage.core.intelligence.ShortMoney
import kotlin.math.abs

/** Which month, and whose money: the user's own or the accounts they called business. */
internal data class MoneyPlace(val month: MoneyMonth, val business: Boolean)

/** How much of the past the screen looks at. */
internal enum class MoneySpan(val months: Int) { Month(1), HalfYear(6), Year(12) }

/** What the screen shows. */
internal data class MoneyView(
    /** Null: this one. */
    val month: MoneyMonth? = null,
    val business: Boolean = false,
    val span: MoneySpan = MoneySpan.Month,
    /** Only this group's spending, over several months. */
    val only: String? = null,
)

/** The user's money, read from their bank texts: a month as it goes, or how months compare. */
@Composable
fun MoneyScreen(
    onOpenGroup: (month: String, business: Boolean, group: String) -> Unit,
    onReview: (month: String, business: Boolean) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenText: (MoneyEntry) -> Unit,
    onOpenContact: (MoneyContact) -> Unit,
    /** A movement to open the label editor for, from its bank's card. */
    editing: String? = null,
    onEdited: () -> Unit = {},
) {
    val now = remember { System.currentTimeMillis() }
    var month by rememberSaveable { mutableStateOf<String?>(null) }
    var business by rememberSaveable { mutableStateOf(false) }
    var span by rememberSaveable { mutableStateOf(MoneySpan.Month) }
    var only by rememberSaveable { mutableStateOf<String?>(null) }
    val state = rememberMoneyState()
    val actions = rememberMoneyActions(onOpenText, onOpenContact)
    MoneyEditorSheet(editing, state, now, actions, onEdited)
    MoneyScreenContent(
        state = state,
        now = now,
        view = MoneyView(MoneyMonth.parse(month), business, span, only),
        actions = actions,
        onView = {
            month = it.month?.toString()
            business = it.business
            span = it.span
            only = it.only
        },
        onOpenGroup = { place, group -> onOpenGroup(place.month.toString(), place.business, group) },
        onReview = { onReview(it.month.toString(), it.business) },
        onOpenSettings = onOpenSettings,
    )
}

/** The screen as drawn from [state] (null while loading). */
@Composable
internal fun MoneyScreenContent(
    state: MoneyState?,
    now: Long,
    view: MoneyView,
    actions: MoneyActions = MoneyActions(),
    onView: (MoneyView) -> Unit = {},
    onOpenGroup: (MoneyPlace, group: String) -> Unit = { _, _ -> },
    onReview: (MoneyPlace) -> Unit = {},
    onOpenSettings: () -> Unit = {},
    listState: LazyListState = rememberLazyListState(),
) {
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    LargeTitleScaffold(
        title = stringResource(R.string.money_title),
        onBack = null,
        listState = listState,
        actions = { GlyphButton(GlyphType.Settings, label = stringResource(R.string.money_settings), onClick = onOpenSettings) },
    ) { stagger ->
        val book = state?.book
        when {
            book == null -> item(key = "loading") { SkeletonRows() }
            book.entries.isEmpty() -> item(key = "empty") {
                EmptyState(
                    title = stringResource(R.string.money_empty_title),
                    detail = stringResource(R.string.money_empty_detail),
                    glyph = GlyphType.Wallet,
                    modifier = with(stagger) { Modifier.enter("empty", 1) }.padding(top = EssageTheme.spacing.xl),
                )
            }
            else -> {
                // Only business accounts: there is no personal side to show first.
                val at = view.copy(business = if (book.hasBusiness) view.business || !book.hasPersonal else false)
                if (book.hasBusiness && book.hasPersonal) item(key = "whose") { Whose(at.business) { onView(view.copy(business = it, only = null)) } }
                if (at.span == MoneySpan.Month) {
                    month(state, at, now, stagger, onView, onOpenGroup, onReview)
                } else {
                    months(state, at, now, stagger, onView) { editing = it.key }
                }
            }
        }
    }
    MoneyEditorSheet(editing, state, now, actions) { editing = null }
}

private fun LazyListScope.month(
    state: MoneyState,
    view: MoneyView,
    now: Long,
    stagger: Stagger,
    onView: (MoneyView) -> Unit,
    onOpenGroup: (MoneyPlace, String) -> Unit,
    onReview: (MoneyPlace) -> Unit,
) {
    val book = state.book
    val current = book.monthOf(now)
    val place = MoneyPlace(view.month ?: current, view.business)
    val summary = book.summary(place.month, place.business)
    val shape = MonthShape(book, place, now)
    item(key = "summary") {
        Column(with(stagger) { Modifier.enter("summary", 1) }.gutter()) {
            GroupCard {
                Column(Modifier.padding(EssageTheme.spacing.cardPadding), verticalArrangement = Arrangement.spacedBy(EssageTheme.spacing.m)) {
                    Spans(view, onView)
                    MonthSwitch(place.month, first = book.firstMonth, last = current) { onView(view.copy(month = it.takeIf { it != current })) }
                    Pace(book, shape)
                }
            }
        }
    }
    item(key = "tiles") { Tiles(summary) }
    if (summary.toLabel.isNotEmpty()) {
        item(key = "to-label") {
            Column(with(stagger) { Modifier.enter("to-label", 2) }.gutter().padding(top = EssageTheme.spacing.s)) {
                GroupCard {
                    val context = LocalContext.current
                    CardRow(
                        title = toLabel(summary.toLabel.size),
                        subtitle = MoneyText.tomans(context, summary.toLabel.sumOf { it.rials }),
                        trailing = { EssageButton(text = stringResource(R.string.money_review), onClick = { onReview(place) }) },
                    )
                }
            }
        }
    }
    if (summary.spending.isNotEmpty()) item(key = "spending") { Spending(state, summary, shape) { onOpenGroup(place, it) } }
    groups("earning", R.string.money_earning, summary.earning, state) { onOpenGroup(place, it) }
    groups("other", R.string.money_other, summary.other, state) { onOpenGroup(place, it) }
    if (summary.spending.isEmpty() && summary.earning.isEmpty() && summary.other.isEmpty()) {
        item(key = "nothing") {
            Text(
                stringResource(R.string.money_month_empty),
                style = EssageTheme.typography.detail,
                color = EssageTheme.colors.contentMuted,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(EssageTheme.spacing.xl),
            )
        }
    }
    item(key = "accounts") { Accounts(state, book, place, summary) }
}

@Composable
private fun toLabel(count: Int): String {
    val context = LocalContext.current
    return context.resources.getQuantityString(R.plurals.money_to_label, count, MoneyText.digits(context, count.toString()))
}

/** A month day by day beside the one before it. */
private class MonthShape(private val book: MoneyBook, val place: MoneyPlace, now: Long) {
    val month = place.month
    val before = month + -1
    private val start = book.options.monthStart
    val running = month == book.monthOf(now)

    /** The last day there is anything to say about, from 0. */
    val today = if (running) book.dayOf(now) else month.length(start) - 1

    /** Null when the texts don't reach back to its start: it would look cheaper than it was. */
    val compares = book.isWhole(before)
    val days = if (compares) maxOf(month.length(start), before.length(start)) else month.length(start)

    fun date(day: Int) = month.firstDay(start).plusDays(day.toLong())

    fun spent(group: String? = null): List<Long> = book.spentByDay(month, place.business, group).take(today + 1)
    fun spentBefore(group: String? = null): List<Long>? = if (compares) book.spentByDay(before, place.business, group).toList() else null

    /** By the same day of the month before; the whole of it once this month is over. */
    fun at(values: List<Long>, day: Int): Long = if (!running && day == today) values.last() else values.getOrElse(day) { values.last() }
}

/** What was spent by a day, how that compares, and the line it made. */
@Composable
private fun Pace(book: MoneyBook, shape: MonthShape) {
    val context = LocalContext.current
    val type = EssageTheme.typography
    val muted = EssageTheme.colors.contentMuted
    val spent = remember(book, shape.place) { shape.spent() }
    val before = remember(book, shape.place) { shape.spentBefore() }
    var read by remember(shape.place) { mutableStateOf<Int?>(null) }
    val day = (read ?: shape.today).coerceIn(spent.indices)
    val whole = !shape.running && read == null
    val monthName = MoneyNames.monthName(context, shape.month)
    val beforeName = MoneyNames.monthName(context, shape.before)
    val title = if (whole) stringResource(R.string.money_spent_in, monthName) else stringResource(R.string.money_spent_by, MoneyNames.date(context, shape.date(day)))
    val difference = before?.let { shape.at(it, day) - spent[day] }
    val compared = difference?.let {
        val amount = MoneyNames.money(context, abs(it))
        stringResource(
            when {
                abs(it) < SAME_RIALS -> if (whole) R.string.money_same_as else R.string.money_same_by_day
                it > 0 -> if (whole) R.string.money_less_than else R.string.money_less_by_day
                else -> if (whole) R.string.money_more_than else R.string.money_more_by_day
            },
            beforeName, amount,
        )
    }
    val exact = MoneyText.exactTomans(context, spent[day])
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, style = type.detail, color = muted)
        HeroAmount(spent[day], spoken = exact)
        if (compared != null) Text(compared, style = type.detail, color = muted, textAlign = TextAlign.Center)
    }
    PaceChart(
        spent = spent,
        before = before,
        days = shape.days,
        day = day,
        onDay = { read = it },
        description = listOfNotNull(title, exact, compared).joinToString(", "),
        dayLabel = { MoneyText.digits(context, com.essage.core.intelligence.SolarHijri.of(shape.date(it)).day.toString()) },
    )
    val axis = remember(spent, before) { MoneyAxis(maxOf(spent.max(), before?.max() ?: 0)) }
    ChartLegend(listOfNotNull(LegendMark.Main to monthName, (LegendMark.Quiet to beforeName).takeIf { before != null }), axisUnit(context, axis))
}

/** What came in, and what of it is left. */
@Composable
private fun Tiles(summary: MoneySummary) {
    val context = LocalContext.current
    Row(Modifier.gutter().padding(top = EssageTheme.spacing.s), horizontalArrangement = Arrangement.spacedBy(EssageTheme.spacing.s)) {
        val left = summary.income - summary.spent
        // With nothing known to have come in, "left" would only be the spending again.
        val none = stringResource(R.string.money_none)
        Tile(stringResource(R.string.money_income), if (summary.income > 0) MoneyNames.money(context, summary.income) else none, MoneyText.exactTomans(context, summary.income), Modifier.weight(1f))
        Tile(
            stringResource(R.string.money_left_over),
            if (summary.income > 0) (if (left < 0) "\u2066−\u2069" else "") + MoneyNames.money(context, abs(left)) else none,
            if (summary.income > 0) (if (left < 0) "−" else "") + MoneyText.exactTomans(context, abs(left)) else none,
            Modifier.weight(1f),
        )
    }
}

@Composable
private fun Tile(label: String, value: String, spoken: String, modifier: Modifier) {
    GroupCard(modifier) {
        Column(Modifier.fillMaxWidth().padding(horizontal = EssageTheme.spacing.cardPadding, vertical = EssageTheme.spacing.m).semantics(mergeDescendants = true) {}) {
            Text(label, style = EssageTheme.typography.detail, color = EssageTheme.colors.contentMuted, maxLines = 1)
            Text(value, style = EssageTheme.typography.title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { contentDescription = spoken })
        }
    }
}

/** Where a month's spending went: each part's share, how it moved since the month before, and its limit. */
@Composable
private fun Spending(state: MoneyState, summary: MoneySummary, shape: MonthShape, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val before = MoneyNames.monthName(context, shape.before)
    Column(Modifier.gutter()) {
        CardLabel(stringResource(R.string.money_spending))
        GroupCard {
            summary.spending.forEachIndexed { i, group ->
                val then = remember(state.book, shape.place, group.id) { shape.spentBefore(group.id)?.let { shape.at(it, shape.today) } }
                val change = then?.let { was ->
                    val moved = group.rials - was
                    val amount = MoneyNames.money(context, abs(moved))
                    when {
                        was == 0L -> null
                        abs(moved) < was * SAME_PART -> stringResource(R.string.money_change_same, before)
                        moved > 0 -> stringResource(R.string.money_change_up, amount)
                        else -> stringResource(R.string.money_change_down, amount)
                    }
                }
                GroupRow(
                    group,
                    state.data.categories,
                    detail = MoneyNames.percent(context, group.rials, summary.spent) + " · " + (change ?: MoneyNames.times(context, group.count)),
                    limit = state.data.categories.firstOrNull { it.id == group.id }?.limitRials,
                    divider = i > 0,
                ) { onOpen(group.id) }
            }
        }
    }
}

@Composable
private fun GroupRow(
    group: MoneyGroup,
    categories: List<MoneyCategory>,
    detail: String,
    divider: Boolean,
    limit: Long? = null,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    val over = limit != null && group.rials > limit
    Column {
        CardRow(
            title = MoneyNames.group(context, group.id, categories),
            subtitle = detail,
            leading = { MoneyTile(MoneyIcon.ofGroup(group.id, categories)) },
            trailing = {
                Column(horizontalAlignment = Alignment.End) {
                    Amount(group.rials)
                    if (limit != null) {
                        Text(
                            stringResource(if (over) R.string.money_over_limit else R.string.money_of_limit, MoneyNames.money(context, limit)),
                            style = EssageTheme.typography.caption,
                            color = if (over) EssageTheme.colors.danger else EssageTheme.colors.contentMuted,
                        )
                    }
                }
            },
            onClick = onClick,
            divider = divider,
        )
        if (limit != null) LimitMeter(group.rials, limit, Modifier.padding(start = CardRowTextStart, end = EssageTheme.spacing.cardPadding, bottom = EssageTheme.spacing.m))
    }
}

private fun LazyListScope.groups(key: String, label: Int, groups: List<MoneyGroup>, state: MoneyState, onOpen: (String) -> Unit) {
    if (groups.isEmpty()) return
    item(key = key) {
        val context = LocalContext.current
        Column(Modifier.gutter()) {
            CardLabel(stringResource(label))
            GroupCard {
                groups.forEachIndexed { i, group ->
                    GroupRow(group, state.data.categories, MoneyNames.times(context, group.count), divider = i > 0) { onOpen(group.id) }
                }
            }
        }
    }
}

private fun LazyListScope.months(
    state: MoneyState,
    view: MoneyView,
    now: Long,
    stagger: Stagger,
    onView: (MoneyView) -> Unit,
    onOpen: (MoneyEntry) -> Unit,
) {
    val book = state.book
    val current = book.monthOf(now)
    val first = book.firstMonth ?: current
    val months = (view.span.months - 1 downTo 0).map { current + -it }.filter { it >= first }.ifEmpty { listOf(current) }
    val summaries = months.map { book.summary(it, view.business) }
    val totals = summaries.flatMap { it.spending }.groupBy { it.id }
        .map { (id, ones) -> MoneyGroup(id, ones.sumOf { it.rials }, ones.sumOf { it.count }) }.sortedByDescending { it.rials }
    // What was picked may have nothing on this side, or in this span.
    val only = view.only?.takeIf { id -> totals.any { it.id == id } }
    fun spent(summary: MoneySummary) = if (only == null) summary.spent else summary.spending.firstOrNull { it.id == only }?.rials ?: 0
    // A month that has only begun, or whose start no text tells, would make the usual one look cheap.
    val whole = months.indices.filter { months[it] < current && book.isWhole(months[it]) }
    val usual = whole.map { spent(summaries[it]) }.takeIf { it.isNotEmpty() }?.average()?.toLong()
    item(key = "summary") {
        val context = LocalContext.current
        val type = EssageTheme.typography
        val muted = EssageTheme.colors.contentMuted
        Column(with(stagger) { Modifier.enter("summary", 1) }.gutter()) {
            GroupCard {
                Column(Modifier.padding(EssageTheme.spacing.cardPadding), verticalArrangement = Arrangement.spacedBy(EssageTheme.spacing.m)) {
                    Spans(view, onView)
                    if (only != null) {
                        Tag(
                            MoneyNames.group(context, only, state.data.categories),
                            selected = true,
                            selectable = false,
                            glyph = GlyphType.Close,
                            onClick = { onView(view.copy(only = null)) },
                            modifier = Modifier.align(Alignment.CenterHorizontally),
                        )
                    }
                    val hero = usual ?: summaries.sumOf(::spent)
                    val title = stringResource(if (usual != null) R.string.money_usual_month else R.string.money_spent)
                    val under = usual?.let {
                        val names = MoneyNames.monthName(context, months[whole.first()]) to MoneyNames.monthName(context, months[whole.last()])
                        val from = if (names.first == names.second) stringResource(R.string.money_usual_one, names.first) else stringResource(R.string.money_usual_from, names.first, names.second)
                        from + " " + stringResource(R.string.money_usual_running, MoneyNames.monthName(context, current))
                    }
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(title, style = type.detail, color = muted)
                        HeroAmount(hero, spoken = MoneyText.exactTomans(context, hero))
                        if (under != null) Text(under, style = type.detail, color = muted, textAlign = TextAlign.Center)
                    }
                    val bars = months.mapIndexed { i, month ->
                        val sum = spent(summaries[i])
                        MonthBars(
                            spent = sum,
                            income = summaries[i].income.takeIf { only == null },
                            label = MoneyNames.monthName(context, month),
                            spoken = MoneyNames.month(context, month) + ", " + stringResource(R.string.money_spent_spoken, MoneyText.exactTomans(context, sum)),
                        )
                    }
                    MonthsChart(
                        bars,
                        usual,
                        description = title + ", " + MoneyText.exactTomans(context, hero) + ". " + bars.joinToString(". ") { it.spoken },
                        onMonth = { onView(view.copy(month = months[it].takeIf { it != current }, span = MoneySpan.Month, only = null)) },
                    )
                    val axis = remember(summaries, only) { MoneyAxis(bars.maxOf { maxOf(it.spent, it.income ?: 0) }) }
                    ChartLegend(
                        listOfNotNull(
                            LegendMark.Main to stringResource(R.string.money_spent),
                            (LegendMark.Quiet to stringResource(R.string.money_income)).takeIf { only == null },
                            (LegendMark.Dashed to stringResource(R.string.money_usual)).takeIf { usual != null },
                        ),
                        axisUnit(context, axis),
                    )
                }
            }
        }
    }
    if (totals.isNotEmpty()) {
        item(key = "spending") {
            val context = LocalContext.current
            val sum = totals.sumOf { it.rials }
            Column(Modifier.gutter()) {
                CardLabel(stringResource(R.string.money_spending))
                GroupCard {
                    totals.filter { only == null || it.id == only }.forEachIndexed { i, group ->
                        GroupRow(group, state.data.categories, MoneyNames.percent(context, group.rials, sum) + " · " + MoneyNames.times(context, group.count), divider = i > 0) {
                            onView(view.copy(only = group.id.takeIf { it != only }))
                        }
                    }
                }
            }
        }
    }
    fun belongs(entry: MoneyEntry) = only == null || entry.shares.any { book.groupOf(it) == only }
    val regular = book.regular(current, view.business).filter { belongs(it.last) }
    if (regular.isNotEmpty()) {
        item(key = "regular") {
            val context = LocalContext.current
            Column(Modifier.gutter()) {
                CardLabel(stringResource(R.string.money_regular))
                GroupCard {
                    regular.forEachIndexed { i, one ->
                        CardRow(
                            title = MoneyNames.title(context, one.last),
                            subtitle = stringResource(R.string.money_regular_day, MoneyText.digits(context, one.day.toString())),
                            leading = { MoneyTile(one.last.category?.let(MoneyIcon::of) ?: MoneyIcon.Repeat) },
                            trailing = { Amount(one.last.rials) },
                            onClick = { onOpen(one.last) },
                            divider = i > 0,
                        )
                    }
                }
            }
        }
    }
    val biggest = book.biggest(months, view.business, limit = if (only == null) BIGGEST else Int.MAX_VALUE).filter(::belongs).take(BIGGEST)
    if (biggest.isNotEmpty()) {
        item(key = "biggest") {
            val context = LocalContext.current
            Column(Modifier.gutter()) {
                CardLabel(stringResource(R.string.money_biggest))
                GroupCard {
                    biggest.forEachIndexed { i, entry -> EntryRow(entry, state, now, divider = i > 0) { onOpen(entry) } }
                }
            }
        }
    }
}

/** One movement in a list: what it was, when, at which bank. */
@Composable
internal fun EntryRow(entry: MoneyEntry, state: MoneyState, now: Long, divider: Boolean, rials: Long = entry.rials, onClick: () -> Unit) {
    val context = LocalContext.current
    CardRow(
        title = MoneyNames.title(context, entry),
        subtitle = listOfNotNull(
            MoneyNames.whenAndWhere(context, entry, state.face(entry), now),
            if (rials != entry.rials) stringResource(R.string.money_part_of, MoneyNames.money(context, entry.rials)) else null,
            entry.note,
        ).joinToString("\n"),
        leading = { MoneyTile(entry.category?.let(MoneyIcon::of) ?: MoneyIcon.Question) },
        trailing = { Amount(rials, incoming = entry.incoming) },
        onClick = onClick,
        divider = divider,
    )
}

/** Personal or business; only worth showing with accounts of both. */
@Composable
internal fun Whose(business: Boolean, onBusiness: (Boolean) -> Unit) {
    Row(Modifier.gutter().padding(bottom = EssageTheme.spacing.s), horizontalArrangement = Arrangement.spacedBy(EssageTheme.spacing.chipGap)) {
        Tag(stringResource(R.string.money_personal), selected = !business, onClick = { onBusiness(false) })
        Tag(stringResource(R.string.money_business), selected = business, onClick = { onBusiness(true) })
    }
}

@Composable
private fun Spans(view: MoneyView, onView: (MoneyView) -> Unit) {
    Segments(
        listOf(
            MoneySpan.Month to stringResource(R.string.money_span_month),
            MoneySpan.HalfYear to stringResource(R.string.money_span_half),
            MoneySpan.Year to stringResource(R.string.money_span_year),
        ),
        view.span,
        onSelect = { onView(view.copy(span = it, only = view.only.takeIf { _ -> it != MoneySpan.Month })) },
    )
}

@Composable
internal fun Modifier.gutter() = padding(horizontal = EssageTheme.spacing.gutter)

@Composable
private fun MonthSwitch(month: MoneyMonth, first: MoneyMonth?, last: MoneyMonth, onMonth: (MoneyMonth) -> Unit) {
    val context = LocalContext.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        GlyphButton(
            GlyphType.Back,
            label = stringResource(R.string.money_month_before),
            onClick = { onMonth(month + -1) },
            enabled = first != null && month > first,
            bordered = false,
        )
        Text(
            MoneyNames.month(context, month),
            style = EssageTheme.typography.bodyStrong,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        GlyphButton(
            GlyphType.Back,
            label = stringResource(R.string.money_month_after),
            onClick = { onMonth(month + 1) },
            enabled = month < last,
            bordered = false,
            modifier = Modifier.graphicsLayer { rotationZ = 180f },
        )
    }
}

/** The accounts on this side with the balance their last text gave, and what no text explains. */
@Composable
private fun Accounts(state: MoneyState, book: MoneyBook, place: MoneyPlace, summary: MoneySummary) {
    val context = LocalContext.current
    val accounts = book.accounts.filter { it.business == place.business }
    if (accounts.isEmpty()) return
    Column(Modifier.gutter()) {
        CardLabel(stringResource(R.string.money_accounts))
        GroupCard {
            accounts.forEachIndexed { i, account ->
                val face = state.faces[account.bank]
                val gap = summary.unexplained[account.key]
                CardRow(
                    title = MoneyNames.account(context, account, face),
                    subtitle = listOfNotNull(
                        account.name?.let { MoneyNames.bankAccount(context, account, face) },
                        if (account.leftOut) stringResource(R.string.money_left_out) else null,
                        gap?.let { stringResource(if (it < 0) R.string.money_gap_out else R.string.money_gap_in, MoneyText.tomans(context, abs(it))) },
                    ).joinToString("\n").ifEmpty { null },
                    leading = { BankIcon(face ?: BankFace(stringResource(MoneyText.name(account.bank)))) },
                    trailing = account.balance?.let { balance ->
                        {
                            val spoken = stringResource(R.string.bank_balance_spoken, MoneyText.exactTomans(context, balance))
                            Text(MoneyText.short(context, ShortMoney.balance(balance)), style = EssageTheme.typography.body, maxLines = 1, modifier = Modifier.semantics { contentDescription = spoken })
                        }
                    },
                    divider = i > 0,
                    dividerInset = 68.dp,
                )
            }
        }
    }
}

/** The movements behind one row of the Financials screen, newest first. */
@Composable
fun MoneyListScreen(
    month: String,
    business: Boolean,
    group: String,
    onBack: () -> Unit,
    onOpenText: (MoneyEntry) -> Unit,
    onOpenContact: (MoneyContact) -> Unit,
) {
    val now = remember { System.currentTimeMillis() }
    val state = rememberMoneyState()
    MoneyListContent(
        state = state,
        now = now,
        place = MoneyPlace(MoneyMonth.parse(month) ?: (state?.book ?: MoneyBook.EMPTY).monthOf(now), business),
        group = group,
        actions = rememberMoneyActions(onOpenText, onOpenContact),
        onBack = onBack,
    )
}

@Composable
internal fun MoneyListContent(
    state: MoneyState?,
    now: Long,
    place: MoneyPlace,
    group: String,
    actions: MoneyActions = MoneyActions(),
    onBack: () -> Unit = {},
) {
    val context = LocalContext.current
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    val shares = state?.let { s -> remember(s, place, group) { s.book.shares(place.month, place.business, group) } }
    LargeTitleScaffold(
        title = MoneyNames.group(context, group, state?.data?.categories ?: MoneyCategory.BUILT_IN),
        subtitle = shares?.let { all -> MoneyNames.month(context, place.month) + " · " + MoneyText.tomans(context, all.sumOf { it.rials }) },
        onBack = onBack,
    ) { stagger ->
        when {
            shares == null -> item(key = "loading") { SkeletonRows() }
            // Its last movement got another label.
            shares.isEmpty() -> item(key = "empty") {
                EmptyState(title = stringResource(R.string.money_list_empty), glyph = GlyphType.Wallet, modifier = Modifier.padding(top = EssageTheme.spacing.xl))
            }
            else -> item(key = "movements") {
                Column(with(stagger) { Modifier.enter("movements", 1) }.gutter()) {
                    GroupCard {
                        shares.forEachIndexed { i, share -> EntryRow(share.entry, state, now, divider = i > 0, rials = share.rials) { open = share.entry.key } }
                    }
                }
            }
        }
    }
    MoneyEditorSheet(open, state, now, actions) { open = null }
}

private const val BIGGEST = 5

/** Under a thousand tomans apart is the same, and so is a category within a few percent. */
private const val SAME_RIALS = 10_000L
private const val SAME_PART = 0.03
