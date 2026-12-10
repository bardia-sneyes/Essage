package com.essage.core.telephony

import android.Manifest
import android.app.PendingIntent
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Telephony.Sms
import android.provider.Telephony.Threads
import android.telephony.SmsManager
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * [SmsSender] that stores the message in the outbox, then hands it to [SmsManager] with sent
 * and delivery callbacks routed to [SmsStatusReceiver].
 */
internal class SmsManagerSender(
    private val context: Context,
    private val options: TelephonyOptions,
    private val sims: SubscriptionSimCards,
    private val outbox: Outbox,
) : SmsSender {

    override suspend fun send(address: String, body: String, subscriptionId: Int): Long =
        withContext(Dispatchers.IO) {
            require(address.isNotBlank()) { "Empty address" }
            require(body.isNotEmpty()) { "Empty body" }
            // Record the SIM the message really goes out on, not "unknown" for the default one.
            val sim = SmsRules.effectiveSubscriptionId(
                subscriptionId,
                sims.defaultSmsSubscriptionId(),
                if (subscriptionId >= 0) emptyList() else sims.active().map { it.subscriptionId },
            )

            val threadId = Threads.getOrCreateThreadId(context, address)
            val now = System.currentTimeMillis()
            val values = ContentValues().apply {
                put(SmsColumns.ADDRESS, address)
                put(SmsColumns.BODY, body)
                put(SmsColumns.DATE, now)
                // When it went to the radio: the outbox times the answer from here.
                put(SmsColumns.DATE_SENT, now)
                put(SmsColumns.READ, 1)
                put(SmsColumns.SEEN, 1)
                put(SmsColumns.TYPE, SmsType.OUTBOX)
                put(SmsColumns.STATUS, SmsStatus.NONE)
                put(SmsColumns.THREAD_ID, threadId)
                put(SmsColumns.SUBSCRIPTION_ID, sim)
            }
            val uri = context.contentResolver.insert(Sms.CONTENT_URI, values)
                ?: error("Could not write message to the outbox")
            val messageId = ContentUris.parseId(uri)

            try {
                handOff(messageId, address, body, sim)
            } catch (e: RuntimeException) {
                Log.e(TAG, "Sending SMS $messageId failed", e)
                SmsStatusWriter.markSendResult(context, messageId, SendOutcome.Failed)
            }
            outbox.changed()
            messageId
        }

    /** Gives a stored message to the radio, with sent and delivery callbacks. Throws when it can't. */
    fun handOff(messageId: Long, address: String, body: String, subscriptionId: Int) {
        // The default SMS role grants SEND_SMS, but it can be revoked; fail the message instead of crashing.
        if (context.checkSelfPermission(Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
            throw SecurityException("SEND_SMS not granted")
        }
        val manager = smsManager(subscriptionId)
        val parts = manager.divideMessage(body)
        val count = parts.size.coerceAtLeast(1)
        val sentIntents = ArrayList<PendingIntent>(count)
        val deliveryIntents = ArrayList<PendingIntent>(count)
        for (part in 0 until count) {
            sentIntents += statusIntent(SmsStatusReceiver.ACTION_SENT, messageId, part, count)
            if (options.deliveryReports) {
                deliveryIntents += statusIntent(SmsStatusReceiver.ACTION_DELIVERED, messageId, part, count)
            }
        }
        val delivery = deliveryIntents.takeIf { it.isNotEmpty() }
        if (parts.size <= 1) {
            manager.sendTextMessage(address, null, body, sentIntents[0], delivery?.get(0))
        } else {
            manager.sendMultipartTextMessage(address, null, parts, sentIntents, delivery)
        }
    }

    private fun statusIntent(action: String, messageId: Long, part: Int, count: Int): PendingIntent {
        val intent = Intent(context, SmsStatusReceiver::class.java)
            .setAction(action)
            // Unique data keeps each part's PendingIntent distinct.
            .setData(statusUri(messageId, part))
            .putExtra(SmsStatusReceiver.EXTRA_MESSAGE_ID, messageId)
            .putExtra(SmsStatusReceiver.EXTRA_PART_INDEX, part)
            .putExtra(SmsStatusReceiver.EXTRA_PART_COUNT, count)
        // The delivery report PDU arrives as fill-in extras, which needs a mutable intent.
        // Safe here: the intent is explicit and the receiver is not exported.
        val mutability = if (action == SmsStatusReceiver.ACTION_DELIVERED) {
            PendingIntent.FLAG_MUTABLE
        } else {
            PendingIntent.FLAG_IMMUTABLE
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode(messageId, part, action),
            intent,
            mutability or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    private fun statusUri(messageId: Long, part: Int): Uri =
        ContentUris.withAppendedId(Sms.CONTENT_URI, messageId).buildUpon()
            .appendPath(part.toString())
            .build()

    private fun requestCode(messageId: Long, part: Int, action: String): Int =
        ((messageId * MAX_TRACKED_PARTS + part) * 2 +
            if (action == SmsStatusReceiver.ACTION_DELIVERED) 1 else 0).toInt()

    private fun smsManager(subscriptionId: Int): SmsManager = smsManagerFor(context, subscriptionId)

    private companion object {
        const val MAX_TRACKED_PARTS = 64L
    }
}
