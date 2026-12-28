package com.essage.app.bank

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import com.essage.app.money.CategoryTag
import com.essage.app.money.MoneyAsk
import com.essage.app.money.MoneyIcon
import com.essage.app.money.MoneyNames
import com.essage.app.money.MoneyTile
import com.essage.app.money.MoreTag
import com.essage.app.otp.PopupCardState
import com.essage.core.designsystem.component.EssageButton
import com.essage.core.designsystem.component.Glyph
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.Tag
import com.essage.core.intelligence.MoneyCategory
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.essage.app.R
import com.essage.app.brands.brandLogo
import com.essage.app.otp.PopupClose
import com.essage.app.otp.ROLL_DELAY_MS
import com.essage.app.otp.SenderIcon
import com.essage.core.designsystem.component.RollingText
import com.essage.core.designsystem.component.inkOn
import com.essage.core.designsystem.component.roll
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.intelligence.ShortMoney

/**
 * What a popup about money says, inside [com.essage.app.otp.PopupCard]: which bank, what happened,
 * the amount rolling into place and the balance before and after. [exact] writes the amount out.
 */
@Composable
internal fun MoneyContent(
    card: MoneyCard,
    exact: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    state: PopupCardState,
    onLabel: (MoneyAsk, MoneyCategory) -> Unit,
    onReview: () -> Unit,
    monthOf: suspend (MoneyAsk, MoneyCategory) -> String?,
    onEdit: (movement: String) -> Unit,
) {
    val labels = LabelActions(onLabel, monthOf, onEdit)
    when (card) {
        is MoneyCard.Missed -> MissedContent(card, exact, onDismiss, onReview, modifier)
        is MoneyCard.Movement -> MovementContent(card, exact, onDismiss, state, labels, modifier)
        is MoneyCard.Moved -> MovedContent(card, exact, onDismiss, modifier)
        is MoneyCard.Overnight -> OvernightContent(card, exact, onDismiss, state, labels, modifier)
    }
}

@Composable
private fun MovementContent(
    card: MoneyCard.Movement,
    exact: Boolean,
    onDismiss: () -> Unit,
    state: PopupCardState,
    labels: LabelActions,
    modifier: Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(EssageTheme.spacing.m)) {
        Header(card.bank.name, MoneyText.caption(LocalContext.current, card), onDismiss) { BankIcon(card.bank) }
        BigAmount(card.rials, card.incoming, exact)
        card.after?.let { BalanceLine(card.before, it, exact) }
        card.ask?.let { ask -> LabelRow(ask, state, labels) }
    }
}

/** What the user can do about a movement's label. */
internal class LabelActions(
    val onLabel: (MoneyAsk, MoneyCategory) -> Unit,
    val monthOf: suspend (MoneyAsk, MoneyCategory) -> String?,
    val onEdit: (movement: String) -> Unit,
)

