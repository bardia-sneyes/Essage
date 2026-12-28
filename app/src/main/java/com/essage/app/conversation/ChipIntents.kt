package com.essage.app.conversation

import android.app.SearchManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.CalendarContract
import androidx.core.net.toUri
import com.essage.app.R
import com.essage.app.util.copyPlain

/** Where a chip action ended up, for the screen's snackbar. */
sealed interface ChipOutcome {
    data object Launched : ChipOutcome
    data class Copied(val text: String) : ChipOutcome
    data class NoApp(val message: String) : ChipOutcome
}

/** Runs a [ChipAction]: copies, or hands over to the dialer, browser, mail or calendar app. The screen itself opens a [ChipAction.Movement]. */
fun performChip(context: Context, action: ChipAction): ChipOutcome {
    val intent = when (action) {
        is ChipAction.Copy -> {
            copyPlain(context, action.text, label = "text")
            return ChipOutcome.Copied(action.text)
        }
        is ChipAction.Movement -> return ChipOutcome.Launched
        is ChipAction.WebSearch -> Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, action.query)
        is ChipAction.OpenUrl -> Intent(Intent.ACTION_VIEW, action.url.toUri()).addCategory(Intent.CATEGORY_BROWSABLE)
        is ChipAction.Dial -> Intent(Intent.ACTION_DIAL, "tel:${action.number}".toUri())
        is ChipAction.Compose -> Intent(Intent.ACTION_SENDTO, "mailto:${action.address}".toUri())
        is ChipAction.AddEvent -> Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI)
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, action.beginMillis)
            .putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, action.allDay)
            .putExtra(CalendarContract.Events.TITLE, action.title)
            .putExtra(CalendarContract.Events.DESCRIPTION, action.description)
            .also { if (!action.allDay) it.putExtra(CalendarContract.EXTRA_EVENT_END_TIME, action.beginMillis + EVENT_LENGTH_MILLIS) }
    }
    return try {
        context.startActivity(intent)
        ChipOutcome.Launched
    } catch (e: ActivityNotFoundException) {
        // Nothing can handle it: at least keep the text.
        val text = when (action) {
            is ChipAction.WebSearch -> action.query.removePrefix("track ")
            is ChipAction.OpenUrl -> action.url
            is ChipAction.Dial -> action.number
            is ChipAction.Compose -> action.address
            is ChipAction.AddEvent -> action.label
            is ChipAction.Copy -> action.text
            is ChipAction.Movement -> action.label
        }
        copyPlain(context, text, label = "text")
        ChipOutcome.NoApp(context.getString(R.string.conv_chip_no_app))
    }
}

private const val EVENT_LENGTH_MILLIS = 60L * 60 * 1000
