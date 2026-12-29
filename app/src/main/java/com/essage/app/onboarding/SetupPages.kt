package com.essage.app.onboarding

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.essage.app.R
import com.essage.app.bank.BankCards
import com.essage.app.bank.MoneyCard
import com.essage.app.otp.OtpCard
import com.essage.app.otp.PopupCard
import com.essage.app.otp.PopupContent
import com.essage.app.ui.CardRadius
import com.essage.app.ui.CardRow
import com.essage.app.ui.IconTile
import com.essage.app.ui.cardFill
import com.essage.core.designsystem.component.GlassSurface
import com.essage.core.designsystem.component.Glyph
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.Monogram
import com.essage.core.designsystem.component.Tag
import com.essage.core.designsystem.component.entrance
import com.essage.core.designsystem.component.fadingEdge
import com.essage.core.designsystem.component.glow
import com.essage.core.designsystem.component.rememberEntrance
import com.essage.core.designsystem.component.rememberSweepAngle
import com.essage.core.designsystem.component.sweepBorder
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.localDigits
import com.essage.core.designsystem.theme.rememberEssageHaptics
import com.essage.core.intelligence.AdsFilter
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// ------------------------------------------------------------------------------------- page frame

/**
 * A page: a hero illustration, then title, body and the page's own controls, each gliding in a
 * beat after the one above. It scrolls when it doesn't fit (small phones, big fonts).
 */
@Composable
private fun SetupPage(
    key: String,
    @StringRes title: Int,
    @StringRes body: Int,
    hero: @Composable (Modifier) -> Unit,
    content: @Composable ColumnScope.(rise: @Composable (Int) -> Modifier) -> Unit,
) {
    val spacing = EssageTheme.spacing
    val type = EssageTheme.typography
    val rise: @Composable (Int) -> Modifier = { step ->
        val appear = rememberEntrance("$key-$step", step * 2, play = true)
        Modifier.entrance({ appear.value }, distance = 26.dp)
    }
    Column(
        Modifier
            .fillMaxSize()
            // Long pages (Persian, big fonts) dissolve into the buttons instead of being cut off.
            .fadingEdge(bottom = 28.dp)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = spacing.gutter),
    ) {
        hero(rise(0).fillMaxWidth())
        Spacer(Modifier.height(spacing.xl))
        AnimatedContent(
            targetState = title,
            transitionSpec = { (fadeIn() + slideInVertically { it / 3 }).togetherWith(fadeOut()) },
            label = "setupTitle",
            modifier = rise(1).padding(horizontal = spacing.textInset - spacing.gutter),
        ) { id ->
            Text(stringResource(id), style = type.display)
        }
        Spacer(Modifier.height(spacing.s))
        AnimatedContent(
            targetState = body,
            transitionSpec = { fadeIn().togetherWith(fadeOut()) },
            label = "setupBody",
            modifier = rise(2).padding(horizontal = spacing.textInset - spacing.gutter),
        ) { id ->
            Text(stringResource(id), style = type.body, color = EssageTheme.colors.contentMuted)
        }
        Spacer(Modifier.height(spacing.xl))
        content(rise)
        Spacer(Modifier.height(spacing.l))
    }
}

// ------------------------------------------------------------------------------------- 1. popup

@Composable
internal fun PopupPage(
    canOverlay: Boolean,
    batteryUnrestricted: Boolean,
    onAllowOverlay: () -> Unit,
    onAllowBattery: () -> Unit,
) {
    SetupPage(
        key = "popup",
        title = R.string.setup_popup_title,
        body = R.string.setup_popup_body,
        hero = { PopupDemo(it) },
    ) { rise ->
        GlassSurface(rise(3).fillMaxWidth(), shape = RoundedCornerShape(CardRadius)) {
            Column(Modifier.padding(vertical = EssageTheme.spacing.xs)) {
                PermissionRow(
                    title = stringResource(R.string.setup_overlay_title),
                    detail = stringResource(R.string.setup_overlay_detail),
                    glyph = GlyphType.Sparkle,
                    hue = 0.3f,
                    granted = canOverlay,
                    onAllow = onAllowOverlay,
                )
                AnimatedVisibility(
                    visible = !canOverlay,
                    enter = expandVertically(EssageMotion.standard()) + fadeIn(),
                    exit = shrinkVertically(EssageMotion.standard()) + fadeOut(),
                ) {
                    OverlayGuide(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp))
                }
                PermissionRow(
                    title = stringResource(R.string.setup_battery_title),
                    detail = stringResource(R.string.setup_battery_detail),
                    glyph = GlyphType.Clock,
                    hue = 0.6f,
                    granted = batteryUnrestricted,
                    onAllow = onAllowBattery,
                    divider = true,
                )
            }
        }
    }
}

