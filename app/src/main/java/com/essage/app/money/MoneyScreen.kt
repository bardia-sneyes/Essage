package com.essage.app.money

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.essage.app.R
import com.essage.app.bank.BankFace
import com.essage.app.bank.BankIcon
import com.essage.app.bank.MoneyText
import com.essage.app.essageApp
import com.essage.app.ui.CardLabel
import com.essage.app.ui.CardRow
import com.essage.app.ui.Chevron
import com.essage.app.ui.GroupCard
import com.essage.app.ui.LargeTitleScaffold
import com.essage.app.ui.Stagger
import com.essage.app.ui.UNDO_WINDOW_MILLIS
import com.essage.core.designsystem.component.EmptyState
import com.essage.core.designsystem.component.EssageButton
import com.essage.core.designsystem.component.EssageButtonStyle
import com.essage.core.designsystem.component.EssageSnackbarHost
import com.essage.core.designsystem.component.EssageSnackbarHostState
import com.essage.core.designsystem.component.GlyphButton
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.SkeletonRows
import com.essage.core.designsystem.component.Tag
import com.essage.core.designsystem.component.essageItem
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.intelligence.MoneyBook
import com.essage.core.intelligence.MoneyBooks
import com.essage.core.intelligence.MoneyCategory
import com.essage.core.intelligence.MoneyEntry
import com.essage.core.intelligence.MoneyGroup
import com.essage.core.intelligence.MoneyMonth
import com.essage.core.intelligence.MoneySummary
import com.essage.core.intelligence.ShortMoney
import java.time.ZoneId
import kotlinx.coroutines.launch

/** Which month, and whose money: the user's own or the accounts they called business. */
internal data class MoneyPlace(val month: MoneyMonth, val business: Boolean)

private fun thisMonth(now: Long) = MoneyMonth.of(now, ZoneId.systemDefault())

/** A month of the user's money, read from their bank texts. Every row opens the movements behind it. */
@Composable
fun MoneyScreen(
    onBack: () -> Unit,
    onOpenGroup: (month: String, business: Boolean, group: String) -> Unit,
    onReview: (month: String, business: Boolean) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val settings by LocalContext.current.essageApp.settings.settings.collectAsStateWithLifecycle()
    val now = remember { System.currentTimeMillis() }
    var month by rememberSaveable { mutableStateOf(thisMonth(now).toString()) }
    var business by rememberSaveable { mutableStateOf(false) }
    MoneyScreenContent(
        state = rememberMoneyState(),
        now = now,
        place = MoneyPlace(MoneyMonth.parse(month) ?: thisMonth(now), business),
        minimumRials = settings.moneyMinimum.rials,
        onPlace = {
            month = it.month.toString()
            business = it.business
        },
        onBack = onBack,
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
    place: MoneyPlace,
    minimumRials: Long,
    onPlace: (MoneyPlace) -> Unit = {},
    onBack: () -> Unit = {},
    onOpenGroup: (MoneyPlace, group: String) -> Unit = { _, _ -> },
    onReview: (MoneyPlace) -> Unit = {},
    onOpenSettings: () -> Unit = {},
) {
    LargeTitleScaffold(
        title = stringResource(R.string.money_title),
        onBack = onBack,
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
                val at = if (book.hasBusiness) place.copy(business = place.business || !book.hasPersonal) else place.copy(business = false)
                month(state, book, at, now, minimumRials, stagger, onPlace, onOpenGroup, onReview)
            }
        }
    }
}

