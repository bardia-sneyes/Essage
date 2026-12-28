package com.essage.core.telephony

import android.content.Context
import android.content.Intent
import android.net.Uri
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
    /**
     * The business this sender is listed as, when business names are on and it isn't a saved
     * contact. Only for showing: it never makes the sender a contact, so spam checks, ads, link
     * previews and the archive still treat it as a stranger.
     */
    val brand: Brand? = null,
) {
    val label: String get() = displayName ?: brand?.name ?: address
}

/** A business in Essage's list: its name in the app's language and how its avatar is drawn. */
data class Brand(
    val id: String,
    val name: String,
    /** What fills the avatar circle behind the logo, per theme. */
    val lightArgb: Int,
    val darkArgb: Int,
    /** The logo, laid out to fill the circle's square; null shows initials on the fill. */
    val logoPath: String?,
)

data class Conversation(
    val threadId: Long,
    val recipients: List<Recipient>,
    val snippet: String,
    val dateMillis: Long,
    val unreadCount: Int,
    /** A name the user gave the conversation (a group); null shows the members' names. */
    val customTitle: String? = null,
) {
    val title: String get() = customTitle ?: membersTitle

    /** The members' names, whatever the conversation is called. */
    val membersTitle: String get() = recipients.joinToString(", ") { it.label }

    /** The listed business this conversation is with; never for a group. */
    val brand: Brand? get() = recipients.singleOrNull()?.brand

    /** More than one other person: replies go out as one group MMS. */
    val isGroup: Boolean get() = recipients.size > 1
}

enum class Direction { Incoming, Outgoing }

enum class MessageStatus {
    Received,
    Sending,

    /** Not handed to the radio yet: the phone had no service. It goes by itself once service is back. */
    Waiting,
    Sent,
    Delivered,
    Failed,
    ;

    /** Not gone yet (sending, or waiting for service), so it can still be cancelled. */
    val isOnItsWay: Boolean get() = this == Sending || this == Waiting
}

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
    /** Media of an MMS (pictures, video, audio, contact cards...). Text parts are in [body]. */
    val attachments: List<Attachment> = emptyList(),
    val subject: String? = null,
    /** Set for an incoming MMS whose content has not been downloaded yet. */
    val pendingDownload: PendingMms? = null,
)

/** One non-text part of an MMS, readable through the content resolver at [uri]. */
data class Attachment(
    /** content://mms/part/<id> */
    val uri: String,
    val contentType: String,
    val name: String?,
) {
    val isImage: Boolean get() = contentType.startsWith("image/")
    val isVideo: Boolean get() = contentType.startsWith("video/")
    val isAudio: Boolean get() = contentType.startsWith("audio/")
    val isContactCard: Boolean get() = contentType.equals("text/x-vcard", ignoreCase = true) ||
        contentType.equals("text/vcard", ignoreCase = true)
}

/** An MMS notification whose message is still on the carrier's server. */
data class PendingMms(
    val sizeBytes: Long,
    /** When the carrier drops the message, or null if unknown. */
    val expiresAtMillis: Long?,
    /** True while a download is running; false after one failed (tap to retry). */
    val downloading: Boolean,
)

/** Extra facts about one message for its details sheet; null fields are unknown. */
data class MessageDetails(
    /** When the sender's phone sent it (incoming), or when it went out (outgoing). */
    val sentMillis: Long? = null,
    /** When it reached this phone; incoming only. */
    val receivedMillis: Long? = null,
    /** When the recipient got it, when a delivery report said so. */
    val deliveredMillis: Long? = null,
    /** Size of an MMS as the provider records it. */
    val sizeBytes: Long? = null,
    /** Everyone an MMS went to (or, for an incoming group MMS, the other recipients). */
    val to: List<String> = emptyList(),
)

/** A message whose text matched a search, with the display title of its thread. */
data class SearchHit(
    val threadId: Long,
    val message: Message,
    val title: String,
)

/**
 * A cheap look into one thread for sorting it: its latest incoming texts and whether the user
 * ever wrote in it.
 */
