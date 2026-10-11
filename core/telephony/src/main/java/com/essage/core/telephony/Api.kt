package com.essage.core.telephony

import android.content.Context
import android.content.Intent
import kotlinx.coroutines.flow.Flow

/*
 * Public surface of core:telephony. The app only talks to these types.
 * Everything reads and writes the system message store (Telephony provider) directly; we are
 * the default SMS app, so the provider is the source of truth and no local copy is kept yet.
 */

data class Recipient(
    /** Raw address as stored by the provider, e.g. "+15550100" or "BANK-ALERT". */
    val address: String,
    /** Contact name if the address matches a contact, otherwise null. */
    val displayName: String?,
    /** content:// URI of the contact photo thumbnail, if any. */
    val photoUri: String?,
) {
    val label: String get() = displayName ?: address
}

data class Conversation(
    val threadId: Long,
    val recipients: List<Recipient>,
    val snippet: String,
    val dateMillis: Long,
    val unreadCount: Int,
) {
    val title: String get() = recipients.joinToString(", ") { it.label }
}

enum class Direction { Incoming, Outgoing }

enum class MessageStatus { Received, Sending, Sent, Delivered, Failed }

data class Message(
    /** Provider row id. SMS and MMS ids overlap, so (id, isMms) is the identity. */
    val id: Long,
    val threadId: Long,
    val address: String,
    val body: String,
    val dateMillis: Long,
    val direction: Direction,
    val status: MessageStatus,
    val read: Boolean,
    val isMms: Boolean,
    /** SIM subscription id, or -1 when unknown. */
    val subscriptionId: Int,
)

interface MessagesRepository {
    /** All threads, newest first. Re-emits whenever the provider changes. */
    fun conversations(): Flow<List<Conversation>>

    /** Messages in a thread, oldest first. Re-emits whenever the provider changes. */
    fun messages(threadId: Long): Flow<List<Message>>

    suspend fun conversation(threadId: Long): Conversation?

    /** Existing or newly created thread id for this set of addresses. */
    suspend fun threadIdFor(addresses: List<String>): Long

    suspend fun markThreadRead(threadId: Long)

    suspend fun deleteThread(threadId: Long)

    suspend fun deleteMessage(id: Long, isMms: Boolean)

    /** Looks up a single address in contacts. */
    suspend fun recipient(address: String): Recipient
}

interface SmsSender {
    /**
     * Writes the message to the outbox and hands it to the radio (splitting long texts).
     * Returns the provider id of the new message; its status moves Sending → Sent/Failed → Delivered.
     */
    suspend fun send(address: String, body: String, subscriptionId: Int = -1): Long
}

/** A text that just arrived and has been stored in the inbox. */
data class IncomingSms(
    val messageId: Long,
    val threadId: Long,
    val address: String,
    val body: String,
    val dateMillis: Long,
    val subscriptionId: Int,
)

interface IncomingSmsProcessor {
    /**
     * Handles an SMS_DELIVER broadcast: joins multipart PDUs, writes the message to the inbox
     * and returns what was stored, or null if the intent held nothing usable.
     * Must be called from the receiver with goAsync(); does blocking I/O.
     */
    fun process(intent: Intent): IncomingSms?
}

interface DefaultSmsRole {
    fun isDefault(): Boolean

    /** Intent for the system "set as default SMS app" dialog; launch for result. */
    fun requestIntent(): Intent
}

/** Entry point. Create once per process (the Application holds it). */
class Telephony internal constructor(
    val repository: MessagesRepository,
    val sender: SmsSender,
    val incoming: IncomingSmsProcessor,
    val role: DefaultSmsRole,
) {
    companion object {
        /** Implemented by createTelephony() in Wiring.kt. */
        fun create(context: Context): Telephony = createTelephony(context.applicationContext)
    }
}
