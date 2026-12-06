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
 * Makes Persian and Arabic spellings of the same text match: Arabic yeh and kaf become the
 * Persian letters, Persian and Arabic digits become ASCII, and zero-width non-joiners (which
 * people type or skip at will) are dropped. Pure, so it is JVM-tested.
 */
internal object SearchFold {
    private const val ZWNJ = '\u200C'
    private const val ARABIC_YEH = '\u064A'
    private const val PERSIAN_YEH = '\u06CC'
    private const val ARABIC_KAF = '\u0643'
    private const val PERSIAN_KAF = '\u06A9'
    private const val ARABIC_INDIC_ZERO = '\u0660'
    private const val PERSIAN_ZERO = '\u06F0'

    /** The text with every variant replaced by its canonical form and ZWNJ removed. */
    fun fold(text: String): String = buildString(text.length) {
        for (c in text) {
            when (c) {
                ZWNJ -> Unit
                ARABIC_YEH -> append(PERSIAN_YEH)
                ARABIC_KAF -> append(PERSIAN_KAF)
                in ARABIC_INDIC_ZERO..(ARABIC_INDIC_ZERO + 9) -> append('0' + (c - ARABIC_INDIC_ZERO))
                in PERSIAN_ZERO..(PERSIAN_ZERO + 9) -> append('0' + (c - PERSIAN_ZERO))
                else -> append(c)
            }
        }
    }

    /**
     * SQL that gives [column] the same folding as [fold], so `LIKE` on it matches every spelling.
     * Only the replacements the (folded) [foldedQuery] can be affected by are included, to keep the
     * scan cheap: letters matter only for queries with yeh or kaf, digits only for queries with digits.
     */
    fun columnExpression(column: String, foldedQuery: String): String {
        var expr = "REPLACE($column, '$ZWNJ', '')"
        if (foldedQuery.any { it == PERSIAN_YEH }) expr = "REPLACE($expr, '$ARABIC_YEH', '$PERSIAN_YEH')"
        if (foldedQuery.any { it == PERSIAN_KAF }) expr = "REPLACE($expr, '$ARABIC_KAF', '$PERSIAN_KAF')"
        if (foldedQuery.any { it in '0'..'9' }) {
            for (digit in 0..9) {
                expr = "REPLACE($expr, '${ARABIC_INDIC_ZERO + digit}', '$digit')"
                expr = "REPLACE($expr, '${PERSIAN_ZERO + digit}', '$digit')"
            }
        }
        return expr
    }
}

/**
 * Message search over the Telephony provider. Blocking; the repository calls it on IO.
 * Each query asks the provider for at most [limit] rows and reads no more than that.
 */
internal class ProviderSearch(private val resolver: ContentResolver) {

    fun search(query: String, limit: Int): List<Message> {
        val folded = SearchFold.fold(query.trim())
        if (folded.isEmpty()) return emptyList()
        // Folding runs SQL functions over the columns; a provider that rejects them still gets plain matching.
        return searchWith(folded, limit, fold = true) ?: searchWith(query.trim(), limit, fold = false).orEmpty()
    }

    /** Null when the provider rejected a query (so the caller can retry another way). */
    private fun searchWith(text: String, limit: Int, fold: Boolean): List<Message>? {
        val pattern = LikePattern.contains(text)
        val sms = searchSms(pattern, limit, bodyExpression(SmsColumns.BODY, text, fold)) ?: return null
        val mms = searchMms(pattern, limit, bodyExpression(MmsPartColumns.TEXT, text, fold)) ?: return null
        return (sms + mms).sortedByDescending { it.dateMillis }.take(limit)
    }

    private fun bodyExpression(column: String, text: String, fold: Boolean): String =
        if (fold) SearchFold.columnExpression(column, text) else column

    private fun searchSms(pattern: String, limit: Int, body: String): List<Message>? = queryUpTo(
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
        selection = "$body LIKE ? ${LikePattern.ESCAPE_CLAUSE}",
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
    private fun searchMms(pattern: String, limit: Int, text: String): List<Message>? {
        val texts = LinkedHashMap<Long, MutableList<String>>()
        queryUpTo(
            uri = ProviderUris.MMS_PART.toUri(),
            projection = arrayOf(MmsPartColumns.MESSAGE_ID, MmsPartColumns.TEXT),
            selection = "${MmsPartColumns.CONTENT_TYPE} = ? AND $text LIKE ? ${LikePattern.ESCAPE_CLAUSE}",
            args = arrayOf(MmsPartColumns.TEXT_PLAIN, pattern),
            sortOrder = "${MmsPartColumns.MESSAGE_ID} DESC",
            limit = limit * 2,
        ) { c ->
            val partText = c.string(MmsPartColumns.TEXT) ?: return@queryUpTo null
            texts.getOrPut(c.long(MmsPartColumns.MESSAGE_ID)) { mutableListOf() } += partText
        } ?: return null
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
        ) { c -> c.long(SmsColumns.ID) to c.long(SmsColumns.DATE) }?.firstOrNull()
        val mms = queryUpTo(
            uri = Mms.Inbox.CONTENT_URI,
            projection = arrayOf(MmsColumns.ID, MmsColumns.DATE),
            selection = "${MmsColumns.THREAD_ID} = ?",
            args = args,
            sortOrder = "${MmsColumns.DATE} DESC",
            limit = 1,
        ) { c -> c.long(MmsColumns.ID) to mmsDateToMillis(c.long(MmsColumns.DATE)) }?.firstOrNull()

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

    /** Up to [limit] mapped rows; null when the provider rejected the query. */
    private inline fun <T> queryUpTo(
        uri: Uri,
        projection: Array<String>,
        selection: String,
        args: Array<String>,
        sortOrder: String?,
        limit: Int,
        mapRow: (Cursor) -> T?,
    ): List<T>? = try {
        resolver.openCursor(uri, projection, selection, args, sortOrder, limit)?.use { cursor ->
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
        // Some OEM providers reject the ESCAPE clause, a function or a column.
        Log.w(TAG, "Search query rejected by $uri", e)
        null
    } catch (e: android.database.SQLException) {
        Log.w(TAG, "Search query failed on $uri", e)
        null
    }
}
