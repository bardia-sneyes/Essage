package com.essage.app.discounts

import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.essage.app.R
import com.essage.app.brands.SenderAvatar
import com.essage.app.essageApp
import com.essage.app.ui.CardRadius
import com.essage.app.ui.LargeTitleScaffold
import com.essage.app.ui.Stagger
import com.essage.app.ui.UNDO_WINDOW_MILLIS
import com.essage.app.ui.cardFill
import com.essage.app.util.copyPlain
import com.essage.core.designsystem.component.EmptyState
import com.essage.core.designsystem.component.EssageSnackbarHost
import com.essage.core.designsystem.component.EssageSnackbarHostState
import com.essage.core.designsystem.component.Glyph
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.SkeletonRows
import com.essage.core.designsystem.component.SwipeAction
import com.essage.core.designsystem.component.SwipeActionsBox
import com.essage.core.designsystem.component.essageItem
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.rememberEssageHaptics
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

/** Every discount code that may still work, under its shop. A tap opens the text it came in; a swipe says it was used. */
@Composable
fun DiscountsScreen(onBack: () -> Unit, onOpenText: (DiscountOffer) -> Unit) {
    val context = LocalContext.current
    val discounts = context.essageApp.discounts
    val flow = remember(discounts) {
        discounts.shops.catch { e ->
            Log.w("Discounts", "Could not read discount codes", e)
            emit(discounts.latest.orEmpty())
        }
    }
    val shops by flow.collectAsStateWithLifecycle(initialValue = discounts.latest)
    val scope = rememberCoroutineScope()
    val resources = LocalResources.current
    val snackbar = remember { EssageSnackbarHostState() }
    DiscountsContent(
        shops = shops,
        now = remember(shops) { System.currentTimeMillis() },
        snackbar = snackbar,
        onBack = onBack,
        onOpen = onOpenText,
        onCopy = { copyPlain(context, it.discount.code, label = "discount code") },
        onUsed = { offer ->
            discounts.markUsed(offer)
            scope.launch {
                val undone = snackbar.show(
                    message = resources.getString(R.string.discounts_snack_used),
                    actionLabel = resources.getString(R.string.inbox_undo),
                    durationMillis = UNDO_WINDOW_MILLIS,
                )
                if (undone) discounts.undoUsed(offer)
            }
        },
    )
}

/** The list as drawn from [shops] (null while loading). */
@Composable
internal fun DiscountsContent(
    shops: List<ShopDiscounts>?,
    now: Long,
    onBack: () -> Unit,
    onOpen: (DiscountOffer) -> Unit,
    onCopy: (DiscountOffer) -> Unit,
    onUsed: (DiscountOffer) -> Unit,
    /** Where "Marked as used, Undo" shows; null shows nothing. */
    snackbar: EssageSnackbarHostState? = null,
) {
    val context = LocalContext.current
    LargeTitleScaffold(
        title = stringResource(R.string.discounts_title),
        subtitle = shops?.sumOf { it.offers.size }?.takeIf { it > 0 }?.let { DiscountText.count(context, it) },
        onBack = onBack,
        overlay = { if (snackbar != null) EssageSnackbarHost(state = snackbar) },
    ) { stagger ->
        when {
            shops == null -> item(key = "loading") { SkeletonRows() }
            shops.isEmpty() -> item(key = "empty") {
                EmptyState(
                    title = stringResource(R.string.discounts_empty_title),
                    detail = stringResource(R.string.discounts_empty_detail),
                    glyph = GlyphType.Sparkle,
                    modifier = with(stagger) { Modifier.enter("empty", 1) }.padding(top = EssageTheme.spacing.xl),
                )
            }
            else -> shops.forEachIndexed { index, shop ->
                shop(shop, now, stagger, index.coerceAtMost(EssageMotion.STAGGER_LIMIT) + 1, onOpen, onCopy, onUsed)
            }
        }
    }
}

/** One card: the shop, then its codes. Each is its own list item, so a code slides out on its own. */
private fun LazyListScope.shop(
    group: ShopDiscounts,
    now: Long,
    stagger: Stagger,
    step: Int,
    onOpen: (DiscountOffer) -> Unit,
    onCopy: (DiscountOffer) -> Unit,
    onUsed: (DiscountOffer) -> Unit,
) {
    val shop = group.shop
    item(key = "shop-${shop.key}", contentType = "shop") {
        Box(
            with(stagger) { Modifier.enter("shop-${shop.key}", step) }
                .essageItem(this, EssageTheme.reducedMotion)
                .padding(horizontal = EssageTheme.spacing.gutter)
                .padding(top = EssageTheme.spacing.m)
                .clip(RoundedCornerShape(topStart = CardRadius, topEnd = CardRadius))
                .background(cardFill()),
        ) {
            ShopHeader(shop)
        }
    }
    group.offers.forEachIndexed { index, offer ->
        item(key = "offer-${offer.key}", contentType = "offer") {
            val bottom = if (index == group.offers.lastIndex) CardRadius else 0.dp
            Box(
                with(stagger) { Modifier.enter("offer-${offer.key}", step) }
                    .essageItem(this, EssageTheme.reducedMotion)
                    .padding(horizontal = EssageTheme.spacing.gutter)
                    .clip(RoundedCornerShape(bottomStart = bottom, bottomEnd = bottom))
                    .background(cardFill()),
            ) {
                val used = SwipeAction(
                    label = stringResource(R.string.discounts_used),
                    glyph = GlyphType.Check,
                    onSwipe = { onUsed(offer) },
                    dismisses = true,
                )
                SwipeActionsBox(startAction = used, endAction = used, contentBackground = EssageTheme.colors.surfaceRaised) {
                    OfferRow(offer, now, onOpen = { onOpen(offer) }, onCopy = { onCopy(offer) })
                }
            }
        }
    }
}

