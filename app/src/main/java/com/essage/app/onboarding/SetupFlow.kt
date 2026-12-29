package com.essage.app.onboarding

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.essage.app.R
import com.essage.app.essageApp
import com.essage.app.otp.OtpOverlay
import com.essage.core.designsystem.component.AuroraBackground
import com.essage.core.designsystem.component.EssageButton
import com.essage.core.designsystem.component.EssageButtonStyle
import com.essage.core.designsystem.component.Glyph
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.rememberEssageHaptics
import com.essage.core.intelligence.AdsFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The setup tour's pages, in order. */
enum class SetupStep { Popup, Spam, Financials, Default }

/** Where the tour runs: in front of the app on first launch, or opened again from Settings. */
enum class SetupMode {
    /** First launch: Skip still ends on the default app step when Essage lacks the role. */
    FirstRun,

    /** Essage lost the SMS role after setup: only the default app step. */
    DefaultOnly,

    /** Opened from the card in Settings: closable, starts at the first step left to do. */
    Resume,
}

/** What the system reports; re-read each time the user comes back from its settings screens. */
data class SetupSystem(
    val canOverlay: Boolean = false,
    val batteryUnrestricted: Boolean = false,
    val isDefault: Boolean = false,
)

/** The steps the user hasn't done yet, for the card in Settings. Financials is on without being asked about. */
fun pendingSetupSteps(popupOn: Boolean, canOverlay: Boolean, spamChosen: Boolean): List<SetupStep> = listOfNotNull(
    SetupStep.Popup.takeUnless { popupOn && canOverlay },
    SetupStep.Spam.takeUnless { spamChosen },
)

/**
 * The setup tour: the code popup (with a guide to Android's "Display over other apps" screen),
 * the ad filter profile, Financials, then the default SMS app. [onDone] runs when the user finishes or
 * closes it; [onDefaultChanged] reports the SMS role whenever it is read again.
 */
