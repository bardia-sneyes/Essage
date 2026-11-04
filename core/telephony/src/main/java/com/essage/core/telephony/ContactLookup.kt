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

    /**
     * The last [TAIL_DIGITS] digits of every number saved in contacts, or null until read. The
     * platform matches numbers on such a tail, so a number whose tail is not here has no contact
     * and needs no lookup query of its own: a big inbox of unknown senders resolves in one query.
     */
    @Volatile private var savedTails: Set<String>? = null

    private val contactsObserver = object : ContentObserver(null as Handler?) {
        override fun onChange(selfChange: Boolean) {
            savedTails = null
            cache.clear()
        }
    }

    @Volatile private var observing = false

    /** Forgets every name and saved number now (a caller that saw contacts change, before it reads again). */
    fun invalidate() {
        savedTails = null
        cache.clear()
    }

    init {
        observeContacts()
    }

    /** Watches contacts for changes; retried on lookups until contacts may be read. */
    private fun observeContacts() {
        if (observing) return
        synchronized(this) {
            if (observing) return
            try {
                context.contentResolver.registerContentObserver(
                    ContactsContract.Contacts.CONTENT_URI,
                    true,
                    contactsObserver,
                )
                observing = true
            } catch (e: SecurityException) {
                Log.w(TAG, "Cannot observe contacts", e)
            }
        }
    }

    fun lookup(address: String): Recipient {
        cache[address]?.let { return it }
        if (address.isBlank() || isAlphanumericAddress(address)) {
            return Recipient(address, null, null).also { cache[address] = it }
        }
        if (!hasContactsPermission()) return Recipient(address, null, null)
        observeContacts()
        val tail = tailOf(address)
        val tails = savedTails ?: readSavedTails()?.also { savedTails = it }
        if (tail != null && tails != null && tail !in tails) {
            return Recipient(address, null, null).also { cache[address] = it }
        }
        return query(address)?.also { cache[address] = it } ?: Recipient(address, null, null)
    }

    /** Tails of all saved numbers in one query; null when they can't be read (then every lookup queries). */
    private fun readSavedTails(): Set<String>? = try {
        context.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER, ContactsContract.CommonDataKinds.Phone.NORMALIZED_NUMBER),
            null,
            null,
            null,
        )?.use { cursor ->
            val tails = HashSet<String>(cursor.count * 2)
            while (cursor.moveToNext()) {
                for (column in 0..1) {
                    if (!cursor.isNull(column)) tailOf(cursor.getString(column))?.let(tails::add)
                }
            }
            tails
        }
    } catch (e: SecurityException) {
        null
    } catch (e: IllegalArgumentException) {
        Log.w(TAG, "Reading contact numbers failed", e)
        null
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

/** Digits compared at the end of two phone numbers, the way the platform's lookup matches them. */
private const val TAIL_DIGITS = 7

/**
 * The last [TAIL_DIGITS] digits of [number] (any script's digits, as ASCII), or null when it has
 * fewer: short codes always go through the real lookup.
 */
internal fun tailOf(number: String): String? {
    val digits = StringBuilder(TAIL_DIGITS)
    for (i in number.indices.reversed()) {
        val ch = number[i]
        if (Character.isDigit(ch)) {
            digits.append(Character.forDigit(Character.digit(ch, 10), 10))
            if (digits.length == TAIL_DIGITS) return digits.reverse().toString()
        }
    }
    return null
}