@Composable
private fun ShopHeader(shop: Shop) {
    val spacing = EssageTheme.spacing
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = spacing.cardPadding, end = spacing.cardPadding, top = spacing.l, bottom = spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.m),
    ) {
        SenderAvatar(name = shop.name, brand = shop.brand, size = AvatarSize)
        Text(
            text = shop.name,
            // A Persian name in an English list still starts beside its avatar.
            style = EssageTheme.typography.bodyStrong.copy(
                textDirection = TextDirection.ContentOrLtr,
                textAlign = if (LocalLayoutDirection.current == LayoutDirection.Rtl) TextAlign.Right else TextAlign.Left,
            ),
            color = EssageTheme.colors.content,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .semantics { heading() },
        )
    }
}

@Composable
private fun OfferRow(offer: DiscountOffer, now: Long, onOpen: () -> Unit, onCopy: () -> Unit) {
    val context = LocalContext.current
    val colors = EssageTheme.colors
    val type = EssageTheme.typography
    val spacing = EssageTheme.spacing
    val lastChance = DiscountText.isLastChance(offer, now)
    // A long code, or large text, would squeeze the words beside it.
    val below = offer.discount.code.length > CODE_BESIDE || LocalDensity.current.fontScale > LARGE_TEXT
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = stringResource(R.string.discounts_open_text), role = Role.Button, onClick = onOpen)
            .padding(start = spacing.cardPadding + AvatarSize + spacing.m, end = spacing.cardPadding, top = spacing.s, bottom = spacing.m),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.m),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = DiscountText.gain(context, offer),
                style = type.body.copy(fontFamily = type.fonts.medium, fontWeight = FontWeight.Medium),
                color = colors.content,
            )
            DiscountText.details(context, offer)?.let { Text(text = it, style = type.detail, color = colors.contentMuted) }
            offer.sentBy?.let { Text(text = stringResource(R.string.discounts_sent_by, it), style = type.detail, color = colors.contentMuted) }
            Text(
                text = DiscountText.end(context, offer, now),
                style = if (lastChance) type.detail.copy(fontFamily = type.fonts.medium, fontWeight = FontWeight.Medium) else type.detail,
                color = if (lastChance) colors.danger else colors.contentMuted,
            )
            if (below) {
                Spacer(Modifier.height(spacing.xs))
                CodePill(offer.discount.code, onCopy)
            }
        }
        if (!below) CodePill(offer.discount.code, onCopy)
    }
}

/** The code; a tap copies it. */
@Composable
private fun CodePill(code: String, onCopy: () -> Unit) {
    val colors = EssageTheme.colors
    val type = EssageTheme.typography
    val haptics = rememberEssageHaptics()
    // Each tap starts the "Copied" moment over.
    var copies by remember(code) { mutableIntStateOf(0) }
    var copied by remember(code) { mutableStateOf(false) }
    LaunchedEffect(copies) {
        if (copies == 0) return@LaunchedEffect
        copied = true
        delay(COPIED_MILLIS)
        copied = false
    }
    val label = if (copied) stringResource(R.string.discounts_copied) else stringResource(R.string.discounts_copy, code)
    Row(
        Modifier
            .heightIn(min = 40.dp)
            .clip(CircleShape)
            .background(colors.content.copy(alpha = if (colors.isDark) 0.09f else 0.055f))
            .clickable(role = Role.Button) {
                haptics.confirm()
                onCopy()
                copies++
            }
            .padding(horizontal = EssageTheme.spacing.chipH, vertical = EssageTheme.spacing.s)
            .clearAndSetSemantics {
                contentDescription = label
                liveRegion = LiveRegionMode.Polite
            },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(EssageTheme.spacing.s),
    ) {
        Text(
            text = code,
            style = type.label.copy(fontFamily = type.fonts.semiBold, fontWeight = FontWeight.SemiBold, textDirection = TextDirection.Ltr),
            color = colors.content,
            modifier = Modifier.weight(1f, fill = false),
        )
        Glyph(if (copied) GlyphType.Check else GlyphType.Copy, size = 16.dp, color = if (copied) colors.content else colors.contentMuted)
    }
}

private val AvatarSize: Dp = 40.dp

/** Codes up to this many letters sit beside the words, while the text is no larger than this. */
private const val CODE_BESIDE = 12
private const val LARGE_TEXT = 1.3f
private const val COPIED_MILLIS = 1_800L
