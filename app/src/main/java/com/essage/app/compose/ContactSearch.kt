package com.essage.app.compose

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class ContactNumber(val name: String, val number: String, val kind: String?)

/** Phone numbers from the address book, filtered by name or number. */
class ContactSearch(private val context: Context) {

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    suspend fun search(query: String, limit: Int = 60): List<ContactNumber> = withContext(Dispatchers.IO) {
        if (!hasPermission()) return@withContext emptyList()
        val phones = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
        val uri = if (query.isBlank()) {
            phones
        } else {
            Uri.withAppendedPath(ContactsContract.CommonDataKinds.Phone.CONTENT_FILTER_URI, Uri.encode(query.trim()))
        }
        val projection = arrayOf(
            COLUMN_DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER,
            ContactsContract.CommonDataKinds.Phone.TYPE,
            ContactsContract.CommonDataKinds.Phone.LABEL,
        )
        val results = ArrayList<ContactNumber>()
        try {
            context.contentResolver.query(uri, projection, null, null, "$COLUMN_DISPLAY_NAME COLLATE NOCASE ASC")?.use { c ->
                val seen = HashSet<String>()
                while (c.moveToNext() && results.size < limit) {
                    val number = c.getString(1) ?: continue
                    val key = number.filter { it.isDigit() || it == '+' }
                    if (!seen.add(key)) continue
                    val name = c.getString(0) ?: number
                    val kind = ContactsContract.CommonDataKinds.Phone.getTypeLabel(
                        context.resources,
                        c.getInt(2),
                        c.getString(3),
                    )?.toString()
                    results += ContactNumber(name, number, kind)
                }
            }
        } catch (e: RuntimeException) {
            Log.w("ContactSearch", "Contacts query failed", e)
        }
        results
    }

    private companion object {
        // ContactsContract.Contacts.DISPLAY_NAME; spelled out because the constant lives on a
        // protected interface that Kotlin can't always reach through Phone.
        const val COLUMN_DISPLAY_NAME = "display_name"
    }
}