data class ThreadSample(
    /** Bodies of the latest incoming messages, newest first. */
    val incoming: List<String> = emptyList(),
    /** True when the user has written here: sent a message that is more than "11", the reply that stops ads. */
    val hasOutgoing: Boolean = false,
) {
    companion object {
        val EMPTY = ThreadSample()
    }
}

interface MessagesRepository {
    /** All threads, newest first. Re-emits whenever the provider changes. */
    fun conversations(): Flow<List<Conversation>>

    /** Messages in a thread, oldest first. Re-emits whenever the provider changes. */
    fun messages(threadId: Long): Flow<List<Message>>

    suspend fun conversation(threadId: Long): Conversation?

    /** Existing or newly created thread id for this set of addresses. */
    suspend fun threadIdFor(addresses: List<String>): Long

    suspend fun markThreadRead(threadId: Long)

    /** Deletes the thread with all its messages. True when the provider removed something, false when it failed or there was nothing. */
    suspend fun deleteThread(threadId: Long): Boolean

    /** Deletes one message. True when the provider removed it, false when it failed or the message was already gone. */
    suspend fun deleteMessage(id: Long, isMms: Boolean): Boolean

    /** Looks up a single address in contacts. */
    suspend fun recipient(address: String): Recipient

    /**
     * Messages whose text contains [query], newest first, at most [limit]: SMS bodies and MMS
     * text parts. Matching is SQLite LIKE (case-insensitive for ASCII letters); `%` and `_` in
     * [query] match themselves. Runs on IO.
     */
    suspend fun search(query: String, limit: Int = 200): List<SearchHit> = emptyList()

    /**
     * The newest [limit] messages of a thread, newest first: both directions, SMS and MMS, as the
     * thread screen shows them (MMS text parts in [Message.body]). Runs on IO.
     */
    suspend fun recentMessages(threadId: Long, limit: Int): List<Message> = emptyList()

    /** Flags the newest incoming message of a thread as unread again. */
    suspend fun markThreadUnread(threadId: Long) {}

    /** Marks every message in every thread read and seen ("Mark all read"). */
    suspend fun markAllRead() {}

    /**
     * Emits each time saved contacts change (a contact added, renamed or deleted), after the
     * names cache was cleared, so a [recipient] read then sees the new name. Never emits without
     * the contacts permission.
     */
    fun contactsChanges(): Flow<Unit> = kotlinx.coroutines.flow.emptyFlow()

    /** Marks one message read and seen, leaving the rest of its thread as it is. */
    suspend fun markMessageRead(id: Long, isMms: Boolean) {}

    /**
     * Received texts (SMS only) dated before [beforeMillis], oldest first (date, then id), at
     * most [limit]. Only those after ([afterMillis], [afterId]) are returned, so a caller can page
     * on with the last message of the previous page. For housekeeping such as deleting old
     * one-time codes. Runs on IO.
     */
    suspend fun incomingSmsBefore(
        beforeMillis: Long,
        limit: Int = 500,
        afterMillis: Long = 0L,
        afterId: Long = -1L,
    ): List<Message> = emptyList()

    /** Every received text (SMS only) in [threadIds], oldest first. Runs on IO. */
    suspend fun incomingSmsIn(threadIds: Collection<Long>): List<Message> = emptyList()

    /**
     * Deletes every SMS and MMS dated before [beforeMillis] (drafts and locked messages stay).
     * [onlyThreads] limits it to those threads (an empty list deletes nothing); [keepThreads],
     * [keepSms] and [keepMms] (message ids) are left alone. Returns how many messages went.
     */
    suspend fun deleteBefore(
        beforeMillis: Long,
        onlyThreads: Collection<Long>? = null,
        keepThreads: Collection<Long> = emptyList(),
        keepSms: Collection<Long> = emptyList(),
        keepMms: Collection<Long> = emptyList(),
    ): Int = 0

