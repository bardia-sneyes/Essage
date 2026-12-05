package com.essage.core.telephony

import android.content.ContentResolver
import android.provider.ContactsContract
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.Telephony.Mms
import android.provider.Telephony.Sms
import android.provider.Telephony.Threads
import android.util.Log
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/** [MessagesRepository] reading and writing the system Telephony provider. */
internal class ProviderMessagesRepository(
    private val context: Context,
    private val contacts: ContactLookup,
) : MessagesRepository {

    private val resolver: ContentResolver get() = context.contentResolver

    override fun conversations(): Flow<List<Conversation>> =
        // Contacts too: a number saved as a contact shows its new name on the row at once.
        providerFlow(resolver, messageStoreUris + ContactsContract.Contacts.CONTENT_URI) {
            queryConversations(threadId = null)
        }

    override fun contactsChanges(): Flow<Unit> =
        providerFlow(resolver, listOf(ContactsContract.Contacts.CONTENT_URI)) {
            contacts.invalidate()
            System.nanoTime()
        }.drop(1).map { }

    override fun messages(threadId: Long): Flow<List<Message>> = flow {
        // A long thread shows its newest screenfuls at once; the full history follows.
        val recent = queryMessages(threadId, newest = FIRST_WINDOW)
        if (recent.size >= FIRST_WINDOW) emit(recent)
        emitAll(providerFlow(resolver, messageStoreUris) { queryMessages(threadId) })
    }.flowOn(Dispatchers.IO)

    override suspend fun conversation(threadId: Long): Conversation? = withContext(Dispatchers.IO) {
        queryConversations(threadId).firstOrNull()
    }

    override suspend fun threadIdFor(addresses: List<String>): Long = withContext(Dispatchers.IO) {
        require(addresses.isNotEmpty()) { "No addresses" }
        Threads.getOrCreateThreadId(context, addresses.toSet())
    }

    override suspend fun markThreadRead(threadId: Long) {
        withContext(Dispatchers.IO) {
            val args = arrayOf(threadId.toString())
            val smsValues = ContentValues().apply {
                put(SmsColumns.READ, 1)
                put(SmsColumns.SEEN, 1)
            }
            val mmsValues = ContentValues().apply {
                put(MmsColumns.READ, 1)
                put(MmsColumns.SEEN, 1)
            }
            safeWrite {
                resolver.update(
                    Sms.CONTENT_URI,
                    smsValues,
                    "${SmsColumns.THREAD_ID} = ? AND (${SmsColumns.READ} = 0 OR ${SmsColumns.SEEN} = 0)",
                    args,
                )
            }
            safeWrite {
                resolver.update(
                    Mms.CONTENT_URI,
                    mmsValues,
                    "${MmsColumns.THREAD_ID} = ? AND (${MmsColumns.READ} = 0 OR ${MmsColumns.SEEN} = 0)",
                    args,
                )
            }
        }
    }

    override suspend fun markMessageRead(id: Long, isMms: Boolean) {
        withContext(Dispatchers.IO) {
            val values = ContentValues().apply {
                put(if (isMms) MmsColumns.READ else SmsColumns.READ, 1)
                put(if (isMms) MmsColumns.SEEN else SmsColumns.SEEN, 1)
            }
            safeWrite {
                resolver.update(if (isMms) Mms.CONTENT_URI else Sms.CONTENT_URI, values, "_id = ?", arrayOf(id.toString()))
            }
        }
    }

    override suspend fun markAllRead() {
        withContext(Dispatchers.IO) {
            val smsValues = ContentValues().apply {
                put(SmsColumns.READ, 1)
                put(SmsColumns.SEEN, 1)
            }
            val mmsValues = ContentValues().apply {
                put(MmsColumns.READ, 1)
                put(MmsColumns.SEEN, 1)
            }
            safeWrite {
                resolver.update(Sms.CONTENT_URI, smsValues, "${SmsColumns.READ} = 0 OR ${SmsColumns.SEEN} = 0", null)
            }
            safeWrite {
                resolver.update(Mms.CONTENT_URI, mmsValues, "${MmsColumns.READ} = 0 OR ${MmsColumns.SEEN} = 0", null)
            }
        }
    }

    override suspend fun deleteBefore(
        beforeMillis: Long,
        onlyThreads: Collection<Long>?,
        keepThreads: Collection<Long>,
        keepSms: Collection<Long>,
        keepMms: Collection<Long>,
    ): Int = withContext(Dispatchers.IO) {
        if (onlyThreads != null && onlyThreads.isEmpty()) return@withContext 0
        var deleted = 0
        val sms = CleanupSelection.build(
            dateColumn = SmsColumns.DATE,
            cutoff = beforeMillis,
            lockedColumn = SmsColumns.LOCKED,
            idColumn = SmsColumns.ID,
            threadColumn = SmsColumns.THREAD_ID,
            onlyThreads = onlyThreads,
            keepThreads = keepThreads,
            keepIds = keepSms,
            extra = "${SmsColumns.TYPE} != ${SmsType.DRAFT}",
        )
        safeWrite { deleted += resolver.delete(Sms.CONTENT_URI, sms, null) }
        // MMS dates are in seconds.
        val mms = CleanupSelection.build(
            dateColumn = MmsColumns.DATE,
            cutoff = beforeMillis / 1000,
            lockedColumn = MmsColumns.LOCKED,
            idColumn = MmsColumns.ID,
            threadColumn = MmsColumns.THREAD_ID,
            onlyThreads = onlyThreads,
            keepThreads = keepThreads,
            keepIds = keepMms,
            extra = "${MmsColumns.MESSAGE_BOX} != ${Mms.MESSAGE_BOX_DRAFTS}",
        )
        safeWrite { deleted += resolver.delete(Mms.CONTENT_URI, mms, null) }
        deleted
    }

    override suspend fun deleteThread(threadId: Long) {
        withContext(Dispatchers.IO) {
            safeWrite {
                resolver.delete(ContentUris.withAppendedId(Threads.CONTENT_URI, threadId), null, null)
            }
        }
    }

    override suspend fun deleteMessage(id: Long, isMms: Boolean) {
        withContext(Dispatchers.IO) {
            val base = if (isMms) Mms.CONTENT_URI else Sms.CONTENT_URI
            safeWrite { resolver.delete(ContentUris.withAppendedId(base, id), null, null) }
        }
    }

    override suspend fun recipient(address: String): Recipient = withContext(Dispatchers.IO) {
        contacts.lookup(address)
    }

    override suspend fun search(query: String, limit: Int): List<SearchHit> = withContext(Dispatchers.IO) {
        if (query.isBlank() || limit <= 0) return@withContext emptyList()
        val messages = ProviderSearch(resolver).search(query, limit)
        if (messages.isEmpty()) return@withContext emptyList()
        val titles = queryConversations(threadId = null).associate { it.threadId to it.title }
        messages.map { SearchHit(it.threadId, it, titles[it.threadId] ?: it.address) }
    }

    override suspend fun markThreadUnread(threadId: Long) {
        withContext(Dispatchers.IO) { ProviderSearch(resolver).markNewestIncomingUnread(threadId) }
    }

    override suspend fun details(message: Message): MessageDetails? = withContext(Dispatchers.IO) {
        try {
            if (message.isMms) mmsDetails(message) else smsDetails(message)
        } catch (e: SecurityException) {
            Log.w(TAG, "No permission to read message details", e)
            null
        }
    }

    private fun smsDetails(message: Message): MessageDetails? = resolver.queryList(
        uri = ContentUris.withAppendedId(Sms.CONTENT_URI, message.id),
        projection = arrayOf(SmsColumns.DATE, SmsColumns.DATE_SENT),
        selection = null,
        selectionArgs = null,
    ) { c ->
        val date = c.long(SmsColumns.DATE)
        val sent = c.long(SmsColumns.DATE_SENT).takeIf { it > 0 }
        if (message.direction == Direction.Incoming) {
            MessageDetails(sentMillis = sent, receivedMillis = date.takeIf { it > 0 })
        } else {
            MessageDetails(sentMillis = sent ?: date.takeIf { it > 0 })
        }
    }.firstOrNull()

    private fun mmsDetails(message: Message): MessageDetails? {
        val row = resolver.queryList(
            uri = Uri.parse(ProviderUris.mmsMessage(message.id)),
            projection = arrayOf(MmsColumns.DATE, MmsColumns.DATE_SENT, MmsColumns.MESSAGE_SIZE),
            selection = null,
            selectionArgs = null,
        ) { c ->
            Triple(c.long(MmsColumns.DATE), c.long(MmsColumns.DATE_SENT), c.long(MmsColumns.MESSAGE_SIZE))
        }.firstOrNull() ?: return null
        val (date, sent, size) = row
        val to = resolver.queryList(
            uri = Uri.parse(ProviderUris.mmsAddr(message.id)),
            projection = arrayOf(MmsAddrColumns.ADDRESS, MmsAddrColumns.TYPE),
            selection = "${MmsAddrColumns.TYPE} IN (?, ?)",
            selectionArgs = arrayOf(MmsAddrColumns.TYPE_TO.toString(), MmsAddrColumns.TYPE_CC.toString()),
        ) { c -> c.string(MmsAddrColumns.ADDRESS)?.takeIf { it.isNotBlank() && it != MmsAddrColumns.INSERT_ADDRESS_TOKEN } }
            .filterNotNull()
            .distinct()
        val dateMillis = mmsDateToMillis(date).takeIf { date > 0 }
        val sentMillis = mmsDateToMillis(sent).takeIf { sent > 0 }
        return if (message.direction == Direction.Incoming) {
            MessageDetails(sentMillis = sentMillis, receivedMillis = dateMillis, sizeBytes = size.takeIf { it > 0 }, to = to)
        } else {
            MessageDetails(sentMillis = sentMillis ?: dateMillis, sizeBytes = size.takeIf { it > 0 }, to = to)
        }
    }

    // region Conversations

    private class ThreadRow(
        val id: Long,
        val date: Long,
        val messageCount: Int,
        val recipientIds: List<Long>,
        val snippet: String,
    )

    private fun queryConversations(threadId: Long?): List<Conversation> {
        val uri = Threads.CONTENT_URI.buildUpon()
            .appendQueryParameter("simple", "true")
            .build()
        val rows = resolver.queryList(
            uri = uri,
            projection = arrayOf(
                ThreadColumns.ID,
                ThreadColumns.DATE,
                ThreadColumns.MESSAGE_COUNT,
                ThreadColumns.RECIPIENT_IDS,
                ThreadColumns.SNIPPET,
            ),
            selection = threadId?.let { "${ThreadColumns.ID} = ?" },
            selectionArgs = threadId?.let { arrayOf(it.toString()) },
            sortOrder = "${ThreadColumns.DATE} DESC",
        ) { c ->
            ThreadRow(
                id = c.long(ThreadColumns.ID),
                date = c.long(ThreadColumns.DATE),
                messageCount = c.int(ThreadColumns.MESSAGE_COUNT),
                recipientIds = parseRecipientIds(c.string(ThreadColumns.RECIPIENT_IDS)),
                snippet = c.string(ThreadColumns.SNIPPET).orEmpty(),
            )
        }
        // Empty threads are left behind by getOrCreateThreadId; hide them from the list.
        val visible = if (threadId == null) rows.filter { it.messageCount > 0 } else rows
        if (visible.isEmpty()) return emptyList()

        val addresses = canonicalAddresses()
        val unread = unreadCounts(threadId)
        return visible.map { row ->
            Conversation(
                threadId = row.id,
                recipients = row.recipientIds.mapNotNull { addresses[it] }.map(contacts::lookup),
                snippet = row.snippet,
                dateMillis = row.date,
                unreadCount = unread[row.id] ?: 0,
            )
        }
    }

    private fun canonicalAddresses(): Map<Long, String> = resolver.queryList(
        uri = Uri.parse(ProviderUris.CANONICAL_ADDRESSES),
        projection = arrayOf(CanonicalAddressColumns.ID, CanonicalAddressColumns.ADDRESS),
    ) { c ->
        c.string(CanonicalAddressColumns.ADDRESS)?.let { c.long(CanonicalAddressColumns.ID) to it }
    }.toMap()

    /** Unread messages per thread: one query over the SMS inbox and one over the MMS inbox. */
    private fun unreadCounts(threadId: Long?): Map<Long, Int> {
        val selection = buildString {
            append("${SmsColumns.READ} = 0")
            if (threadId != null) append(" AND ${SmsColumns.THREAD_ID} = ?")
        }
        val args = threadId?.let { arrayOf(it.toString()) }
        return listOf(Sms.Inbox.CONTENT_URI, Mms.Inbox.CONTENT_URI)
            .flatMap { uri ->
                resolver.queryList(uri, arrayOf(SmsColumns.THREAD_ID), selection, args) { c ->
                    c.long(SmsColumns.THREAD_ID)
                }
            }
            .groupingBy { it }
            .eachCount()
    }

    // endregion

    // region Messages

    override suspend fun incomingSmsBefore(
        beforeMillis: Long,
        limit: Int,
        afterMillis: Long,
        afterId: Long,
    ): List<Message> =
        withContext(Dispatchers.IO) {
            resolver.queryList(
                uri = Sms.CONTENT_URI,
                projection = arrayOf(
                    SmsColumns.ID,
                    SmsColumns.THREAD_ID,
                    SmsColumns.ADDRESS,
                    SmsColumns.BODY,
                    SmsColumns.DATE,
                    SmsColumns.TYPE,
                    SmsColumns.READ,
                    SmsColumns.SUBSCRIPTION_ID,
                ),
                // Keyset paging on (date, id): the rows after the caller's last one.
                selection = "${SmsColumns.TYPE} = ? AND ${SmsColumns.DATE} < ? AND " +
                    "(${SmsColumns.DATE} > ? OR (${SmsColumns.DATE} = ? AND ${SmsColumns.ID} > ?))",
                selectionArgs = arrayOf(
                    SmsType.INBOX.toString(),
                    beforeMillis.toString(),
                    afterMillis.toString(),
                    afterMillis.toString(),
                    afterId.toString(),
                ),
                sortOrder = "${SmsColumns.DATE} ASC, ${SmsColumns.ID} ASC LIMIT $limit",
            ) { c ->
                Message(
                    id = c.long(SmsColumns.ID),
                    threadId = c.long(SmsColumns.THREAD_ID),
                    address = c.string(SmsColumns.ADDRESS).orEmpty(),
                    body = c.string(SmsColumns.BODY).orEmpty(),
                    dateMillis = c.long(SmsColumns.DATE),
                    direction = Direction.Incoming,
                    status = MessageStatus.Received,
                    read = c.int(SmsColumns.READ) != 0,
                    isMms = false,
                    subscriptionId = c.int(SmsColumns.SUBSCRIPTION_ID, -1),
                )
            }
        }

    override suspend fun threadSample(threadId: Long, limit: Int): ThreadSample = withContext(Dispatchers.IO) {
        val incoming = resolver.queryList(
            uri = Sms.CONTENT_URI,
            projection = arrayOf(SmsColumns.BODY),
            selection = "${SmsColumns.THREAD_ID} = ? AND ${SmsColumns.TYPE} = ?",
            selectionArgs = arrayOf(threadId.toString(), SmsType.INBOX.toString()),
            sortOrder = "${SmsColumns.DATE} DESC LIMIT $limit",
        ) { c -> c.string(SmsColumns.BODY).orEmpty() }
        // Anything that is neither received (1) nor a draft (3) is something the user sent.
        val sent = resolver.queryList(
            uri = Sms.CONTENT_URI,
            projection = arrayOf(SmsColumns.ID),
            selection = "${SmsColumns.THREAD_ID} = ? AND ${SmsColumns.TYPE} NOT IN (?, 3)",
            selectionArgs = arrayOf(threadId.toString(), SmsType.INBOX.toString()),
            sortOrder = "${SmsColumns.DATE} DESC LIMIT 1",
        ) { c -> c.long(SmsColumns.ID) }
        ThreadSample(incoming, sent.isNotEmpty())
    }

    override suspend fun threadSamples(threadIds: Collection<Long>, limit: Int): Map<Long, ThreadSample> =
        withContext(Dispatchers.IO) {
            if (threadIds.isEmpty()) return@withContext emptyMap()
            // One pass over what the user sent (ids only) instead of a query per thread.
            val wrote = sentThreadIds()
            coroutineScope {
                threadIds.chunked((threadIds.size + SAMPLE_PARALLELISM - 1) / SAMPLE_PARALLELISM)
                    .map { chunk ->
                        async {
                            chunk.associateWith { id -> ThreadSample(incomingBodies(id, limit), id in wrote) }
                        }
                    }
                    .awaitAll()
                    .fold(HashMap<Long, ThreadSample>(threadIds.size)) { all, part -> all.apply { putAll(part) } }
            }
        }

    /** Threads with at least one SMS that is neither received (1) nor a draft (3). */
    private fun sentThreadIds(): Set<Long> = resolver.queryList(
        uri = Sms.CONTENT_URI,
        projection = arrayOf(SmsColumns.THREAD_ID),
        selection = "${SmsColumns.TYPE} NOT IN (?, 3)",
        selectionArgs = arrayOf(SmsType.INBOX.toString()),
    ) { c -> c.long(SmsColumns.THREAD_ID) }.toHashSet()

    private fun incomingBodies(threadId: Long, limit: Int): List<String> = resolver.queryList(
        uri = Sms.CONTENT_URI,
        projection = arrayOf(SmsColumns.BODY),
        selection = "${SmsColumns.THREAD_ID} = ? AND ${SmsColumns.TYPE} = ?",
        selectionArgs = arrayOf(threadId.toString(), SmsType.INBOX.toString()),
        sortOrder = "${SmsColumns.DATE} DESC LIMIT $limit",
    ) { c -> c.string(SmsColumns.BODY).orEmpty() }

    /** The thread oldest first; with [newest], only that many of its latest messages. */
    private fun queryMessages(threadId: Long, newest: Int? = null): List<Message> {
        val all = (querySms(threadId, newest) + queryMms(threadId, newest)).sortedWith(MessageOrder)
        return if (newest != null && all.size > newest) all.takeLast(newest) else all
    }

    private fun querySms(threadId: Long, newest: Int? = null): List<Message> = resolver.queryList(
        uri = Sms.CONTENT_URI,
        projection = arrayOf(
            SmsColumns.ID,
            SmsColumns.THREAD_ID,
            SmsColumns.ADDRESS,
            SmsColumns.BODY,
            SmsColumns.DATE,
            SmsColumns.TYPE,
            SmsColumns.STATUS,
            SmsColumns.READ,
            SmsColumns.SUBSCRIPTION_ID,
        ),
        // Another app's drafts map to Sending and never finish; they are not part of the thread.
        selection = "${SmsColumns.THREAD_ID} = ? AND ${SmsColumns.TYPE} != ${SmsType.DRAFT}",
        selectionArgs = arrayOf(threadId.toString()),
        sortOrder = if (newest != null) "${SmsColumns.DATE} DESC LIMIT $newest" else "${SmsColumns.DATE} ASC",
    ) { c ->
        val type = c.int(SmsColumns.TYPE)
        Message(
            id = c.long(SmsColumns.ID),
            threadId = c.long(SmsColumns.THREAD_ID, threadId),
            address = c.string(SmsColumns.ADDRESS).orEmpty(),
            body = c.string(SmsColumns.BODY).orEmpty(),
            dateMillis = c.long(SmsColumns.DATE),
            direction = smsDirection(type),
            status = smsMessageStatus(type, c.int(SmsColumns.STATUS, SmsStatus.NONE)),
            read = c.int(SmsColumns.READ) != 0,
            isMms = false,
            subscriptionId = c.int(SmsColumns.SUBSCRIPTION_ID, -1),
        )
    }

    private class MmsRow(
        val id: Long,
        val date: Long,
        val box: Int,
        val read: Boolean,
        val subscriptionId: Int,
        val subject: String?,
        val type: Int,
        val size: Long,
        val expirySeconds: Long,
        val status: Int,
    )

    private fun queryMms(threadId: Long, newest: Int? = null): List<Message> {
        val rows = resolver.queryList(
            uri = Mms.CONTENT_URI,
            projection = arrayOf(
                MmsColumns.ID,
                MmsColumns.DATE,
                MmsColumns.MESSAGE_BOX,
                MmsColumns.READ,
                MmsColumns.SUBSCRIPTION_ID,
                MmsColumns.SUBJECT,
                MmsColumns.SUBJECT_CHARSET,
                MmsColumns.MESSAGE_TYPE,
                MmsColumns.MESSAGE_SIZE,
                MmsColumns.EXPIRY,
                MmsColumns.STATUS,
            ),
            selection = "${MmsColumns.THREAD_ID} = ? AND ${MmsColumns.MESSAGE_BOX} != ${Mms.MESSAGE_BOX_DRAFTS}",
            selectionArgs = arrayOf(threadId.toString()),
            sortOrder = newest?.let { "${MmsColumns.DATE} DESC LIMIT $it" },
        ) { c ->
            MmsRow(
                id = c.long(MmsColumns.ID),
                date = mmsDateToMillis(c.long(MmsColumns.DATE)),
                box = c.int(MmsColumns.MESSAGE_BOX),
                read = c.int(MmsColumns.READ) != 0,
                subscriptionId = c.int(MmsColumns.SUBSCRIPTION_ID, -1),
                subject = decodeMmsSubject(c.string(MmsColumns.SUBJECT), c.int(MmsColumns.SUBJECT_CHARSET)),
                type = c.int(MmsColumns.MESSAGE_TYPE),
                size = c.long(MmsColumns.MESSAGE_SIZE),
                expirySeconds = c.long(MmsColumns.EXPIRY),
                status = c.int(MmsColumns.STATUS),
            )
        }
        if (rows.isEmpty()) return emptyList()
        val parts = mmsParts(rows.map { it.id })
        return rows.map { row ->
            val direction = mmsDirection(row.box)
            val content = parts[row.id]
            val text = content?.texts?.joinToString("\n").orEmpty()
            val pending = row.type == MmsMessageType.NOTIFICATION_IND
            Message(
                id = row.id,
                threadId = threadId,
                address = mmsAddress(row.id, direction),
                body = text.ifEmpty { if (pending) "" else row.subject.orEmpty() },
                dateMillis = row.date,
                direction = direction,
                status = mmsMessageStatus(row.box, row.status),
                read = row.read,
                isMms = true,
                subscriptionId = row.subscriptionId,
                attachments = content?.attachments.orEmpty(),
                subject = row.subject?.takeIf { it.isNotBlank() && text.isNotEmpty() },
                pendingDownload = if (pending) {
                    PendingMms(
                        sizeBytes = row.size,
                        expiresAtMillis = row.expirySeconds.takeIf { it > 0 }?.let(::mmsExpiryToMillis),
                        downloading = MmsDownloads.isRunning(row.id),
                    )
                } else {
                    null
                },
            )
        }
    }

    private class MmsContent(val texts: MutableList<String> = mutableListOf(), val attachments: MutableList<Attachment> = mutableListOf())

    /** Text and media parts of each message, in part order. SMIL layout parts are skipped. */
    private fun mmsParts(messageIds: List<Long>): Map<Long, MmsContent> {
        val result = HashMap<Long, MmsContent>()
        messageIds.chunked(MAX_SQL_ARGS).forEach { chunk ->
            val placeholders = chunk.joinToString(",") { "?" }
            resolver.queryList(
                uri = Uri.parse(ProviderUris.MMS_PART),
                projection = arrayOf(
                    MmsPartColumns.ID,
                    MmsPartColumns.MESSAGE_ID,
                    MmsPartColumns.CONTENT_TYPE,
                    MmsPartColumns.TEXT,
                    MmsPartColumns.DATA,
                    MmsPartColumns.NAME,
                    MmsPartColumns.FILE_NAME,
                    MmsPartColumns.CONTENT_LOCATION,
                ),
                selection = "${MmsPartColumns.MESSAGE_ID} IN ($placeholders)",
                selectionArgs = chunk.map { it.toString() }.toTypedArray(),
                sortOrder = "${MmsPartColumns.ID} ASC",
            ) { c ->
                val partId = c.long(MmsPartColumns.ID)
                val messageId = c.long(MmsPartColumns.MESSAGE_ID)
                val type = c.string(MmsPartColumns.CONTENT_TYPE).orEmpty().lowercase()
                val content = result.getOrPut(messageId) { MmsContent() }
                when {
                    type == MmsPartColumns.SMIL -> Unit
                    type == MmsPartColumns.TEXT_PLAIN -> {
                        val text = if (c.string(MmsPartColumns.DATA) != null) {
                            readPartText(partId)
                        } else {
                            c.string(MmsPartColumns.TEXT)
                        }
                        text?.takeIf { it.isNotEmpty() }?.let(content.texts::add)
                    }
                    else -> content.attachments += Attachment(
                        uri = ProviderUris.mmsPart(partId),
                        contentType = type,
                        name = c.string(MmsPartColumns.NAME)
                            ?: c.string(MmsPartColumns.FILE_NAME)
                            ?: c.string(MmsPartColumns.CONTENT_LOCATION),
                    )
                }
                Unit
            }
        }
        return result
    }

    private fun readPartText(partId: Long): String? = try {
        resolver.openInputStream(Uri.parse(ProviderUris.mmsPart(partId)))
            ?.bufferedReader(Charsets.UTF_8)
            ?.use { it.readText() }
    } catch (e: IOException) {
        Log.w(TAG, "Cannot read MMS part $partId", e)
        null
    } catch (e: SecurityException) {
        null
    }

    /** Sender of incoming MMS, first recipient of outgoing ones. */
    private fun mmsAddress(messageId: Long, direction: Direction): String {
        val wanted = if (direction == Direction.Incoming) MmsAddrColumns.TYPE_FROM else MmsAddrColumns.TYPE_TO
        return resolver.queryList(
            uri = Uri.parse(ProviderUris.mmsAddr(messageId)),
            projection = arrayOf(MmsAddrColumns.ADDRESS, MmsAddrColumns.TYPE),
            selection = "${MmsAddrColumns.TYPE} = ?",
            selectionArgs = arrayOf(wanted.toString()),
        ) { c ->
            c.string(MmsAddrColumns.ADDRESS)?.takeIf { it != MmsAddrColumns.INSERT_ADDRESS_TOKEN }
        }.firstOrNull().orEmpty()
    }

    // endregion

    private inline fun safeWrite(block: () -> Unit) {
        try {
            block()
        } catch (e: SecurityException) {
            Log.w(TAG, "No permission to write to the message store", e)
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Message store write failed", e)
        }
    }

    private companion object {
        /** Stays well below SQLite's bound-parameter limit. */
        const val MAX_SQL_ARGS = 500

        /** Threads sampled side by side; the provider serves a few binder calls at once well. */
        const val SAMPLE_PARALLELISM = 4

        /** Messages in the first, quick load of a long thread: a few screens' worth. */
        const val FIRST_WINDOW = 60
    }
}
