package com.essage.core.telephony

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.provider.ContactsContract
import android.util.Log
import java.util.concurrent.ConcurrentHashMap

/**
 * Resolves addresses to contact names and photos, cached in memory and invalidated when
 * contacts change. Works without READ_CONTACTS (returns bare addresses, uncached).
 * Blocking; call off the main thread.
 */
internal class ContactLookup(private val context: Context) {

    private val cache = ConcurrentHashMap<String, Recipient>()

    private val contactsObserver = object : ContentObserver(null as Handler?) {
        override fun onChange(selfChange: Boolean) {
            cache.clear()
        }
    }

    init {
        try {
            context.contentResolver.registerContentObserver(
                ContactsContract.Contacts.CONTENT_URI,
                true,
                contactsObserver,
            )
        } catch (e: SecurityException) {
            Log.w(TAG, "Cannot observe contacts", e)
        }
    }

    fun lookup(address: String): Recipient {
        cache[address]?.let { return it }
        if (address.isBlank() || isAlphanumericAddress(address)) {
            return Recipient(address, null, null).also { cache[address] = it }
        }
        if (!hasContactsPermission()) return Recipient(address, null, null)
        return query(address)?.also { cache[address] = it } ?: Recipient(address, null, null)
    }

    private fun query(address: String): Recipient? {
        val uri = Uri.withAppendedPath(
            ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
            Uri.encode(address),
        )
        return try {
            context.contentResolver.query(
                uri,
                arrayOf(PhoneLookupColumns.DISPLAY_NAME, PhoneLookupColumns.PHOTO_THUMBNAIL_URI),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    Recipient(
                        address = address,
                        displayName = cursor.string(PhoneLookupColumns.DISPLAY_NAME),
                        photoUri = cursor.string(PhoneLookupColumns.PHOTO_THUMBNAIL_URI),
                    )
                } else {
                    Recipient(address, null, null)
                }
            }
        } catch (e: SecurityException) {
            null
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Contact lookup failed", e)
            null
        }
    }

    private fun hasContactsPermission(): Boolean =
        context.checkSelfPermission(Manifest.permission.READ_CONTACTS) ==
            PackageManager.PERMISSION_GRANTED
}