    /**
     * The newest [limit] incoming SMS bodies of a thread (newest first) and whether the user
     * sent anything in it. One small provider query each; runs on IO.
     */
    suspend fun threadSample(threadId: Long, limit: Int = 5): ThreadSample = ThreadSample.EMPTY

    /**
     * [threadSample] for many threads at once, keyed by thread id. Implementations may share
     * work between threads (one query for where the user wrote). Runs on IO.
     */
    suspend fun threadSamples(threadIds: Collection<Long>, limit: Int = 5): Map<Long, ThreadSample> =
        threadIds.associateWith { threadSample(it, limit) }

    /**
     * [threadSamples] with the set of threads the user wrote in already known, so a caller sampling
     * many chunks of threads reads it once ([sentThreadIds]) instead of once per chunk. A null
     * [sentThreads] makes the call find it itself.
     */
    suspend fun threadSamples(
        threadIds: Collection<Long>,
        limit: Int,
        sentThreads: Set<Long>?,
    ): Map<Long, ThreadSample> = threadSamples(threadIds, limit)

    /**
     * Ids of every thread in which the user wrote an SMS or MMS (so [ThreadSample.hasOutgoing] is
     * true), in one pass. Null means the repository can't tell cheaply; pass it on to [threadSamples].
     */
    suspend fun sentThreadIds(): Set<Long>? = null

    /**
     * Call after the contacts permission was granted or revoked: contact names are read again and
     * [conversations] and [contactsChanges] emit anew. Safe on any thread.
     */
    fun onContactsPermissionChanged() {}

    /**
     * Where [Recipient.brand] comes from: [find] gives the business a raw address is listed as. It
     * runs on IO for each address that is not a saved contact, so it must be quick.
     */
    fun useBrands(find: (address: String) -> Brand?) {}

    /** Call when [useBrands] would answer differently: [conversations] and [contactsChanges] emit anew. */
    fun onBrandsChanged() {}

    /** Sent / received times, size and recipients of one message, or null when it is gone. */
    suspend fun details(message: Message): MessageDetails? = null
}

interface SmsSender {
    /**
     * Writes the message to the outbox and hands it to the radio (splitting long texts).
     * Returns the provider id of the new message; its status moves Sending → Sent/Failed → Delivered.
     */
    suspend fun send(address: String, body: String, subscriptionId: Int = -1): Long
}

/** Outgoing messages that have not gone yet. */
interface SendingControl {
    /**
     * Stops [messageId] while it is still waiting or sending, and marks it not sent so it can be
     * retried. One still waiting for service never goes out. One already with the radio can't be
     * called back: if it goes out anyway, it shows as sent. False when it was no longer on its way.
     */
    suspend fun cancel(messageId: Long, isMms: Boolean): Boolean
}

/** Picture, video etc. picked by the user to send. */
data class OutgoingAttachment(
    /** Any readable content:// or file:// URI (photo picker, share sheet...). */
    val uri: Uri,
    val contentType: String,
    val name: String? = null,
)

interface MmsSender {
    /**
     * Sends one MMS to all [addresses] (a group MMS when there are several): stores it in the
     * outbox, shrinks pictures to the carrier's size limit and hands it to the radio.
     * Returns the provider id; its status moves Sending -> Sent/Failed.
     */
    suspend fun send(
        addresses: List<String>,
        text: String,
        attachments: List<OutgoingAttachment>,
        subscriptionId: Int = -1,
    ): Long

    /** Downloads (again) an incoming MMS that is still [Message.pendingDownload]. */
    suspend fun download(messageId: Long)
}

/** One active SIM. */
data class SimCard(
    val subscriptionId: Int,
    /** 0-based physical slot. */
    val slotIndex: Int,
    /** User-visible name, e.g. "Work" or the carrier name. */
    val label: String,
    val number: String?,
    /** ARGB color the system assigned to this SIM. */
    val color: Int,
)

interface SimCards {
    /** Active SIMs ordered by slot; empty without READ_PHONE_STATE. */
    fun active(): List<SimCard>

