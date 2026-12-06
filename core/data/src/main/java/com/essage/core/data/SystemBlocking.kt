package com.essage.core.data

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.os.Handler
import android.provider.BlockedNumberContract
import android.provider.BlockedNumberContract.BlockedNumbers
import android.util.Log
import com.essage.core.intelligence.TextNormalizer
import com.essage.core.mms.MmsPdu
import com.essage.core.mms.NotificationInd
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.withContext

/** LRM, RLM, ALM, the embedding/override and isolate controls. */
private val BIDI_MARKS: Set<Char> = setOf('\u200E', '\u200F', '\u061C') +
    ('\u202A'..'\u202E') + ('\u2066'..'\u2069')

/**
 * An address as telephony writes it: Persian and Arabic digits turned into ASCII and the
 * invisible direction marks a right-to-left keyboard adds removed, so what was typed matches.
 */
internal fun cleanBlockAddress(address: String): String =
    TextNormalizer.toAsciiDigits(address.filterNot { it in BIDI_MARKS }).trim()

/** [Blocking] over BlockedNumberContract plus the local fallback table. */
internal class SystemBlocking(
    context: Context,
    private val db: DataDatabase,
) : Blocking {

    private val context = context.applicationContext
    private val resolver = this.context.contentResolver

    /**
     * Local list: normalized key -> address as entered. One entry per key (the last 10 digits),
     * so blocking the same digits under a second country code replaces the first entry.
     */
    private val local = MutableStateFlow<Map<String, String>>(emptyMap())

    @Volatile private var loaded = false

    private fun ensureLoaded() {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            local.value = db.readableDatabase.query(
                DataDatabase.Blocked.TABLE,
                arrayOf(DataDatabase.Blocked.KEY, DataDatabase.Blocked.ADDRESS),
                null, null, null, null, null,
            ).use { c ->
                buildMap {
                    while (c.moveToNext()) put(c.getString(0), c.getString(1))
                }
            }
            loaded = true
        }
    }

    override fun blocked(): Flow<List<String>> {
        val systemChanges = callbackFlow {
            val observer = object : ContentObserver(null as Handler?) {
                override fun onChange(selfChange: Boolean) {
                    trySend(Unit)
                }
            }
            val registered = try {
                resolver.registerContentObserver(BlockedNumbers.CONTENT_URI, true, observer)
                true
            } catch (e: SecurityException) {
                Log.w(TAG, "Cannot observe the system block list", e)
                false
            }
            awaitClose { if (registered) resolver.unregisterContentObserver(observer) }
        }.onStart { emit(Unit) }

        val localChanges = flow {
            ensureLoaded()
            emitAll(local)
        }
        return combine(systemChanges, localChanges) { _, localMap ->
            (systemList() + localMap.values).distinctBy { ParticipantKey.normalize(it) }.sorted()
        }.distinctUntilChanged().flowOn(Dispatchers.IO)
    }

    override suspend fun isBlocked(address: String): Boolean = withContext(Dispatchers.IO) {
        shouldDrop(address)
    }

    override suspend fun block(address: String): Boolean = withContext(Dispatchers.IO) {
        val trimmed = clean(address)
        if (trimmed.isEmpty()) return@withContext false
        if (ParticipantKey.isPhoneNumber(trimmed) && blockInSystem(trimmed)) return@withContext true
        addLocal(trimmed)
        true
    }

    /**
     * Removes [address] from the local list and the system list. When the system list refuses and
     * the number is still blocked there, this throws after the local entry is gone so the caller
     * can tell the user, instead of showing an unblocked number that is still blocked.
     */
    override suspend fun unblock(address: String) = withContext(Dispatchers.IO) {
        val raw = address.trim()
        val trimmed = clean(address)
        if (trimmed.isEmpty()) return@withContext
        var systemFailure: RuntimeException? = null
        if (ParticipantKey.isPhoneNumber(trimmed)) {
            try {
                BlockedNumberContract.unblock(context, trimmed)
            } catch (e: RuntimeException) {
                // SecurityException when not allowed; IllegalArgumentException on odd input.
                Log.w(TAG, "System unblock failed", e)
                systemFailure = e
            }
        }
        removeLocal(trimmed)
        // An entry saved before digits were converted sits under its raw key.
        if (raw != trimmed) removeLocal(raw)
        // A failed call is only a failure when the number is still blocked; an unreadable list
        // (not the default SMS app) held nothing of ours.
        if (systemFailure != null && isBlockedInSystem(trimmed)) {
            throw IllegalStateException("Could not remove $trimmed from the system block list", systemFailure)
        }
    }

    override fun isSystemListAvailable(): Boolean = try {
        BlockedNumberContract.canCurrentUserBlockNumbers(context)
    } catch (e: RuntimeException) {
        false
    }

    override fun shouldDrop(address: String?): Boolean {
        if (address.isNullOrBlank()) return false
        ensureLoaded()
        val cleaned = clean(address)
        val key = ParticipantKey.normalize(cleaned)
        // The key is the last 10 digits, so "+1 555 010 0199" and "+44 555 010 0199" share it;
        // when both numbers say which country they are in, a different country is another person.
        val stored = local.value[key]
        if (stored != null && ParticipantKey.sameCountry(cleaned, stored)) return true
        if (!ParticipantKey.isPhoneNumber(cleaned)) return false
        return isBlockedInSystem(cleaned)
    }

    private fun isBlockedInSystem(address: String): Boolean = try {
        BlockedNumberContract.isBlocked(context, address)
    } catch (e: RuntimeException) {
        // SecurityException before we are the default SMS app; treat as not blocked.
        false
    }

    override fun shouldDropSms(intent: Intent): Boolean {
        val address = try {
            android.provider.Telephony.Sms.Intents.getMessagesFromIntent(intent)
                ?.firstNotNullOfOrNull { it?.originatingAddress }
        } catch (e: RuntimeException) {
            Log.w(TAG, "Unreadable SMS intent", e)
            null
        }
        return shouldDrop(address)
    }

    override fun shouldDropMms(intent: Intent): Boolean {
        val data = intent.getByteArrayExtra(WAP_PUSH_DATA) ?: return false
        val from = try {
            (MmsPdu.parse(data) as? NotificationInd)?.from
        } catch (e: Exception) {
            // Malformed push: let core:telephony decide what to do with it.
            null
        }
        return shouldDrop(from)
    }

    // region Backup support

    /** Local-list addresses, for backups (the system list is exported via [blocked]). */
    internal fun localAddresses(): List<String> {
        ensureLoaded()
        return local.value.values.sorted()
    }

    internal fun systemList(): List<String> = try {
        resolver.query(
            BlockedNumbers.CONTENT_URI,
            arrayOf(BlockedNumbers.COLUMN_ORIGINAL_NUMBER),
            null, null, null,
        )?.use { c ->
            buildList { while (c.moveToNext()) c.getString(0)?.let(::add) }
        } ?: emptyList()
    } catch (e: RuntimeException) {
        emptyList()
    }

    // endregion

    private fun clean(address: String): String = cleanBlockAddress(address)

    private fun blockInSystem(address: String): Boolean {
        if (!isSystemListAvailable()) return false
        return try {
            val values = ContentValues().apply { put(BlockedNumbers.COLUMN_ORIGINAL_NUMBER, address) }
            resolver.insert(BlockedNumbers.CONTENT_URI, values) != null
        } catch (e: RuntimeException) {
            Log.w(TAG, "System block failed, keeping it locally", e)
            false
        }
    }

    private fun addLocal(address: String) {
        ensureLoaded()
        val key = ParticipantKey.normalize(address)
        synchronized(this) {
            val values = ContentValues().apply {
                put(DataDatabase.Blocked.KEY, key)
                put(DataDatabase.Blocked.ADDRESS, address)
                put(DataDatabase.Blocked.CREATED_AT, System.currentTimeMillis())
            }
            db.writableDatabase.insertWithOnConflict(
                DataDatabase.Blocked.TABLE, null, values, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE,
            )
            local.value = local.value + (key to address)
        }
    }

    private fun removeLocal(address: String) {
        ensureLoaded()
        val key = ParticipantKey.normalize(address)
        synchronized(this) {
            // Same digits under another country code is another person's entry; leave it.
            local.value[key]?.let { if (!ParticipantKey.sameCountry(address, it)) return }
            db.writableDatabase.delete(DataDatabase.Blocked.TABLE, "${DataDatabase.Blocked.KEY} = ?", arrayOf(key))
            local.value = local.value - key
        }
    }

    private companion object {
        /** Extra of WAP_PUSH_DELIVER holding the PDU. */
        const val WAP_PUSH_DATA = "data"
    }
}
