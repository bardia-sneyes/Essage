package com.essage.core.telephony

import android.content.ContentResolver
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.provider.Telephony.Mms
import android.provider.Telephony.Sms
import android.util.Log
import androidx.core.net.toUri

/** Builds `LIKE` patterns that match user text literally. Pure, so it is JVM-tested. */
internal object LikePattern {
    const val ESCAPE_CHAR = '\\'

    /** SQL fragment to put after `column LIKE ?`. */
    const val ESCAPE_CLAUSE = "ESCAPE '\\'"

    /** Escapes the escape character itself and the two LIKE wildcards. */
    fun escape(text: String): String = buildString(text.length + 4) {
        text.forEach { c ->
            if (c == ESCAPE_CHAR || c == '%' || c == '_') append(ESCAPE_CHAR)
            append(c)
        }
    }

    /** "contains" pattern: the escaped text between two `%`. */
    fun contains(text: String): String = "%" + escape(text) + "%"
}

/**
 * Message search over the Telephony provider. Blocking; the repository calls it on IO.
 * Reads stop once [limit] rows are mapped, without relying on a provider-specific LIMIT clause.
 */
internal class ProviderSearch(private val resolver: ContentResolver) {

    fun search(query: String, limit: Int): List<Message> {
        val pattern = LikePattern.contains(query.trim())
        return (searchSms(pattern, limit) + searchMms(pattern, limit))
            .sortedByDescending { it.dateMillis }
            .take(limit)
    }

    private fun searchSms(pattern: String, limit: Int): List<Message> = queryUpTo(
        uri = Sms.CONTENT_URI,
        projection = arrayOf(
            SmsColumns.ID,
            SmsColumns.THREAD_ID,
            SmsColumns.ADDRESS,
            SmsColumns.BODY,
            SmsColumns.DATE,
            SmsColumns.TYPE,
            SmsColumns.STATUS,
            SmsColumns.READ,
            SmsColumns.SUBSCRIPTION_ID,
        ),
        selection = "${SmsColumns.BODY} LIKE ? ${LikePattern.ESCAPE_CLAUSE}",
        args = arrayOf(pattern),
        sortOrder = "${SmsColumns.DATE} DESC",
        limit = limit,
    ) { c ->
        val type = c.int(SmsColumns.TYPE)
        Message(
            id = c.long(SmsColumns.ID),
            threadId = c.long(SmsColumns.THREAD_ID),
            address = c.string(SmsColumns.ADDRESS).orEmpty(),
            body = c.string(SmsColumns.BODY).orEmpty(),
            dateMillis = c.long(SmsColumns.DATE),
            direction = smsDirection(type),
            status = smsMessageStatus(type, c.int(SmsColumns.STATUS, SmsStatus.NONE)),
            read = c.int(SmsColumns.READ) != 0,
            isMms = false,
            subscriptionId = c.int(SmsColumns.SUBSCRIPTION_ID, -1),
        )
    }