    /** The system's default SMS subscription, or -1 when the user is asked every time. */
    fun defaultSmsSubscriptionId(): Int
}

/** Settings the app passes down; read on every send/receive. */
class TelephonyOptions {
    /** Ask for SMS delivery reports and MMS delivery reports. */
    @Volatile var deliveryReports: Boolean = false

    /** Download incoming MMS right away (otherwise they wait for a tap). */
    @Volatile var autoDownloadMms: Boolean = true
}

/** A message that just arrived and has been stored in the inbox. */
data class IncomingSms(
    val messageId: Long,
    val threadId: Long,
    val address: String,
    val body: String,
    val dateMillis: Long,
    val subscriptionId: Int,
    val isMms: Boolean = false,
    val attachmentCount: Int = 0,
    /** A Class 0 ("flash") SMS: meant to be shown at once, without opening the app. It is stored like any other. */
    val isFlash: Boolean = false,
)

/** Told about MMS that finished downloading. Called on a background thread. */
fun interface IncomingListener {
    suspend fun onIncoming(message: IncomingSms)
}

/** Told how outgoing messages ended after they left the screen. Background thread. */
interface SendResultListener {
    /** The radio refused it, it never heard back, or it waited too long for service. */
    suspend fun onNotSent(message: SentMessage)

    /** It went out (a first try, a retry, or a late result after a timeout). */
    suspend fun onSent(message: SentMessage)
}

/** See [SendResultListener]. [body] is empty for an MMS. */
data class SentMessage(
    val messageId: Long,
    val threadId: Long,
    val body: String,
    val dateMillis: Long,
    val isMms: Boolean,
)

/** Told about an MMS whose download failed, so the user can be offered a retry. Background thread. */
fun interface WaitingMmsListener {
    suspend fun onWaiting(mms: WaitingMms)
}

/**
 * An incoming MMS the carrier announced but that was not downloaded, because auto-download is
 * off. [messageId] is what [MmsSender.download] takes.
 */
data class WaitingMms(
    val messageId: Long,
    val threadId: Long,
    val address: String,
    val subject: String?,
    val sizeBytes: Long,
    val subscriptionId: Int,
    val dateMillis: Long,
)

interface IncomingMmsProcessor {
    /**
     * Handles a WAP_PUSH_DELIVER broadcast: stores the MMS notification and starts the
     * download (when auto-download is on). The finished message reaches [Telephony.incomingListener].
     * Returns the stored notification when it waits for the user to download it, else null.
     * Blocking; call from the receiver with goAsync().
     */
    fun process(intent: Intent): WaitingMms?
}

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

    /** False when no screen can handle [requestIntent]; check before launching it. */
    fun canRequest(): Boolean = true
}

/** Entry point. Create once per process (the Application holds it). */
class Telephony internal constructor(
    val repository: MessagesRepository,
    val sender: SmsSender,
    val incoming: IncomingSmsProcessor,
    val role: DefaultSmsRole,
    val mms: MmsSender,
    val incomingMms: IncomingMmsProcessor,
    val sims: SimCards,
    val options: TelephonyOptions,
    internal val transport: MmsTransport,
    internal val outbox: Outbox,
) {
    /** Cancels messages still on their way out. */
    val sending: SendingControl get() = outbox

    /** Set once by the Application; receives downloaded MMS. */
    @Volatile var incomingListener: IncomingListener? = null

    /** Set once by the Application; receives MMS whose download failed. */
    @Volatile var waitingListener: WaitingMmsListener? = null

    /** Set once by the Application; told how outgoing messages ended. */
    var sendResultListener: SendResultListener?
        get() = outbox.sendResultListener
        set(value) {
            outbox.sendResultListener = value
        }

    companion object {
        @Volatile private var instance: Telephony? = null

        /** The process-wide instance, built on first use by createTelephony() in Wiring.kt. */
        fun create(context: Context): Telephony =
            instance ?: synchronized(this) {
                instance ?: createTelephony(context.applicationContext).also { instance = it }
            }
    }
}
