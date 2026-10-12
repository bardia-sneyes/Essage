package com.essage.core.telephony

import android.content.ContentResolver
import android.database.ContentObserver
import android.database.Cursor
import android.net.Uri
import android.os.Handler
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

internal const val TAG = "EssageTelephony"

private const val CHANGE_DEBOUNCE_MILLIS = 150L

/** URIs whose changes should refresh message and thread lists. */
internal val messageStoreUris: List<Uri> = listOf(
    Uri.parse(ProviderUris.MMS_SMS),
    Uri.parse(ProviderUris.SMS),
    Uri.parse(ProviderUris.MMS),
)

/**
 * Runs [query] on IO immediately, then again (debounced) every time one of [uris] or their
 * descendants change. Identical consecutive results are dropped.
 */
@OptIn(FlowPreview::class)
internal fun <T> providerFlow(
    resolver: ContentResolver,
    uris: List<Uri>,
    query: () -> T,
): Flow<T> = callbackFlow {
    val observer = object : ContentObserver(null as Handler?) {
        override fun onChange(selfChange: Boolean) {
            trySend(false)
        }
    }
    uris.forEach { uri ->
        try {
            resolver.registerContentObserver(uri, true, observer)
        } catch (e: SecurityException) {
            Log.w(TAG, "Cannot observe $uri", e)
        }
    }
    // Registered before the first query so no change is missed.
    trySend(true)
    awaitClose { resolver.unregisterContentObserver(observer) }
}
    .debounce { initial -> if (initial) 0L else CHANGE_DEBOUNCE_MILLIS }
    .conflate()
    .map { query() }
    .distinctUntilChanged()
    .flowOn(Dispatchers.IO)

/** Queries and maps every row, returning an empty list for a null cursor or missing permission. */
internal inline fun <T> ContentResolver.queryList(
    uri: Uri,
    projection: Array<String>?,
    selection: String? = null,
    selectionArgs: Array<String>? = null,
    sortOrder: String? = null,
    mapRow: (Cursor) -> T?,
): List<T> = try {
    query(uri, projection, selection, selectionArgs, sortOrder)?.use { cursor ->
        val result = ArrayList<T>(cursor.count.coerceAtLeast(0))
        while (cursor.moveToNext()) {
            mapRow(cursor)?.let(result::add)
        }
        result
    } ?: emptyList()
} catch (e: SecurityException) {
    Log.w(TAG, "No permission to query $uri", e)
    emptyList()
} catch (e: android.database.SQLException) {
    // OEM providers differ; a missing column must not take the screen down.
    Log.w(TAG, "Query on $uri failed", e)
    emptyList()
} catch (e: IllegalArgumentException) {
    Log.w(TAG, "Query on $uri rejected", e)
    emptyList()
}

internal fun Cursor.string(column: String): String? {
    val index = getColumnIndex(column)
    return if (index < 0 || isNull(index)) null else getString(index)
}

internal fun Cursor.long(column: String, default: Long = 0L): Long {
    val index = getColumnIndex(column)
    return if (index < 0 || isNull(index)) default else getLong(index)
}

internal fun Cursor.int(column: String, default: Int = 0): Int {
    val index = getColumnIndex(column)
    return if (index < 0 || isNull(index)) default else getInt(index)
}
