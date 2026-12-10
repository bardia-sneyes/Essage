package com.essage.app.widget

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalContext
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.essage.core.designsystem.theme.DarkEssageColors
import com.essage.core.designsystem.theme.LightEssageColors
import com.essage.app.MainActivity
import com.essage.app.R
import com.essage.app.essageApp
import com.essage.app.notifications.CodePrivacy
import com.essage.app.notifications.Notifier
import com.essage.app.util.TimeFormat
import com.essage.app.util.copySensitive
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The home screen widget: a code that just arrived, with Copy, over the threads waiting to be
 * read. Black and white like the app, following the phone's light or dark mode.
 */
class EssageWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val model = load(context)
        // Nothing redraws the widget when its code goes stale, so an alarm does.
        WidgetAlarms.scheduleCodeExpiry(context, model.code)
        provideContent { Content(model) }
    }

    private suspend fun load(context: Context): WidgetModel {
        val app = context.essageApp
        if (!app.canReadMessages()) return WidgetModel.EMPTY
        // The app's own sorted inbox (saved copy first): no spam, the same names and codes.
        val source = app.inbox
        // Prefer the live inbox (a text that just arrived); fall back to the saved one. Polled:
        // when the live lists equal the saved ones the lists flow stays quiet (equal values are
        // dropped), so waiting on the flow would run out the whole timeout for nothing.
        val lists = withTimeoutOrNull(LOAD_WAIT_MILLIS) {
            while (!source.live || source.lists.value == null) delay(LIVE_POLL_MILLIS)
            source.lists.value
        }
            ?: source.lists.value
            ?: withTimeoutOrNull(LOAD_WAIT_MILLIS) { source.lists.filterNotNull().first() }
            ?: return WidgetModel.EMPTY
        // The widget sits on the home screen: with the app lock on, or previews hidden, it
        // shows no sender, text or code.
        val settings = app.settings.current
        val hidden = CodePrivacy.of(settings.notificationPreview, settings.appLock, settings.otpHideOnLockScreen).maskOnHomeScreen
        return WidgetModel.of(lists, System.currentTimeMillis(), hidden)
    }

    companion object {
        private const val TAG = "EssageWidget"
        private const val LOAD_WAIT_MILLIS = 4_000L
        private const val LIVE_POLL_MILLIS = 50L

        /** Redraws every Essage widget on the home screen; cheap when there are none. */
        suspend fun refresh(context: Context) {
            try {
                if (GlanceAppWidgetManager(context).getGlanceIds(EssageWidget::class.java).isEmpty()) return
                EssageWidget().updateAll(context)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "Could not update the widget", e)
            }
        }
    }
}

class EssageWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = EssageWidget()
}

/** Copy on the widget's code card. */
class CopyCodeAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val code = parameters[CODE_KEY] ?: return
        copySensitive(context, code)
        // The in-process wipe ends with the process, which the system may kill right after this.
        val clearAfter = context.essageApp.settings.current.otpClearClipboard.millis
        WidgetAlarms.scheduleClipboardWipe(context, code, clearAfter)
    }

    companion object {
        val CODE_KEY = ActionParameters.Key<String>("code")
    }
}

// The app's own palette (see EssageColors), day and night, so the widget matches the app.
private val content = ColorProvider(day = LightEssageColors.content, night = DarkEssageColors.content)
private val muted = ColorProvider(day = LightEssageColors.contentMuted, night = DarkEssageColors.contentMuted)
private val surface = ColorProvider(day = LightEssageColors.surface, night = DarkEssageColors.surface)
private val raised = ColorProvider(day = LightEssageColors.surfaceRaised, night = DarkEssageColors.surfaceRaised)
private val inverse = ColorProvider(day = LightEssageColors.onAccent, night = DarkEssageColors.onAccent)

