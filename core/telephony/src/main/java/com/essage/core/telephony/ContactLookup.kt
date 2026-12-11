package com.essage.core.telephony

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.database.Cursor
import android.net.Uri
import android.os.Handler
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.telephony.PhoneNumberUtils
import android.util.Log
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Resolves addresses to contact names and photos, cached in memory and refreshed when contacts
 * change. Works without READ_CONTACTS (returns bare addresses, uncached).
 * Blocking; call off the main thread.
 */
internal class ContactLookup(private val context: Context) {

    private val cache = ConcurrentHashMap<String, Recipient>()

    /**
     * Every number saved in contacts with its contact's name and photo, grouped by the last
     * [TAIL_DIGITS] digits, or null until read. One query reads it all, so a big inbox resolves
     * without a query per sender: a number whose tail is not here has no contact, and one whose
     * tail is gets its name from the matching entry. Replaced as a whole when contacts change, so
     * until the new copy is read the old names stay in use.
     */
    @Volatile private var saved: Map<String, List<SavedNumber>>? = null

    /** Contacts changed (or may now be readable) since [saved] was read. */
    @Volatile private var stale = true

    private val reloadLock = ReentrantLock()

    private val contactsObserver = object : ContentObserver(null as Handler?) {
        override fun onChange(selfChange: Boolean) {
            stale = true
        }
    }

    @Volatile private var observing = false

    /** Reads contacts again now (a caller that saw them change, before it looks names up again). */
    fun invalidate() {
        stale = true
        reloadIfStale()
    }

    /**
     * Call after the contacts permission was granted or revoked: tries to watch contacts again and
     * reads them at the next lookup. Cheap and safe on any thread.
     */
    fun permissionChanged() {
        observing = false
        stale = true
        observeContacts()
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
                context.contentResolver.unregisterContentObserver(contactsObserver)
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

    /** Re-reads contacts if they changed; names already cached stay in use until the new copy is in. */
    private fun reloadIfStale() {
        if (!stale || !hasContactsPermission()) return
        reloadLock.withLock {
            if (!stale) return
            stale = false
            val fresh = readSavedNumbers()
            if (fresh == null && saved != null) {
                // Could not read now: keep what we have, try again next time.
                stale = true
                return
            }
            saved = fresh
            cache.clear()
        }
    }

    /** The business an address is listed as (see [MessagesRepository.useBrands]). */
    @Volatile var brands: (address: String) -> Brand? = { null }

    /** [address] with its contact's name, or else the business it is listed as. A contact always wins. */
    fun lookup(address: String): Recipient {
        // Looked up each time, not cached, so turning business names on or off needs no clearing here.
        val contact = contactOf(address)
        return if (contact.displayName != null) contact else brands(address)?.let { contact.copy(brand = it) } ?: contact
    }

    private fun contactOf(address: String): Recipient {
        if (address.isBlank() || isAlphanumericAddress(address)) {
            return cache.getOrPut(address) { Recipient(address, null, null) }
        }
        if (!hasContactsPermission()) return Recipient(address, null, null)
        observeContacts()
        reloadIfStale()
        cache[address]?.let { return it }
        val tail = tailOf(address)
        val index = saved
        if (tail != null && index != null) {
            val candidates = index[tail]
                ?: return Recipient(address, null, null).also { cache[address] = it }
            candidates.firstOrNull { it.name != null && numbersMatch(address, it) }?.let { hit ->
                return Recipient(address, hit.name, hit.photoUri).also { cache[address] = it }
            }
        }
        return query(address)?.also { cache[address] = it } ?: Recipient(address, null, null)
    }

    private fun numbersMatch(address: String, saved: SavedNumber): Boolean =
        PhoneNumberUtils.compare(address, saved.number) ||
            (saved.normalized != null && PhoneNumberUtils.compare(address, saved.normalized))

    /** All saved numbers in one query; null when they can't be read (then every lookup queries). */
    private fun readSavedNumbers(): Map<String, List<SavedNumber>>? = try {
        context.contentResolver.query(
            Phone.CONTENT_URI,
            arrayOf(Phone.NUMBER, Phone.NORMALIZED_NUMBER, Phone.DISPLAY_NAME, Phone.PHOTO_THUMBNAIL_URI),
            null,
            null,
            null,
        )?.use { cursor ->
            val rows = ArrayList<SavedNumber>(cursor.count.coerceAtLeast(0))
            while (cursor.moveToNext()) {
                val number = cursor.getStringOrNull(0) ?: continue
                rows += SavedNumber(number, cursor.getStringOrNull(1), cursor.getStringOrNull(2), cursor.getStringOrNull(3))
            }
            indexByTail(rows)
        }
    } catch (e: SecurityException) {
        null
    } catch (e: IllegalArgumentException) {
        Log.w(TAG, "Reading contact numbers failed", e)
        null
    }

    private fun Cursor.getStringOrNull(column: Int): String? = if (isNull(column)) null else getString(column)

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

/** One phone number saved in a contact. */
internal class SavedNumber(
    val number: String,
    val normalized: String?,
    val name: String?,
    val photoUri: String?,
)

/** Saved numbers grouped by the [tailOf] of their written and normalised forms. Pure. */
internal fun indexByTail(numbers: List<SavedNumber>): Map<String, List<SavedNumber>> {
    val index = HashMap<String, MutableList<SavedNumber>>(numbers.size * 2)
    for (saved in numbers) {
        val tails = setOfNotNull(tailOf(saved.number), saved.normalized?.let(::tailOf))
        for (tail in tails) index.getOrPut(tail) { ArrayList(1) }.add(saved)
    }
    return index
}
