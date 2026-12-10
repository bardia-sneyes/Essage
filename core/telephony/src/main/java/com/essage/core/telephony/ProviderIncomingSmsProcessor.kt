package com.essage.core.telephony

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Telephony.Sms
import android.provider.Telephony.Threads
import android.telephony.SmsMessage
import android.telephony.SubscriptionManager
import android.util.Log

/** [IncomingSmsProcessor] that stores SMS_DELIVER messages in the provider inbox. */
internal class ProviderIncomingSmsProcessor(
    private val context: Context,
    private val onReceived: () -> Unit = {},
) : IncomingSmsProcessor {

    override fun process(intent: Intent): IncomingSms? {
        val messages: List<SmsMessage> = try {
            Sms.Intents.getMessagesFromIntent(intent)?.filterNotNull().orEmpty()
        } catch (e: RuntimeException) {
            Log.w(TAG, "Unreadable SMS_DELIVER intent", e)
            emptyList()
        }
        if (messages.isEmpty()) return null

        val parts = messages.map {
            SmsPart(
                // An operator message can come without a sender; keep it under a placeholder.
                address = it.displayOriginatingAddress.orEmpty().ifBlank { UNKNOWN_SENDER },
                body = it.displayMessageBody.orEmpty(),
                timestampMillis = it.timestampMillis,
            )
        }
        onReceived()
        val subscriptionId = subscriptionId(intent)
        // A single broadcast normally carries one sender; store every sender just in case.
        return joinParts(parts)
            .mapNotNull { store(it, messages[it.firstIndex], subscriptionId) }
            .firstOrNull()
    }

    private fun store(sms: JoinedSms, first: SmsMessage, subscriptionId: Int): IncomingSms? {
        val received = System.currentTimeMillis()
        // Class 0 is shown at once by the app; it is still kept in the inbox.
        val flash = first.messageClass == SmsMessage.MessageClass.CLASS_0
        return try {
            if (SmsRules.isReplaceType(first.protocolIdentifier)) {
                replaceEarlier(sms, first.protocolIdentifier, subscriptionId, received, flash)?.let { return it }
            }
            val threadId = Threads.getOrCreateThreadId(context, sms.address)
            val values = ContentValues().apply {
                put(SmsColumns.ADDRESS, sms.address)
                put(SmsColumns.BODY, sms.body)
                put(SmsColumns.DATE, received)
                put(SmsColumns.DATE_SENT, sms.timestampMillis)
                put(SmsColumns.READ, 0)
                put(SmsColumns.SEEN, 0)
                put(SmsColumns.TYPE, SmsType.INBOX)
                put(SmsColumns.SUBSCRIPTION_ID, subscriptionId)
                put(SmsColumns.THREAD_ID, threadId)
                put(SmsColumns.PROTOCOL, first.protocolIdentifier)
                put(SmsColumns.REPLY_PATH_PRESENT, if (first.isReplyPathPresent) 1 else 0)
                first.serviceCenterAddress?.let { put(SmsColumns.SERVICE_CENTER, it) }
            }
            val uri = context.contentResolver.insert(Sms.Inbox.CONTENT_URI, values) ?: return null
            IncomingSms(
                messageId = ContentUris.parseId(uri),
                threadId = threadId,
                address = sms.address,
                body = sms.body,
                dateMillis = received,
                subscriptionId = subscriptionId,
                isFlash = flash,
            )
        } catch (e: RuntimeException) {
            Log.e(TAG, "Storing incoming SMS failed", e)
            null
        }
    }

    /**
     * A replace-type message (TP-PID 0x41..0x47) takes the place of the latest earlier one from
     * the same sender with the same PID. Null when there is none, so the caller inserts it.
     */
    private fun replaceEarlier(sms: JoinedSms, pid: Int, subscriptionId: Int, received: Long, flash: Boolean): IncomingSms? {
        val resolver = context.contentResolver
        val earlier = resolver.queryList(
            uri = Sms.Inbox.CONTENT_URI,
            projection = arrayOf(SmsColumns.ID, SmsColumns.THREAD_ID),
            selection = "${SmsColumns.ADDRESS} = ? AND ${SmsColumns.PROTOCOL} = ? AND ${SmsColumns.TYPE} = ${SmsType.INBOX}",
            selectionArgs = arrayOf(sms.address, pid.toString()),
            sortOrder = "${SmsColumns.DATE} DESC LIMIT 1",
        ) { it.long(SmsColumns.ID) to it.long(SmsColumns.THREAD_ID) }.firstOrNull() ?: return null
        val (id, threadId) = earlier
        val values = ContentValues().apply {
            put(SmsColumns.BODY, sms.body)
            put(SmsColumns.DATE, received)
            put(SmsColumns.DATE_SENT, sms.timestampMillis)
            put(SmsColumns.READ, 0)
            put(SmsColumns.SEEN, 0)
            put(SmsColumns.SUBSCRIPTION_ID, subscriptionId)
        }
        val updated = resolver.update(Uri.withAppendedPath(Sms.CONTENT_URI, id.toString()), values, null, null)
        if (updated <= 0) return null
        return IncomingSms(
            messageId = id,
            threadId = threadId,
            address = sms.address,
            body = sms.body,
            dateMillis = received,
            subscriptionId = subscriptionId,
            isFlash = flash,
        )
    }

    private fun subscriptionId(intent: Intent): Int =
        intent.getIntExtra(
            SubscriptionManager.EXTRA_SUBSCRIPTION_INDEX,
            intent.getIntExtra(LEGACY_SUBSCRIPTION_EXTRA, -1),
        )

    private companion object {
        const val LEGACY_SUBSCRIPTION_EXTRA = "subscription"
        const val UNKNOWN_SENDER = "Unknown"
    }
}