/**
 * What the movement was for: the likeliest answers, and the dots, which open the rest in the app.
 * One tap files it; then the card says what the month comes to and offers to change or split it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LabelRow(ask: MoneyAsk, state: PopupCardState, actions: LabelActions) {
    val gap = EssageTheme.spacing.chipGap
    val chosen = state.label
    fun choose(category: MoneyCategory) {
        state.label = category
        state.labelled = true
        state.picking = false
        actions.onLabel(ask, category)
    }
    if (chosen != null && !state.picking) {
        Filed(ask, chosen, state, actions)
        return
    }
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
        if (state.picking) {
            ask.all.forEach { CategoryTag(it, onClick = { choose(it) }, selected = it.id == chosen?.id) }
        } else {
            ask.suggested.forEach { CategoryTag(it, onClick = { choose(it) }) }
            // Several movements, or the sample card: there is no one thing to open, so all come out here.
            MoreTag { ask.keys.singleOrNull()?.let(actions.onEdit) ?: run { state.picking = true } }
        }
    }
}

/** The label a movement has, what its month comes to, and the ways to change it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Filed(ask: MoneyAsk, chosen: MoneyCategory, state: PopupCardState, actions: LabelActions) {
    val spacing = EssageTheme.spacing
    val type = EssageTheme.typography
    var month by remember(chosen) { mutableStateOf<String?>(null) }
    LaunchedEffect(chosen, state.labelled) { if (state.labelled) month = actions.monthOf(ask, chosen) }
    Row(horizontalArrangement = Arrangement.spacedBy(spacing.m), verticalAlignment = Alignment.CenterVertically) {
        MoneyTile(MoneyIcon.of(chosen))
        Column(Modifier.weight(1f)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    MoneyNames.category(LocalContext.current, chosen),
                    style = type.bodyStrong,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Glyph(GlyphType.Check, size = 16.dp, color = EssageTheme.colors.contentMuted)
            }
            month?.let { Text(it, style = type.detail, color = EssageTheme.colors.contentMuted, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(spacing.chipGap)) {
        Tag(stringResource(R.string.money_change), onClick = { state.picking = true })
        ask.keys.singleOrNull()?.let { key -> Tag(stringResource(R.string.money_split), onClick = { actions.onEdit(key) }) }
    }
}

/** Several payments made on a locked phone: how much in all, and the way to label them. */
@Composable
private fun MissedContent(card: MoneyCard.Missed, exact: Boolean, onDismiss: () -> Unit, onReview: () -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    Column(modifier, verticalArrangement = Arrangement.spacedBy(EssageTheme.spacing.m)) {
        Header(
            title = pluralStringResource(R.plurals.money_to_label, card.count, MoneyText.digits(context, card.count.toString())),
            detail = stringResource(R.string.money_missed_detail),
            onDismiss = onDismiss,
            icon = null,
        )
        BigAmount(card.rials, incoming = false, exact)
        EssageButton(text = stringResource(R.string.money_review), onClick = onReview, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun MovedContent(card: MoneyCard.Moved, exact: Boolean, onDismiss: () -> Unit, modifier: Modifier) {
    val spacing = EssageTheme.spacing
    Column(modifier, verticalArrangement = Arrangement.spacedBy(spacing.m)) {
        Header(
            title = stringResource(R.string.bank_moved),
            detail = if (card.fromAfter != null || card.toAfter != null) stringResource(R.string.bank_moved_detail) else null,
            onDismiss = onDismiss,
            icon = null,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(spacing.xs)) {
            MovedSide(card.from, card.fromAfter, exact)
            MovedWire(card.rials, exact, Modifier.weight(1f))
            MovedSide(card.to, card.toAfter, exact)
        }
    }
}

@Composable
private fun OvernightContent(
    card: MoneyCard.Overnight,
    exact: Boolean,
    onDismiss: () -> Unit,
    state: PopupCardState,
    labels: LabelActions,
    modifier: Modifier,
) {
    val spacing = EssageTheme.spacing
    val type = EssageTheme.typography
    val context = LocalContext.current
    val count = pluralStringResource(R.plurals.bank_overnight_count, card.count, MoneyText.digits(context, card.count.toString()))
    val single = card.accounts.singleOrNull()
    Column(modifier, verticalArrangement = Arrangement.spacedBy(spacing.m)) {
        if (single != null) {
            Header(single.bank.name, count, onDismiss) { BankIcon(single.bank) }
        } else {
            Header(count, detail = null, onDismiss, icon = null)
        }
        BigAmount(card.rials, incoming = true, exact)
        if (single != null) {
            single.after?.let { BalanceLine(single.before, it, exact) }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                card.accounts.forEach { account ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(spacing.s)) {
                        Text(
                            account.bank.name,
                            style = type.detail,
                            color = EssageTheme.colors.contentMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(if (exact) MoneyText.exactTomans(context, account.rials) else MoneyText.tomans(context, account.rials), style = strong(type.detail), maxLines = 1)
                    }
                }
            }
        }
        card.ask?.let { LabelRow(it, state, labels) }
    }
}

/** Under a payment code's header: what the code pays for, and how much. A tap writes the amount out. */
@Composable
internal fun PaymentLine(payment: PaymentInfo, exact: Boolean, onToggle: () -> Unit) {
    val colors = EssageTheme.colors
    val spacing = EssageTheme.spacing
    val type = EssageTheme.typography
    val context = LocalContext.current
    val whole = MoneyText.exactTomans(context, payment.rials)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.content.copy(alpha = 0.05f))
            .clickable(role = Role.Button, onClickLabel = stringResource(if (exact) R.string.bank_show_short else R.string.bank_show_exact), onClick = onToggle)
            .padding(horizontal = spacing.m, vertical = 10.dp),
    ) {
        val shop = payment.payee
        val card = if (shop == null) payment.card?.let { MoneyText.card(context, it) } else null
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    stringResource(if (shop != null) R.string.bank_paying else if (card != null) R.string.bank_sending_to else R.string.bank_sending),
                    style = type.detail,
                    color = colors.contentMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (shop != null) Text(shop, style = strong(type.detail), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            }
            Text(
                if (exact) whole else MoneyText.tomans(context, payment.rials),
                style = strong(type.detail),
                maxLines = 1,
                modifier = Modifier.semantics { contentDescription = whole },
            )
        }
        // A line of its own: a card's number is there to be checked, every digit of it.
        if (card != null) Text(card, style = strong(type.detail), maxLines = 1)
    }
}

