package com.essage.core.telephony

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.provider.Telephony.Sms
import android.provider.Telephony.Threads
import android.telephony.SmsMessage
import android.telephony.SubscriptionManager
import android.util.Log

/** [IncomingSmsProcessor] that stores SMS_DELIVER messages in the provider inbox. */
internal class ProviderIncomingSmsProcessor(private val context: Context) : IncomingSmsProcessor {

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
        val subscriptionId = subscriptionId(intent)
        // A single broadcast normally carries one sender; store every sender just in case.
        return joinParts(parts)
            .mapNotNull { store(it, messages[it.firstIndex], subscriptionId) }
            .firstOrNull()
    }

    private fun store(sms: JoinedSms, first: SmsMessage, subscriptionId: Int): IncomingSms? {
        val received = System.currentTimeMillis()
        return try {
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
            )
        } catch (e: RuntimeException) {
            Log.e(TAG, "Storing incoming SMS failed", e)
            null
        }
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
