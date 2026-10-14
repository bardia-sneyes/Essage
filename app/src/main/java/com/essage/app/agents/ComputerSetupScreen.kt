package com.essage.app.agents

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.essage.app.R
import com.essage.app.essageApp
import com.essage.app.ui.GroupCard
import com.essage.app.ui.CardRow
import com.essage.app.ui.Chevron
import com.essage.app.ui.IconTile
import com.essage.app.ui.LargeTitleScaffold
import com.essage.app.util.copyPlain
import com.essage.core.agents.AgentKind
import com.essage.core.agents.server.Offer
import com.essage.core.agents.server.SetupOutcome
import com.essage.core.agents.server.SetupStep
import com.essage.core.designsystem.component.EssageButton
import com.essage.core.designsystem.component.EssageButtonStyle
import com.essage.core.designsystem.component.EssageSwitch
import com.essage.core.designsystem.component.EssageTextField
import com.essage.core.designsystem.component.Glyph
import com.essage.core.designsystem.component.GlyphButton
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.gradientBorder
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.rememberEssageHaptics

/**
 * Settings > Agents > Set up a computer. [computerId] scans a computer set up before again.
 */
@Composable
fun ComputerSetupScreen(
    computerId: Long?,
    onBack: () -> Unit,
    onOpenAgent: (Long) -> Unit,
    onAddByAddress: () -> Unit,
) {
    val app = LocalContext.current.essageApp
    val context = LocalContext.current
    val viewModel: ComputerSetupViewModel = viewModel(key = "computer-setup-$computerId") {
        ComputerSetupViewModel(
            computerId = computerId,
            store = app.agentStore,
            hub = app.agents,
            bridge = { app.assets.open("agents/essage-channel.mjs").use { it.readBytes() } },
            allowLocal = app.agentsAllowLocal,
        )
    }
    val haptics = rememberEssageHaptics()
    var fieldError by remember { mutableStateOf<String?>(null) }
    val addressError = stringResource(R.string.setup_error_address)
    val userError = stringResource(R.string.setup_error_user)
    LaunchedEffect(viewModel.stage) {
        if (viewModel.stage == SetupStage.Done && viewModel.items.any { it.ready }) haptics.confirm()
    }
    ComputerSetupContent(
        stage = viewModel.stage,
        host = viewModel.host,
        user = viewModel.user,
        password = viewModel.password,
        error = fieldError ?: viewModel.error,
        computerName = viewModel.computerName.ifBlank { viewModel.host },
        offers = viewModel.offers,
        existing = viewModel.existing,
        selected = viewModel.selected,
        folder = viewModel.folder,
        items = viewModel.items,
        isMac = viewModel.isMac,
        onBack = onBack,
        onHost = {
            fieldError = null
            viewModel.editHost(it)
        },
        onUser = {
            fieldError = null
            viewModel.editUser(it)
        },
        onPassword = viewModel::editPassword,
        onConnect = {
            haptics.press()
            viewModel.connect { problem -> fieldError = if (problem == "user") userError else addressError }
        },
        onOpenLink = { url -> runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } },
        onCopy = { text ->
            copyPlain(context, text, "command")
            haptics.confirm()
        },
        onToggle = viewModel::toggle,
        onFolder = viewModel::editFolder,
        onScanAgain = viewModel::scan,
        onSetUp = {
            haptics.press()
            viewModel.setUpSelected()
        },
        onConfirm = viewModel::confirm,
        onRetry = viewModel::retry,
        onOpenAgent = onOpenAgent,
        onAddByAddress = onAddByAddress,
        onDone = onBack,
    )
}