@Composable
fun SetupFlow(
    mode: SetupMode,
    onDone: () -> Unit,
    onDefaultChanged: (Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    val app = context.essageApp
    val store = app.settings
    val settings by store.settings.collectAsStateWithLifecycle()
    val role = app.telephony.role
    val scope = rememberCoroutineScope()

    var system by remember { mutableStateOf(readSetupSystem(context, role.isDefault())) }
    var roleAsked by rememberSaveable { mutableStateOf(false) }

    fun reread() {
        scope.launch {
            val next = withContext(Dispatchers.IO) { readSetupSystem(context, role.isDefault()) }
            if (next.isDefault != system.isDefault) onDefaultChanged(next.isDefault)
            system = next
        }
    }

    LifecycleResumeEffect(Unit) {
        reread()
        // Android can report the overlay permission a moment late after the user flips it.
        val late = scope.launch {
            delay(700)
            reread()
        }
        onPauseOrDispose { late.cancel() }
    }

    val roleLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        roleAsked = true
        reread()
    }

    val steps = if (mode == SetupMode.DefaultOnly) listOf(SetupStep.Default) else SetupStep.entries
    val first = when (mode) {
        SetupMode.Resume -> pendingSetupSteps(settings.otpOverlay, system.canOverlay, settings.setupSpamChosen)
            .firstOrNull() ?: SetupStep.Default
        else -> steps.first()
    }
    var step by rememberSaveable { mutableStateOf(first) }
    // The profile picked on the page; saved with Next so a skipped page changes nothing.
    var ads by rememberSaveable {
        mutableStateOf(if (settings.setupSpamChosen) settings.spamAds else AdsFilter.Balanced)
    }

    // The same for Financials.
    var money by rememberSaveable { mutableStateOf(settings.money) }

    fun finish() {
        store.update { it.copy(setupSeen = true) }
        onDone()
    }

    fun next() {
        val index = steps.indexOf(step)
        if (index < steps.lastIndex) step = steps[index + 1] else finish()
    }

    fun skip() {
        store.update { it.copy(setupSeen = true) }
        // Nothing works without the role, so skipping lands on that page; with it, skipping ends the tour.
        if (system.isDefault || mode == SetupMode.Resume) onDone() else step = SetupStep.Default
    }

    BackHandler(enabled = steps.indexOf(step) > 0 || mode == SetupMode.Resume) {
        val index = steps.indexOf(step)
        if (index > 0) step = steps[index - 1] else onDone()
    }

    // Back from "Display over other apps" with it allowed: show the real popup, once.
    var overlayAsked by rememberSaveable { mutableStateOf(false) }
    val sampleSender = stringResource(R.string.setup_popup_sample_sender)
    LaunchedEffect(system.canOverlay, step) {
        if (system.canOverlay && step == SetupStep.Popup && overlayAsked) {
            overlayAsked = false
            delay(450)
            OtpOverlay.show(context, sampleSender, "482913")
        }
    }

    SetupFlowContent(
        step = step,
        steps = steps,
        mode = mode,
        system = system,
        ads = ads,
        money = money,
        askedBefore = roleAsked,
        actions = SetupActions(
            onAllowOverlay = {
                store.update { it.copy(otpOverlay = true) }
                overlayAsked = true
                openOverlaySettings(context)
            },
            onAllowBattery = { openBatterySettings(context) },
            onTryPopup = { OtpOverlay.show(context, sampleSender, "482913") },
            onAdsChange = { ads = it },
            onMoneyChange = { money = it },
            onNext = {
                if (step == SetupStep.Spam) store.update { it.copy(spamAds = ads, setupSpamChosen = true) }
                if (step == SetupStep.Financials) store.update { it.copy(money = money) }
                next()
            },
            onSkip = ::skip,
            onMakeDefault = {
                // Some builds have no screen for the request; the page then offers the system settings.
                if (role.canRequest()) {
                    try {
                        roleLauncher.launch(role.requestIntent())
                    } catch (e: ActivityNotFoundException) {
                        Log.w("Setup", "No screen for the default SMS app request", e)
                        roleAsked = true
                    }
                } else {
                    roleAsked = true
                }
            },
            onOpenDefaultApps = {
                try {
                    context.startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
                } catch (e: ActivityNotFoundException) {
                    context.startActivity(Intent(Settings.ACTION_SETTINGS))
                }
            },
            onFinish = ::finish,
        ),
    )
}

/** Everything the pages can ask for. */
class SetupActions(
    val onAllowOverlay: () -> Unit = {},
    val onAllowBattery: () -> Unit = {},
    val onTryPopup: () -> Unit = {},
    val onAdsChange: (AdsFilter) -> Unit = {},
    val onMoneyChange: (Boolean) -> Unit = {},
    val onNext: () -> Unit = {},
    val onSkip: () -> Unit = {},
    val onMakeDefault: () -> Unit = {},
    val onOpenDefaultApps: () -> Unit = {},
    val onFinish: () -> Unit = {},
)

