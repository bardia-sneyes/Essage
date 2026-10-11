package com.essage.core.telephony

import android.content.ContentValues
import android.content.Context
import android.provider.Telephony.Mms
import android.provider.Telephony.Sms
import android.util.Log

/**
 * Sent results only reach us while the process that sent the message is alive (part tracking
 * is in memory). If the system killed us mid-send, the row would say "sending" forever; at
 * startup, anything that has been in the outbox for a while is marked failed so it can be retried.
 */
internal object StuckOutbox {
    private const val STALE_MILLIS = 10 * 60 * 1000L

    fun sweep(context: Context) {
        val cutoff = System.currentTimeMillis() - STALE_MILLIS
        val resolver = context.contentResolver
        try {
            val sms = resolver.update(
                Sms.CONTENT_URI,
                ContentValues().apply { put(SmsColumns.TYPE, SmsType.FAILED) },
                "${SmsColumns.TYPE} IN (${SmsType.OUTBOX}, ${SmsType.QUEUED}) AND ${SmsColumns.DATE} < ?",
                arrayOf(cutoff.toString()),
            )
            val mms = resolver.update(
                Mms.CONTENT_URI,
                ContentValues().apply { put(MmsColumns.MESSAGE_BOX, MmsBox.FAILED) },
                "${MmsColumns.MESSAGE_BOX} = ${MmsBox.OUTBOX} AND ${MmsColumns.DATE} < ?",
                arrayOf((cutoff / 1000L).toString()),
            )
            if (sms + mms > 0) Log.i(TAG, "Marked $sms SMS and $mms MMS stuck in the outbox as failed")
        } catch (e: RuntimeException) {
            Log.w(TAG, "Outbox sweep failed", e)
        }
    }
}
