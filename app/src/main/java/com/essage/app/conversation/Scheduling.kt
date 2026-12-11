package com.essage.app.conversation

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDefaults
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.essage.app.R
import com.essage.app.ui.rememberAskFirst
import com.essage.app.util.AppText
import com.essage.core.designsystem.component.GlyphType
import androidx.compose.foundation.background
import com.essage.app.ui.EssageDialog
import com.essage.app.ui.dashedBorder
import com.essage.app.util.TimeFormat
import com.essage.core.data.ScheduleLogic
import com.essage.core.data.ScheduledMessage
import com.essage.core.data.ScheduledState
import com.essage.core.designsystem.component.EssageButton
import com.essage.core.designsystem.component.EssageButtonStyle
import com.essage.core.designsystem.component.Tag
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.directionOf
import com.essage.core.designsystem.theme.rememberPersianText
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

/** Pure defaults of the schedule picker. */
object ScheduleDefaults {
    /** The time first offered: the top of the hour after next ("in about an hour or two"). */
    fun suggested(now: LocalDateTime): LocalDateTime = now.truncatedTo(ChronoUnit.HOURS).plusHours(2)

    /**
     * The picker's starting point: an existing time when editing, else [suggested]. A time
     * already past (a Missed message) can't be picked again, so it starts from [suggested] too.
     */
    fun initial(existingMillis: Long?, now: LocalDateTime, zone: ZoneId): LocalDateTime {
        val existing = existingMillis?.let { LocalDateTime.ofInstant(Instant.ofEpochMilli(it), zone) }
        return existing?.takeIf { it.isAfter(now) } ?: suggested(now)
    }
}