/** The tour drawn from its state: progress and Skip on top, the page, its buttons at the bottom. */
@Composable
internal fun SetupFlowContent(
    step: SetupStep,
    steps: List<SetupStep>,
    mode: SetupMode,
    system: SetupSystem,
    ads: AdsFilter,
    money: Boolean,
    askedBefore: Boolean,
    actions: SetupActions,
) {
    val colors = EssageTheme.colors
    val spacing = EssageTheme.spacing
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val reduced = EssageTheme.reducedMotion

    Box(
        Modifier
            .fillMaxSize()
            .background(colors.background),
    ) {
        AuroraBackground(Modifier.fillMaxSize(), intensity = 1.15f, drift = true)
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            TopBar(
                step = step,
                steps = steps,
                // The last page can't be skipped while it is still needed.
                skipLabel = when {
                    mode == SetupMode.Resume -> stringResource(R.string.setup_close)
                    step == SetupStep.Default -> null
                    else -> stringResource(R.string.setup_skip)
                },
                onSkip = actions.onSkip,
            )
            AnimatedContent(
                targetState = step,
                transitionSpec = {
                    val forward = targetState.ordinal > initialState.ordinal
                    // Pages travel with the reading direction: from the right in English, the left in Persian.
                    val sign = (if (forward) 1 else -1) * (if (rtl) -1 else 1)
                    if (reduced) {
                        ContentTransform(fadeIn(EssageMotion.crossfade()), fadeOut(EssageMotion.crossfade()))
                    } else {
                        // The old page clears out quickly; the new one follows a beat later, so they never blur together.
                        (slideInHorizontally(EssageMotion.transition()) { sign * it / 3 } + fadeIn(tween(240, delayMillis = 110)))
                            .togetherWith(slideOutHorizontally(EssageMotion.transition()) { -sign * it / 3 } + fadeOut(tween(130)))
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                label = "setupPage",
            ) { page ->
                when (page) {
                    SetupStep.Popup -> PopupPage(
                        canOverlay = system.canOverlay,
                        batteryUnrestricted = system.batteryUnrestricted,
                        onAllowOverlay = actions.onAllowOverlay,
                        onAllowBattery = actions.onAllowBattery,
                    )
                    SetupStep.Spam -> SpamPage(ads = ads, onAdsChange = actions.onAdsChange)
                    SetupStep.Financials -> FinancialsPage(on = money, onChange = actions.onMoneyChange)
                    SetupStep.Default -> DefaultPage(isDefault = system.isDefault)
                }
            }
            BottomBar(
                step = step,
                mode = mode,
                system = system,
                askedBefore = askedBefore,
                actions = actions,
                modifier = Modifier.padding(horizontal = spacing.gutter, vertical = spacing.l),
            )
        }
    }
}

@Composable
private fun TopBar(step: SetupStep, steps: List<SetupStep>, skipLabel: String?, onSkip: () -> Unit) {
    val colors = EssageTheme.colors
    val spacing = EssageTheme.spacing
    val type = EssageTheme.typography
    Row(
        Modifier
            .fillMaxWidth()
            .height(56.dp)
            .padding(start = spacing.textInset, end = spacing.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (steps.size > 1) {
            val position = steps.indexOf(step)
            val label = stringResource(R.string.setup_step_of, position + 1, steps.size)
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.semantics { contentDescription = label },
            ) {
                steps.forEachIndexed { index, _ -> ProgressPip(state = index.compareTo(position)) }
            }
        }
        Spacer(Modifier.weight(1f))
        if (skipLabel != null) {
            Text(
                skipLabel,
                style = type.label,
                color = colors.contentMuted,
                modifier = Modifier
                    .clip(EssageTheme.shapes.pill)
                    .clickable(role = Role.Button, onClick = onSkip)
                    .padding(horizontal = spacing.m, vertical = spacing.s),
            )
        }
    }
}

/** One step of the progress: a lit dot behind, a long brand capsule now, a faint dot ahead. */
@Composable
private fun ProgressPip(state: Int) {
    val colors = EssageTheme.colors
    val width by animateDpAsState(if (state == 0) 28.dp else 8.dp, EssageMotion.expressive(), label = "pipWidth")
    val lit by animateFloatAsState(if (state <= 0) 1f else 0f, EssageMotion.standard(), label = "pipLit")
    Box(
        Modifier
            .width(width)
            .height(8.dp)
            .clip(EssageTheme.shapes.pill)
            .background(colors.content.copy(alpha = 0.14f)),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = lit }
                .background(colors.brand),
        )
    }
}