/**
 * A phone screen in miniature with the real code popup dropping onto it, again and again with
 * a fresh code. The card can be tapped (it copies nothing here) or swiped away like the real one.
 */
@Composable
private fun PopupDemo(modifier: Modifier) {
    val reduced = EssageTheme.reducedMotion
    val haptics = rememberEssageHaptics()
    val sender = stringResource(R.string.setup_popup_sample_sender)
    var round by remember { mutableIntStateOf(0) }
    var visible by remember { mutableStateOf(reduced) }
    LaunchedEffect(round, reduced) {
        if (reduced) return@LaunchedEffect
        delay(if (round == 0) 420L else 650L)
        visible = true
        delay(3_800)
        visible = false
        delay(700)
        round++
    }
    Box(modifier.height(212.dp)) {
        MiniScreen(
            Modifier
                .matchParentSize()
                .padding(horizontal = 6.dp),
        )
        AnimatedVisibility(
            visible = visible,
            // The card plays its own spring entrance; leaving, it lifts away.
            enter = EnterTransition.None,
            exit = slideOutVertically(EssageMotion.snappy()) { -it } + fadeOut(EssageMotion.snappy()),
            modifier = Modifier.padding(top = 18.dp),
        ) {
            key(round) {
                OtpCard(
                    sender = sender,
                    code = DemoCodes[round % DemoCodes.size],
                    initiallyCopied = false,
                    onCopy = { haptics.confirm() },
                    // Without animations the demo doesn't loop: a dismissed card is replaced by the next
                    // sample at once instead of leaving the screen blank.
                    onDismissed = { if (reduced) round++ else visible = false },
                )
            }
        }
    }
}

private val DemoCodes = listOf("482913", "735102", "190446", "268357")

/** A quiet sketch of some other app's screen: a top bar and a few list rows, under the popup. */
@Composable
private fun MiniScreen(modifier: Modifier) {
    val colors = EssageTheme.colors
    val ink = colors.content.copy(alpha = if (colors.isDark) 0.07f else 0.06f)
    val shape = RoundedCornerShape(28.dp)
    Column(
        modifier
            .clip(shape)
            .background(cardFill().copy(alpha = if (colors.isDark) 0.05f else 0.55f))
            .border(1.dp, colors.content.copy(alpha = 0.06f), shape)
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.size(width = 36.dp, height = 6.dp).background(ink, CircleShape))
            Spacer(Modifier.weight(1f))
            Box(Modifier.size(6.dp).background(ink, CircleShape))
            Box(Modifier.size(6.dp).background(ink, CircleShape))
        }
        Spacer(Modifier.height(36.dp))
        repeat(3) { row ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(28.dp).background(ink, CircleShape))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.size(width = (90 + row * 22).dp, height = 7.dp).background(ink, CircleShape))
                    Box(Modifier.size(width = (150 - row * 18).dp, height = 6.dp).background(ink.copy(alpha = ink.alpha * 0.7f), CircleShape))
                }
            }
        }
    }
}

/** A permission as a row: what it does, then Allow, which turns into a popping check once granted. */
@Composable
private fun PermissionRow(
    title: String,
    detail: String,
    glyph: GlyphType,
    hue: Float,
    granted: Boolean,
    onAllow: () -> Unit,
    divider: Boolean = false,
) {
    CardRow(
        title = title,
        subtitle = detail,
        leading = { IconTile(glyph, hue = hue) },
        trailing = {
            AnimatedContent(
                targetState = granted,
                transitionSpec = {
                    (scaleIn(EssageMotion.bouncy(), initialScale = 0.4f) + fadeIn())
                        .togetherWith(scaleOut(targetScale = 0.6f) + fadeOut())
                },
                contentAlignment = Alignment.Center,
                label = "granted",
            ) { done ->
                if (done) {
                    CheckBadge(contentDescription = stringResource(R.string.setup_allowed))
                } else {
                    Tag(text = stringResource(R.string.setup_allow), accent = true, onClick = onAllow, selectable = false)
                }
            }
        },
        onClick = if (granted) null else onAllow,
        divider = divider,
    )
}

