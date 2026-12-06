package com.essage.core.data

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.net.toUri
import com.essage.core.telephony.OutgoingAttachment
import com.essage.core.telephony.Telephony
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Collections

/** [ScheduledMessages] in [DataDatabase], fired by one AlarmManager alarm. */
internal class AlarmScheduledMessages(
    context: Context,
    private val db: DataDatabase,
    private val telephony: () -> Telephony,
    private val clock: () -> Long = System::currentTimeMillis,
    override val maxLatenessMillis: Long = ScheduleLogic.DEFAULT_MAX_LATENESS_MILLIS,
) : ScheduledMessages {

    private val context = context.applicationContext
    private val alarms = this.context.getSystemService(AlarmManager::class.java)
    private val state = MutableStateFlow<List<ScheduledMessage>?>(null)
    private val rearmLock = Mutex()

    /** Ids this process is sending right now; any other Sending row was interrupted. */
    private val inFlight: MutableSet<Long> = Collections.synchronizedSet(HashSet())

    override fun all(): Flow<List<ScheduledMessage>> = flow {
        if (state.value == null) refresh()
        emitAll(state)
    }.map { it.orEmpty() }.distinctUntilChanged().flowOn(Dispatchers.IO)

    override fun forAddresses(addresses: List<String>): Flow<List<ScheduledMessage>> {
        val key = ParticipantKey.of(addresses)
        return all().map { list -> list.filter { it.participantKey == key } }.distinctUntilChanged()
    }

    override suspend fun schedule(
        addresses: List<String>,
        text: String,
        sendAtMillis: Long,
        attachments: List<OutgoingAttachment>,
        subscriptionId: Int,
    ): ScheduledMessage {
        val recipients = addresses.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        require(recipients.isNotEmpty()) { "No recipient" }
        require(text.isNotBlank() || attachments.isNotEmpty()) { "Nothing to send" }
        val id = withContext(Dispatchers.IO) {
            val values = ContentValues().apply {
                put(DataDatabase.Scheduled.ADDRESSES, JSONArray(recipients).toString())
                put(DataDatabase.Scheduled.TEXT, text)
                put(DataDatabase.Scheduled.ATTACHMENTS, "[]")
                put(DataDatabase.Scheduled.SEND_AT, sendAtMillis)
                put(DataDatabase.Scheduled.SUBSCRIPTION_ID, subscriptionId)
                // Held back from the alarm (Sending + inFlight) until its attachments are copied.
                put(DataDatabase.Scheduled.STATE, ScheduledState.Sending.ordinal)
                put(DataDatabase.Scheduled.CREATED_AT, clock())
            }
            val id = db.writableDatabase.insertOrThrow(DataDatabase.Scheduled.TABLE, null, values)
            inFlight += id
            try {
                val copied = copyAttachments(id, attachments)
                val update = ContentValues().apply {
                    put(DataDatabase.Scheduled.ATTACHMENTS, encodeAttachments(copied))
                    put(DataDatabase.Scheduled.STATE, ScheduledState.Pending.ordinal)
                }
                db.writableDatabase.update(DataDatabase.Scheduled.TABLE, update, idClause, arrayOf(id.toString()))
            } catch (e: Exception) {
                db.writableDatabase.delete(DataDatabase.Scheduled.TABLE, idClause, arrayOf(id.toString()))
                attachmentDir(id).deleteRecursively()
                throw e
            } finally {
                inFlight -= id
            }
            id
        }
        // The row is Pending now; without its alarm it would sit there unsent, so this must finish.
        withContext(NonCancellable) { rearm() }
        return withContext(Dispatchers.IO) { load(id) }
            ?: error("Scheduled message $id vanished")
    }

    override suspend fun update(id: Long, text: String?, sendAtMillis: Long?): ScheduledMessage? {
        val changed = withContext(Dispatchers.IO) {
            if (text != null && text.isBlank()) {
                // Same rule as schedule(): blank text is fine only when attachments carry the message.
                val existing = load(id) ?: return@withContext false
                require(existing.attachments.isNotEmpty()) { "Nothing to send" }
            }
            val values = ContentValues().apply {
                text?.let { put(DataDatabase.Scheduled.TEXT, it) }
                sendAtMillis?.let { put(DataDatabase.Scheduled.SEND_AT, it) }
                put(DataDatabase.Scheduled.STATE, ScheduledState.Pending.ordinal)
                putNull(DataDatabase.Scheduled.ERROR)
            }
            db.writableDatabase.update(
                DataDatabase.Scheduled.TABLE, values,
                "$idClause AND ${DataDatabase.Scheduled.STATE} != ?",
                arrayOf(id.toString(), ScheduledState.Sending.ordinal.toString()),
            ) > 0
        }
        if (!changed) return null
        rearm()
        return withContext(Dispatchers.IO) { load(id) }
    }

    override suspend fun cancel(id: Long): Boolean {
        val deleted = withContext(Dispatchers.IO) {
            val count = db.writableDatabase.delete(
                DataDatabase.Scheduled.TABLE,
                "$idClause AND ${DataDatabase.Scheduled.STATE} != ?",
                arrayOf(id.toString(), ScheduledState.Sending.ordinal.toString()),
            )
            if (count > 0) attachmentDir(id).deleteRecursively()
            count > 0
        }
        if (deleted) rearm()
        return deleted
    }

    override suspend fun sendNow(id: Long): Boolean {
        val sent = withContext(Dispatchers.IO) {
            claimAndSend(id, from = listOf(ScheduledState.Pending, ScheduledState.Failed, ScheduledState.Missed))
        }
        rearm()
        return sent
    }

    override suspend fun rearm() = rearmLock.withLock {
        withContext(Dispatchers.IO) {
            markInterrupted()
            val now = clock()
            val pending = query("${DataDatabase.Scheduled.STATE} = ?", arrayOf(ScheduledState.Pending.ordinal.toString()))
            val waiting = ArrayList<Long>()
            for (message in pending) {
                when (val decision = ScheduleLogic.decide(message.sendAtMillis, now, maxLatenessMillis)) {
                    is FireDecision.Wait -> waiting += decision.atMillis
                    FireDecision.SendNow -> claimAndSend(message.id, from = listOf(ScheduledState.Pending))
                    FireDecision.Missed -> setState(message.id, ScheduledState.Missed, "Not sent: the phone was off at the scheduled time", onlyFrom = ScheduledState.Pending)
                }
            }
            arm(ScheduleLogic.nextAlarm(waiting))
            refresh()
        }
    }

    override fun canScheduleExact(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()

    override fun exactAlarmSettingsIntent(): Intent? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, "package:${context.packageName}".toUri())
        } else {
            null
        }

    // region Sending

    /** Moves [id] from one of [from] to Sending in one statement; only the winner sends. */
    private suspend fun claimAndSend(id: Long, from: List<ScheduledState>): Boolean {
        val placeholders = from.joinToString(",") { "?" }
        val claimed = db.writableDatabase.update(
            DataDatabase.Scheduled.TABLE,
            ContentValues().apply {
                put(DataDatabase.Scheduled.STATE, ScheduledState.Sending.ordinal)
                putNull(DataDatabase.Scheduled.ERROR)
            },
            "$idClause AND ${DataDatabase.Scheduled.STATE} IN ($placeholders)",
            arrayOf(id.toString()) + from.map { it.ordinal.toString() },
        ) == 1
        if (!claimed) return false
        inFlight += id
        try {
            // Once claimed, the send and its bookkeeping must finish even if the caller leaves:
            // a cancel after the text went out would mark it Failed and invite a second send.
            return withContext(NonCancellable) {
                val message = load(id) ?: run {
                    // Claimed but unreadable (corrupt row): never leave it Sending.
                    setState(id, ScheduledState.Failed, "Unreadable scheduled message")
                    return@withContext false
                }
                refresh()
                send(message)
                db.writableDatabase.delete(DataDatabase.Scheduled.TABLE, idClause, arrayOf(id.toString()))
                attachmentDir(id).deleteRecursively()
                true
            }
        } catch (e: CancellationException) {
            setState(id, ScheduledState.Failed, "Interrupted")
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Scheduled message $id failed", e)
            setState(id, ScheduledState.Failed, e.message ?: e.javaClass.simpleName)
            return false
        } finally {
            inFlight -= id
            refresh()
        }
    }

    private suspend fun send(message: ScheduledMessage) {
        val telephony = telephony()
        val subscriptionId = message.subscriptionId.takeIf { sub ->
            sub < 0 || telephony.sims.active().any { it.subscriptionId == sub }
        } ?: -1
        if (message.addresses.size == 1 && message.attachments.isEmpty()) {
            telephony.sender.send(message.addresses.single(), message.text, subscriptionId)
        } else {
            val attachments = message.attachments.map {
                OutgoingAttachment(it.uri.toUri(), it.contentType, it.name)
            }
            telephony.mms.send(message.addresses, message.text, attachments, subscriptionId)
        }
    }

    private fun markInterrupted() {
        val stuck = query("${DataDatabase.Scheduled.STATE} = ?", arrayOf(ScheduledState.Sending.ordinal.toString()))
        stuck.filterNot { it.id in inFlight }.forEach {
            // It may or may not have reached the radio; never send twice.
            setState(it.id, ScheduledState.Failed, "Interrupted while sending", onlyFrom = ScheduledState.Sending)
        }
    }

    private fun setState(id: Long, newState: ScheduledState, error: String?, onlyFrom: ScheduledState? = null) {
        val values = ContentValues().apply {
            put(DataDatabase.Scheduled.STATE, newState.ordinal)
            if (error == null) putNull(DataDatabase.Scheduled.ERROR) else put(DataDatabase.Scheduled.ERROR, error)
        }
        if (onlyFrom == null) {
            db.writableDatabase.update(DataDatabase.Scheduled.TABLE, values, idClause, arrayOf(id.toString()))
        } else {
            db.writableDatabase.update(
                DataDatabase.Scheduled.TABLE, values,
                "$idClause AND ${DataDatabase.Scheduled.STATE} = ?",
                arrayOf(id.toString(), onlyFrom.ordinal.toString()),
            )
        }
    }

    // endregion

    // region Alarm

    private fun arm(atMillis: Long?) {
        val intent = Intent(context, ScheduledAlarmReceiver::class.java).setAction(ScheduledAlarmReceiver.ACTION)
        val pending = PendingIntent.getBroadcast(
            context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        if (atMillis == null) {
            alarms.cancel(pending)
            return
        }
        try {
            if (canScheduleExact()) {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, pending)
            } else {
                alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, pending)
            }
        } catch (e: SecurityException) {
            // Permission revoked between the check and the call.
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, pending)
        }
    }

    // endregion

    // region Storage

    private fun refresh() {
        state.value = query(null, null)
    }

    private fun load(id: Long): ScheduledMessage? = query(idClause, arrayOf(id.toString())).firstOrNull()

    private fun query(selection: String?, args: Array<String>?): List<ScheduledMessage> =
        db.readableDatabase.query(
            DataDatabase.Scheduled.TABLE, null, selection, args, null, null,
            "${DataDatabase.Scheduled.SEND_AT}, ${DataDatabase.Scheduled.ID}",
        ).use { c ->
            buildList {
                while (c.moveToNext()) {
                    // One corrupt row (bad JSON in a column) must not hide every other message.
                    try {
                        add(c.toMessage())
                    } catch (e: Exception) {
                        Log.e(TAG, "Skipping unreadable scheduled message row", e)
                    }
                }
            }
        }

    private fun Cursor.toMessage(): ScheduledMessage {
        val addresses = JSONArray(stringOrNull(DataDatabase.Scheduled.ADDRESSES) ?: "[]").let { a ->
            List(a.length()) { a.getString(it) }
        }
        val stateIndex = intOf(DataDatabase.Scheduled.STATE)
        return ScheduledMessage(
            id = longOf(DataDatabase.Scheduled.ID),
            addresses = addresses,
            text = stringOrNull(DataDatabase.Scheduled.TEXT).orEmpty(),
            attachments = decodeAttachments(stringOrNull(DataDatabase.Scheduled.ATTACHMENTS)),
            sendAtMillis = longOf(DataDatabase.Scheduled.SEND_AT),
            subscriptionId = intOf(DataDatabase.Scheduled.SUBSCRIPTION_ID),
            state = ScheduledState.entries.getOrElse(stateIndex) { ScheduledState.Failed },
            createdAtMillis = longOf(DataDatabase.Scheduled.CREATED_AT),
            error = stringOrNull(DataDatabase.Scheduled.ERROR),
        )
    }

    private fun attachmentDir(id: Long) = File(File(context.filesDir, ATTACHMENT_ROOT), id.toString())

    private fun copyAttachments(id: Long, attachments: List<OutgoingAttachment>): List<ScheduledAttachment> {
        if (attachments.isEmpty()) return emptyList()
        val dir = attachmentDir(id).apply { mkdirs() }
        return attachments.mapIndexed { index, attachment ->
            val target = File(dir, "part$index")
            val input = context.contentResolver.openInputStream(attachment.uri)
                ?: error("Cannot read ${attachment.uri}")
            input.use { source -> target.outputStream().use { source.copyTo(it) } }
            ScheduledAttachment(Uri.fromFile(target).toString(), attachment.contentType, attachment.name)
        }
    }

    private fun encodeAttachments(list: List<ScheduledAttachment>): String = JSONArray().apply {
        list.forEach {
            put(
                JSONObject()
                    .put("uri", it.uri)
                    .put("type", it.contentType)
                    .put("name", it.name ?: JSONObject.NULL),
            )
        }
    }.toString()

    private fun decodeAttachments(raw: String?): List<ScheduledAttachment> {
        val array = JSONArray(raw ?: "[]")
        return List(array.length()) { i ->
            val o = array.getJSONObject(i)
            ScheduledAttachment(
                uri = o.getString("uri"),
                contentType = o.getString("type"),
                name = if (o.isNull("name")) null else o.getString("name"),
            )
        }
    }

    // endregion

    private companion object {
        const val ATTACHMENT_ROOT = "scheduled"
        val idClause = "${DataDatabase.Scheduled.ID} = ?"
    }
}