@Composable
private fun BottomBar(
    step: SetupStep,
    mode: SetupMode,
    system: SetupSystem,
    askedBefore: Boolean,
    actions: SetupActions,
    modifier: Modifier = Modifier,
) {
    val spacing = EssageTheme.spacing
    val colors = EssageTheme.colors
    val haptics = rememberEssageHaptics()
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(spacing.s)) {
        when (step) {
            SetupStep.Popup -> {
                if (system.canOverlay) {
                    EssageButton(
                        text = stringResource(R.string.setup_next),
                        onClick = actions.onNext,
                        style = EssageButtonStyle.Accent,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    QuietLink(stringResource(R.string.setup_popup_try), actions.onTryPopup)
                } else {
                    EssageButton(
                        text = stringResource(R.string.setup_popup_allow),
                        onClick = actions.onAllowOverlay,
                        style = EssageButtonStyle.Accent,
                        modifier = Modifier.fillMaxWidth(),
                        leading = { Glyph(GlyphType.Sparkle, size = 18.dp, color = colors.onAccent) },
                    )
                    QuietLink(stringResource(R.string.setup_not_now), actions.onNext)
                }
            }
            SetupStep.Spam, SetupStep.Financials -> {
                EssageButton(
                    text = stringResource(R.string.setup_next),
                    onClick = actions.onNext,
                    style = EssageButtonStyle.Accent,
                    modifier = Modifier.fillMaxWidth(),
                )
                LinkSpace()
            }
            SetupStep.Default -> {
                if (system.isDefault) {
                    EssageButton(
                        text = stringResource(if (mode == SetupMode.Resume) R.string.setup_done else R.string.setup_start),
                        onClick = {
                            haptics.confirm()
                            actions.onFinish()
                        },
                        style = EssageButtonStyle.Accent,
                        modifier = Modifier.fillMaxWidth(),
                        pressHaptic = false,
                    )
                    LinkSpace()
                } else {
                    EssageButton(
                        text = stringResource(R.string.set_make_default),
                        onClick = actions.onMakeDefault,
                        style = EssageButtonStyle.Accent,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (askedBefore) QuietLink(stringResource(R.string.set_onb_not_offered), actions.onOpenDefaultApps, accent = true) else LinkSpace()
                }
            }
        }
    }
}

/** Where a page without a link keeps one's room, so the button stays put from page to page. */
@Composable
private fun LinkSpace() = Spacer(Modifier.height(LinkHeight))

private val LinkHeight = 36.dp

@Composable
private fun QuietLink(text: String, onClick: () -> Unit, accent: Boolean = false) {
    val colors = EssageTheme.colors
    val spacing = EssageTheme.spacing
    Box(Modifier.fillMaxWidth().height(LinkHeight), contentAlignment = Alignment.Center) {
        Text(
            text,
            style = EssageTheme.typography.label,
            color = if (accent) colors.accentText else colors.contentMuted,
            modifier = Modifier
                .clip(EssageTheme.shapes.pill)
                .clickable(role = Role.Button, onClick = onClick)
                .padding(horizontal = spacing.l, vertical = spacing.s),
        )
    }
}

private fun readSetupSystem(context: Context, isDefault: Boolean) = SetupSystem(
    canOverlay = Settings.canDrawOverlays(context),
    batteryUnrestricted = context.getSystemService(PowerManager::class.java)
        ?.isIgnoringBatteryOptimizations(context.packageName) != false,
    isDefault = isDefault,
)

internal fun openOverlaySettings(context: Context) {
    val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, "package:${context.packageName}".toUri())
    try {
        context.startActivity(intent)
    } catch (e: ActivityNotFoundException) {
        context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION))
    }
}

@android.annotation.SuppressLint("BatteryLife") // An SMS app's codes are time-critical; this is an allowed use.
internal fun openBatterySettings(context: Context) {
    val ask = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, "package:${context.packageName}".toUri())
    try {
        context.startActivity(ask)
    } catch (e: ActivityNotFoundException) {
        try {
            context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        } catch (e: ActivityNotFoundException) {
            Log.w("Setup", "No battery settings screen", e)
        }
    }
}