/** A small brand disc with a check: something is done. */
@Composable
internal fun CheckBadge(size: Dp = 28.dp, contentDescription: String? = null) {
    val colors = EssageTheme.colors
    Box(
        Modifier
            .size(size)
            .glow(CircleShape, 10.dp, brush = colors.brand, alpha = 0.35f)
            .background(colors.brand, CircleShape)
            .then(if (contentDescription != null) Modifier.semantics { this.contentDescription = contentDescription } else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Glyph(GlyphType.Check, size = size * 0.6f, color = colors.onAccent)
    }
}

/**
 * What the next screen will look like, acted out: the Essage row lights up, a finger taps its
 * switch, the switch flips on, then a back arrow says to come back. The caption follows along.
 */
@Composable
private fun OverlayGuide(modifier: Modifier = Modifier) {
    val colors = EssageTheme.colors
    val spacing = EssageTheme.spacing
    val type = EssageTheme.typography
    val reduced = EssageTheme.reducedMotion
    // 0: find the row, 1: flip the switch, 2: come back.
    var phase by remember { mutableIntStateOf(if (reduced) 1 else 0) }
    val tap = remember { Animatable(0f) }
    LaunchedEffect(reduced) {
        if (reduced) return@LaunchedEffect
        while (true) {
            phase = 0
            tap.snapTo(0f)
            delay(1_500)
            phase = 1
            tap.animateTo(1f, tween(650, easing = LinearEasing))
            delay(1_100)
            phase = 2
            delay(1_700)
        }
    }
    val switchOn = phase >= 1 && (reduced || tap.value > 0.45f)
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.content.copy(alpha = if (colors.isDark) 0.04f else 0.035f))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (reduced) {
            // Nothing acted out: all three steps, read in order.
            GuideSteps.indices.forEach { GuideCaption(it) }
        } else {
            // Numbered caption, the number in a brand disc.
            AnimatedContent(
                targetState = phase,
                transitionSpec = {
                    (fadeIn(tween(220)) + slideInVertically { it / 2 }).togetherWith(fadeOut(tween(160)) + slideOutVertically { -it / 2 })
                },
                label = "guideCaption",
            ) { p -> GuideCaption(p) }
        }
        // The system's row, sketched.
        val lit by animateFloatAsState(if (phase == 0) 1f else 0f, EssageMotion.standard(), label = "rowLit")
        val rowShape = RoundedCornerShape(12.dp)
        Box(
            Modifier
                .fillMaxWidth()
                .clip(rowShape)
                .background(lerp(cardFill(), colors.accent.copy(alpha = 0.16f), lit))
                .border(1.dp, colors.accent.copy(alpha = 0.5f * lit), rowShape)
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LogoMark(size = 30.dp)
                Column(Modifier.weight(1f)) {
                    Text("Essage", style = type.bodyStrong, maxLines = 1)
                    Text(
                        stringResource(R.string.setup_guide_switch),
                        style = type.caption,
                        color = colors.contentMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Box(contentAlignment = Alignment.Center) {
                    MockSwitch(on = switchOn)
                    // The finger: comes down, presses, and a ring spreads from the press.
                    if (phase == 1 && !reduced) Finger(progress = { tap.value })
                }
            }
        }
        AnimatedVisibility(
            visible = phase == 2 || reduced,
            enter = fadeIn() + expandVertically(EssageMotion.standard()),
            exit = fadeOut() + shrinkVertically(EssageMotion.standard()),
        ) {
            BackHint()
        }
    }
}

