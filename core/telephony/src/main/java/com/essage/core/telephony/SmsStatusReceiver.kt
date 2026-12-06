package com.essage.core.telephony

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.provider.Telephony.Sms
import android.telephony.SmsMessage
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Receives sent and delivery results of outgoing SMS and updates the provider row. */
// Public: the manifest instantiates it by name.
class SmsStatusReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val messageId = intent.getLongExtra(EXTRA_MESSAGE_ID, -1L)
        if (messageId < 0) return
        val action = intent.action ?: return
        val result = resultCode
        val appContext = context.applicationContext
        val pending = goAsync()
        scope.launch {
            try {
                when (action) {
                    ACTION_SENT -> onSent(appContext, intent, messageId, result)
                    ACTION_DELIVERED -> onDelivered(appContext, intent, messageId)
                }
            } catch (e: RuntimeException) {
                Log.e(TAG, "Updating status of SMS $messageId failed", e)
            } finally {
                pending.finish()
            }
        }
    }

    private fun onSent(context: Context, intent: Intent, messageId: Long, result: Int) {
        val partCount = intent.getIntExtra(EXTRA_PART_COUNT, 1)
        val success = result == Activity.RESULT_OK
        if (!success) Log.w(TAG, "SMS $messageId part failed with result $result")
        val outcome = tracker(context).report(messageId, partCount, success)
        SmsStatusWriter.markSendResult(context, messageId, outcome)
    }

    private fun onDelivered(context: Context, intent: Intent, messageId: Long) {
        val pdu = intent.getByteArrayExtra(EXTRA_PDU) ?: return
        val format = intent.getStringExtra(EXTRA_FORMAT) ?: FORMAT_3GPP
        val report = SmsMessage.createFromPdu(pdu, format) ?: return
        val status = deliveryReportStatus(report.status, is3gpp2 = format == FORMAT_3GPP2)
        SmsStatusWriter.markDeliveryStatus(context, messageId, status)
    }

    companion object {
        const val ACTION_SENT = "com.essage.core.telephony.SMS_SENT"
        const val ACTION_DELIVERED = "com.essage.core.telephony.SMS_DELIVERED"
        const val EXTRA_MESSAGE_ID = "message_id"
        const val EXTRA_PART_INDEX = "part_index"
        const val EXTRA_PART_COUNT = "part_count"

        /** Extras the framework fills into the delivery intent. */
        private const val EXTRA_PDU = "pdu"
        private const val EXTRA_FORMAT = "format"
        private const val FORMAT_3GPP = "3gpp"
        private const val FORMAT_3GPP2 = "3gpp2"

        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        private const val PREFS = "sms_part_progress"

        @Volatile
        private var tracker: PartTracker? = null

        private fun tracker(context: Context): PartTracker =
            tracker ?: synchronized(this) {
                tracker ?: PartTracker(
                    PrefsPartProgressStore(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)),
                ).also { tracker = it }
            }
    }
}

/** [PartProgressStore] on SharedPreferences, so a killed process does not lose part counts. */
private class PrefsPartProgressStore(private val prefs: SharedPreferences) : PartProgressStore {

    override fun load(messageId: Long): PartProgress? {
        val raw = prefs.getString(messageId.toString(), null) ?: return null
        val (reported, failed) = raw.split(':').takeIf { it.size == 2 } ?: return null
        return PartProgress(reported.toIntOrNull() ?: return null, failed == "1")
    }

    override fun save(messageId: Long, progress: PartProgress) {
        // commit(): the receiver can be killed right after, and apply() may not have hit disk.
        prefs.edit().putString(messageId.toString(), "${progress.reported}:${if (progress.failed) 1 else 0}").commit()
    }

    override fun remove(messageId: Long) {
        prefs.edit().remove(messageId.toString()).commit()
    }
}

/** Provider writes for outgoing message state. Blocking. */
internal object SmsStatusWriter {

    fun markSendResult(context: Context, messageId: Long, outcome: SendOutcome) {
        val type = when (outcome) {
            SendOutcome.Pending -> return
            SendOutcome.Sent -> SmsType.SENT
            SendOutcome.Failed -> SmsType.FAILED
        }
        val values = ContentValues().apply {
            put(SmsColumns.TYPE, type)
            // A genuine result also clears the sweep's marker.
            put(StuckOutbox.ERROR_CODE_COLUMN, 0)
        }
        // Never turn a message that already failed (another part) back into "sent", except one
        // that only the startup sweep failed: its result was just late.
        val selection = if (type == SmsType.SENT) {
            SmsRules.sentUpdateSelection(SmsColumns.TYPE, StuckOutbox.ERROR_CODE_COLUMN)
        } else {
            null
        }
        update(context, messageId, values, selection)
    }

    fun markDeliveryStatus(context: Context, messageId: Long, status: Int) {
        val values = ContentValues().apply { put(SmsColumns.STATUS, status) }
        // A failed part keeps the whole message failed.
        update(context, messageId, values, "${SmsColumns.STATUS} != ${SmsStatus.FAILED}")
    }

    private fun update(context: Context, messageId: Long, values: ContentValues, selection: String?) {
        try {
            context.contentResolver.update(
                ContentUris.withAppendedId(Sms.CONTENT_URI, messageId),
                values,
                selection,
                null,
            )
        } catch (e: SecurityException) {
            Log.w(TAG, "No permission to update SMS $messageId", e)
        }
    }
}
