package com.essage.app.conversation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.essage.app.ActiveConversation
import com.essage.app.essageApp
import com.essage.app.ui.BackTopBar
import com.essage.app.ui.EssageDialog
import com.essage.app.util.SmsCounter
import com.essage.app.util.TimeFormat
import com.essage.app.util.copyPlain
import com.essage.app.util.copySensitive
import com.essage.core.designsystem.component.EssageButton
import com.essage.core.designsystem.component.EssageButtonStyle
import com.essage.core.designsystem.component.EssageTextField
import com.essage.core.designsystem.component.Rule
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.rememberEssageHaptics
import com.essage.core.telephony.Message
import com.essage.core.telephony.MessageStatus

@Composable
fun ConversationScreen(
    threadId: Long,
    address: String?,
    initialDraft: String?,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val app = context.essageApp
    val viewModel: ConversationViewModel = viewModel {
        ConversationViewModel(threadId, address, initialDraft, app.telephony)
    }
    val header by viewModel.header.collectAsStateWithLifecycle()
    val entries by viewModel.entries.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val haptics = rememberEssageHaptics()
    var selected by remember { mutableStateOf<Message?>(null) }

    LifecycleResumeEffect(threadId) {
        ActiveConversation.threadId = threadId
        viewModel.setVisible(true)
        app.notifier.cancelThread(threadId)
        onPauseOrDispose {
            if (ActiveConversation.threadId == threadId) ActiveConversation.threadId = null
            viewModel.setVisible(false)
        }
    }

    val listState = rememberLazyListState()
    val newestKey = entries?.firstOrNull()?.key
    LaunchedEffect(newestKey) {
        // Stay pinned to the newest message unless the user scrolled back through history.
        if (newestKey != null && listState.firstVisibleItemIndex <= 2) listState.animateScrollToItem(0)
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(EssageTheme.colors.background),
    ) {
        BackTopBar(
            title = header.title.ifEmpty { "Conversation" },
            subtitle = header.subtitle.takeIf { it.isNotEmpty() && it != header.title },
            onBack = onBack,
        )

        Box(Modifier.weight(1f)) {
            val list = entries
            if (list != null && list.isEmpty()) {
                Text(
                    text = "NO MESSAGES YET",
                    style = EssageTheme.typography.label,
                    color = EssageTheme.colors.contentMuted,
                    modifier = Modifier
                        .align(Alignment.Center),
                )
            }
            LazyColumn(
                state = listState,
                reverseLayout = true,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = EssageTheme.spacing.l, vertical = EssageTheme.spacing.m),
            ) {
                items(
                    items = list.orEmpty(),
                    key = { it.key },
                    contentType = { if (it is ConversationEntry.Day) "day" else "bubble" },
                ) { entry ->
                    Box(Modifier.animateItem()) {
                        when (entry) {
                            is ConversationEntry.Day -> DaySeparator(entry.millis)
                            is ConversationEntry.Bubble -> MessageBubble(
                                entry = entry,
                                onLongPress = {
                                    haptics.press()
                                    selected = entry.message
                                },
                                onRetry = { viewModel.retry(entry.message) },
                                onCopyCode = { code ->
                                    copySensitive(context, code)
                                    haptics.confirm()
                                },
                            )
                        }
                    }
                }
            }
        }

        AnimatedVisibility(visible = error != null) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(EssageTheme.colors.danger)
                    .clickable { viewModel.clearError() }
                    .padding(horizontal = EssageTheme.spacing.l, vertical = EssageTheme.spacing.s),
            ) {
                Text(
                    text = (error ?: "").uppercase(),
                    style = EssageTheme.typography.label,
                    color = EssageTheme.colors.onDanger,
                )
            }
        }

        Rule()
        Composer(
            draft = viewModel.draft,
            onDraftChange = viewModel::updateDraft,
            canSend = header.address != null,
            onSend = viewModel::send,
        )
    }

    selected?.let { message ->
        EssageDialog(
            title = "Message",
            message = message.body.take(140),
            onDismiss = { selected = null },
        ) {
            EssageButton(
                text = "Delete",
                style = EssageButtonStyle.Outline,
                onClick = {
                    viewModel.delete(message)
                    selected = null
                },
            )
            EssageButton(
                text = "Copy",
                onClick = {
                    copyPlain(context, message.body)
                    haptics.confirm()
                    selected = null
                },
            )
        }
    }
}

@Composable
private fun DaySeparator(millis: Long) {
    val spacing = EssageTheme.spacing
    val now = remember { System.currentTimeMillis() }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = spacing.l),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.s),
    ) {
        Rule(Modifier.weight(1f), thickness = EssageTheme.stroke.hairline)
        Text(
            text = TimeFormat.dayLabel(millis, now).uppercase(),
            style = EssageTheme.typography.label,
            color = EssageTheme.colors.contentMuted,
        )
        Rule(Modifier.weight(1f), thickness = EssageTheme.stroke.hairline)
    }
}

@Composable
private fun Composer(
    draft: String,
    onDraftChange: (String) -> Unit,
    canSend: Boolean,
    onSend: () -> Unit,
) {
    val spacing = EssageTheme.spacing
    val count = remember(draft) { SmsCounter.count(draft) }
    Row(
        Modifier
            .fillMaxWidth()
            .background(EssageTheme.colors.background)
            .navigationBarsPadding()
            .imePadding()
            .padding(start = spacing.l, end = spacing.s, top = spacing.s, bottom = spacing.s),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(spacing.m),
    ) {
        Column(Modifier.weight(1f)) {
            EssageTextField(
                value = draft,
                onValueChange = onDraftChange,
                placeholder = "Message",
                singleLine = false,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 160.dp),
            )
            // Only worth showing once the text is long enough to split.
            if (draft.length > 100 || count.segments > 1) {
                Spacer(Modifier.height(spacing.xxs))
                Text(
                    text = "${count.remaining} / ${count.segments}" + if (count.unicode) " · UNICODE" else "",
                    style = EssageTheme.typography.caption,
                    color = EssageTheme.colors.contentMuted,
                )
            }
        }
        EssageButton(
            text = "Send",
            onClick = onSend,
            style = EssageButtonStyle.Accent,
            enabled = canSend && draft.isNotBlank(),
        )
    }
}

/** Status label under a run of outgoing messages. */
internal fun statusLabel(status: MessageStatus): String? = when (status) {
    MessageStatus.Received -> null
    MessageStatus.Sending -> "SENDING"
    MessageStatus.Sent -> "SENT"
    MessageStatus.Delivered -> "DELIVERED"
    MessageStatus.Failed -> "FAILED · TAP TO RETRY"
}