@Composable
private fun Content(model: WidgetModel) {
    val context = LocalContext.current
    Column(
        GlanceModifier
            .fillMaxSize()
            .appWidgetBackground()
            .background(surface)
            .cornerRadius(28.dp)
            .padding(16.dp),
    ) {
        Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = context.getString(R.string.app_name),
                style = TextStyle(color = content, fontSize = 16.sp, fontWeight = FontWeight.Bold),
                modifier = GlanceModifier
                    .defaultWeight()
                    .semantics { contentDescription = context.getString(R.string.notify_widget_open) }
                    .clickable(actionStartActivity(Intent(LocalContext.current, MainActivity::class.java))),
            )
            if (model.unreadThreads > 0) {
                Text(
                    text = context.resources.getQuantityString(R.plurals.set_widget_unread, model.unreadThreads, model.unreadThreads),
                    style = TextStyle(color = muted, fontSize = 12.sp),
                    modifier = GlanceModifier.padding(end = 12.dp),
                )
            }
            Box(
                GlanceModifier
                    .size(40.dp)
                    .background(content)
                    .cornerRadius(20.dp)
                    .semantics { contentDescription = context.getString(R.string.notify_widget_new_message) }
                    .clickable(actionStartActivity(newMessageIntent(LocalContext.current))),
                contentAlignment = Alignment.Center,
            ) {
                Text("+", style = TextStyle(color = inverse, fontSize = 20.sp, fontWeight = FontWeight.Bold))
            }
        }
        Spacer(GlanceModifier.height(12.dp))
        model.code?.let { code ->
            CodeCard(code)
            Spacer(GlanceModifier.height(8.dp))
        }
        if (model.rows.isEmpty()) {
            Box(GlanceModifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                // Hidden, "no messages" would be a claim about messages we are not showing.
                Text(context.getString(if (model.hidden) R.string.set_widget_caught_up else R.string.set_widget_empty), style = TextStyle(color = muted, fontSize = 13.sp))
            }
        } else {
            if (model.unreadThreads == 0 && model.code == null) {
                Text(context.getString(R.string.set_widget_caught_up), style = TextStyle(color = muted, fontSize = 12.sp), modifier = GlanceModifier.padding(bottom = 4.dp))
            }
            LazyColumn(GlanceModifier.fillMaxSize()) {
                items(model.rows, itemId = { it.threadId }) { row -> ThreadRow(row) }
            }
        }
    }
}

@Composable
private fun CodeCard(code: WidgetModel.Code) {
    val context = LocalContext.current
    Row(
        GlanceModifier
            .fillMaxWidth()
            .background(raised)
            .cornerRadius(16.dp)
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .semantics { contentDescription = context.getString(R.string.notify_widget_code_card, code.code, code.sender) }
            .clickable(actionStartActivity(threadIntent(LocalContext.current, code.threadId))),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(GlanceModifier.defaultWeight()) {
            Text(code.code, style = TextStyle(color = content, fontSize = 22.sp, fontWeight = FontWeight.Bold))
            Text(code.sender, style = TextStyle(color = muted, fontSize = 12.sp), maxLines = 1)
        }
        Box(
            GlanceModifier
                .background(content)
                .cornerRadius(16.dp)
                .padding(horizontal = 14.dp, vertical = 8.dp)
                .semantics { contentDescription = context.getString(R.string.notify_widget_copy_code, code.code) }
                .clickable(actionRunCallback<CopyCodeAction>(actionParametersOf(CopyCodeAction.CODE_KEY to code.code))),
            contentAlignment = Alignment.Center,
        ) {
            Text(context.getString(R.string.set_copy), style = TextStyle(color = inverse, fontSize = 13.sp, fontWeight = FontWeight.Medium))
        }
    }
}

@Composable
private fun ThreadRow(row: WidgetModel.Row) {
    val context = LocalContext.current
    Row(
        GlanceModifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
            // The unread dot is only a picture: say it in words, and read the row as one thing.
            .semantics { contentDescription = rowDescription(context, row) }
            .clickable(actionStartActivity(threadIntent(LocalContext.current, row.threadId))),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(GlanceModifier.size(8.dp).background(if (row.unread) content else surface).cornerRadius(4.dp)) {}
        Spacer(GlanceModifier.width(8.dp))
        Column(GlanceModifier.defaultWeight()) {
            Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    row.title,
                    style = TextStyle(color = content, fontSize = 14.sp, fontWeight = if (row.unread) FontWeight.Bold else FontWeight.Medium),
                    maxLines = 1,
                    modifier = GlanceModifier.defaultWeight(),
                )
                Text(
                    TimeFormat.conversationTime(row.dateMillis, System.currentTimeMillis()),
                    style = TextStyle(color = muted, fontSize = 12.sp),
                    modifier = GlanceModifier.padding(start = 8.dp),
                )
            }
            if (row.text.isNotEmpty()) Text(row.text, style = TextStyle(color = muted, fontSize = 13.sp), maxLines = 1)
        }
    }
}

private fun rowDescription(context: Context, row: WidgetModel.Row): String = when {
    row.text.isEmpty() -> if (row.unread) context.getString(R.string.notify_widget_row_unread_title_only, row.title) else row.title
    row.unread -> context.getString(R.string.notify_widget_row_unread, row.title, row.text)
    else -> context.getString(R.string.notify_widget_row, row.title, row.text)
}

private fun threadIntent(context: Context, threadId: Long): Intent =
    Intent(context, MainActivity::class.java)
        .setAction(Notifier.ACTION_OPEN_THREAD)
        .putExtra(Notifier.EXTRA_THREAD_ID, threadId)
        // One pending intent per thread.
        .setData(Uri.parse("essage://thread/$threadId"))

private fun newMessageIntent(context: Context): Intent =
    Intent(context, MainActivity::class.java).setAction(Intent.ACTION_SENDTO).setData(Uri.parse("smsto:"))