/** A bank's logo on its plate, or its letter, the shape of an app icon. */
@Composable
internal fun BankIcon(bank: BankFace) {
    val brand = bank.brand
    if (brand == null) {
        SenderIcon(bank.name)
        return
    }
    val colors = EssageTheme.colors
    val shape = RoundedCornerShape(12.dp)
    val plate = Color(if (colors.isDark) brand.darkArgb else brand.lightArgb)
    Box(
        Modifier
            .size(40.dp)
            .clip(shape)
            .background(plate)
            .border(1.dp, if (colors.isDark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.10f), shape),
        contentAlignment = Alignment.Center,
    ) {
        if (brand.logoPath == null) {
            Text(bank.name.take(1), style = EssageTheme.typography.title, color = inkOn(plate))
        } else {
            brandLogo(brand.logoPath)?.let { Image(it, contentDescription = null, modifier = Modifier.fillMaxSize(), filterQuality = FilterQuality.High) }
        }
    }
}

@Composable
private fun Header(title: String, detail: String?, onDismiss: () -> Unit, icon: (@Composable () -> Unit)?) {
    val type = EssageTheme.typography
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(EssageTheme.spacing.m)) {
        icon?.invoke()
        Column(Modifier.weight(1f)) {
            Text(title, style = type.bodyStrong, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (detail != null) Text(detail, style = type.detail, color = EssageTheme.colors.contentMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        PopupClose(onDismiss)
    }
}

/** "−1.24M Tomans", rolling in; shrunk to fit when written out in full. */
@Composable
private fun BigAmount(rials: Long, incoming: Boolean, exact: Boolean) {
    val colors = EssageTheme.colors
    val type = EssageTheme.typography
    val context = LocalContext.current
    val reduced = EssageTheme.reducedMotion
    val spoken = stringResource(if (incoming) R.string.bank_deposited_spoken else R.string.bank_withdrawn_spoken, MoneyText.exactTomans(context, rials))
    val short = ShortMoney.amount(rials)
    val shortNumber = MoneyText.digits(context, short.number) + stringResource(MoneyText.suffix(short.unit))
    val sign = if (incoming) "+" else "−"
    AnimatedContent(
        targetState = exact,
        transitionSpec = { roll(up = targetState, reduced = reduced) },
        modifier = Modifier.clearAndSetSemantics {
            contentDescription = spoken
            // The popup's news: read out as it lands.
            liveRegion = LiveRegionMode.Polite
        },
        label = "bigAmount",
    ) { whole ->
        val number = sign + if (whole) MoneyText.exact(context, rials) else shortNumber
        val scale = if (whole) "" else MoneyText.scale(context, short.unit)
        val unit = stringResource(R.string.bank_unit)
        val base = type.code.copy(
            fontSize = 38.sp,
            lineHeight = 46.sp,
            letterSpacing = 0.sp,
            fontFeatureSettings = type.detail.fontFeatureSettings,
            lineHeightStyle = type.detail.lineHeightStyle,
        )
        // Next to a large "میلیون" the currency only needs to be there.
        val unitStyle = if (MoneyText.isPersian(context)) type.caption else type.detail
        val scaleStyle = type.title.copy(fontSize = 25.sp, lineHeight = 46.sp)
        val measurer = rememberTextMeasurer()
        val density = LocalDensity.current
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val style = remember(number, scale, unit, base, constraints.maxWidth) {
                val gap = with(density) { 8.dp.toPx() }
                val scaleWidth = if (scale.isEmpty()) 0f else measurer.measure(scale, scaleStyle, maxLines = 1).size.width + gap
                val unitWidth = measurer.measure(unit, unitStyle, maxLines = 1).size.width + gap
                val room = constraints.maxWidth * 0.97f - scaleWidth - unitWidth
                var fitted = base
                // More than once: with large system text a smaller size shrinks by less than it should.
                repeat(3) {
                    val fit = room / measurer.measure(number, fitted, softWrap = false, maxLines = 1).size.width
                    if (fit < 1f) fitted = fitted.copy(fontSize = fitted.fontSize * fit)
                }
                fitted
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // The full amount is the same news again: it only slides in.
                if (whole) {
                    Text(number, style = style.copy(textDirection = TextDirection.Ltr), maxLines = 1, softWrap = false, modifier = Modifier.alignByBaseline())
                } else {
                    RollingText(number, style = style, delayMillis = ROLL_DELAY_MS, modifier = Modifier.alignByBaseline())
                }
                if (scale.isNotEmpty()) Text(scale, style = scaleStyle, maxLines = 1, softWrap = false, modifier = Modifier.alignByBaseline())
                Text(unit, style = unitStyle, color = colors.contentMuted, maxLines = 1, modifier = Modifier.alignByBaseline())
            }
        }
    }
}

/** "Balance  18.6M → 17.3M": what this one text says, never added up from older ones. */
@Composable
private fun BalanceLine(before: Long?, after: Long, exact: Boolean) {
    val colors = EssageTheme.colors
    val type = EssageTheme.typography
    val context = LocalContext.current
    val spoken = stringResource(R.string.bank_balance_spoken, MoneyText.exactTomans(context, after))
    val shown: Pair<String?, String> = when {
        exact -> before?.let { MoneyText.exact(context, it) } to MoneyText.exact(context, after)
        before == null -> null to MoneyText.short(context, ShortMoney.balance(after))
        else -> MoneyText.balances(context, before, after)
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clearAndSetSemantics { contentDescription = spoken },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.bank_balance), style = type.detail, color = colors.contentMuted, maxLines = 1, modifier = Modifier.weight(1f))
        if (shown.first != null) {
            Text("${shown.first} ${stringResource(R.string.bank_balance_arrow)} ", style = type.detail.tabular(), color = colors.contentMuted, maxLines = 1)
        }
        Text(shown.second, style = strong(type.detail), maxLines = 1)
    }
}