private fun LazyListScope.month(
    state: MoneyState,
    book: MoneyBook,
    place: MoneyPlace,
    now: Long,
    minimumRials: Long,
    stagger: Stagger,
    onPlace: (MoneyPlace) -> Unit,
    onOpenGroup: (MoneyPlace, String) -> Unit,
    onReview: (MoneyPlace) -> Unit,
) {
    val summary = book.summary(place.month, place.business, minimumRials)
    if (book.hasBusiness && book.hasPersonal) {
        item(key = "whose") {
            Whose(place, onPlace)
        }
    }
    item(key = "summary") {
        Column(with(stagger) { Modifier.enter("summary", 1) }.gutter()) {
            GroupCard {
                Column(Modifier.padding(EssageTheme.spacing.cardPadding), verticalArrangement = Arrangement.spacedBy(EssageTheme.spacing.m)) {
                    MonthSwitch(place, first = book.firstMonth, last = thisMonth(now), onPlace)
                    Totals(summary)
                    Months(book, place, last = thisMonth(now), minimumRials, onPlace)
                }
            }
        }
    }
    if (summary.toLabel.isNotEmpty()) {
        item(key = "to-label") {
            Column(with(stagger) { Modifier.enter("to-label", 2) }.gutter().padding(top = EssageTheme.spacing.m)) {
                GroupCard {
                    val context = LocalContext.current
                    CardRow(
                        title = context.resources.getQuantityString(
                            R.plurals.money_to_label,
                            summary.toLabel.size,
                            MoneyText.digits(context, summary.toLabel.size.toString()),
                        ),
                        subtitle = MoneyText.tomans(context, summary.toLabel.sumOf { it.rials }),
                        trailing = { EssageButton(text = stringResource(R.string.money_review), onClick = { onReview(place) }) },
                    )
                }
            }
        }
    }
    groups("spending", R.string.money_spending, summary.spending, state, place, onOpenGroup)
    groups("earning", R.string.money_earning, summary.earning, state, place, onOpenGroup)
    groups("other", R.string.money_other, summary.other, state, place, onOpenGroup)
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

/** Personal or business; only worth showing with accounts of both. */
@Composable
private fun Whose(place: MoneyPlace, onPlace: (MoneyPlace) -> Unit) {
    Row(Modifier.gutter().padding(bottom = EssageTheme.spacing.s), horizontalArrangement = Arrangement.spacedBy(EssageTheme.spacing.chipGap)) {
        Tag(stringResource(R.string.money_personal), selected = !place.business, onClick = { onPlace(place.copy(business = false)) })
        Tag(stringResource(R.string.money_business), selected = place.business, onClick = { onPlace(place.copy(business = true)) })
    }
}

@Composable
private fun Modifier.gutter() = padding(horizontal = EssageTheme.spacing.gutter)

@Composable
private fun MonthSwitch(place: MoneyPlace, first: MoneyMonth?, last: MoneyMonth, onPlace: (MoneyPlace) -> Unit) {
    val context = LocalContext.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        GlyphButton(
            GlyphType.Back,
            label = stringResource(R.string.money_month_before),
            onClick = { onPlace(place.copy(month = place.month + -1)) },
            enabled = first != null && place.month > first,
            bordered = false,
        )
        Text(
            MoneyNames.month(context, place.month),
            style = EssageTheme.typography.bodyStrong,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        GlyphButton(
            GlyphType.Back,
            label = stringResource(R.string.money_month_after),
            onClick = { onPlace(place.copy(month = place.month + 1)) },
            enabled = place.month < last,
            bordered = false,
            modifier = Modifier.graphicsLayer { rotationZ = 180f },
        )
    }
}

/** What was spent, large; what came in and what went to people under it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Totals(summary: MoneySummary) {
    val context = LocalContext.current
    val type = EssageTheme.typography
    val muted = EssageTheme.colors.contentMuted
    val spacing = EssageTheme.spacing
    val spent = ShortMoney.amount(summary.spent)
    val whole = MoneyText.exactTomans(context, summary.spent)
    val spokenSpent = stringResource(R.string.money_spent_spoken, whole)
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(stringResource(R.string.money_spent), style = type.detail, color = muted)
        Row(Modifier.semantics(mergeDescendants = true) { contentDescription = spokenSpent }, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val number = type.code.copy(fontSize = 38.sp, lineHeight = 46.sp, letterSpacing = 0.sp, fontFeatureSettings = type.detail.fontFeatureSettings)
            Text(MoneyText.digits(context, spent.number) + stringResource(MoneyText.suffix(spent.unit)), style = number, maxLines = 1, modifier = Modifier.alignByBaseline())
            val scale = MoneyText.scale(context, spent.unit)
            if (scale.isNotEmpty()) Text(scale, style = type.title.copy(fontSize = 25.sp), maxLines = 1, modifier = Modifier.alignByBaseline())
            Text(stringResource(R.string.bank_unit), style = if (MoneyText.isPersian(context)) type.caption else type.detail, color = muted, maxLines = 1, modifier = Modifier.alignByBaseline())
        }
        val people = summary.other.firstOrNull { it.id == MoneyCategory.PEOPLE }
        FlowRow(
            Modifier.padding(top = spacing.xs),
            horizontalArrangement = Arrangement.spacedBy(spacing.l, Alignment.CenterHorizontally),
        ) {
            Text(stringResource(R.string.money_income, MoneyText.short(context, ShortMoney.amount(summary.income))), style = type.detail, color = muted)
            if (people != null) {
                Text(stringResource(R.string.money_sent_to_people, MoneyText.short(context, ShortMoney.amount(people.rials))), style = type.detail, color = muted)
            }
        }
    }
}

/** The last months' spending side by side; a tap goes to one. */
@Composable
private fun Months(book: MoneyBook, place: MoneyPlace, last: MoneyMonth, minimumRials: Long, onPlace: (MoneyPlace) -> Unit) {
    val context = LocalContext.current
    val colors = EssageTheme.colors
    // The window moves only when the month shown is outside it.
    val end = if (place.month > last + -MONTHS) last else place.month
    val months = remember(end) { (MONTHS - 1 downTo 0).map { end + -it } }
    val spent = remember(book, months, place.business, minimumRials) { months.map { book.summary(it, place.business, minimumRials).spent } }
    val most = spent.max().coerceAtLeast(1)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(EssageTheme.spacing.xs)) {
        months.forEachIndexed { i, month ->
            val chosen = month == place.month
            val spoken = MoneyNames.month(context, month) + ", " + stringResource(R.string.money_spent_spoken, MoneyText.exactTomans(context, spent[i]))
            Column(
                Modifier
                    .weight(1f)
                    .clickable(role = Role.Tab, interactionSource = null, indication = null) { onPlace(place.copy(month = month)) }
                    .semantics(mergeDescendants = true) {
                        contentDescription = spoken
                        selected = chosen
                    },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(Modifier.height(BarRoom).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                    Box(
                        Modifier
                            .widthIn(max = 28.dp)
                            .fillMaxWidth()
                            .height((BarRoom * (spent[i].toFloat() / most)).coerceAtLeast(3.dp))
                            .background(colors.content.copy(alpha = if (chosen) 1f else 0.18f), RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp, bottomStart = 2.dp, bottomEnd = 2.dp)),
                    )
                }
                Text(
                    MoneyNames.monthName(context, month),
                    style = EssageTheme.typography.caption.copy(fontSize = 10.sp, letterSpacing = 0.sp),
                    color = if (chosen) colors.content else colors.contentMuted,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun LazyListScope.groups(
    key: String,
    label: Int,
    groups: List<MoneyGroup>,
    state: MoneyState,
    place: MoneyPlace,
    onOpen: (MoneyPlace, String) -> Unit,
) {
    if (groups.isEmpty()) return
    item(key = key) {
        val context = LocalContext.current
        Column(Modifier.gutter()) {
            CardLabel(stringResource(label))
            GroupCard {
                groups.forEachIndexed { i, group ->
                    CardRow(
                        title = MoneyNames.group(context, group.id, state.data.categories),
                        subtitle = movements(group.count),
                        trailing = { Amount(group.rials) },
                        onClick = { onOpen(place, group.id) },
                        divider = i > 0,
                    )
                }
            }
        }
    }
}

@Composable
private fun movements(count: Int): String {
    val context = LocalContext.current
    return context.resources.getQuantityString(R.plurals.money_movements, count, MoneyText.digits(context, count.toString()))
}

/** The accounts on this side with the balance their last text gave, and what no text explains. */
@Composable
private fun Accounts(state: MoneyState, book: MoneyBook, place: MoneyPlace, summary: MoneySummary) {
    val context = LocalContext.current
    Column(Modifier.gutter()) {
        CardLabel(stringResource(R.string.money_accounts))
        GroupCard {
            book.accounts.filter { it.business == place.business }.forEachIndexed { i, account ->
                val face = state.faces[account.bank]
                val gap = summary.unexplained[account.key]
                CardRow(
                    title = MoneyNames.account(context, account, face),
                    subtitle = gap?.let {
                        stringResource(if (it < 0) R.string.money_gap_out else R.string.money_gap_in, MoneyText.tomans(context, kotlin.math.abs(it)))
                    },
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

/** The movements behind one row of the Money screen, newest first. */
@Composable
fun MoneyListScreen(month: String, business: Boolean, group: String, onBack: () -> Unit, onOpenText: (MoneyEntry) -> Unit) {
    val settings by LocalContext.current.essageApp.settings.settings.collectAsStateWithLifecycle()
    val now = remember { System.currentTimeMillis() }
    MoneyListContent(
        state = rememberMoneyState(),
        now = now,
        place = MoneyPlace(MoneyMonth.parse(month) ?: thisMonth(now), business),
        group = group,
        minimumRials = settings.moneyMinimum.rials,
        actions = rememberMoneyActions(onOpenText),
        onBack = onBack,
    )
}

@Composable
internal fun MoneyListContent(
    state: MoneyState?,
    now: Long,
    place: MoneyPlace,
    group: String,
    minimumRials: Long,
    actions: MoneyActions = MoneyActions(),
    onBack: () -> Unit = {},
) {
    val context = LocalContext.current
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    val entries = state?.let { s ->
        remember(s, place, group, minimumRials) { s.book.entries(place.month, place.business).filter { MoneyBook.groupOf(it, minimumRials) == group } }
    }
    LargeTitleScaffold(
        title = MoneyNames.group(context, group, state?.data?.categories ?: MoneyCategory.BUILT_IN),
        subtitle = entries?.let { all -> MoneyNames.month(context, place.month) + " · " + MoneyText.tomans(context, all.sumOf { it.rials }) },
        onBack = onBack,
    ) { stagger ->
        when {
            entries == null -> item(key = "loading") { SkeletonRows() }
            // Its last movement got another label.
            entries.isEmpty() -> item(key = "empty") {
                EmptyState(title = stringResource(R.string.money_list_empty), glyph = GlyphType.Wallet, modifier = Modifier.padding(top = EssageTheme.spacing.xl))
            }
            else -> item(key = "movements") {
                Column(with(stagger) { Modifier.enter("movements", 1) }.gutter()) {
                    GroupCard {
                        entries.forEachIndexed { i, entry ->
                            CardRow(
                                title = MoneyNames.title(context, entry),
                                subtitle = listOfNotNull(MoneyNames.whenAndWhere(context, entry, state.face(entry), now), entry.note).joinToString("\n"),
                                trailing = { Amount(entry.rials, incoming = entry.incoming) },
                                onClick = { open = entry.key },
                                divider = i > 0,
                            )
                        }
                    }
                }
            }
        }
    }
    if (state != null) MovementSheet(state.book.entries.firstOrNull { it.key == open }, state, now, actions) { open = null }
}

/** Where the newest payment without a label is; from the unlock's card, that is where it leads. */
internal fun newestToLabel(book: MoneyBook, minimumRials: Long): MoneyPlace? =
    book.entries.firstOrNull { !it.incoming && MoneyBook.needsLabel(it, minimumRials) }
        ?.let { MoneyPlace(MoneyMonth.of(it.atMillis, ZoneId.systemDefault()), book.isBusiness(it)) }

/** What has no label yet in one month, largest first: one tap each. With no [month], where the newest one is. */
@Composable
fun MoneyReviewScreen(month: String?, business: Boolean, onBack: () -> Unit, onOpenText: (MoneyEntry) -> Unit) {
    val app = LocalContext.current.essageApp
    val settings by app.settings.settings.collectAsStateWithLifecycle()
    val now = remember { System.currentTimeMillis() }
    val scope = rememberCoroutineScope()
    val snackbar = remember { EssageSnackbarHostState() }
    val context = LocalContext.current
    val actions = rememberMoneyActions(onOpenText)
    fun undoable(entry: MoneyEntry, name: String) {
        scope.launch {
            val undone = snackbar.show(
                message = context.getString(R.string.money_labelled, name),
                actionLabel = context.getString(R.string.inbox_undo),
                durationMillis = UNDO_WINDOW_MILLIS,
            )
            if (undone) actions.onLabel(entry, null)
        }
    }
    val state = rememberMoneyState(fresh = month == null)
    // Settled once: the list must not jump to another month as its last movement gets a label.
    var at by rememberSaveable { mutableStateOf(month) }
    var side by rememberSaveable { mutableStateOf(business) }
    LaunchedEffect(state == null) {
        if (at != null || state == null) return@LaunchedEffect
        val place = newestToLabel(state.book, settings.moneyMinimum.rials) ?: MoneyPlace(thisMonth(now), business)
        at = place.month.toString()
        side = place.business
    }
    MoneyReviewContent(
        state = state.takeIf { at != null },
        now = now,
        place = MoneyPlace(MoneyMonth.parse(at) ?: thisMonth(now), side),
        minimumRials = settings.moneyMinimum.rials,
        actions = actions,
        onPick = { entry, category ->
            actions.onLabel(entry, category.id)
            undoable(entry, MoneyNames.category(context, category))
        },
        onPlace = { side = it.business },
        onBack = onBack,
        snackbar = snackbar,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MoneyReviewContent(
    state: MoneyState?,
    now: Long,
    place: MoneyPlace,
    minimumRials: Long,
    actions: MoneyActions = MoneyActions(),
    onPick: (MoneyEntry, MoneyCategory) -> Unit = { _, _ -> },
    onPlace: (MoneyPlace) -> Unit = {},
    onBack: () -> Unit = {},
    snackbar: EssageSnackbarHostState? = null,
) {
    val context = LocalContext.current
    val spacing = EssageTheme.spacing
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    val left = state?.let { s -> remember(s, place, minimumRials) { s.book.summary(place.month, place.business, minimumRials).toLabel } }
    LargeTitleScaffold(
        title = stringResource(R.string.money_review_title),
        subtitle = left?.takeIf { it.isNotEmpty() }?.let { all ->
            context.resources.getQuantityString(R.plurals.money_to_label, all.size, MoneyText.digits(context, all.size.toString())) +
                " · " + MoneyNames.month(context, place.month)
        },
        onBack = onBack,
        overlay = { if (snackbar != null) EssageSnackbarHost(state = snackbar) },
    ) { stagger ->
        if (state != null && state.book.hasBusiness && state.book.hasPersonal) item(key = "whose") { Whose(place, onPlace) }
        when {
            left == null -> item(key = "loading") { SkeletonRows() }
            left.isEmpty() -> item(key = "empty") {
                EmptyState(
                    title = stringResource(R.string.money_review_done),
                    detail = stringResource(R.string.money_review_done_detail),
                    glyph = GlyphType.Check,
                    modifier = with(stagger) { Modifier.enter("empty", 1) }.padding(top = spacing.xl),
                )
            }
            else -> left.forEachIndexed { i, entry ->
                item(key = entry.key, contentType = "movement") {
                    val suggested = remember(entry, state) { MoneyBooks.suggest(entry.movement, entry.atMillis, state.data) }
                    Column(
                        with(stagger) { Modifier.enter(entry.key, (i + 1).coerceAtMost(6)) }
                            .essageItem(this, EssageTheme.reducedMotion)
                            .gutter()
                            .padding(bottom = spacing.m),
                    ) {
                        GroupCard {
                            CardRow(
                                title = MoneyNames.title(context, entry),
                                subtitle = MoneyNames.whenAndWhere(context, entry, state.face(entry), now),
                                trailing = { Amount(entry.rials, incoming = entry.incoming, style = EssageTheme.typography.bodyStrong) },
                                onClick = { open = entry.key },
                            )
                            FlowRow(
                                Modifier.padding(horizontal = spacing.cardPadding).padding(bottom = spacing.s),
                                horizontalArrangement = Arrangement.spacedBy(spacing.chipGap),
                            ) {
                                suggested.forEach { category -> Tag(MoneyNames.category(context, category), onClick = { onPick(entry, category) }) }
                                MoreTag { open = entry.key }
                            }
                        }
                    }
                }
            }
        }
    }
    if (state != null) MovementSheet(state.book.entries.firstOrNull { it.key == open }, state, now, actions) { open = null }
}

private const val MONTHS = 6
private val BarRoom = 56.dp
