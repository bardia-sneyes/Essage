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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.essage.app.conversation.SchedulePickerDialog
import com.essage.app.conversation.scheduledStatus
import com.essage.app.essageApp
import com.essage.app.ui.CardLabel
import com.essage.app.ui.CardRow
import com.essage.app.ui.GroupCard
import com.essage.app.ui.LargeTitleScaffold
import com.essage.app.ui.NoticeCard
import com.essage.app.ui.ScreenGutter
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
import com.essage.core.designsystem.component.Monogram
import com.essage.core.designsystem.component.SnackbarTone
import com.essage.core.designsystem.theme.EssageTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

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
    val labels by produceState(emptyMap<String, String>(), messages) {
        val addresses = messages.orEmpty().flatMap { it.addresses }.distinct()
        value = addresses.associateWith { address ->
            try {
                app.telephony.repository.recipient(address).label
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                address
            }
        }
    }
    var canExact by remember { mutableStateOf(true) }
    LifecycleResumeEffect(Unit) {
        canExact = scheduler.canScheduleExact()
        onPauseOrDispose { }
    }
    val scope = rememberCoroutineScope()
    val snackbar = remember { EssageSnackbarHostState() }
    var selected by remember { mutableStateOf<ScheduledMessage?>(null) }
    var moving by remember { mutableStateOf<ScheduledMessage?>(null) }
    val now = remember(messages) { System.currentTimeMillis() }

    fun run(failure: String, action: suspend () -> Boolean) {
        scope.launch {
            val ok = try {
                action()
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
        labels = labels,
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
                text = "Cancel message",
                style = EssageButtonStyle.Outline,
                onClick = {
                    selected = null
                    run("Too late: it is being sent") { scheduler.cancel(message.id) }
                },
            )
            EssageButton(
                text = "Open thread",
                style = EssageButtonStyle.Outline,
                onClick = {
                    selected = null
                    onOpenConversation(message.addresses)
                },
            )
            if (message.state != ScheduledState.Sending) {
                EssageButton(
                    text = "Edit time",
                    style = EssageButtonStyle.Outline,
                    onClick = {
                        selected = null
                        moving = message
                    },
                )
                EssageButton(
                    text = "Send now",
                    style = EssageButtonStyle.Accent,
                    onClick = {
                        selected = null
                        run("Too late: it is being sent") { scheduler.sendNow(message.id) }
                    },
                )
            }
        }
    }

    moving?.let { message ->
        SchedulePickerDialog(
            title = "Move scheduled message",
            initialMillis = message.sendAtMillis,
            onDismiss = { moving = null },
            onPicked = { millis ->
                moving = null
                run("Too late: it is being sent") { scheduler.update(message.id, sendAtMillis = millis) != null }
            },
        )
    }
}

/** Scheduled messages, soonest first ([messages] null while loading); [labels] names each address. */
@Composable
internal fun ScheduledContent(
    messages: List<ScheduledMessage>?,
    labels: Map<String, String>,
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
        title = "Scheduled",
        subtitle = when {
            list == null -> null
            list.isEmpty() -> "Nothing waiting"
            pending == 1 -> "1 message waiting to go out"
            else -> "$pending messages waiting to go out"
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
                    title = "Nothing scheduled",
                    detail = "Long-press Send in a conversation to send later",
                    glyph = GlyphType.Clock,
                    modifier = Modifier.padding(top = spacing.xl),
                )
            }
            return@LargeTitleScaffold
        }
        if (!canExact) {
            item(key = "exact") {
                NoticeCard(
                    text = "Scheduled texts may go out a few minutes late until you allow exact alarms.",
                    glyph = GlyphType.Clock,
                    modifier = with(stagger) { Modifier.enter("exact", 1) }
                        .padding(horizontal = ScreenGutter)
                        .padding(top = spacing.s, bottom = spacing.xs),
                ) {
                    EssageButton(text = "Allow exact alarms", style = EssageButtonStyle.Outline, onClick = onAllowExact)
                }
            }
        }
        item(key = "list") {
            Column(with(stagger) { Modifier.enter("list", 2) }.padding(horizontal = ScreenGutter)) {
                CardLabel("Queue", glyph = GlyphType.Clock)
                GroupCard {
                    list.forEachIndexed { index, message ->
                        val to = message.addresses.joinToString(", ") { labels[it] ?: it }
                        val problem = message.state == ScheduledState.Failed || message.state == ScheduledState.Missed
                        CardRow(
                            title = to,
                            subtitle = listOfNotNull(
                                message.error?.takeIf { problem },
                                message.text.ifEmpty { "Attachment" },
                            ).joinToString(" · "),
                            subtitleMaxLines = 2,
                            divider = index > 0,
                            dividerInset = 72.dp,
                            leading = {
                                if (message.addresses.size > 1) {
                                    GroupMonogram(count = message.addresses.size, size = 44.dp)
                                } else {
                                    Monogram(name = labels[message.addresses.firstOrNull()] ?: to, size = 44.dp)
                                }
                            },
                            trailing = {
                                Text(
                                    text = when (message.state) {
                                        ScheduledState.Pending -> TimeFormat.scheduleLabel(message.sendAtMillis, now)
                                        ScheduledState.Sending -> "Sending…"
                                        ScheduledState.Failed -> "Not sent"
                                        ScheduledState.Missed -> "Missed"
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
