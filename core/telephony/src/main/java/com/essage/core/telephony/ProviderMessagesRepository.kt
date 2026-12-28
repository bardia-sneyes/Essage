package com.essage.core.telephony

import android.content.ContentResolver
import android.provider.ContactsContract
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.provider.Telephony.Mms
import android.provider.Telephony.Sms
import android.provider.Telephony.Threads
import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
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

    /** Fires when the contacts permission or the business names changed, so lists that show names read them again. */
    private val contactsRefresh = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    override fun onContactsPermissionChanged() {
        contacts.permissionChanged()
        contactsRefresh.tryEmit(Unit)
    }

    override fun useBrands(find: (address: String) -> Brand?) {
        contacts.brands = find
    }

    override fun onBrandsChanged() {
        contactsRefresh.tryEmit(Unit)
    }

    override fun conversations(): Flow<List<Conversation>> =
        // Contacts too: a number saved as a contact shows its new name on the row at once.
        providerFlow(resolver, messageStoreUris + ContactsContract.Contacts.CONTENT_URI, contactsRefresh) {
            queryConversations(threadId = null)
        }

    override fun contactsChanges(): Flow<Unit> =
        providerFlow(resolver, listOf(ContactsContract.Contacts.CONTENT_URI), contactsRefresh) {
            contacts.invalidate()
            System.nanoTime()
        }.drop(1).map { }

    override fun messages(threadId: Long): Flow<List<Message>> = flow {
        // A long thread shows its newest screenfuls at once; the full history follows.
        val recent = try {
            queryMessages(threadId, newest = FIRST_WINDOW)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Only the quick first look failed; the full load below retries on its own.
            Log.w(TAG, "Quick load of thread $threadId failed", e)
            emptyList()
        }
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

    override suspend fun deleteThread(threadId: Long): Boolean = withContext(Dispatchers.IO) {
        safeDelete { resolver.delete(ContentUris.withAppendedId(Threads.CONTENT_URI, threadId), null, null) }
    }

    override suspend fun deleteMessage(id: Long, isMms: Boolean): Boolean = withContext(Dispatchers.IO) {
        val base = if (isMms) Mms.CONTENT_URI else Sms.CONTENT_URI
        safeDelete { resolver.delete(ContentUris.withAppendedId(base, id), null, null) }
    }

    override suspend fun recipient(address: String): Recipient = withContext(Dispatchers.IO) {
        contacts.lookup(address)
    }

    override suspend fun search(query: String, limit: Int): List<SearchHit> = withContext(Dispatchers.IO) {
        if (query.isBlank() || limit <= 0) return@withContext emptyList()
        val messages = ProviderSearch(resolver).search(query, limit)
        if (messages.isEmpty()) return@withContext emptyList()
        val titles = threadTitles(messages.mapTo(HashSet()) { it.threadId })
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

    private fun queryThreadRows(selection: String?, selectionArgs: Array<String>?): List<ThreadRow> {
        val uri = Threads.CONTENT_URI.buildUpon()
            .appendQueryParameter("simple", "true")
            .build()
        return resolver.queryList(
            uri = uri,
            projection = arrayOf(
                ThreadColumns.ID,
                ThreadColumns.DATE,
                ThreadColumns.MESSAGE_COUNT,
                ThreadColumns.RECIPIENT_IDS,
                ThreadColumns.SNIPPET,
            ),
            selection = selection,
            selectionArgs = selectionArgs,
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
    }

    /** Display titles of just these threads (no unread counts, no other threads), by thread id. */
    private fun threadTitles(threadIds: Set<Long>): Map<Long, String> {
        val rows = threadIds.chunked(MAX_SQL_ARGS).flatMap { chunk ->
            queryThreadRows(
                "${ThreadColumns.ID} IN (${sqlPlaceholders(chunk.size)})",
                chunk.map { it.toString() }.toTypedArray(),
            )
        }
        if (rows.isEmpty()) return emptyMap()
        val addresses = canonicalAddresses()
        return rows.associate { row ->
            row.id to row.recipientIds.mapNotNull { addresses[it] }.joinToString(", ") { contacts.lookup(it).label }
        }
    }

    private fun queryConversations(threadId: Long?): List<Conversation> {
        val rows = queryThreadRows(
            selection = threadId?.let { "${ThreadColumns.ID} = ?" },
            selectionArgs = threadId?.let { arrayOf(it.toString()) },
        )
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

    override suspend fun incomingSmsIn(threadIds: Collection<Long>): List<Message> = withContext(Dispatchers.IO) {
        if (threadIds.isEmpty()) return@withContext emptyList()
        resolver.queryList(
            uri = Sms.CONTENT_URI,
            projection = RECEIVED_SMS,
            // Ids are numbers: nothing to escape.
            selection = "${SmsColumns.TYPE} = ? AND ${SmsColumns.THREAD_ID} IN (${threadIds.joinToString(",")})",
            selectionArgs = arrayOf(SmsType.INBOX.toString()),
            sortOrder = "${SmsColumns.DATE} ASC, ${SmsColumns.ID} ASC",
        ) { c -> c.toReceivedSms() }
    }

    private fun Cursor.toReceivedSms(): Message =
        Message(
            id = long(SmsColumns.ID),
            threadId = long(SmsColumns.THREAD_ID),
            address = string(SmsColumns.ADDRESS).orEmpty(),
            body = string(SmsColumns.BODY).orEmpty(),
            dateMillis = long(SmsColumns.DATE),
            direction = Direction.Incoming,
            status = MessageStatus.Received,
            read = int(SmsColumns.READ) != 0,
            isMms = false,
            subscriptionId = int(SmsColumns.SUBSCRIPTION_ID, -1),
        )

    override suspend fun incomingSmsBefore(
        beforeMillis: Long,
        limit: Int,
        afterMillis: Long,
        afterId: Long,
    ): List<Message> =
        withContext(Dispatchers.IO) {
            resolver.queryList(
                uri = Sms.CONTENT_URI,
                projection = RECEIVED_SMS,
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
                sortOrder = "${SmsColumns.DATE} ASC, ${SmsColumns.ID} ASC",
                limit = limit,
            ) { c -> c.toReceivedSms() }
        }

    override suspend fun recentMessages(threadId: Long, limit: Int): List<Message> =
        withContext(Dispatchers.IO) { queryMessages(threadId, newest = limit).asReversed() }

    override suspend fun threadSample(threadId: Long, limit: Int): ThreadSample = withContext(Dispatchers.IO) {
        val incoming = resolver.queryList(
            uri = Sms.CONTENT_URI,
            projection = arrayOf(SmsColumns.BODY),
            selection = "${SmsColumns.THREAD_ID} = ? AND ${SmsColumns.TYPE} = ?",
            selectionArgs = arrayOf(threadId.toString(), SmsType.INBOX.toString()),
            sortOrder = "${SmsColumns.DATE} DESC",
            limit = limit,
        ) { c -> c.string(SmsColumns.BODY).orEmpty() }
        ThreadSample(incoming, hasOutgoing(threadId))
    }

    /** True when the user wrote an SMS or MMS in the thread (see [WRITTEN_SMS]). */
    private fun hasOutgoing(threadId: Long): Boolean {
        val args = arrayOf(threadId.toString())
        val sms = resolver.queryList(
            uri = Sms.CONTENT_URI,
            projection = arrayOf(SmsColumns.ID),
            selection = "${SmsColumns.THREAD_ID} = ? AND $WRITTEN_SMS",
            selectionArgs = args,
            limit = 1,
        ) { c -> c.long(SmsColumns.ID) }
        if (sms.isNotEmpty()) return true
        return resolver.queryList(
            uri = Mms.CONTENT_URI,
            projection = arrayOf(MmsColumns.ID),
            selection = "${MmsColumns.THREAD_ID} = ? AND ${MmsColumns.MESSAGE_BOX} NOT IN (${MmsBox.INBOX}, ${MmsBox.DRAFTS})",
            selectionArgs = args,
            limit = 1,
        ) { c -> c.long(MmsColumns.ID) }.isNotEmpty()
    }

    override suspend fun threadSamples(threadIds: Collection<Long>, limit: Int): Map<Long, ThreadSample> =
        threadSamples(threadIds, limit, sentThreads = null)

    override suspend fun threadSamples(
        threadIds: Collection<Long>,
        limit: Int,
        sentThreads: Set<Long>?,
    ): Map<Long, ThreadSample> =
        withContext(Dispatchers.IO) {
            if (threadIds.isEmpty()) return@withContext emptyMap()
            // One pass over what the user sent (ids only) instead of a query per thread.
            val wrote = sentThreads ?: findSentThreads(threadIds)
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

    override suspend fun sentThreadIds(): Set<Long> = withContext(Dispatchers.IO) { findSentThreads(null) }

    /**
     * Threads with at least one SMS ([WRITTEN_SMS]) or MMS the user wrote; only among [only]
     * when given and small enough to list in the query.
     */
    private fun findSentThreads(only: Collection<Long>?): Set<Long> {
        val found = HashSet<Long>()
        val restrict = only != null && only.size <= MAX_SQL_ARGS
        val smsBase = WRITTEN_SMS
        val mmsBase = "${MmsColumns.MESSAGE_BOX} NOT IN (${MmsBox.INBOX}, ${MmsBox.DRAFTS})"
        val args = if (restrict) only!!.map { it.toString() }.toTypedArray() else null
        val inList = { column: String -> if (restrict) " AND $column IN (${sqlPlaceholders(only!!.size)})" else "" }
        // Rows go straight into the set; no list of every sent message is built.
        resolver.queryList(
            uri = Sms.CONTENT_URI,
            projection = arrayOf(SmsColumns.THREAD_ID),
            selection = smsBase + inList(SmsColumns.THREAD_ID),
            selectionArgs = args,
        ) { c -> found.add(c.long(SmsColumns.THREAD_ID)); null }
        resolver.queryList(
            uri = Mms.CONTENT_URI,
            projection = arrayOf(MmsColumns.THREAD_ID),
            selection = mmsBase + inList(MmsColumns.THREAD_ID),
            selectionArgs = args,
        ) { c -> found.add(c.long(MmsColumns.THREAD_ID)); null }
        return found
    }

    private fun incomingBodies(threadId: Long, limit: Int): List<String> = resolver.queryList(
        uri = Sms.CONTENT_URI,
        projection = arrayOf(SmsColumns.BODY),
        selection = "${SmsColumns.THREAD_ID} = ? AND ${SmsColumns.TYPE} = ?",
        selectionArgs = arrayOf(threadId.toString(), SmsType.INBOX.toString()),
        sortOrder = "${SmsColumns.DATE} DESC",
        limit = limit,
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
        sortOrder = if (newest != null) "${SmsColumns.DATE} DESC" else "${SmsColumns.DATE} ASC",
        limit = newest,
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
            sortOrder = newest?.let { "${MmsColumns.DATE} DESC" },
            limit = newest,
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
        val addresses = mmsAddresses(rows.associate { it.id to mmsDirection(it.box) })
        return rows.map { row ->
            val direction = mmsDirection(row.box)
            val content = parts[row.id]
            val text = content?.texts?.joinToString("\n").orEmpty()
            val pending = row.type == MmsMessageType.NOTIFICATION_IND
            Message(
                id = row.id,
                threadId = threadId,
                address = addresses[row.id].orEmpty(),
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
                    MmsPartColumns.CHARSET,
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
                val rawType = c.string(MmsPartColumns.CONTENT_TYPE)
                // Parameters (`; charset=...`) are not part of the type.
                val type = mimeTypeOf(rawType)
                val content = result.getOrPut(messageId) { MmsContent() }
                when {
                    type == MmsPartColumns.SMIL -> Unit
                    type == MmsPartColumns.TEXT_PLAIN -> {
                        // The text column is the cheap way; the stored file only when it is empty.
                        val text = c.string(MmsPartColumns.TEXT)?.takeIf { it.isNotEmpty() }
                            ?: if (c.string(MmsPartColumns.DATA) != null) {
                                readPartText(partId, c.int(MmsPartColumns.CHARSET), contentTypeParameter(rawType, "charset"))
                            } else {
                                null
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

    /** Text of a part stored as a file, decoded in the part's charset; at most [MAX_TEXT_PART_BYTES] are read. */
    private fun readPartText(partId: Long, charsetId: Int, headerCharset: String?): String? = try {
        resolver.openInputStream(Uri.parse(ProviderUris.mmsPart(partId)))?.use { input ->
            decodePartText(input.readCapped(MAX_TEXT_PART_BYTES), charsetId, headerCharset)
        }
    } catch (e: IOException) {
        Log.w(TAG, "Cannot read MMS part $partId", e)
        null
    } catch (e: SecurityException) {
        null
    }

    private fun InputStream.readCapped(max: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        while (out.size() < max) {
            val n = read(buffer, 0, minOf(buffer.size, max - out.size()))
            if (n < 0) break
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }

    /**
     * Sender of each incoming MMS, first recipient of each outgoing one: one query per
     * [MAX_SQL_ARGS] messages instead of one per message. Falls back to a query per message when
     * the provider does not serve the table of all addresses.
     */
    private fun mmsAddresses(directions: Map<Long, Direction>): Map<Long, String> {
        val ids = directions.keys.toList()
        val found = HashMap<Long, String>()
        if (!addrBatchBroken) {
            ids.chunked(MAX_SQL_ARGS).forEach { chunk ->
                val rows = resolver.queryList(
                    uri = Uri.parse(ProviderUris.MMS_ADDR),
                    projection = arrayOf(MmsAddrColumns.MESSAGE_ID, MmsAddrColumns.ADDRESS, MmsAddrColumns.TYPE),
                    selection = "${MmsAddrColumns.MESSAGE_ID} IN (${sqlPlaceholders(chunk.size)}) AND " +
                        "${MmsAddrColumns.TYPE} IN (${MmsAddrColumns.TYPE_FROM}, ${MmsAddrColumns.TYPE_TO})",
                    selectionArgs = chunk.map { it.toString() }.toTypedArray(),
                ) { c ->
                    MmsAddrRow(c.long(MmsAddrColumns.MESSAGE_ID), c.int(MmsAddrColumns.TYPE), c.string(MmsAddrColumns.ADDRESS))
                }
                found += mmsAddressesByMessage(rows, directions)
            }
        }
        val batchHits = found.size
        for (id in ids) {
            if (id in found) continue
            val address = mmsAddress(id, directions.getValue(id))
            if (address.isNotEmpty()) found[id] = address
        }
        // Per-message queries found what the batch query could not: it is unsupported here.
        if (batchHits == 0 && found.isNotEmpty()) addrBatchBroken = true
        return found
    }

    @Volatile private var addrBatchBroken = false

    /** Sender of an incoming MMS, first recipient of an outgoing one, by a query of its own. */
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

    /** Runs a provider delete; true when it removed at least one row, false when it failed or removed none. */
    private inline fun safeDelete(block: () -> Int): Boolean = try {
        block() > 0
    } catch (e: SecurityException) {
        Log.w(TAG, "No permission to write to the message store", e)
        false
    } catch (e: IllegalArgumentException) {
        Log.w(TAG, "Message store write failed", e)
        false
    }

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
        /**
         * Picks the texts the user wrote: neither received nor a draft, and not only "11", which tells
         * an advertiser's line to stop. That reply mustn't make the thread a conversation, or the ad
         * filter would stop hiding what the line still sends.
         */
        const val WRITTEN_SMS = "${SmsColumns.TYPE} NOT IN (${SmsType.INBOX}, ${SmsType.DRAFT}) AND " +
            "(${SmsColumns.BODY} IS NULL OR TRIM(${SmsColumns.BODY}) NOT IN ('11', '۱۱', '١١'))"

        /** What [toReceivedSms] reads. */
        val RECEIVED_SMS = arrayOf(
            SmsColumns.ID,
            SmsColumns.THREAD_ID,
            SmsColumns.ADDRESS,
            SmsColumns.BODY,
            SmsColumns.DATE,
            SmsColumns.TYPE,
            SmsColumns.READ,
            SmsColumns.SUBSCRIPTION_ID,
        )

        /** Stays well below SQLite's bound-parameter limit. */
        const val MAX_SQL_ARGS = 500

        /** Threads sampled side by side; the provider serves a few binder calls at once well. */
        const val SAMPLE_PARALLELISM = 4

        /** The most a text part stored as a file is read for: far more than any real message. */
        const val MAX_TEXT_PART_BYTES = 1 shl 20

        /** Messages in the first, quick load of a long thread: a few screens' worth. */
        const val FIRST_WINDOW = 60
    }
}
