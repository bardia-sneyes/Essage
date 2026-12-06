package com.essage.core.telephony

import android.content.ContentValues
import android.content.Context
import android.provider.Telephony.Mms
import android.provider.Telephony.Sms
import android.util.Log

/**
 * If the system killed us mid-send, or a result never arrived, the row would say "sending"
 * forever; at startup, anything that has been in the outbox for a while is marked failed so it
 * can be retried.
 */
internal object StuckOutbox {
    private const val STALE_MILLIS = 10 * 60 * 1000L

    /** The provider's standard `error_code` column (Telephony.TextBasedSmsColumns.ERROR_CODE). */
    const val ERROR_CODE_COLUMN = "error_code"

    /**
     * Marks an SMS the sweep failed, as opposed to one the radio reported as failed: a genuine
     * "sent" result that turns up late may still correct it (see [SmsStatusWriter.markSendResult]).
     */
    const val SWEEP_ERROR_CODE = 0x5EE9

    fun sweep(context: Context) {
        val cutoff = System.currentTimeMillis() - STALE_MILLIS
        val resolver = context.contentResolver
        try {
            val where = "${SmsColumns.TYPE} IN (${SmsType.OUTBOX}, ${SmsType.QUEUED}) AND ${SmsColumns.DATE} < ?"
            val args = arrayOf(cutoff.toString())
            val failed = ContentValues().apply {
                put(SmsColumns.TYPE, SmsType.FAILED)
                put(ERROR_CODE_COLUMN, SWEEP_ERROR_CODE)
            }
            val sms = resolver.update(Sms.CONTENT_URI, failed, where, args)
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