@Composable
private fun MovedSide(bank: BankFace, after: Long?, exact: Boolean) {
    val type = EssageTheme.typography
    val context = LocalContext.current
    Column(Modifier.widthIn(min = 64.dp, max = 112.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        BankIcon(bank)
        Text(
            bank.name,
            style = type.label,
            color = EssageTheme.colors.contentMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp),
        )
        if (after != null) {
            Text(if (exact) MoneyText.exact(context, after) else MoneyText.short(context, ShortMoney.balance(after)), style = strong(type.detail), maxLines = 1)
        }
    }
}

/** The amount on its way from one bank to the other, along a dashed line. */
@Composable
private fun MovedWire(rials: Long, exact: Boolean, modifier: Modifier) {
    val colors = EssageTheme.colors
    val context = LocalContext.current
    val reduced = EssageTheme.reducedMotion
    val towardsEnd = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f
    val trip = remember { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(Unit) { if (trip.value < 1f) trip.animateTo(1f, EssageMotion.entrance()) }
    val whole = MoneyText.exactTomans(context, rials)
    Box(
        modifier
            .height(40.dp)
            .drawBehind {
                val stroke = 1.5.dp.toPx()
                drawLine(
                    colors.content.copy(alpha = 0.25f),
                    Offset(0f, size.height / 2),
                    Offset(size.width, size.height / 2),
                    strokeWidth = stroke,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(stroke * 2.5f, stroke * 2.5f)),
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            if (exact) whole else MoneyText.tomans(context, rials),
            style = strong(EssageTheme.typography.label),
            color = colors.onAccent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .graphicsLayer {
                    val left = 1f - trip.value
                    translationX = -towardsEnd * left * size.width * 0.6f
                    scaleX = 1f - left * 0.4f
                    scaleY = scaleX
                    alpha = trip.value.coerceIn(0f, 1f)
                }
                .background(colors.brand, EssageTheme.shapes.pill)
                .padding(horizontal = 10.dp, vertical = 6.dp)
                .semantics {
                    contentDescription = whole
                    liveRegion = LiveRegionMode.Polite
                },
        )
    }
}

@Composable
private fun strong(style: TextStyle): TextStyle =
    style.tabular().copy(fontFamily = EssageTheme.typography.fonts.semiBold, fontWeight = FontWeight.SemiBold)

/** Equal-width figures, where the language's type uses them. */
@Composable
private fun TextStyle.tabular(): TextStyle = copy(fontFeatureSettings = EssageTheme.typography.detail.fontFeatureSettings)
