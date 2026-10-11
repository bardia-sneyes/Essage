package com.essage.app.settings

import android.content.ActivityNotFoundException
import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.essage.app.conversation.ExactAlarmNotice
import com.essage.app.conversation.SchedulePickerDialog
import com.essage.app.conversation.scheduledStatus
import com.essage.app.essageApp
import com.essage.app.ui.BackTopBar
import com.essage.app.ui.EssageDialog
import com.essage.core.data.ScheduledMessage
import com.essage.core.data.ScheduledState
import com.essage.core.designsystem.component.EmptyState
import com.essage.core.designsystem.component.EssageButton
import com.essage.core.designsystem.component.EssageButtonStyle
import com.essage.core.designsystem.component.EssageSnackbarHost
import com.essage.core.designsystem.component.EssageSnackbarHostState
import com.essage.core.designsystem.component.Glyph
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.ListRow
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
    val navBars = WindowInsets.navigationBars.asPaddingValues()
    Box(
        Modifier
            .fillMaxSize()
            .background(EssageTheme.colors.background),
    ) {
        Column(Modifier.fillMaxSize()) {
            BackTopBar(title = "Scheduled", onBack = onBack)
            val list = messages
            if (list != null && list.isNotEmpty() && !canExact) {
                ExactAlarmNotice(
                    onAllow = onAllowExact,
                    modifier = Modifier.padding(top = spacing.s),
                )
            }
            if (list != null && list.isEmpty()) {
                EmptyState(
                    title = "Nothing scheduled.",
                    detail = "Long-press Send in a conversation to send later",
                    modifier = Modifier.weight(1f),
                )
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(
                        start = spacing.l,
                        end = spacing.l,
                        top = spacing.s,
                        bottom = spacing.xxxl + navBars.calculateBottomPadding(),
                    ),
                ) {
                    items(list.orEmpty(), key = { it.id }) { message ->
                        val to = message.addresses.joinToString(", ") { labels[it] ?: it }
                        ListRow(
                            title = to,
                            subtitle = scheduledStatus(message, now) + "\n" + message.text.ifEmpty { "Attachment" },
                            leading = { Glyph(GlyphType.Clock) },
                            onClick = { onSelect(message) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .animateItem(),
                        )
                    }
                }
            }
        }
        EssageSnackbarHost(
            state = snackbar,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(spacing.l),
        )
    }
}