/** Step [index] of the guide: its number in a brand disc, then what to do. */
@Composable
private fun GuideCaption(index: Int) {
    val colors = EssageTheme.colors
    val type = EssageTheme.typography
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(EssageTheme.spacing.s)) {
        Box(
            Modifier
                .size(20.dp)
                .background(colors.brand, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                localDigits(index + 1),
                style = type.caption.copy(fontFamily = type.fonts.semiBold, fontWeight = FontWeight.SemiBold),
                color = colors.onAccent,
            )
        }
        Text(
            stringResource(GuideSteps[index]),
            style = type.label,
            color = colors.content,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private val GuideSteps = listOf(R.string.setup_guide_1, R.string.setup_guide_2, R.string.setup_guide_3)

@Composable
private fun MockSwitch(on: Boolean) {
    val colors = EssageTheme.colors
    val t by animateFloatAsState(if (on) 1f else 0f, EssageMotion.expressive(), label = "mockSwitch")
    Box(
        Modifier
            .size(width = 40.dp, height = 24.dp)
            .clip(CircleShape)
            .background(lerp(colors.content.copy(alpha = 0.18f), colors.accent, t))
            .padding(3.dp),
    ) {
        // BiasAlignment follows the layout direction, so the thumb travels the Persian way in RTL.
        Box(
            Modifier
                .align(BiasAlignment(-1f + 2f * t, 0f))
                .size(18.dp)
                .background(lerp(colors.background, colors.onAccent, t), CircleShape),
        )
    }
}

@Composable
private fun Finger(progress: () -> Float) {
    val colors = EssageTheme.colors
    Canvas(Modifier.size(56.dp)) {
        val p = progress()
        // Down over the first third, pressed for the middle, the ring after.
        val down = (p / 0.35f).coerceIn(0f, 1f)
        val ring = ((p - 0.4f) / 0.6f).coerceIn(0f, 1f)
        val center = Offset(size.width / 2, size.height / 2 + (1f - down) * 18.dp.toPx())
        if (ring > 0f) {
            drawCircle(
                color = colors.accent.copy(alpha = 0.5f * (1f - ring)),
                radius = 10.dp.toPx() + ring * 18.dp.toPx(),
                center = center,
                style = Stroke(2.dp.toPx()),
            )
        }
        val r = 11.dp.toPx() * (1f - 0.12f * down * (1f - ring))
        drawCircle(Color.Black.copy(alpha = 0.18f * down), r + 1.5.dp.toPx(), center + Offset(0f, 2.dp.toPx()))
        drawCircle(Color.White.copy(alpha = 0.92f * down), r, center)
        drawCircle(colors.content.copy(alpha = 0.18f * down), r, center, style = Stroke(1.dp.toPx()))
    }
}

/** "Then come back": the back arrow nudging towards the reading start. */
@Composable
private fun BackHint() {
    val colors = EssageTheme.colors
    val nudge = rememberInfiniteTransition(label = "backNudge")
    val dx by nudge.animateFloat(0f, 1f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "dx")
    val towardsStart = if (androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl) 1f else -1f
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(start = 4.dp),
    ) {
        Box(
            Modifier
                .size(30.dp)
                .background(colors.content.copy(alpha = 0.08f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Glyph(
                GlyphType.Back,
                size = 18.dp,
                color = colors.content,
                modifier = Modifier.graphicsLayer {
                    // Back points to the start; Glyph mirrors itself in RTL, the nudge follows.
                    translationX = towardsStart * dx * 3.dp.toPx()
                },
            )
        }
        Text(stringResource(R.string.setup_guide_back), style = EssageTheme.typography.caption, color = colors.contentMuted)
    }
}

// ------------------------------------------------------------------------------------- 2. spam

/** How each sample fares under each profile. */
private enum class SampleKind {
    /** From a person or about your own account: never hidden. */
    Kept,

    /** An ad from a service that also sends you codes or bills: hidden only by Strict. */
    ServiceAd,

    /** An ad from a stranger: hidden by Balanced and Strict. */
    StrangerAd,
    ;

    fun hiddenBy(filter: AdsFilter): Boolean = when (this) {
        Kept -> false
        ServiceAd -> filter == AdsFilter.All
        StrangerAd -> filter != AdsFilter.Off
    }
}

private class Sample(@StringRes val from: Int, @StringRes val text: Int, val kind: SampleKind)

// Made up, in the voice of real texts.
private val Samples = listOf(
    Sample(R.string.setup_sample_friend, R.string.setup_sample_friend_text, SampleKind.Kept),
    Sample(R.string.setup_sample_promo, R.string.setup_sample_promo_text, SampleKind.StrangerAd),
    Sample(R.string.setup_sample_post, R.string.setup_sample_post_text, SampleKind.Kept),
    Sample(R.string.setup_sample_bank, R.string.setup_sample_bank_text, SampleKind.ServiceAd),
    Sample(R.string.setup_sample_prize, R.string.setup_sample_prize_text, SampleKind.StrangerAd),
)

private class Profile(val filter: AdsFilter, @StringRes val title: Int, @StringRes val detail: Int, val recommended: Boolean = false)

private val Profiles = listOf(
    Profile(AdsFilter.Off, R.string.setup_profile_off, R.string.setup_profile_off_detail),
    Profile(AdsFilter.Balanced, R.string.setup_profile_balanced, R.string.setup_profile_balanced_detail, recommended = true),
    Profile(AdsFilter.All, R.string.setup_profile_all, R.string.setup_profile_all_detail),
)

@Composable
internal fun SpamPage(ads: AdsFilter, onAdsChange: (AdsFilter) -> Unit) {
    val spacing = EssageTheme.spacing
    val haptics = rememberEssageHaptics()
    SetupPage(
        key = "spam",
        title = R.string.setup_spam_title,
        body = R.string.setup_spam_body,
        hero = { InboxPreview(ads, it) },
    ) { rise ->
        Column(rise(3), verticalArrangement = Arrangement.spacedBy(spacing.s)) {
            Profiles.forEach { profile ->
                ChoiceCard(
                    title = stringResource(profile.title),
                    detail = stringResource(profile.detail),
                    recommended = profile.recommended,
                    selected = ads == profile.filter,
                    onClick = {
                        if (ads != profile.filter) haptics.tick()
                        onAdsChange(profile.filter)
                    },
                )
            }
        }
    }
}

/**
 * A little inbox that obeys the chosen profile: ads fold away (sliding off as they go), the rest
 * close ranks, and a counter at the foot keeps score.
 */
@Composable
private fun InboxPreview(ads: AdsFilter, modifier: Modifier) {
    val colors = EssageTheme.colors
    val spacing = EssageTheme.spacing
    val hidden = Samples.count { it.kind.hiddenBy(ads) }
    GlassSurface(modifier, shape = RoundedCornerShape(CardRadius)) {
        // A hidden row slides off toward the end edge: the left in right-to-left.
        val endward = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1
        Column(Modifier.padding(vertical = spacing.s)) {
            Samples.forEachIndexed { index, sample ->
                AnimatedVisibility(
                    visible = !sample.kind.hiddenBy(ads),
                    enter = expandVertically(EssageMotion.standard()) + fadeIn(tween(260, delayMillis = 80)),
                    exit = shrinkVertically(EssageMotion.standard()) +
                        slideOutHorizontally(EssageMotion.standard()) { endward * it / 3 } + fadeOut(tween(160)),
                ) {
                    SampleRow(sample, divider = index > 0)
                }
            }
            Row(
                Modifier
                    .padding(horizontal = spacing.cardPadding, vertical = spacing.s),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.s),
            ) {
                Glyph(GlyphType.Archive, size = 16.dp, color = colors.contentMuted)
                AnimatedContent(
                    targetState = hidden,
                    transitionSpec = {
                        val up = targetState > initialState
                        (slideInVertically { if (up) it else -it } + fadeIn())
                            .togetherWith(slideOutVertically { if (up) -it else it } + fadeOut())
                    },
                    label = "hiddenCount",
                ) { count ->
                    Text(
                        if (count == 0) {
                            stringResource(R.string.setup_nothing_hidden)
                        } else {
                            pluralStringResource(R.plurals.setup_ads_hidden, count, count)
                        },
                        style = EssageTheme.typography.caption,
                        color = if (count == 0) colors.contentMuted else colors.accentText,
                    )
                }
            }
        }
    }
}

@Composable
private fun SampleRow(sample: Sample, divider: Boolean) {
    val colors = EssageTheme.colors
    val type = EssageTheme.typography
    val name = stringResource(sample.from)
    Column {
        if (divider) {
            Box(
                Modifier
                    .padding(start = 64.dp)
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(colors.lineSubtle),
            )
        }
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Monogram(name, size = 36.dp)
            Column(Modifier.weight(1f)) {
                Text(name, style = type.bodyStrong, maxLines = 1)
                Text(
                    stringResource(sample.text),
                    style = type.caption,
                    color = colors.contentMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** An answer to pick: a radio, its name and what it does; the chosen one wears the turning brand ring. */
@Composable
private fun ChoiceCard(title: String, detail: String, selected: Boolean, onClick: () -> Unit, recommended: Boolean = false) {
    val colors = EssageTheme.colors
    val spacing = EssageTheme.spacing
    val type = EssageTheme.typography
    val shape = RoundedCornerShape(20.dp)
    val on by animateFloatAsState(if (selected) 1f else 0f, EssageMotion.standard(), label = "profileOn")
    val angle = rememberSweepAngle(active = selected, periodMillis = 5_000)
    Row(
        Modifier
            .fillMaxWidth()
            .glow(shape, 22.dp, brush = colors.brand, offsetY = 6.dp, alpha = { 0.18f * on })
            .clip(shape)
            .background(lerp(cardFill(), colors.accent.copy(alpha = if (colors.isDark) 0.14f else 0.08f).compositeOn(cardFill()), on))
            .border(1.dp, colors.content.copy(alpha = 0.08f * (1f - on)), shape)
            .sweepBorder(1.5.dp, shape, colors.glowColors, angle = { angle.value }, alpha = { on })
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = spacing.cardPadding, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.m),
    ) {
        Radio(on)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.s)) {
                Text(title, style = type.bodyStrong)
                if (recommended) Tag(text = stringResource(R.string.setup_recommended), accent = true)
            }
            // The chosen card is lighter in the dark: its small print needs more ink.
            Text(detail, style = type.caption, color = lerp(colors.contentMuted, colors.content, 0.5f * on))
        }
    }
}

private fun Color.compositeOn(base: Color): Color {
    val a = alpha
    return Color(
        red = red * a + base.red * (1f - a),
        green = green * a + base.green * (1f - a),
        blue = blue * a + base.blue * (1f - a),
        alpha = 1f - (1f - a) * (1f - base.alpha),
    )
}

@Composable
private fun Radio(on: Float) {
    val colors = EssageTheme.colors
    Box(
        Modifier
            .size(22.dp)
            .border(2.dp, lerp(colors.content.copy(alpha = 0.3f), colors.accent, on), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(12.dp)
                .graphicsLayer {
                    scaleX = on
                    scaleY = on
                    alpha = on
                }
                .background(colors.brand, CircleShape),
        )
    }
}

// ------------------------------------------------------------------------------------- 3. financials

@Composable
internal fun FinancialsPage(on: Boolean, onChange: (Boolean) -> Unit) {
    val spacing = EssageTheme.spacing
    val haptics = rememberEssageHaptics()
    fun choose(next: Boolean) {
        if (next != on) haptics.tick()
        onChange(next)
    }
    SetupPage(
        key = "financials",
        title = R.string.setup_money_title,
        body = R.string.setup_money_body,
        hero = { PaymentDemo(on, it) },
    ) { rise ->
        Column(rise(3), verticalArrangement = Arrangement.spacedBy(spacing.s)) {
            ChoiceCard(stringResource(R.string.set_money), stringResource(R.string.setup_money_on_detail), selected = on, onClick = { choose(true) })
            ChoiceCard(stringResource(R.string.setup_not_now), stringResource(R.string.setup_money_off_detail), selected = !on, onClick = { choose(false) })
        }
    }
}

/**
 * The real card of a made-up payment, dropping onto a phone screen in miniature again and again. With
 * Financials [on] it asks what the payment was for, and has its label a moment later; without, it
 * only says what was paid.
 */
@Composable
private fun PaymentDemo(on: Boolean, modifier: Modifier) {
    val context = LocalContext.current
    val reduced = EssageTheme.reducedMotion
    val asking = remember(context) {
        val sample = BankCards.sample(context, asks = true) as MoneyCard.Movement
        // What a bookshop's payment is likely for, on one line.
        sample.copy(ask = sample.ask?.let { ask -> ask.copy(suggested = listOf("shopping", "fun").mapNotNull { id -> ask.all.firstOrNull { it.id == id } }) })
    }
    val plain = remember(asking) { asking.copy(ask = null) }
    val labelled = remember(asking) { asking.copy(ask = asking.ask?.let { it.copy(chosen = it.suggested.firstOrNull()) }) }
    var round by remember { mutableIntStateOf(0) }
    var visible by remember { mutableStateOf(reduced) }
    var filed by remember { mutableStateOf(false) }
    LaunchedEffect(round, on, reduced) {
        filed = false
        if (reduced) return@LaunchedEffect
        // A new answer changes the card that is up; a new round brings the next one.
        if (!visible) delay(if (round == 0) 420L else 650L)
        visible = true
        delay(2_600)
        filed = true
        delay(2_800)
        visible = false
        delay(700)
        round++
    }
    // Room for the whole card, in Persian too; larger text makes more.
    Box(modifier.heightIn(min = 312.dp)) {
        MiniScreen(
            Modifier
                .matchParentSize()
                .padding(horizontal = 6.dp),
        )
        AnimatedVisibility(
            visible = visible,
            enter = EnterTransition.None,
            exit = slideOutVertically(EssageMotion.snappy()) { -it } + fadeOut(EssageMotion.snappy()),
            modifier = Modifier.padding(top = 12.dp),
        ) {
            key(round) {
                PopupCard(
                    content = PopupContent.Money(if (!on) plain else if (filed) labelled else asking),
                    onDismissed = { if (reduced) round++ else visible = false },
                )
            }
        }
    }
}

// ------------------------------------------------------------------------------------- 4. default

@Composable
internal fun DefaultPage(isDefault: Boolean) {
    SetupPage(
        key = "default",
        title = if (isDefault) R.string.setup_ready_title else R.string.set_onb_title,
        body = if (isDefault) R.string.setup_ready_body else R.string.set_onb_body,
        hero = { DefaultHero(isDefault, it) },
    ) { rise ->
        GlassSurface(rise(3).fillMaxWidth(), shape = RoundedCornerShape(CardRadius)) {
            Column(Modifier.padding(vertical = EssageTheme.spacing.xs)) {
                Benefits.forEachIndexed { index, benefit ->
                    CardRow(
                        title = stringResource(benefit.title),
                        subtitle = stringResource(benefit.detail),
                        leading = { IconTile(benefit.glyph, hue = index * 0.35f) },
                        trailing = {
                            // Once Essage holds the role, each benefit ticks on in turn.
                            AnimatedVisibility(
                                visible = isDefault,
                                enter = scaleIn(
                                    androidx.compose.animation.core.spring(dampingRatio = 0.5f, stiffness = 500f),
                                    initialScale = 0.3f,
                                ) + fadeIn(tween(150, delayMillis = 250 + index * 140)),
                                exit = fadeOut(),
                            ) {
                                CheckBadge(size = 24.dp)
                            }
                        },
                        divider = index > 0,
                    )
                }
            }
        }
    }
}

private class Benefit(@StringRes val title: Int, @StringRes val detail: Int, val glyph: GlyphType)

private val Benefits = listOf(
    Benefit(R.string.set_onb_sms, R.string.set_onb_sms_detail, GlyphType.Send),
    Benefit(R.string.set_onb_codes, R.string.set_onb_codes_detail, GlyphType.Sparkle),
    Benefit(R.string.set_onb_private, R.string.set_onb_private_detail, GlyphType.Block),
)

/**
 * The mark in the middle of slow ripples, three feature tiles orbiting it. When Essage becomes
 * the default the ripples stop, the mark pops into a check, and confetti bursts out of it.
 */
@Composable
private fun DefaultHero(isDefault: Boolean, modifier: Modifier) {
    val colors = EssageTheme.colors
    val reduced = EssageTheme.reducedMotion
    // Without animations nothing loops: no ripples, and the tiles hold still around the mark.
    // Both are read only in the draw and layout phases, so the loop never recomposes the hero.
    val ripple: State<Float>
    val orbit: State<Float>
    if (reduced) {
        ripple = remember { mutableFloatStateOf(0f) }
        orbit = remember { mutableFloatStateOf(30f) }
    } else {
        val loop = rememberInfiniteTransition(label = "hero")
        ripple = loop.animateFloat(0f, 1f, infiniteRepeatable(tween(2_800, easing = LinearEasing)), label = "ripple")
        orbit = loop.animateFloat(0f, 360f, infiniteRepeatable(tween(26_000, easing = LinearEasing)), label = "orbit")
    }
    val ready by animateFloatAsState(if (isDefault) 1f else 0f, EssageMotion.bouncy(), label = "ready")
    val burst = remember { Animatable(if (isDefault) 1f else 0f) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var seenDefault by remember { mutableStateOf(isDefault) }
    LaunchedEffect(isDefault) {
        if (isDefault && !seenDefault && !reduced) {
            seenDefault = true
            scope.launch {
                burst.snapTo(0f)
                burst.animateTo(1f, tween(1_500, easing = EssageMotion.EaseOutQuint))
            }
        }
        if (isDefault) seenDefault = true
    }
    val density = LocalDensity.current
    Box(modifier.height(232.dp), contentAlignment = Alignment.Center) {
        val confetti = remember { Confetti.make(Random(7)) }
        // Ripples: three rings expanding out of the mark, a third of a loop apart.
        Canvas(Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2, size.height / 2)
            if (!reduced) {
                val fade = 1f - ready.coerceIn(0f, 1f)
                repeat(3) { i ->
                    val t = (ripple.value + i / 3f) % 1f
                    val r = with(density) { (52.dp + 64.dp * t).toPx() }
                    drawCircle(
                        brush = colors.brand,
                        radius = r,
                        center = center,
                        alpha = (1f - t) * 0.45f * fade,
                        style = Stroke(with(density) { 1.5.dp.toPx() }),
                    )
                }
            }
            // Confetti: bits of the brand flung out of the mark, falling and fading.
            val b = burst.value
            if (b > 0f && b < 1f) {
                confetti.forEach { bit ->
                    val dist = with(density) { bit.speed.dp.toPx() } * b
                    val fall = with(density) { 60.dp.toPx() } * b * b
                    val x = center.x + cos(bit.angle) * dist
                    val y = center.y + sin(bit.angle) * dist + fall
                    val s = with(density) { bit.size.dp.toPx() }
                    drawCircle(
                        color = colors.glowColors[bit.color % colors.glowColors.size],
                        radius = s * (1f - b * 0.5f),
                        center = Offset(x, y),
                        alpha = (1f - b).coerceIn(0f, 1f),
                    )
                }
            }
        }
        // The orbit: three feature tiles circling the mark, upright as they go.
        val radius = 96.dp
        OrbitGlyphs.forEachIndexed { i, glyph ->
            fun angle() = Math.toRadians((orbit.value + i * 120f).toDouble())
            IconTile(
                glyph,
                hue = i * 0.3f,
                size = 34.dp,
                modifier = Modifier
                    .offset {
                        val a = angle()
                        IntOffset((cos(a) * radius.toPx()).roundToInt(), (sin(a) * radius.toPx() * 0.42f).roundToInt())
                    }
                    .graphicsLayer {
                        // Nearer (lower) tiles are bigger and clearer: a tilted ring.
                        val depth = ((sin(angle()) + 1) / 2).toFloat()
                        val s = 0.78f + 0.3f * depth
                        scaleX = s
                        scaleY = s
                        alpha = (0.55f + 0.45f * depth) * (1f - 0.6f * ready.coerceIn(0f, 1f))
                    },
            )
        }
        // The mark, which turns into a check.
        Box(
            Modifier.graphicsLayer {
                val pop = 1f + 0.08f * sin(ready.coerceIn(0f, 1.2f) * PI.toFloat())
                scaleX = pop
                scaleY = pop
            },
            contentAlignment = Alignment.Center,
        ) {
            LogoMark(size = 96.dp)
            Box(
                Modifier
                    .size(96.dp)
                    .graphicsLayer {
                        alpha = ready.coerceIn(0f, 1f)
                        val s = 0.6f + 0.4f * ready
                        scaleX = s
                        scaleY = s
                    }
                    .background(colors.brand, RoundedCornerShape(28.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Glyph(GlyphType.Check, size = 52.dp, color = colors.onAccent)
            }
        }
    }
}

private val OrbitGlyphs = listOf(GlyphType.Send, GlyphType.Sparkle, GlyphType.Block)

private class Confetti(val angle: Float, val speed: Float, val size: Float, val color: Int) {
    companion object {
        fun make(random: Random): List<Confetti> = List(42) {
            Confetti(
                angle = (random.nextFloat() * 2f * PI).toFloat(),
                speed = 70f + random.nextFloat() * 90f,
                size = 2.5f + random.nextFloat() * 3.5f,
                color = random.nextInt(3),
            )
        }
    }
}
