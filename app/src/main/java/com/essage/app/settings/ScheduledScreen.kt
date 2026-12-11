package com.essage.app.settings

import android.content.ActivityNotFoundException
import android.util.Log
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.essage.app.R
import com.essage.app.brands.SenderAvatar
import com.essage.app.conversation.SchedulePickerDialog
import com.essage.app.conversation.scheduledStatus
import com.essage.app.essageApp
import com.essage.app.ui.CardLabel
import com.essage.app.ui.CardRow
import com.essage.app.ui.GroupCard
import com.essage.app.ui.LargeTitleScaffold
import com.essage.app.ui.NoticeCard
import com.essage.app.ui.UNDO_WINDOW_MILLIS
import com.essage.app.util.TimeFormat
import com.essage.app.ui.EssageDialog
import com.essage.core.data.ScheduledMessage
import com.essage.core.data.ScheduledState
import com.essage.core.designsystem.component.EmptyState
import com.essage.core.designsystem.component.EssageButton
import com.essage.core.designsystem.component.EssageButtonStyle
import com.essage.core.designsystem.component.EssageSnackbarHost
import com.essage.core.designsystem.component.EssageSnackbarHostState
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.GroupMonogram
import com.essage.core.designsystem.component.LoadingBar
import com.essage.core.designsystem.component.SnackbarTone
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.telephony.Recipient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Every message waiting to be sent, soonest first, with send now / move / cancel. */
@Composable
fun ScheduledScreen(
    onBack: () -> Unit,
    onOpenConversation: (addresses: List<String>) -> Unit,
) {
    val context = LocalContext.current
    val app = context.essageApp
    val scheduler = app.data.scheduled
    val flow = remember(scheduler) {
        scheduler.all().catch { e ->
            Log.w("Scheduled", "Could not read scheduled messages", e)
            emit(emptyList())
        }
    }
    val messages by flow.collectAsStateWithLifecycle(initialValue = null)
    // Recipient names, looked up once per distinct address.
    val people by produceState(emptyMap<String, Recipient>(), messages) {
        val addresses = messages.orEmpty().flatMap { it.addresses }.distinct()
        value = addresses.associateWith { address ->
            try {
                app.telephony.repository.recipient(address)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Recipient(address, null, null)
            }
        }
    }
    val scope = rememberCoroutineScope()
    var canExact by remember { mutableStateOf(true) }
    LifecycleResumeEffect(Unit) {
        // The alarm service is a binder call, so ask it off the main thread.
        val job = scope.launch { canExact = withContext(Dispatchers.IO) { scheduler.canScheduleExact() } }
        onPauseOrDispose { job.cancel() }
    }
    val snackbar = remember { EssageSnackbarHostState() }
    var selected by remember { mutableStateOf<ScheduledMessage?>(null) }
    var moving by remember { mutableStateOf<ScheduledMessage?>(null) }
    val now = remember(messages) { System.currentTimeMillis() }
    val tooLate = stringResource(R.string.set_sched_too_late)
    val canceled = stringResource(R.string.conv_scheduled_canceled)
    val undo = stringResource(R.string.set_undo)

    fun run(failure: String, action: suspend () -> Boolean) {
        scope.launch {
            val ok = try {
                // Leaving the screen must not stop a cancel, send or move halfway.
                withContext(NonCancellable) { action() }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.e("Scheduled", failure, e)
                false
            }
            if (!ok) snackbar.show(failure, tone = SnackbarTone.Danger)
        }
    }

    ScheduledContent(
        messages = messages,
        people = people,
        canExact = canExact,
        now = now,
        snackbar = snackbar,
        onBack = onBack,
        onAllowExact = {
            val intent = scheduler.exactAlarmSettingsIntent()
            if (intent != null) {
                try {
                    context.startActivity(intent)
                } catch (e: ActivityNotFoundException) {
                    Log.w("Scheduled", "No exact alarm settings", e)
                }
            }
        },
        onSelect = { selected = it },
    )

    selected?.let { message ->
        EssageDialog(
            title = scheduledStatus(message, now),
            message = message.text.take(140).ifEmpty { null },
            onDismiss = { selected = null },
        ) {
            EssageButton(
                text = stringResource(R.string.set_sched_cancel),
                style = EssageButtonStyle.Outline,
                onClick = {
                    selected = null
                    scope.launch {
                        val taken = withContext(NonCancellable) { scheduler.withdraw(message.id) }
                        if (taken == null) {
                            snackbar.show(tooLate, tone = SnackbarTone.Danger)
                            return@launch
                        }
                        var undone = false
                        try {
                            undone = snackbar.show(canceled, undo, UNDO_WINDOW_MILLIS)
                        } finally {
                            // Also when the screen goes away meanwhile: then it stays canceled.
                            app.appScope.launch { if (undone) scheduler.putBack(taken) else scheduler.discard(taken) }
                        }
                    }
                },
            )
            EssageButton(
                text = stringResource(R.string.set_sched_open),
                style = EssageButtonStyle.Outline,
                onClick = {
                    selected = null
                    onOpenConversation(message.addresses)
                },
            )
            if (message.state != ScheduledState.Sending) {
                EssageButton(
                    text = stringResource(R.string.set_sched_edit_time),
                    style = EssageButtonStyle.Outline,
                    onClick = {
                        selected = null
                        moving = message
                    },
                )
                EssageButton(
                    text = stringResource(R.string.set_sched_send_now),
                    style = EssageButtonStyle.Accent,
                    onClick = {
                        selected = null
                        run(tooLate) { scheduler.sendNow(message.id) }
                    },
                )
            }
        }
    }

    moving?.let { message ->
        SchedulePickerDialog(
            title = stringResource(R.string.set_sched_move_title),
            initialMillis = message.sendAtMillis,
            onDismiss = { moving = null },
            onPicked = { millis ->
                moving = null
                run(tooLate) { scheduler.update(message.id, sendAtMillis = millis) != null }
            },
        )
    }
}

