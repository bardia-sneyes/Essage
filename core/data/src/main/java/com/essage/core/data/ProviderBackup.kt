package com.essage.core.data

import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.Telephony.Mms
import android.provider.Telephony.Sms
import android.provider.Telephony.Threads
import android.util.JsonReader
import android.util.JsonWriter
import android.util.Log
import androidx.core.net.toUri
import com.essage.core.intelligence.MoneyData
import com.essage.core.otp.SenderOtpRule
import com.essage.core.telephony.Telephony
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.OutputStreamWriter

/**
 * What a backup carries besides messages, conversation flags, blocked numbers and spam lists:
 * drafts, waiting scheduled messages, per-sender code rules and what the user said about their money. [database] is read for the code
 * rules, which [OtpSenderRules] cannot list.
 */
internal class BackupStores(
    val drafts: Drafts,
    val scheduled: ScheduledMessages,
    val otpRules: OtpSenderRules,
    val database: DataDatabase,
    val money: SqlMoney,
)

/** [Backup] reading and writing the Telephony provider. */
internal class ProviderBackup(
    context: Context,
    private val prefs: SqlConversationPrefs,
    private val blocking: SystemBlocking,
    private val spam: SqlSpamLists,
    private val telephony: () -> Telephony,
    private val clock: () -> Long = System::currentTimeMillis,
    /** Null leaves drafts, scheduled messages and code rules out of backups and restores. */
    private val stores: BackupStores? = null,
) : Backup {

    private val context = context.applicationContext
    private val resolver: ContentResolver = this.context.contentResolver

    // region Export

    override suspend fun export(
        uri: Uri,
        includeMms: Boolean,
        includeAttachments: Boolean,
        annotator: BackupAnnotator?,
        progress: (done: Int, total: Int) -> Unit,
    ): ExportResult = withContext(Dispatchers.IO) {
        val job = coroutineContext
        var opened = false
        try {
            val smsTotal = count(Sms.CONTENT_URI, null)
            val mmsTotal = if (includeMms) count(Mms.CONTENT_URI, MMS_MESSAGES) else 0
            val total = smsTotal + mmsTotal
            var done = 0
            var smsWritten = 0
            var mmsWritten = 0
            progress(0, total)
            annotator?.prepare()
            val prefsSection = currentPrefs()

            openForWriting(uri).use { stream ->
                opened = true
                val json = JsonWriter(OutputStreamWriter(BufferedOutputStream(stream), Charsets.UTF_8))
                val writer = BackupWriter(json)
                writer.begin(BackupHeader(BackupFormat.VERSION, clock(), includeMms && includeAttachments, smsTotal, mmsTotal))
                writer.prefs(prefsSection)

                query(Sms.CONTENT_URI, SMS_PROJECTION, null, "${Sms.DATE} ASC") { c ->
                    job.ensureActive()
                    val record = c.toSmsRecord()
                    val info = BackupMessageInfo(
                        threadId = c.longOrZero(Sms.THREAD_ID),
                        address = record.address,
                        body = record.body,
                        dateMillis = record.dateMillis,
                        isIncoming = record.type == Sms.MESSAGE_TYPE_INBOX,
                        isMms = false,
                    )
                    writer.sms(record, annotate(annotator, info))
                    smsWritten++
                    if (++done % PROGRESS_EVERY == 0) progress(done, maxOf(total, done))
                }

                writer.startMms()
                if (includeMms) {
                    val threads = threadAddresses()
                    query(Mms.CONTENT_URI, MMS_PROJECTION, MMS_MESSAGES, "${Mms.DATE} ASC") { c ->
                        job.ensureActive()
                        val record = c.toMmsRecord(threads, includeAttachments)
                        if (record != null) {
                            val info = BackupMessageInfo(
                                threadId = c.longOrZero(Mms.THREAD_ID),
                                address = record.threadAddresses.firstOrNull(),
                                body = record.parts.filter { it.contentType.equals("text/plain", ignoreCase = true) }
                                    .mapNotNull { it.text }.joinToString("\n").ifEmpty { null },
                                dateMillis = record.dateSeconds * 1000,
                                isIncoming = record.box == Mms.MESSAGE_BOX_INBOX,
                                isMms = true,
                            )
                            writer.mms(record, annotate(annotator, info))
                            mmsWritten++
                        }
                        if (++done % PROGRESS_EVERY == 0) progress(done, maxOf(total, done))
                    }
                }
                annotator?.let { writer.threads(it.threads()) }
                writer.end()
                json.flush()
            }
            progress(done, maxOf(total, done))
            ExportResult(smsWritten, mmsWritten)
        } catch (e: Throwable) {
            // Cancelled or failed: no half-written file is left behind. A document that was never
            // written to is removed only when it is empty, so a file the user chose to overwrite survives.
            discardDocument(uri, onlyIfEmpty = !opened)
            throw e
        }
    }

    /** The annotator's fields for one message; a failing annotator costs that message's analysis, not the export. */
    private suspend fun annotate(annotator: BackupAnnotator?, info: BackupMessageInfo): Map<String, Any?>? {
        if (annotator == null) return null
        return try {
            annotator.message(info)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "Could not annotate a message", e)
            null
        }
    }

    private fun discardDocument(uri: Uri, onlyIfEmpty: Boolean) {
        try {
            if (!DocumentsContract.isDocumentUri(context, uri)) return
            if (onlyIfEmpty && !isEmptyDocument(uri)) return
            DocumentsContract.deleteDocument(resolver, uri)
        } catch (e: Exception) {
            Log.w(TAG, "Could not remove the unfinished backup", e)
        }
    }

    private fun isEmptyDocument(uri: Uri): Boolean =
        resolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_SIZE), null, null, null)?.use { c ->
            c.moveToFirst() && !c.isNull(0) && c.getLong(0) == 0L
        } == true

    private suspend fun currentPrefs(): BackupPrefs {
        val conversations = prefs.snapshot()
            .filter { it.participantKey.isNotEmpty() && !it.isEmpty }
            .map { PrefRecord(it.participantKey, it.pinnedAtMillis, it.archivedAtMillis, it.mutedUntilMillis, it.name) }
        val blocked = (blocking.systemList() + blocking.localAddresses())
            .distinctBy { ParticipantKey.normalize(it) }
        val extras = stores
        return BackupPrefs(
            conversations = conversations,
            blocked = blocked,
            spam = spam.backup(),
            drafts = extras?.drafts?.current().orEmpty()
                .filter { it.text.isNotBlank() && it.addresses.isNotEmpty() }
                .map { DraftRecord(it.addresses, it.text, it.updatedAtMillis) },
            scheduled = extras?.scheduled?.all()?.first().orEmpty()
                .filter { it.state == ScheduledState.Pending && it.attachments.isEmpty() && it.text.isNotBlank() }
                .map { ScheduledRecord(it.addresses, it.text, it.sendAtMillis, it.createdAtMillis) },
            otpRules = extras?.let { otpRuleRecords(it.database) }.orEmpty(),
            money = extras?.money?.current() ?: MoneyData(),
        )
    }

    private fun otpRuleRecords(database: DataDatabase): List<OtpRuleRecord> = database.readableDatabase.query(
        DataDatabase.OtpRules.TABLE,
        arrayOf(DataDatabase.OtpRules.KEY, DataDatabase.OtpRules.KIND, DataDatabase.OtpRules.POSITION, DataDatabase.OtpRules.LENGTH),
        null, null, null, null, null,
    ).use { c ->
        buildList {
            while (c.moveToNext()) {
                // Kind 0 is "never sends codes" (see SqlOtpRules); anything else picks a number.
                add(OtpRuleRecord(c.getString(0), never = c.getInt(1) == 0, index = c.getInt(2), length = c.getInt(3)))
            }
        }
    }

    private fun openForWriting(uri: Uri): OutputStream = try {
        resolver.openOutputStream(uri, "wt")
    } catch (e: FileNotFoundException) {
        null
    } catch (e: IllegalArgumentException) {
        // Some document providers don't know "wt".
        null
    } ?: resolver.openOutputStream(uri, "w") ?: throw IOException("Cannot write to $uri")

    private fun Cursor.toSmsRecord() = SmsRecord(
        address = stringOrNull(Sms.ADDRESS),
        body = stringOrNull(Sms.BODY),
        dateMillis = longOrZero(Sms.DATE),
        dateSentMillis = longOrZero(Sms.DATE_SENT),
        type = longOrZero(Sms.TYPE).toInt(),
        read = longOrZero(Sms.READ) != 0L,
        seen = longOrZero(Sms.SEEN) != 0L,
        status = (nullableLong(Sms.STATUS) ?: -1L).toInt(),
        subject = stringOrNull(Sms.SUBJECT),
        serviceCenter = stringOrNull(Sms.SERVICE_CENTER),
        protocol = nullableLong(Sms.PROTOCOL)?.toInt(),
        locked = longOrZero(Sms.LOCKED) != 0L,
    )

    private fun Cursor.toMmsRecord(threads: Map<Long, List<String>>, includeAttachments: Boolean): MmsRecord? {
        val id = longOrZero(Mms._ID)
        val addresses = queryList("content://mms/$id/addr".toUri(), arrayOf(Mms.Addr.ADDRESS, Mms.Addr.TYPE, Mms.Addr.CHARSET)) { a ->
            val address = a.stringOrNull(Mms.Addr.ADDRESS) ?: return@queryList null
            MmsAddressRecord(address, a.longOrZero(Mms.Addr.TYPE).toInt(), a.nullableLong(Mms.Addr.CHARSET)?.toInt())
        }
        val parts = queryList("content://mms/$id/part".toUri(), PART_PROJECTION) { p -> p.toPartRecord(includeAttachments) }
        val box = longOrZero(Mms.MESSAGE_BOX).toInt()
        val threadAddresses = threads[longOrZero(Mms.THREAD_ID)]
            ?: fallbackThreadAddresses(box, addresses)
        return MmsRecord(
            dateSeconds = longOrZero(Mms.DATE),
            dateSentSeconds = longOrZero(Mms.DATE_SENT),
            box = box,
            read = longOrZero(Mms.READ) != 0L,
            seen = longOrZero(Mms.SEEN) != 0L,
            subject = stringOrNull(Mms.SUBJECT),
            subjectCharset = nullableLong(Mms.SUBJECT_CHARSET)?.toInt(),
            messageType = longOrZero(Mms.MESSAGE_TYPE).toInt(),
            messageId = stringOrNull(Mms.MESSAGE_ID),
            contentType = stringOrNull(Mms.CONTENT_TYPE),
            threadAddresses = threadAddresses,
            addresses = addresses,
            parts = parts,
        )
    }

    private fun Cursor.toPartRecord(includeAttachments: Boolean): MmsPartRecord {
        val partId = longOrZero(Mms.Part._ID)
        val contentType = stringOrNull(Mms.Part.CONTENT_TYPE) ?: "application/octet-stream"
        val isText = isTextPart(contentType)
        val partUri = ContentUris.withAppendedId(Mms.Part.CONTENT_URI, partId)
        val text = if (isText) stringOrNull(Mms.Part.TEXT) ?: readBytes(partUri)?.toString(Charsets.UTF_8) else null
        val data = if (!isText && includeAttachments) readBytes(partUri) else null
        return MmsPartRecord(
            contentType = contentType,
            text = text,
            name = stringOrNull(Mms.Part.NAME),
            fileName = stringOrNull(Mms.Part.FILENAME),
            contentId = stringOrNull(Mms.Part.CONTENT_ID),
            contentLocation = stringOrNull(Mms.Part.CONTENT_LOCATION),
            charset = nullableLong(Mms.Part.CHARSET)?.toInt(),
            data = data,
        )
    }

    /** The part's bytes, or null when it is unreadable or bigger than [MAX_ATTACHMENT_BYTES] (never held in memory past that). */
    private fun readBytes(uri: Uri): ByteArray? = try {
        resolver.openInputStream(uri)?.use { input -> readAtMost(input, MAX_ATTACHMENT_BYTES) }
    } catch (e: IOException) {
        Log.w(TAG, "Cannot read $uri", e)
        null
    } catch (e: RuntimeException) {
        null
    }

    // endregion

    // region Import

    override suspend fun import(
        uri: Uri,
        progress: (done: Int, total: Int) -> Unit,
    ): ImportResult = withContext(Dispatchers.IO) {
        // Only the default SMS app may write messages; the rest of the file (Essage's own settings
        // and lists) restores either way, and the messages are counted so the user hears why.
        val writeMessages = isDefaultSmsApp()
        val job = coroutineContext
        val threads = if (writeMessages) threadAddresses() else emptyMap()
        val existing = DuplicateSet()
        if (writeMessages) {
            existingSmsKeys(existing)
            existingMmsKeys(threads, existing)
        }

        val visitor = ImportVisitor(job, existing, HashMap(threads), progress, writeMessages)
        val input = resolver.openInputStream(uri) ?: throw IOException("Cannot read $uri")
        input.use { stream ->
            val reader = JsonReader(InputStreamReader(BufferedInputStream(stream), Charsets.UTF_8))
            BackupReader(reader).read(visitor)
        }
        visitor.flushSms()
        progress(visitor.done, maxOf(visitor.total, visitor.done))

        val prefsRestored = restorePrefs(visitor.prefs)
        ImportResult(
            smsRestored = visitor.smsRestored,
            mmsRestored = visitor.mmsRestored,
            duplicatesSkipped = visitor.duplicates,
            failed = visitor.failed,
            prefsRestored = prefsRestored,
            needsDefault = visitor.needsDefault,
        )
    }

    /**
     * The role check the rest of the app trusts, with the provider's answer as a second opinion:
     * on some phones `getDefaultSmsPackage` answers null or another package while Essage holds the role.
     */
    private fun isDefaultSmsApp(): Boolean {
        val role = try {
            telephony().role.isDefault()
        } catch (e: RuntimeException) {
            Log.w(TAG, "Cannot read the SMS role", e)
            false
        }
        if (role) return true
        val provider = Sms.getDefaultSmsPackage(context)
        if (provider == context.packageName) return true
        Log.w(TAG, "Not the default SMS app: role held=$role, provider says $provider, we are ${context.packageName}")
        return false
    }

    private inner class ImportVisitor(
        private val job: kotlin.coroutines.CoroutineContext,
        private val existing: DuplicateSet,
        /** Thread id -> recipients; grows when a thread the restore created is met. */
        private val threads: MutableMap<Long, List<String>>,
        private val progress: (Int, Int) -> Unit,
        /** False when Essage is not the default SMS app: messages are counted in [needsDefault], not written. */
        private val writeMessages: Boolean,
    ) : BackupVisitor {
        private val unknownThreads = HashSet<Long>()
        var total = 0
        var done = 0
        var smsRestored = 0
        var mmsRestored = 0
        var duplicates = 0
        var failed = 0
        var needsDefault = 0
        var prefs: BackupPrefs? = null
        private val batch = ArrayList<ContentValues>(SMS_BATCH)

        override fun header(header: BackupHeader) {
            total = header.smsCount + header.mmsCount
            progress(0, total)
        }

        override fun prefs(prefs: BackupPrefs) {
            this.prefs = prefs
        }

        override fun sms(record: SmsRecord) {
            job.ensureActive()
            if (!writeMessages) {
                needsDefault++
                tick()
                return
            }
            val type = restoredSmsType(record.type)
            val keys = listOf(
                DuplicateKeys.sms(record.address, record.dateMillis, record.body, record.type),
                DuplicateKeys.sms(record.address, record.dateMillis, record.body, type),
            ).distinct()
            if (record.address.isNullOrBlank() || keys.any { it in existing }) {
                if (!record.address.isNullOrBlank()) duplicates++ else failed++
            } else {
                keys.forEach(existing::add)
                batch += record.toValues(type)
                if (batch.size >= SMS_BATCH) flushSms()
            }
            tick()
        }

        override fun mms(record: MmsRecord) {
            job.ensureActive()
            if (!writeMessages) {
                needsDefault++
                tick()
                return
            }
            flushSms()
            val box = restoredMmsBox(record.box)
            val key = ParticipantKey.of(record.threadAddresses)
            val keys = listOf(
                DuplicateKeys.mms(key, record.dateSeconds, record.box, record.messageId),
                DuplicateKeys.mms(key, record.dateSeconds, box, record.messageId),
            ).distinct()
            if (keys.any { it in existing } && isRestoredAlready(record, key, box)) {
                duplicates++
            } else if (insertMms(record, box)) {
                keys.forEach(existing::add)
                mmsRestored++
            } else {
                failed++
            }
            tick()
        }

        /**
         * The key matched, so the message is probably here. With an MMSC message id that is certain;
         * without one (same second, same box, no id) the texts must agree too, which is read from
         * the provider only now, on the collision.
         */
        private fun isRestoredAlready(record: MmsRecord, key: String, box: Int): Boolean {
            if (!record.messageId.isNullOrEmpty()) return true
            val wanted = DuplicateKeys.text(record.parts.filter { isPlainText(it.contentType) }.map { it.text })
            var found = false
            val boxes = setOf(record.box, box).joinToString(",")
            query(
                Mms.CONTENT_URI,
                arrayOf(Mms._ID, Mms.THREAD_ID),
                "$MMS_MESSAGES AND ${Mms.DATE} = ${record.dateSeconds} AND ${Mms.MESSAGE_BOX} IN ($boxes)",
                null,
            ) { c ->
                if (!found && ParticipantKey.of(recipientsOf(c.longOrZero(Mms.THREAD_ID))) == key) {
                    val id = c.longOrZero(Mms._ID)
                    val texts = queryList("content://mms/$id/part".toUri(), PART_PROJECTION) { p -> p.toPartRecord(false) }
                        .filter { isPlainText(it.contentType) }
                        .map { it.text }
                    found = DuplicateKeys.text(texts) == wanted
                }
            }
            return found
        }

        private fun recipientsOf(threadId: Long): List<String> {
            threads[threadId]?.let { return it }
            // A thread this restore created: read the thread table again, once per unknown id.
            if (unknownThreads.add(threadId)) threads.putAll(threadAddresses())
            return threads[threadId].orEmpty()
        }

        fun flushSms() {
            if (batch.isEmpty()) return
            val inserted = try {
                resolver.bulkInsert(Sms.CONTENT_URI, batch.toTypedArray())
            } catch (e: RuntimeException) {
                Log.w(TAG, "SMS restore batch failed", e)
                0
            }
            smsRestored += inserted
            failed += batch.size - inserted
            batch.clear()
        }

        private fun tick() {
            if (++done % PROGRESS_EVERY == 0) progress(done, maxOf(total, done))
        }
    }

    private fun SmsRecord.toValues(type: Int) = ContentValues().apply {
        put(Sms.ADDRESS, address)
        put(Sms.BODY, body.orEmpty())
        put(Sms.DATE, dateMillis)
        put(Sms.DATE_SENT, dateSentMillis)
        put(Sms.TYPE, type)
        put(Sms.READ, if (read) 1 else 0)
        put(Sms.SEEN, if (seen) 1 else 0)
        put(Sms.STATUS, if (type != this@toValues.type && type == Sms.MESSAGE_TYPE_FAILED) Sms.STATUS_FAILED else status)
        subject?.let { put(Sms.SUBJECT, it) }
        serviceCenter?.let { put(Sms.SERVICE_CENTER, it) }
        protocol?.let { put(Sms.PROTOCOL, it) }
        put(Sms.LOCKED, if (locked) 1 else 0)
    }

    private fun insertMms(record: MmsRecord, box: Int): Boolean {
        val recipients = record.threadAddresses.ifEmpty { fallbackThreadAddresses(record.box, record.addresses) }
        if (recipients.isEmpty()) return false
        var rowUri: Uri? = null
        return try {
            val mediaMissing = record.parts.any { !isTextPart(it.contentType) && it.data == null }
            val parts = record.parts.filter { part ->
                when {
                    part.contentType.equals(SMIL, ignoreCase = true) -> !mediaMissing
                    isTextPart(part.contentType) -> true
                    else -> part.data != null
                }
            }
            // A media-only message whose media is missing would become an empty row that later blocks a full restore as a duplicate.
            if (parts.isEmpty()) return false
            val threadId = Threads.getOrCreateThreadId(context, recipients.toSet())
            val values = ContentValues().apply {
                put(Mms.THREAD_ID, threadId)
                put(Mms.DATE, record.dateSeconds)
                put(Mms.DATE_SENT, record.dateSentSeconds)
                put(Mms.MESSAGE_BOX, box)
                put(Mms.READ, if (record.read) 1 else 0)
                put(Mms.SEEN, if (record.seen) 1 else 0)
                put(Mms.MESSAGE_TYPE, record.messageType)
                put(Mms.MMS_VERSION, MMS_VERSION_1_2)
                record.subject?.let { put(Mms.SUBJECT, it) }
                record.subjectCharset?.let { put(Mms.SUBJECT_CHARSET, it) }
                record.messageId?.let { put(Mms.MESSAGE_ID, it) }
                put(Mms.CONTENT_TYPE, record.contentType ?: MULTIPART_RELATED)
                put(Mms.TEXT_ONLY, if (parts.all { isTextPart(it.contentType) }) 1 else 0)
            }
            val uri = resolver.insert(Mms.CONTENT_URI, values) ?: return false
            rowUri = uri
            val rowId = ContentUris.parseId(uri)
            val addrUri = "content://mms/$rowId/addr".toUri()
            record.addresses.forEach { a ->
                resolver.insert(
                    addrUri,
                    ContentValues().apply {
                        put(Mms.Addr.ADDRESS, a.address)
                        put(Mms.Addr.TYPE, a.type)
                        put(Mms.Addr.CHARSET, a.charset ?: UTF_8_MIB)
                    },
                )
            }
            val partUri = "content://mms/$rowId/part".toUri()
            parts.forEach { p ->
                val partValues = ContentValues().apply {
                    put(Mms.Part.MSG_ID, rowId)
                    put(Mms.Part.CONTENT_TYPE, p.contentType)
                    p.name?.let { put(Mms.Part.NAME, it) }
                    p.fileName?.let { put(Mms.Part.FILENAME, it) }
                    p.contentId?.let { put(Mms.Part.CONTENT_ID, it) }
                    p.contentLocation?.let { put(Mms.Part.CONTENT_LOCATION, it) }
                    if (isTextPart(p.contentType)) {
                        put(Mms.Part.CHARSET, UTF_8_MIB)
                        put(Mms.Part.TEXT, p.text.orEmpty())
                    } else {
                        p.charset?.let { put(Mms.Part.CHARSET, it) }
                    }
                }
                val inserted = resolver.insert(partUri, partValues) ?: error("Part refused")
                p.data?.let { bytes -> resolver.openOutputStream(inserted)?.use { it.write(bytes) } }
            }
            true
        } catch (e: Exception) {
            Log.w(TAG, "MMS restore failed", e)
            rowUri?.let { runCatching { resolver.delete(it, null, null) } }
            false
        }
    }

    private suspend fun restorePrefs(backup: BackupPrefs?): Int {
        if (backup == null) return 0
        val restoredFlags = prefs.restore(
            backup.conversations.map {
                PrefEntry(-1, it.participantKey, it.pinnedAtMillis, it.archivedAtMillis, it.mutedUntilMillis, name = it.name)
            },
        )
        var restoredBlocks = 0
        for (address in backup.blocked) {
            if (!blocking.isBlocked(address) && blocking.block(address)) restoredBlocks++
        }
        try {
            prefs.reconcile(telephony().repository.conversations().first())
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "Could not match restored conversation flags yet", e)
        }
        val restoredSpam = backup.spam?.let { spam.restore(it) } ?: 0
        return restoredFlags + restoredBlocks + restoredSpam + restoreExtras(backup)
    }

    /** Drafts, scheduled messages and code rules the phone does not have yet; returns how many were added. */
    private suspend fun restoreExtras(backup: BackupPrefs): Int {
        val stores = stores ?: return 0
        var restored = 0
        for (d in backup.drafts) {
            if (d.text.isBlank() || d.addresses.isEmpty() || stores.drafts.find(-1, d.addresses) != null) continue
            if (attempt("draft") { stores.drafts.save(-1, d.addresses, d.text) }) restored++
        }
        // Only messages still in the future: an overdue one would be sent the moment it is armed.
        val now = clock()
        val waiting = stores.scheduled.all().first().toMutableList()
        for (m in backup.scheduled) {
            if (m.sendAtMillis <= now || m.text.isBlank() || m.addresses.isEmpty()) continue
            val key = ParticipantKey.of(m.addresses)
            if (waiting.any { it.participantKey == key && it.text == m.text && it.sendAtMillis == m.sendAtMillis }) continue
            if (attempt("scheduled message") { waiting += stores.scheduled.schedule(m.addresses, m.text, m.sendAtMillis) }) restored++
        }
        val rules = stores.otpRules.current()
        for (r in backup.otpRules) {
            if (rules.ruleFor(r.key) != null || (!r.never && (r.index < 0 || r.length <= 0))) continue
            val rule = if (r.never) SenderOtpRule.Never else SenderOtpRule.Pick(r.index, r.length)
            if (attempt("code rule") { stores.otpRules.set(r.key, rule) }) restored++
        }
        attempt("money label") { restored += stores.money.restore(backup.money) }
        return restored
    }

    /** One restored item failing (full disk, bad data) leaves the rest of the restore alone. */
    private inline fun attempt(what: String, block: () -> Unit): Boolean = try {
        block()
        true
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        Log.w(TAG, "Could not restore a $what", e)
        false
    }

    private fun existingSmsKeys(into: DuplicateSet) {
        query(Sms.CONTENT_URI, arrayOf(Sms.ADDRESS, Sms.DATE, Sms.BODY, Sms.TYPE), null, null) { c ->
            into.add(DuplicateKeys.sms(c.stringOrNull(Sms.ADDRESS), c.longOrZero(Sms.DATE), c.stringOrNull(Sms.BODY), c.longOrZero(Sms.TYPE).toInt()))
        }
    }

    private fun existingMmsKeys(threads: Map<Long, List<String>>, into: DuplicateSet) {
        query(Mms.CONTENT_URI, arrayOf(Mms.THREAD_ID, Mms.DATE, Mms.MESSAGE_BOX, Mms.MESSAGE_ID), MMS_MESSAGES, null) { c ->
            val key = ParticipantKey.of(threads[c.longOrZero(Mms.THREAD_ID)].orEmpty())
            into.add(DuplicateKeys.mms(key, c.longOrZero(Mms.DATE), c.longOrZero(Mms.MESSAGE_BOX).toInt(), c.stringOrNull(Mms.MESSAGE_ID)))
        }
    }

    // endregion

    // region Provider helpers

    /** Thread id -> its recipients' addresses. */
    private fun threadAddresses(): Map<Long, List<String>> {
        val canonical = HashMap<Long, String>()
        query("content://mms-sms/canonical-addresses".toUri(), arrayOf("_id", "address"), null, null) { c ->
            c.stringOrNull("address")?.let { canonical[c.longOrZero("_id")] = it }
        }
        val result = HashMap<Long, List<String>>()
        val threadsUri = Threads.CONTENT_URI.buildUpon().appendQueryParameter("simple", "true").build()
        query(threadsUri, arrayOf(Threads._ID, Threads.RECIPIENT_IDS), null, null) { c ->
            val ids = c.stringOrNull(Threads.RECIPIENT_IDS).orEmpty().split(' ').mapNotNull { it.trim().toLongOrNull() }
            result[c.longOrZero(Threads._ID)] = ids.mapNotNull { canonical[it] }
        }
        return result
    }

    private fun count(uri: Uri, selection: String?): Int = try {
        resolver.query(uri, arrayOf("_id"), selection, null, null)?.use { it.count } ?: 0
    } catch (e: SecurityException) {
        0
    }

    private inline fun query(
        uri: Uri,
        projection: Array<String>,
        selection: String?,
        sortOrder: String?,
        row: (Cursor) -> Unit,
    ) {
        try {
            resolver.query(uri, projection, selection, null, sortOrder)?.use { c ->
                while (c.moveToNext()) row(c)
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "No permission to read $uri", e)
        }
    }

    private inline fun <T> queryList(uri: Uri, projection: Array<String>, mapRow: (Cursor) -> T?): List<T> {
        val result = ArrayList<T>()
        query(uri, projection, null, null) { c -> mapRow(c)?.let(result::add) }
        return result
    }

    private fun Cursor.longOrZero(column: String): Long {
        val index = getColumnIndex(column)
        return if (index < 0 || isNull(index)) 0L else getLong(index)
    }

    private fun Cursor.nullableLong(column: String): Long? {
        val index = getColumnIndex(column)
        return if (index < 0 || isNull(index)) null else getLong(index)
    }

    // endregion

    private companion object {
        const val PROGRESS_EVERY = 50
        const val SMS_BATCH = 200
        const val MAX_ATTACHMENT_BYTES = 20 * 1024 * 1024
        const val SMIL = "application/smil"
        const val MULTIPART_RELATED = "application/vnd.wap.multipart.related"
        const val UTF_8_MIB = 106
        const val MMS_VERSION_1_2 = 0x12

        /** Sent and received MMS; notifications of undownloaded ones are not worth keeping. */
        const val MMS_MESSAGES = "${Mms.MESSAGE_TYPE} IN (128, 132)"

        val SMS_PROJECTION = arrayOf(
            Sms.THREAD_ID, Sms.ADDRESS, Sms.BODY, Sms.DATE, Sms.DATE_SENT, Sms.TYPE, Sms.READ, Sms.SEEN, Sms.STATUS,
            Sms.SUBJECT, Sms.SERVICE_CENTER, Sms.PROTOCOL, Sms.LOCKED,
        )
        val PART_PROJECTION = arrayOf(
            Mms.Part._ID, Mms.Part.CONTENT_TYPE, Mms.Part.TEXT, Mms.Part.NAME, Mms.Part.FILENAME,
            Mms.Part.CONTENT_ID, Mms.Part.CONTENT_LOCATION, Mms.Part.CHARSET,
        )
        val MMS_PROJECTION = arrayOf(
            Mms._ID, Mms.THREAD_ID, Mms.DATE, Mms.DATE_SENT, Mms.MESSAGE_BOX, Mms.READ, Mms.SEEN,
            Mms.SUBJECT, Mms.SUBJECT_CHARSET, Mms.MESSAGE_TYPE, Mms.MESSAGE_ID, Mms.CONTENT_TYPE,
        )

        fun isPlainText(contentType: String) = contentType.equals("text/plain", ignoreCase = true)

        fun isTextPart(contentType: String) =
            contentType.equals("text/plain", ignoreCase = true) || contentType.equals(SMIL, ignoreCase = true)
    }
}

/** All of [input], or null as soon as it turns out to be longer than [max] bytes (so a huge part is never held in memory). */
internal fun readAtMost(input: InputStream, max: Int): ByteArray? {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(16 * 1024)
    var total = 0
    while (true) {
        val n = input.read(buffer)
        if (n < 0) break
        total += n
        if (total > max) return null
        out.write(buffer, 0, n)
    }
    return out.toByteArray()
}

/** Pending / queued outgoing messages come back as failed so restoring never sends anything. */
internal fun restoredSmsType(type: Int): Int = when (type) {
    4, 6 -> 5 // outbox, queued -> failed
    else -> type
}

/** Same for MMS boxes: outbox -> failed. */
internal fun restoredMmsBox(box: Int): Int = if (box == 4) 5 else box

/** Thread recipients when the thread table had none: the sender of incoming, the "to"s of outgoing. */
internal fun fallbackThreadAddresses(box: Int, addresses: List<MmsAddressRecord>): List<String> {
    val wanted = if (box == 1) listOf(137) else listOf(151, 130) // FROM; TO, CC
    return addresses.filter { it.type in wanted && it.address != "insert-address-token" }
        .map { it.address }
        .distinct()
}