/**
 * Date, then time. Material's pickers in Essage colors and square corners. Calls [onPicked]
 * with an absolute time in the future; past times can't be confirmed.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SchedulePickerDialog(
    title: String,
    initialMillis: Long?,
    onDismiss: () -> Unit,
    onPicked: (Long) -> Unit,
) {
    val context = LocalContext.current
    val colors = EssageTheme.colors
    val zone = remember { ZoneId.systemDefault() }
    val start = remember(initialMillis) { ScheduleDefaults.initial(initialMillis, LocalDateTime.now(), zone) }
    var pickedDay by rememberSaveable { mutableStateOf<Long?>(null) }

    val today = remember { LocalDate.now(zone) }
    // Kept above the branch so Back from the time step keeps the chosen day.
    val dateState = rememberDatePickerState(
        initialSelectedDateMillis = start.toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        selectableDates = remember(today) {
            object : SelectableDates {
                // The picker hands over UTC midnights of calendar days.
                override fun isSelectableDate(utcTimeMillis: Long): Boolean =
                    !Instant.ofEpochMilli(utcTimeMillis).atZone(ZoneOffset.UTC).toLocalDate().isBefore(today)

                override fun isSelectableYear(year: Int): Boolean = year >= today.year
            }
        },
    )
    val timeState = rememberTimePickerState(
        initialHour = start.hour,
        initialMinute = start.minute,
        is24Hour = DateFormat.is24HourFormat(context),
    )

    val day = pickedDay
    if (day == null) {
        DatePickerDialog(
            onDismissRequest = onDismiss,
            shape = EssageTheme.shapes.xl,
            colors = DatePickerDefaults.colors(containerColor = if (colors.isDark) colors.surfaceRaised else colors.surface),
            confirmButton = {
                EssageButton(
                    text = stringResource(R.string.conv_next),
                    enabled = dateState.selectedDateMillis != null,
                    onClick = { pickedDay = dateState.selectedDateMillis },
                    modifier = Modifier.padding(end = EssageTheme.spacing.s, bottom = EssageTheme.spacing.s),
                )
            },
            dismissButton = {
                EssageButton(
                    text = stringResource(R.string.conv_cancel),
                    style = EssageButtonStyle.Outline,
                    onClick = onDismiss,
                    modifier = Modifier.padding(end = EssageTheme.spacing.s, bottom = EssageTheme.spacing.s),
                )
            },
        ) {
            DatePicker(
                state = dateState,
                title = {
                    Text(
                        title,
                        style = EssageTheme.typography.label.copy(fontFamily = EssageTheme.typography.fonts.semiBold),
                        color = colors.contentMuted,
                        modifier = Modifier.padding(start = 24.dp, top = 16.dp),
                    )
                },
                colors = DatePickerDefaults.colors(
                    containerColor = if (colors.isDark) colors.surfaceRaised else colors.surface,
                    selectedDayContainerColor = colors.accent,
                    selectedDayContentColor = colors.onAccent,
                    todayDateBorderColor = colors.line,
                    todayContentColor = colors.content,
                    selectedYearContainerColor = colors.accent,
                    selectedYearContentColor = colors.onAccent,
                ),
            )
        }
    } else {
        val date = Instant.ofEpochMilli(day).atZone(ZoneOffset.UTC).toLocalDate()
        val millis = ScheduleLogic.toEpochMillis(date.atTime(LocalTime.of(timeState.hour, timeState.minute)), zone)
        // The dialog can stay open past the picked time without recomposing: the click checks again.
        var passedAt by remember { mutableStateOf<Long?>(null) }
        val valid = ScheduleLogic.validate(millis, System.currentTimeMillis()) && passedAt != millis
        EssageDialog(
            title = TimeFormat.scheduleLabel(millis, System.currentTimeMillis()),
            message = if (valid) null else stringResource(R.string.conv_time_passed),
            onDismiss = onDismiss,
            content = {
                TimePicker(
                    state = timeState,
                    colors = TimePickerDefaults.colors(
                        clockDialColor = if (colors.isDark) colors.surface else colors.surfaceRaised,
                        selectorColor = colors.accent,
                        containerColor = if (colors.isDark) colors.surfaceRaised else colors.surface,
                        timeSelectorSelectedContainerColor = colors.accent,
                        timeSelectorSelectedContentColor = colors.onAccent,
                        timeSelectorUnselectedContainerColor = if (colors.isDark) colors.surface else colors.surfaceRaised,
                        timeSelectorUnselectedContentColor = colors.content,
                        periodSelectorSelectedContainerColor = colors.accent,
                        periodSelectorSelectedContentColor = colors.onAccent,
                        periodSelectorBorderColor = colors.line,
                    ),
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                )
            },
        ) {
            EssageButton(text = stringResource(R.string.conv_back), style = EssageButtonStyle.Outline, onClick = { pickedDay = null })
            EssageButton(
                text = stringResource(R.string.conv_schedule),
                style = EssageButtonStyle.Accent,
                enabled = valid,
                onClick = {
                    if (ScheduleLogic.validate(millis, System.currentTimeMillis())) onPicked(millis) else passedAt = millis
                },
            )
        }
    }
}

/**
 * A message waiting for its time: dashed outline instead of a solid slab, with what it does
 * next and the three things the user can do about it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ScheduledBubble(
    message: ScheduledMessage,
    now: Long,
    onSendNow: () -> Unit,
    onEditTime: () -> Unit,
    onCancel: () -> Unit,
) {
    val colors = EssageTheme.colors
    val spacing = EssageTheme.spacing
    val type = EssageTheme.typography
    val problem = message.state == ScheduledState.Failed || message.state == ScheduledState.Missed
    Column(
        Modifier
            .fillMaxWidth()
            .padding(vertical = spacing.xs),
        horizontalAlignment = Alignment.End,
    ) {
        Column(Modifier.fillMaxWidth(0.82f), horizontalAlignment = Alignment.End) {
            Column(
                Modifier
                    .background(colors.accent.copy(alpha = if (colors.isDark) 0.10f else 0.06f), EssageTheme.shapes.l)
                    .dashedBorder(1.5.dp, if (problem) colors.danger else colors.accentText.copy(alpha = 0.6f), radius = 20.dp)
                    .padding(horizontal = spacing.bubbleH, vertical = spacing.bubbleV),
            ) {
                if (message.text.isNotEmpty()) Text(rememberPersianText(message.text), style = type.body.copy(textDirection = directionOf(message.text)))
                if (message.attachments.isNotEmpty()) {
                    val n = message.attachments.size
                    Text(
                        text = pluralStringResource(R.plurals.conv_attachments_count, n, n),
                        style = type.label,
                        color = colors.contentMuted,
                    )
                }
            }
            Text(
                text = scheduledStatus(message, now),
                style = type.caption.copy(fontFamily = type.fonts.semiBold),
                color = if (problem) colors.danger else colors.contentMuted,
                // Sits under a right-aligned bubble, so a wrapped second line hugs the same edge.
                textAlign = TextAlign.End,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = spacing.xs + spacing.xxs, end = spacing.s),
            )
            if (message.state != ScheduledState.Sending) {
                FlowRow(
                    modifier = Modifier.padding(top = spacing.s),
                    horizontalArrangement = Arrangement.spacedBy(spacing.chipGap, Alignment.End),
                    verticalArrangement = Arrangement.spacedBy(spacing.chipGap),
                ) {
                    Tag(text = stringResource(R.string.conv_cancel), onClick = onCancel)
                    Tag(text = stringResource(R.string.conv_edit_time), glyph = GlyphType.Clock, onClick = onEditTime)
                    // A message can't be unsent, so this asks first; canceling can be undone.
                    val send = rememberAskFirst()
                    Tag(
                        text = stringResource(if (send.asking) R.string.conv_send_now_ask else R.string.conv_send_now),
                        // Without the glyph the question is no wider, and the row keeps its lines.
                        glyph = if (send.asking) null else GlyphType.Send,
                        accent = true,
                        rolls = true,
                        onClick = { send.tap(onSendNow) },
                        modifier = Modifier.semantics { if (send.asking) liveRegion = LiveRegionMode.Polite },
                    )
                }
            }
        }
    }
}

/** The status line of a scheduled message. */
internal fun scheduledStatus(message: ScheduledMessage, now: Long): String {
    val time = TimeFormat.scheduleLabel(message.sendAtMillis, now)
    return when (message.state) {
        ScheduledState.Pending -> AppText.get(R.string.conv_sched_pending, time)
        ScheduledState.Sending -> AppText.get(R.string.conv_status_sending)
        ScheduledState.Failed -> message.error?.let { AppText.get(R.string.conv_sched_failed_reason, it) }
            ?: AppText.get(R.string.conv_state_not_sent)
        ScheduledState.Missed -> AppText.get(R.string.conv_sched_missed, time)
    }
}

/** One line under the scheduled bubbles when Android may delay their alarm. */
@Composable
internal fun ExactAlarmNotice(onAllow: () -> Unit, modifier: Modifier = Modifier) {
    val spacing = EssageTheme.spacing
    Row(
        modifier
            .fillMaxWidth()
            .padding(start = spacing.xs, top = spacing.xs, bottom = spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.m),
    ) {
        Text(
            stringResource(R.string.conv_exact_notice),
            style = EssageTheme.typography.caption,
            color = EssageTheme.colors.contentMuted,
            modifier = Modifier.weight(1f),
        )
        Tag(text = stringResource(R.string.conv_allow_exact), onClick = onAllow)
    }
}