/** Scheduled messages, soonest first ([messages] null while loading); [people] names each address. */
@Composable
internal fun ScheduledContent(
    messages: List<ScheduledMessage>?,
    people: Map<String, Recipient>,
    canExact: Boolean,
    now: Long,
    snackbar: EssageSnackbarHostState,
    onBack: () -> Unit,
    onAllowExact: () -> Unit,
    onSelect: (ScheduledMessage) -> Unit,
) {
    val spacing = EssageTheme.spacing
    val colors = EssageTheme.colors
    val list = messages
    val pending = list.orEmpty().count { it.state == ScheduledState.Pending }
    LargeTitleScaffold(
        title = stringResource(R.string.set_sched_title),
        subtitle = when {
            list == null -> null
            list.isEmpty() -> stringResource(R.string.set_sched_nothing_waiting)
            else -> pluralStringResource(R.plurals.set_sched_waiting, pending, pending)
        },
        onBack = onBack,
        overlay = { EssageSnackbarHost(state = snackbar) },
    ) { stagger ->
        if (list == null) {
            item(key = "loading") { LoadingBar(Modifier.padding(top = spacing.m)) }
            return@LargeTitleScaffold
        }
        if (list.isEmpty()) {
            item(key = "empty") {
                EmptyState(
                    title = stringResource(R.string.set_sched_empty_title),
                    detail = stringResource(R.string.set_sched_empty_detail),
                    glyph = GlyphType.Clock,
                    modifier = Modifier.padding(top = spacing.xl),
                )
            }
            return@LargeTitleScaffold
        }
        if (!canExact) {
            item(key = "exact") {
                NoticeCard(
                    text = stringResource(R.string.set_sched_exact_notice),
                    glyph = GlyphType.Clock,
                    modifier = with(stagger) { Modifier.enter("exact", 1) }
                        .padding(horizontal = EssageTheme.spacing.gutter)
                        .padding(top = spacing.s, bottom = spacing.xs),
                ) {
                    EssageButton(text = stringResource(R.string.set_sched_allow_exact), style = EssageButtonStyle.Outline, onClick = onAllowExact)
                }
            }
        }
        item(key = "list") {
            Column(with(stagger) { Modifier.enter("list", 2) }.padding(horizontal = EssageTheme.spacing.gutter)) {
                CardLabel(stringResource(R.string.set_sched_queue), glyph = GlyphType.Clock)
                val attachment = stringResource(R.string.set_attachment)
                GroupCard {
                    list.forEachIndexed { index, message ->
                        val to = message.addresses.joinToString(", ") { people[it]?.label ?: it }
                        val problem = message.state == ScheduledState.Failed || message.state == ScheduledState.Missed
                        CardRow(
                            title = to,
                            subtitle = listOfNotNull(
                                message.error?.takeIf { problem },
                                message.text.ifEmpty { attachment },
                            ).joinToString(" · "),
                            subtitleMaxLines = 2,
                            divider = index > 0,
                            dividerInset = 72.dp,
                            leading = {
                                if (message.addresses.size > 1) {
                                    GroupMonogram(count = message.addresses.size, size = 44.dp)
                                } else {
                                    SenderAvatar(name = to, brand = people[message.addresses.firstOrNull()]?.brand, size = 44.dp)
                                }
                            },
                            trailing = {
                                Text(
                                    text = when (message.state) {
                                        ScheduledState.Pending -> TimeFormat.scheduleLabel(message.sendAtMillis, now)
                                        ScheduledState.Sending -> stringResource(R.string.set_sched_sending)
                                        ScheduledState.Failed -> stringResource(R.string.set_sched_not_sent)
                                        ScheduledState.Missed -> stringResource(R.string.set_sched_missed)
                                    },
                                    style = EssageTheme.typography.caption.copy(
                                        fontFamily = EssageTheme.typography.fonts.semiBold,
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    color = if (problem) colors.danger else colors.accentText,
                                    textAlign = TextAlign.End,
                                    maxLines = 2,
                                    modifier = Modifier.widthIn(max = 112.dp),
                                )
                            },
                            onClick = { onSelect(message) },
                        )
                    }
                }
            }
        }
    }
}
