package com.essage.app.attachments

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Contacts: reading a picked one into a [ContactCard], and saving a received card. */
object ContactReader {

    /** Name and phone numbers of the contact at [contactUri] (from the system contact picker). */
    suspend fun read(context: Context, contactUri: Uri): ContactCard? = withContext(Dispatchers.IO) {
        try {
            val resolver = context.contentResolver
            var id: String? = null
            var name: String? = null
            resolver.query(
                contactUri,
                arrayOf(ContactsContract.Contacts._ID, ContactsContract.Contacts.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { c ->
                if (c.moveToFirst()) {
                    id = c.getString(0)
                    name = c.getString(1)
                }
            }
            val contactId = id ?: return@withContext null
            val phones = ArrayList<String>()
            resolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
                "${ContactsContract.CommonDataKinds.Phone.CONTACT_ID} = ?",
                arrayOf(contactId),
                "${ContactsContract.CommonDataKinds.Phone.IS_SUPER_PRIMARY} DESC",
            )?.use { c ->
                while (c.moveToNext()) c.getString(0)?.let { phones += it }
            }
            val label = name?.takeIf { it.isNotBlank() } ?: phones.firstOrNull() ?: return@withContext null
            ContactCard(label, VCard.distinctNumbers(phones))
        } catch (e: SecurityException) {
            Log.w(TAG, "No access to the picked contact", e)
            null
        } catch (e: RuntimeException) {
            Log.w(TAG, "Could not read the picked contact", e)
            null
        }
    }

    /** The system's "new contact" form, filled in with [card]. */
    fun insertIntent(card: ContactCard): Intent {
        val intent = Intent(Intent.ACTION_INSERT, ContactsContract.Contacts.CONTENT_URI)
            .putExtra(ContactsContract.Intents.Insert.NAME, card.name)
        val keys = listOf(
            ContactsContract.Intents.Insert.PHONE,
            ContactsContract.Intents.Insert.SECONDARY_PHONE,
            ContactsContract.Intents.Insert.TERTIARY_PHONE,
        )
        card.phones.take(keys.size).forEachIndexed { index, phone -> intent.putExtra(keys[index], phone) }
        return intent
    }

    /** Opens [insertIntent]; false when no contacts app is installed. */
    fun addToContacts(context: Context, card: ContactCard): Boolean = try {
        context.startActivity(insertIntent(card).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (e: ActivityNotFoundException) {
        false
    }

    private const val TAG = "ContactReader"
}