@Composable
fun ComputerSetupContent(
    stage: SetupStage,
    host: String,
    user: String,
    password: String,
    error: String?,
    computerName: String,
    offers: List<Offer>,
    existing: Set<String>,
    selected: Set<String>,
    folder: String,
    items: List<SetupItem>,
    isMac: Boolean = false,
    onBack: () -> Unit = {},
    onHost: (String) -> Unit = {},
    onUser: (String) -> Unit = {},
    onPassword: (String) -> Unit = {},
    onConnect: () -> Unit = {},
    onOpenLink: (String) -> Unit = {},
    onCopy: (String) -> Unit = {},
    onToggle: (String) -> Unit = {},
    onFolder: (String) -> Unit = {},
    onScanAgain: () -> Unit = {},
    onSetUp: () -> Unit = {},
    onConfirm: (Boolean) -> Unit = {},
    onRetry: (String) -> Unit = {},
    onOpenAgent: (Long) -> Unit = {},
    onAddByAddress: () -> Unit = {},
    onDone: () -> Unit = {},
) {
    val spacing = EssageTheme.spacing
    val title = when (stage) {
        SetupStage.Address, is SetupStage.SigningIn, SetupStage.Password -> stringResource(R.string.setup_title)
        SetupStage.Scanning, SetupStage.Choose -> computerName
        SetupStage.Working -> stringResource(R.string.setup_progress_title)
        SetupStage.Done -> stringResource(R.string.setup_done_title, computerName)
    }
    LargeTitleScaffold(title = title, onBack = onBack, imeAware = true) { stagger ->
        when (stage) {
            SetupStage.Address -> {
                item(key = "intro") {
                    Section(stagger, "intro", 1) { Hero(GlyphType.Computer, stringResource(R.string.setup_intro)) }
                }
                item(key = "fields") {
                    Section(stagger, "fields", 2) {
                        Column(verticalArrangement = Arrangement.spacedBy(spacing.s)) {
                            FieldLabel(stringResource(R.string.setup_field_computer))
                            EssageTextField(
                                value = host,
                                onValueChange = onHost,
                                placeholder = stringResource(R.string.setup_computer_hint),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next, autoCorrectEnabled = false),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            FieldLabel(stringResource(R.string.setup_field_user))
                            EssageTextField(
                                value = user,
                                onValueChange = onUser,
                                placeholder = stringResource(R.string.setup_user_hint),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Go, autoCorrectEnabled = false),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            ErrorLine(error)
                            EssageButton(
                                text = stringResource(R.string.setup_connect),
                                style = EssageButtonStyle.Accent,
                                enabled = host.isNotBlank() && user.isNotBlank(),
                                onClick = onConnect,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = spacing.m),
                            )
                        }
                    }
                }
                item(key = "tip") {
                    Section(stagger, "tip", 3, stringResource(R.string.setup_tip_title)) {
                        GroupCard {
                            Column(Modifier.padding(spacing.cardPadding), verticalArrangement = Arrangement.spacedBy(spacing.m)) {
                                Text(stringResource(R.string.setup_tip), style = EssageTheme.typography.body)
                                CommandLine("sudo tailscale set --ssh", onCopy)
                            }
                        }
                    }
                }
                item(key = "address") {
                    Section(stagger, "address", 4) {
                        GroupCard(Modifier.padding(top = spacing.sectionGap)) {
                            CardRow(
                                title = stringResource(R.string.setup_by_address),
                                subtitle = stringResource(R.string.setup_by_address_subtitle),
                                leading = { IconTile(GlyphType.Link, hue = 0.4f) },
                                trailing = { Chevron() },
                                onClick = onAddByAddress,
                            )
                        }
                    }
                }
            }
            is SetupStage.SigningIn -> {
                item(key = "signing-in") {
                    Section(stagger, "signing-in", 1) {
                        if (stage.checkUrl == null) {
                            Waiting(stringResource(R.string.setup_signing_in, host), stringResource(R.string.setup_signing_in_detail))
                        } else {
                            Panel {
                                PanelTitle(GlyphType.Key, stringResource(R.string.setup_check_title))
                                Text(stringResource(R.string.setup_check_detail, host), style = EssageTheme.typography.body)
                                EssageButton(
                                    text = stringResource(R.string.setup_open_link),
                                    style = EssageButtonStyle.Accent,
                                    onClick = { onOpenLink(stage.checkUrl) },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }
            }
            SetupStage.Password -> {
                item(key = "password") {
                    Section(stagger, "password", 1) {
                        Panel {
                            PanelTitle(GlyphType.Key, stringResource(R.string.setup_password_title, "$user@$host"))
                            Text(stringResource(R.string.setup_password_detail, host), style = EssageTheme.typography.body, color = EssageTheme.colors.contentMuted)
                            EssageTextField(
                                value = password,
                                onValueChange = onPassword,
                                placeholder = stringResource(R.string.setup_password_hint),
                                visualTransformation = PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go, autoCorrectEnabled = false),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            ErrorLine(error)
                            EssageButton(
                                text = stringResource(R.string.setup_sign_in),
                                style = EssageButtonStyle.Accent,
                                enabled = password.isNotEmpty(),
                                onClick = onConnect,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
                item(key = "tip") {
                    Section(stagger, "tip", 2, stringResource(R.string.setup_tip_title)) {
                        GroupCard {
                            Column(Modifier.padding(spacing.cardPadding), verticalArrangement = Arrangement.spacedBy(spacing.m)) {
                                Text(stringResource(R.string.setup_tip), style = EssageTheme.typography.body)
                                CommandLine("sudo tailscale set --ssh", onCopy)
                            }
                        }
                    }
                }
            }
            SetupStage.Scanning -> {
                item(key = "scanning") {
                    Section(stagger, "scanning", 1) {
                        Waiting(stringResource(R.string.setup_scanning, computerName), stringResource(R.string.setup_scanning_detail))
                    }
                }
            }
            SetupStage.Choose -> chooseItems(stagger, computerName, offers, existing, selected, folder, isMac, onToggle, onFolder, onScanAgain, onSetUp)
            SetupStage.Working, SetupStage.Done -> {
                if (stage == SetupStage.Done) {
                    item(key = "done") {
                        Section(stagger, "done", 1) {
                            Hero(GlyphType.Check, stringResource(R.string.setup_done_detail, computerName))
                        }
                    }
                }
                items.forEachIndexed { index, item ->
                    item(key = "item-${item.offer.id}") {
                        Section(stagger, "item-${item.offer.id}", index + 2) {
                            ProgressCard(item, computerName, onConfirm, onRetry, onOpenAgent, modifier = Modifier.padding(top = spacing.m))
                        }
                    }
                }
                if (stage == SetupStage.Done) {
                    item(key = "finish") {
                        Section(stagger, "finish", items.size + 3) {
                            EssageButton(
                                text = stringResource(R.string.setup_done),
                                style = EssageButtonStyle.Solid,
                                onClick = onDone,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = spacing.xl),
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.chooseItems(
    stagger: com.essage.app.ui.Stagger,
    computerName: String,
    offers: List<Offer>,
    existing: Set<String>,
    selected: Set<String>,
    folder: String,
    isMac: Boolean,
    onToggle: (String) -> Unit,
    onFolder: (String) -> Unit,
    onScanAgain: () -> Unit,
    onSetUp: () -> Unit,
) {
    val found = offers.filter { it.state != Offer.State.Missing }
    val missing = offers.filter { it.state == Offer.State.Missing }
    item(key = "found") {
        Section(stagger, "found", 1, stringResource(R.string.setup_found_section, computerName)) {
            if (found.isEmpty()) {
                Hero(GlyphType.Search, stringResource(R.string.setup_nothing_found, computerName))
            } else {
                GroupCard {
                    found.forEachIndexed { index, offer ->
                        CardRow(
                            title = offer.name,
                            subtitle = offerStatus(offer, offer.id in existing, isMac),
                            leading = { IconTile(offerGlyph(offer), hue = index / 6f) },
                            trailing = {
                                if (offer.canSetUp) EssageSwitch(checked = offer.id in selected, onCheckedChange = { onToggle(offer.id) })
                            },
                            onClick = if (offer.canSetUp) ({ onToggle(offer.id) }) else null,
                            divider = index > 0,
                            subtitleColor = if (offer.state == Offer.State.Blocked) EssageTheme.colors.danger else EssageTheme.colors.contentMuted,
                        )
                    }
                }
            }
        }
    }
    val coding = found.any { it.kind.isCodingAgent && it.id in selected }
    if (coding) {
        item(key = "folder") {
            Section(stagger, "folder", 2, stringResource(R.string.setup_folder_section)) {
                EssageTextField(
                    value = folder,
                    onValueChange = onFolder,
                    placeholder = "~/Essage",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
                    textStyle = EssageTheme.typography.mono.copy(fontSize = EssageTheme.typography.body.fontSize * 0.92f),
                    modifier = Modifier.fillMaxWidth(),
                )
                Muted(stringResource(R.string.setup_folder_note, computerName), Modifier.padding(start = EssageTheme.spacing.xs, end = EssageTheme.spacing.xs, top = EssageTheme.spacing.s))
            }
        }
    }
    item(key = "actions") {
        Section(stagger, "actions", 3) {
            val count = selected.count { id -> found.any { it.id == id && it.canSetUp } }
            Column(Modifier.padding(top = EssageTheme.spacing.xl), verticalArrangement = Arrangement.spacedBy(EssageTheme.spacing.s)) {
                EssageButton(
                    text = if (count == 0) stringResource(R.string.setup_choose_some) else pluralStringResource(R.plurals.setup_set_up_count, count, count),
                    style = EssageButtonStyle.Accent,
                    enabled = count > 0,
                    onClick = onSetUp,
                    modifier = Modifier.fillMaxWidth(),
                )
                EssageButton(
                    text = stringResource(R.string.setup_scan_again),
                    style = EssageButtonStyle.Outline,
                    onClick = onScanAgain,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
    if (missing.isNotEmpty()) {
        item(key = "missing") {
            Section(stagger, "missing", 4, stringResource(R.string.setup_missing_section)) {
                GroupCard {
                    missing.forEachIndexed { index, offer ->
                        CardRow(
                            title = offer.name,
                            leading = { IconTile(offerGlyph(offer), hue = index / 6f) },
                            divider = index > 0,
                            titleColor = EssageTheme.colors.contentMuted,
                        )
                    }
                }
                Muted(stringResource(R.string.setup_missing_note), Modifier.padding(start = EssageTheme.spacing.xs, end = EssageTheme.spacing.xs, top = EssageTheme.spacing.s))
            }
        }
    }
}

@Composable
private fun offerStatus(offer: Offer, already: Boolean, isMac: Boolean): String = when {
    offer.state == Offer.State.Blocked -> when (offer.blocker) {
        Offer.Blocker.Terminal -> stringResource(if (isMac) R.string.setup_blocker_terminal_mac else R.string.setup_blocker_terminal_linux)
        Offer.Blocker.Node -> stringResource(R.string.setup_blocker_node)
        Offer.Blocker.Download, null -> stringResource(R.string.setup_blocker_download)
    }
    already -> stringResource(R.string.setup_state_set_up)
    offer.state == Offer.State.Running && offer.detail.isNotBlank() -> stringResource(R.string.setup_state_running_version, offer.detail)
    offer.state == Offer.State.Running -> stringResource(R.string.setup_state_running)
    offer.detail.isNotBlank() -> stringResource(R.string.setup_state_version, offer.detail)
    else -> stringResource(R.string.setup_state_ready)
}

private fun offerGlyph(offer: Offer): GlyphType = if (offer.kind.isCodingAgent) GlyphType.Terminal else GlyphType.Sparkle

/** One agent's setup: its steps as they run, then ready (open its chat) or what went wrong. */
@Composable
private fun ProgressCard(
    item: SetupItem,
    computerName: String,
    onConfirm: (Boolean) -> Unit,
    onRetry: (String) -> Unit,
    onOpenAgent: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = EssageTheme.spacing
    val colors = EssageTheme.colors
    val outcome = item.outcome
    GroupCard(modifier.animateContentSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = spacing.cardPadding, end = spacing.cardPadding, top = spacing.cardPadding),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.m),
        ) {
            AgentAvatar(name = item.offer.name, kind = item.offer.kind, size = 40.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(item.offer.name, style = EssageTheme.typography.bodyStrong)
                Text(
                    text = when {
                        item.ready -> stringResource(R.string.setup_ready)
                        item.failed -> stringResource(R.string.setup_failed)
                        item.skipped -> stringResource(R.string.setup_skipped)
                        item.waitingForConfirm -> stringResource(R.string.setup_step_confirm)
                        item.steps.isEmpty() -> stringResource(R.string.setup_waiting)
                        else -> stepLabel(item.steps.last(), item.offer)
                    },
                    style = EssageTheme.typography.caption,
                    color = if (item.failed) colors.danger else colors.contentMuted,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            when {
                item.ready -> Glyph(GlyphType.Check, size = 22.dp, color = colors.content)
                item.failed -> Glyph(GlyphType.Close, size = 20.dp, color = colors.danger)
                item.steps.isNotEmpty() && !item.waitingForConfirm && !item.skipped -> Spinner(18.dp)
            }
        }
        Column(
            Modifier.padding(spacing.cardPadding),
            verticalArrangement = Arrangement.spacedBy(spacing.s),
        ) {
            item.steps.forEach { step -> StepLine(step, item.offer) }
            AnimatedVisibility(visible = item.waitingForConfirm, enter = fadeIn() + expandVertically()) {
                ConfirmPanel(computerName, onConfirm)
            }
            when (outcome) {
                is SetupOutcome.Ready -> {
                    val note = when {
                        outcome.offer.kind == AgentKind.OpenCode && outcome.note != null -> stringResource(R.string.setup_note_opencode_provider, computerName)
                        outcome.note != null -> stringResource(R.string.setup_note_no_models, outcome.offer.name)
                        else -> null
                    }
                    if (note != null) Muted(note)
                    item.agentId?.let { id ->
                        EssageButton(
                            text = stringResource(R.string.setup_open_chat),
                            style = EssageButtonStyle.Outline,
                            onClick = { onOpenAgent(id) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = spacing.xs),
                        )
                    }
                }
                is SetupOutcome.Failed -> {
                    Text(outcome.message, style = EssageTheme.typography.body)
                    outcome.log?.takeIf { it.isNotBlank() }?.let { log ->
                        Text(
                            log.lines().takeLast(6).joinToString("\n"),
                            style = EssageTheme.typography.mono.copy(fontSize = EssageTheme.typography.caption.fontSize),
                            color = colors.contentMuted,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(EssageTheme.shapes.s)
                                .background(colors.content.copy(alpha = 0.05f))
                                .padding(spacing.m),
                        )
                    }
                    EssageButton(
                        text = stringResource(R.string.setup_try_again),
                        style = EssageButtonStyle.Outline,
                        onClick = { onRetry(item.offer.id) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                else -> Unit
            }
        }
    }
}

/** Claude Code's development channel warning, put to the user on the phone. */
@Composable
private fun ConfirmPanel(computerName: String, onConfirm: (Boolean) -> Unit) {
    val spacing = EssageTheme.spacing
    val colors = EssageTheme.colors
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = spacing.s)
            .clip(shape)
            .background(colors.content.copy(alpha = if (colors.isDark) 0.06f else 0.04f))
            .gradientBorder(1.dp, Brush.verticalGradient(listOf(colors.glassHighlight, colors.line)), shape)
            .padding(spacing.cardPadding),
        verticalArrangement = Arrangement.spacedBy(spacing.m),
    ) {
        PanelTitle(GlyphType.Terminal, stringResource(R.string.setup_confirm_title))
        Text(stringResource(R.string.setup_confirm_detail), style = EssageTheme.typography.body)
        Text(
            stringResource(R.string.setup_confirm_quote),
            style = EssageTheme.typography.mono.copy(fontSize = EssageTheme.typography.caption.fontSize),
            color = colors.contentMuted,
        )
        Text(stringResource(R.string.setup_confirm_note, computerName), style = EssageTheme.typography.body)
        // Stacked: "Confirm and start" doesn't fit half a card, least of all in Persian.
        Column(verticalArrangement = Arrangement.spacedBy(spacing.s)) {
            EssageButton(
                text = stringResource(R.string.setup_confirm),
                style = EssageButtonStyle.Accent,
                onClick = { onConfirm(true) },
                modifier = Modifier.fillMaxWidth(),
            )
            EssageButton(
                text = stringResource(R.string.setup_skip),
                style = EssageButtonStyle.Outline,
                onClick = { onConfirm(false) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun StepLine(step: SetupStep, offer: Offer) {
    val colors = EssageTheme.colors
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(EssageTheme.spacing.m)) {
        Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) {
            when (step.state) {
                SetupStep.State.Running -> if (step.kind == SetupStep.Kind.Confirm) {
                    Box(Modifier.size(7.dp).background(colors.content, CircleShape))
                } else {
                    Spinner(14.dp)
                }
                SetupStep.State.Done -> Glyph(GlyphType.Check, size = 16.dp, color = colors.contentMuted)
                SetupStep.State.Failed -> Glyph(GlyphType.Close, size = 15.dp, color = colors.danger)
            }
        }
        Text(
            stepLabel(step, offer),
            style = EssageTheme.typography.body,
            color = when (step.state) {
                SetupStep.State.Running -> colors.content
                SetupStep.State.Done -> colors.contentMuted
                SetupStep.State.Failed -> colors.danger
            },
        )
    }
}

@Composable
private fun stepLabel(step: SetupStep, offer: Offer): String = when (step.kind) {
    SetupStep.Kind.Node -> stringResource(R.string.setup_step_node)
    SetupStep.Kind.Channel -> stringResource(R.string.setup_step_channel)
    SetupStep.Kind.Prepare -> stringResource(R.string.setup_step_prepare)
    SetupStep.Kind.EnableApi -> stringResource(R.string.setup_step_enable_api)
    SetupStep.Kind.Start -> stringResource(R.string.setup_step_start, offer.name)
    SetupStep.Kind.Confirm -> stringResource(R.string.setup_step_confirm)
    SetupStep.Kind.Token -> stringResource(R.string.setup_step_token)
    SetupStep.Kind.Check -> stringResource(R.string.setup_step_check)
    SetupStep.Kind.Models -> stringResource(R.string.setup_step_models)
}

/** A thin arc turning: work that takes a while on the computer. */
@Composable
internal fun Spinner(size: androidx.compose.ui.unit.Dp) {
    val color = EssageTheme.colors.content
    val track = EssageTheme.colors.lineSubtle
    val reduced = EssageTheme.reducedMotion
    val turn = rememberInfiniteTransition(label = "spinner")
    val angle by turn.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart),
        label = "spinnerAngle",
    )
    Canvas(Modifier.size(size)) {
        val stroke = 1.8.dp.toPx()
        val inset = stroke / 2
        val arc = Size(this.size.width - stroke, this.size.height - stroke)
        drawArc(track, 0f, 360f, false, Offset(inset, inset), arc, style = Stroke(stroke))
        drawArc(color, if (reduced) 0f else angle, 100f, false, Offset(inset, inset), arc, style = Stroke(stroke, cap = StrokeCap.Round))
    }
}

/** A big glyph over a sentence: what this step is about. */
@Composable
private fun Hero(glyph: GlyphType, text: String) {
    val spacing = EssageTheme.spacing
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = spacing.s, bottom = spacing.s),
        horizontalArrangement = Arrangement.spacedBy(spacing.l),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconTile(glyph, size = 48.dp, hue = 0.7f)
        Text(text, style = EssageTheme.typography.body, color = EssageTheme.colors.contentMuted, modifier = Modifier.weight(1f))
    }
}

/** A card that is the whole step: a sign-in question, waiting on the network. */
@Composable
private fun Panel(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    GroupCard {
        Column(
            Modifier.padding(EssageTheme.spacing.cardPadding),
            verticalArrangement = Arrangement.spacedBy(EssageTheme.spacing.m),
            content = content,
        )
    }
}

@Composable
private fun PanelTitle(glyph: GlyphType, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(EssageTheme.spacing.m)) {
        Glyph(glyph, size = 20.dp, color = EssageTheme.colors.content)
        Text(text, style = EssageTheme.typography.bodyStrong, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun Waiting(title: String, detail: String) {
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(EssageTheme.spacing.m)) {
            Spinner(20.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = EssageTheme.typography.bodyStrong)
                Text(detail, style = EssageTheme.typography.caption, color = EssageTheme.colors.contentMuted)
            }
        }
    }
}

@Composable
private fun ErrorLine(error: String?) {
    AnimatedVisibility(visible = error != null, enter = fadeIn() + expandVertically()) {
        Text(
            error.orEmpty(),
            style = EssageTheme.typography.caption,
            color = EssageTheme.colors.danger,
            modifier = Modifier
                .padding(start = EssageTheme.spacing.xs, end = EssageTheme.spacing.xs)
                .semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
}

@Composable
private fun FieldLabel(text: String) {
    val type = EssageTheme.typography
    Text(
        text = text,
        style = type.label.copy(fontFamily = type.fonts.semiBold, fontWeight = FontWeight.SemiBold),
        color = EssageTheme.colors.contentMuted,
        modifier = Modifier.padding(start = EssageTheme.spacing.xs, top = EssageTheme.spacing.xs),
    )
}

@Composable
internal fun CommandLine(text: String, onCopy: (String) -> Unit) {
    val colors = EssageTheme.colors
    val spacing = EssageTheme.spacing
    Row(
        Modifier
            .fillMaxWidth()
            .clip(EssageTheme.shapes.s)
            .background(colors.content.copy(alpha = 0.06f)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            style = EssageTheme.typography.mono.copy(fontSize = EssageTheme.typography.body.fontSize * 0.85f),
            softWrap = false,
            modifier = Modifier
                .weight(1f)
                .padding(start = spacing.m, top = spacing.m, bottom = spacing.m),
        )
        GlyphButton(type = GlyphType.Copy, label = stringResource(R.string.agent_copy_command), onClick = { onCopy(text) }, bordered = false, size = 40.dp)
    }
}