    /** Text parts first (the only place MMS text lives), then the messages they belong to. */
    private fun searchMms(pattern: String, limit: Int): List<Message> {
        val texts = LinkedHashMap<Long, MutableList<String>>()
        queryUpTo(
            uri = ProviderUris.MMS_PART.toUri(),
            projection = arrayOf(MmsPartColumns.MESSAGE_ID, MmsPartColumns.TEXT),
            selection = "${MmsPartColumns.CONTENT_TYPE} = ? AND ${MmsPartColumns.TEXT} LIKE ? ${LikePattern.ESCAPE_CLAUSE}",
            args = arrayOf(MmsPartColumns.TEXT_PLAIN, pattern),
            sortOrder = "${MmsPartColumns.MESSAGE_ID} DESC",
            limit = limit * 2,
        ) { c ->
            val text = c.string(MmsPartColumns.TEXT) ?: return@queryUpTo null
            texts.getOrPut(c.long(MmsPartColumns.MESSAGE_ID)) { mutableListOf() } += text
        }
        if (texts.isEmpty()) return emptyList()

        val ids = texts.keys.take(limit)
        val placeholders = ids.joinToString(",") { "?" }
        return queryUpTo(
            uri = Mms.CONTENT_URI,
            projection = arrayOf(
                MmsColumns.ID,
                MmsColumns.THREAD_ID,
                MmsColumns.DATE,
                MmsColumns.MESSAGE_BOX,
                MmsColumns.READ,
                MmsColumns.SUBSCRIPTION_ID,
                MmsColumns.STATUS,
            ),
            selection = "${MmsColumns.ID} IN ($placeholders)",
            args = ids.map { it.toString() }.toTypedArray(),
            sortOrder = null,
            limit = limit,
        ) { c ->
            val id = c.long(MmsColumns.ID)
            val box = c.int(MmsColumns.MESSAGE_BOX)
            Message(
                id = id,
                threadId = c.long(MmsColumns.THREAD_ID),
                // The sender lives in a per-message addr table; results only need the thread.
                address = "",
                body = texts[id].orEmpty().joinToString("\n"),
                dateMillis = mmsDateToMillis(c.long(MmsColumns.DATE)),
                direction = mmsDirection(box),
                status = mmsMessageStatus(box, c.int(MmsColumns.STATUS)),
                read = c.int(MmsColumns.READ) != 0,
                isMms = true,
                subscriptionId = c.int(MmsColumns.SUBSCRIPTION_ID, -1),
            )
        }
    }

    /** Sets read = 0 on the newest incoming SMS or MMS of the thread, whichever is newer. */
    fun markNewestIncomingUnread(threadId: Long) {
        val args = arrayOf(threadId.toString())
        val sms = queryUpTo(
            uri = Sms.Inbox.CONTENT_URI,
            projection = arrayOf(SmsColumns.ID, SmsColumns.DATE),
            selection = "${SmsColumns.THREAD_ID} = ?",
            args = args,
            sortOrder = "${SmsColumns.DATE} DESC",
            limit = 1,
        ) { c -> c.long(SmsColumns.ID) to c.long(SmsColumns.DATE) }.firstOrNull()
        val mms = queryUpTo(
            uri = Mms.Inbox.CONTENT_URI,
            projection = arrayOf(MmsColumns.ID, MmsColumns.DATE),
            selection = "${MmsColumns.THREAD_ID} = ?",
            args = args,
            sortOrder = "${MmsColumns.DATE} DESC",
            limit = 1,
        ) { c -> c.long(MmsColumns.ID) to mmsDateToMillis(c.long(MmsColumns.DATE)) }.firstOrNull()

        val target = when {
            mms != null && (sms == null || mms.second > sms.second) ->
                Uri.withAppendedPath(Mms.CONTENT_URI, mms.first.toString())
            sms != null -> Uri.withAppendedPath(Sms.CONTENT_URI, sms.first.toString())
            else -> return
        }
        try {
            resolver.update(target, ContentValues().apply { put(SmsColumns.READ, 0) }, null, null)
        } catch (e: SecurityException) {
            Log.w(TAG, "No permission to mark unread", e)
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Mark unread failed", e)
        }
    }

    private inline fun <T> queryUpTo(
        uri: Uri,
        projection: Array<String>,
        selection: String,
        args: Array<String>,
        sortOrder: String?,
        limit: Int,
        mapRow: (Cursor) -> T?,
    ): List<T> = try {
        resolver.query(uri, projection, selection, args, sortOrder)?.use { cursor ->
            val out = ArrayList<T>(minOf(limit, cursor.count.coerceAtLeast(0)))
            while (out.size < limit && cursor.moveToNext()) {
                mapRow(cursor)?.let(out::add)
            }
            out
        } ?: emptyList()
    } catch (e: SecurityException) {
        Log.w(TAG, "No permission to search $uri", e)
        emptyList()
    } catch (e: IllegalArgumentException) {
        // Some OEM providers reject the ESCAPE clause or a column; search degrades to nothing.
        Log.w(TAG, "Search query rejected by $uri", e)
        emptyList()
    }
}
