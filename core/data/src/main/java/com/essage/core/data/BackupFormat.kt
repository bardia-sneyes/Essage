package com.essage.core.data

import android.util.JsonReader
import android.util.JsonToken
import android.util.JsonWriter
import java.util.Base64

/** The backup file could not be read: not an Essage backup, newer version, or corrupt. */
class BackupFormatException(message: String, cause: Throwable? = null) : Exception(message, cause)

/*
 * Backup file format, version 1 (UTF-8 JSON, one object, keys written in this order so a
 * streaming reader knows the counts before the messages):
 *
 * {
 *   "format": "essage-backup", "version": 1, "createdAt": <millis>, "includesAttachments": <bool>,
 *   "counts": { "sms": <n>, "mms": <n> },
 *   "prefs": {
 *     "conversations": [ { "key": "<participant key>", "pinnedAt", "archivedAt", "mutedUntil", "name" } ],
 *     "blocked": [ "<address>" ],
 *     "spam": { "words": [ "<phrase>" ], "removedDefaults": [ "<phrase>" ],
 *               "senders": [ { "pattern", "prefix" } ], "allowed": [ { "pattern", "prefix" } ] }
 *   },
 *   "sms": [ { "address", "body", "date", "dateSent", "type", "read", "seen", "status",
 *              "subject", "serviceCenter", "protocol", "locked" } ],
 *   "mms": [ { "date" (seconds), "dateSent" (seconds), "box", "read", "seen", "subject",
 *              "subjectCharset", "messageType", "messageId", "contentType",
 *              "threadAddresses": [ ... ],
 *              "addresses": [ { "address", "type", "charset" } ],
 *              "parts": [ { "contentType", "text", "name", "fileName", "contentId",
 *                           "contentLocation", "charset", "data" (base64, optional) } ] } ]
 * }
 *
 * Readers ignore unknown keys, so later versions may add fields without bumping the version;
 * the version only changes when old readers would restore something wrong.
 */
internal object BackupFormat {
    const val FORMAT = "essage-backup"
    const val VERSION = 1
}

internal data class BackupHeader(
    val version: Int = BackupFormat.VERSION,
    val createdAtMillis: Long,
    val includesAttachments: Boolean,
    val smsCount: Int,
    val mmsCount: Int,
)

internal data class PrefRecord(
    val participantKey: String,
    val pinnedAtMillis: Long?,
    val archivedAtMillis: Long?,
    val mutedUntilMillis: Long?,
    val name: String? = null,
)

internal data class SpamSenderRecord(val pattern: String, val isPrefix: Boolean)

/** The spam lists; [removedDefaults] are curated words the user deleted, so a restore deletes them too. */
internal data class BackupSpam(
    val words: List<String> = emptyList(),
    val removedDefaults: List<String> = emptyList(),
    val senders: List<SpamSenderRecord> = emptyList(),
    val allowed: List<SpamSenderRecord> = emptyList(),
)

internal data class BackupPrefs(
    val conversations: List<PrefRecord> = emptyList(),
    val blocked: List<String> = emptyList(),
    /** Null in backups made before the spam lists existed. */
    val spam: BackupSpam? = null,
)

internal data class SmsRecord(
    val address: String?,
    val body: String?,
    val dateMillis: Long,
    val dateSentMillis: Long = 0,
    val type: Int,
    val read: Boolean = true,
    val seen: Boolean = true,
    val status: Int = -1,
    val subject: String? = null,
    val serviceCenter: String? = null,
    val protocol: Int? = null,
    val locked: Boolean = false,
)

internal data class MmsAddressRecord(val address: String, val type: Int, val charset: Int?)

internal class MmsPartRecord(
    val contentType: String,
    val text: String? = null,
    val name: String? = null,
    val fileName: String? = null,
    val contentId: String? = null,
    val contentLocation: String? = null,
    val charset: Int? = null,
    /** Raw bytes of a media part; null when attachments were not included. */
    val data: ByteArray? = null,
) {
    override fun equals(other: Any?): Boolean = other is MmsPartRecord &&
        contentType == other.contentType && text == other.text && name == other.name &&
        fileName == other.fileName && contentId == other.contentId &&
        contentLocation == other.contentLocation && charset == other.charset &&
        (data?.contentEquals(other.data) ?: (other.data == null))

    override fun hashCode(): Int = listOf(contentType, text, name, fileName, contentId, contentLocation, charset)
        .hashCode() * 31 + (data?.contentHashCode() ?: 0)
}

internal data class MmsRecord(
    val dateSeconds: Long,
    val dateSentSeconds: Long = 0,
    val box: Int,
    val read: Boolean = true,
    val seen: Boolean = true,
    val subject: String? = null,
    val subjectCharset: Int? = null,
    val messageType: Int,
    val messageId: String? = null,
    val contentType: String? = null,
    /** Who the conversation is with (to recreate the thread). */
    val threadAddresses: List<String>,
    val addresses: List<MmsAddressRecord>,
    val parts: List<MmsPartRecord>,
)

/** Streams a backup out. Call in order: [begin], [prefs], sms*, [startMms], mms*, [end]. */
internal class BackupWriter(private val json: JsonWriter) {
    private var inSms = false

    fun begin(header: BackupHeader) {
        json.beginObject()
        json.name("format").value(BackupFormat.FORMAT)
        json.name("version").value(header.version.toLong())
        json.name("createdAt").value(header.createdAtMillis)
        json.name("includesAttachments").value(header.includesAttachments)
        json.name("counts").beginObject()
            .name("sms").value(header.smsCount.toLong())
            .name("mms").value(header.mmsCount.toLong())
            .endObject()
    }

    fun prefs(prefs: BackupPrefs) {
        json.name("prefs").beginObject()
        json.name("conversations").beginArray()
        prefs.conversations.forEach { p ->
            json.beginObject()
            json.name("key").value(p.participantKey)
            json.optional("pinnedAt", p.pinnedAtMillis)
            json.optional("archivedAt", p.archivedAtMillis)
            json.optional("mutedUntil", p.mutedUntilMillis)
            p.name?.let { json.name("name").value(it) }
            json.endObject()
        }
        json.endArray()
        json.name("blocked").beginArray()
        prefs.blocked.forEach { json.value(it) }
        json.endArray()
        prefs.spam?.let { spam ->
            json.name("spam").beginObject()
            json.name("words").beginArray()
            spam.words.forEach { json.value(it) }
            json.endArray()
            json.name("removedDefaults").beginArray()
            spam.removedDefaults.forEach { json.value(it) }
            json.endArray()
            json.name("senders")
            senders(spam.senders)
            json.name("allowed")
            senders(spam.allowed)
            json.endObject()
        }
        json.endObject()
        json.name("sms").beginArray()
        inSms = true
    }

    private fun senders(list: List<SpamSenderRecord>) {
        json.beginArray()
        list.forEach { s ->
            json.beginObject()
            json.name("pattern").value(s.pattern)
            json.name("prefix").value(s.isPrefix)
            json.endObject()
        }
        json.endArray()
    }

    fun sms(r: SmsRecord) {
        check(inSms) { "prefs() first" }
        json.beginObject()
        json.optional("address", r.address)
        json.optional("body", r.body)
        json.name("date").value(r.dateMillis)
        json.name("dateSent").value(r.dateSentMillis)
        json.name("type").value(r.type.toLong())
        json.name("read").value(r.read)
        json.name("seen").value(r.seen)
        json.name("status").value(r.status.toLong())
        json.optional("subject", r.subject)
        json.optional("serviceCenter", r.serviceCenter)
        json.optional("protocol", r.protocol?.toLong())
        json.name("locked").value(r.locked)
        json.endObject()
    }

    fun startMms() {
        check(inSms) { "prefs() first" }
        json.endArray()
        inSms = false
        json.name("mms").beginArray()
    }

    fun mms(r: MmsRecord) {
        json.beginObject()
        json.name("date").value(r.dateSeconds)
        json.name("dateSent").value(r.dateSentSeconds)
        json.name("box").value(r.box.toLong())
        json.name("read").value(r.read)
        json.name("seen").value(r.seen)
        json.optional("subject", r.subject)
        json.optional("subjectCharset", r.subjectCharset?.toLong())
        json.name("messageType").value(r.messageType.toLong())
        json.optional("messageId", r.messageId)
        json.optional("contentType", r.contentType)
        json.name("threadAddresses").beginArray()
        r.threadAddresses.forEach { json.value(it) }
        json.endArray()
        json.name("addresses").beginArray()
        r.addresses.forEach { a ->
            json.beginObject()
            json.name("address").value(a.address)
            json.name("type").value(a.type.toLong())
            json.optional("charset", a.charset?.toLong())
            json.endObject()
        }
        json.endArray()
        json.name("parts").beginArray()
        r.parts.forEach { p ->
            json.beginObject()
            json.name("contentType").value(p.contentType)
            json.optional("text", p.text)
            json.optional("name", p.name)
            json.optional("fileName", p.fileName)
            json.optional("contentId", p.contentId)
            json.optional("contentLocation", p.contentLocation)
            json.optional("charset", p.charset?.toLong())
            p.data?.let { json.name("data").value(Base64.getEncoder().encodeToString(it)) }
            json.endObject()
        }
        json.endArray()
        json.endObject()
    }

    /** Closes the arrays and the root object (also fine when [startMms] was never called). */
    fun end() {
        if (inSms) startMms()
        json.endArray()
        json.endObject()
        json.flush()
    }

    private fun JsonWriter.optional(name: String, value: String?) {
        if (value != null) name(name).value(value)
    }

    private fun JsonWriter.optional(name: String, value: Long?) {
        if (value != null) name(name).value(value)
    }
}

/** Receives a backup as it is read. [header] always comes first. */
internal interface BackupVisitor {
    fun header(header: BackupHeader)
    fun prefs(prefs: BackupPrefs)
    fun sms(record: SmsRecord)
    fun mms(record: MmsRecord)
}

/** Streams a backup in, one message at a time. */
internal class BackupReader(private val json: JsonReader) {

    fun read(visitor: BackupVisitor) {
        try {
            readRoot(visitor)
        } catch (e: BackupFormatException) {
            throw e
        } catch (e: java.io.IOException) {
            throw BackupFormatException("Corrupt backup: ${e.message}", e)
        } catch (e: IllegalStateException) {
            throw BackupFormatException("Corrupt backup: ${e.message}", e)
        } catch (e: NumberFormatException) {
            throw BackupFormatException("Corrupt backup: ${e.message}", e)
        }
    }

    private fun readRoot(visitor: BackupVisitor) {
        if (json.peek() != JsonToken.BEGIN_OBJECT) throw BackupFormatException("Not an Essage backup")
        json.beginObject()
        var format: String? = null
        var version = -1
        var createdAt = 0L
        var attachments = false
        var smsCount = 0
        var mmsCount = 0
        var headerSent = false
        fun sendHeader() {
            if (headerSent) return
            if (format != BackupFormat.FORMAT) throw BackupFormatException("Not an Essage backup")
            if (version < 1) throw BackupFormatException("Backup without a version")
            if (version > BackupFormat.VERSION) {
                throw BackupFormatException("Backup version $version is newer than this app supports (${BackupFormat.VERSION})")
            }
            visitor.header(BackupHeader(version, createdAt, attachments, smsCount, mmsCount))
            headerSent = true
        }
        while (json.hasNext()) {
            when (json.nextName()) {
                "format" -> format = json.nextString()
                "version" -> version = json.nextInt()
                "createdAt" -> createdAt = json.nextLong()
                "includesAttachments" -> attachments = json.nextBoolean()
                "counts" -> {
                    json.beginObject()
                    while (json.hasNext()) {
                        when (json.nextName()) {
                            "sms" -> smsCount = json.nextInt()
                            "mms" -> mmsCount = json.nextInt()
                            else -> json.skipValue()
                        }
                    }
                    json.endObject()
                }
                "prefs" -> {
                    sendHeader()
                    visitor.prefs(readPrefs())
                }
                "sms" -> {
                    sendHeader()
                    json.beginArray()
                    while (json.hasNext()) visitor.sms(readSms())
                    json.endArray()
                }
                "mms" -> {
                    sendHeader()
                    json.beginArray()
                    while (json.hasNext()) visitor.mms(readMms())
                    json.endArray()
                }
                else -> json.skipValue()
            }
        }
        json.endObject()
        sendHeader()
    }

    private fun readPrefs(): BackupPrefs {
        val conversations = ArrayList<PrefRecord>()
        val blocked = ArrayList<String>()
        var spam: BackupSpam? = null
        json.beginObject()
        while (json.hasNext()) {
            when (json.nextName()) {
                "conversations" -> {
                    json.beginArray()
                    while (json.hasNext()) {
                        var key = ""
                        var pinned: Long? = null
                        var archived: Long? = null
                        var muted: Long? = null
                        var name: String? = null
                        json.beginObject()
                        while (json.hasNext()) {
                            when (json.nextName()) {
                                "key" -> key = json.nextString()
                                "pinnedAt" -> pinned = nullableLong()
                                "archivedAt" -> archived = nullableLong()
                                "mutedUntil" -> muted = nullableLong()
                                "name" -> name = nullableString()
                                else -> json.skipValue()
                            }
                        }
                        json.endObject()
                        conversations += PrefRecord(key, pinned, archived, muted, name)
                    }
                    json.endArray()
                }
                "blocked" -> {
                    json.beginArray()
                    while (json.hasNext()) nullableString()?.let(blocked::add)
                    json.endArray()
                }
                "spam" -> spam = readSpam()
                else -> json.skipValue()
            }
        }
        json.endObject()
        return BackupPrefs(conversations, blocked, spam)
    }

    private fun readSpam(): BackupSpam {
        var spam = BackupSpam()
        json.beginObject()
        while (json.hasNext()) {
            when (json.nextName()) {
                "words" -> spam = spam.copy(words = readStrings())
                "removedDefaults" -> spam = spam.copy(removedDefaults = readStrings())
                "senders" -> spam = spam.copy(senders = readArray(::readSpamSender).filterNotNull())
                "allowed" -> spam = spam.copy(allowed = readArray(::readSpamSender).filterNotNull())
                else -> json.skipValue()
            }
        }
        json.endObject()
        return spam
    }

    private fun readSpamSender(): SpamSenderRecord? {
        var pattern: String? = null
        var prefix = false
        json.beginObject()
        while (json.hasNext()) {
            when (json.nextName()) {
                "pattern" -> pattern = nullableString()
                "prefix" -> prefix = json.nextBoolean()
                else -> json.skipValue()
            }
        }
        json.endObject()
        return pattern?.let { SpamSenderRecord(it, prefix) }
    }

    private fun readSms(): SmsRecord {
        var address: String? = null
        var body: String? = null
        var date = 0L
        var dateSent = 0L
        var type = 1
        var read = true
        var seen = true
        var status = -1
        var subject: String? = null
        var serviceCenter: String? = null
        var protocol: Int? = null
        var locked = false
        json.beginObject()
        while (json.hasNext()) {
            when (json.nextName()) {
                "address" -> address = nullableString()
                "body" -> body = nullableString()
                "date" -> date = json.nextLong()
                "dateSent" -> dateSent = json.nextLong()
                "type" -> type = json.nextInt()
                "read" -> read = json.nextBoolean()
                "seen" -> seen = json.nextBoolean()
                "status" -> status = json.nextInt()
                "subject" -> subject = nullableString()
                "serviceCenter" -> serviceCenter = nullableString()
                "protocol" -> protocol = nullableLong()?.toInt()
                "locked" -> locked = json.nextBoolean()
                else -> json.skipValue()
            }
        }
        json.endObject()
        return SmsRecord(address, body, date, dateSent, type, read, seen, status, subject, serviceCenter, protocol, locked)
    }

    private fun readMms(): MmsRecord {
        var date = 0L
        var dateSent = 0L
        var box = 1
        var read = true
        var seen = true
        var subject: String? = null
        var subjectCharset: Int? = null
        var messageType = 0
        var messageId: String? = null
        var contentType: String? = null
        var threadAddresses: List<String> = emptyList()
        var addresses: List<MmsAddressRecord> = emptyList()
        var parts: List<MmsPartRecord> = emptyList()
        json.beginObject()
        while (json.hasNext()) {
            when (json.nextName()) {
                "date" -> date = json.nextLong()
                "dateSent" -> dateSent = json.nextLong()
                "box" -> box = json.nextInt()
                "read" -> read = json.nextBoolean()
                "seen" -> seen = json.nextBoolean()
                "subject" -> subject = nullableString()
                "subjectCharset" -> subjectCharset = nullableLong()?.toInt()
                "messageType" -> messageType = json.nextInt()
                "messageId" -> messageId = nullableString()
                "contentType" -> contentType = nullableString()
                "threadAddresses" -> threadAddresses = readStrings()
                "addresses" -> addresses = readArray(::readMmsAddress)
                "parts" -> parts = readArray(::readPart)
                else -> json.skipValue()
            }
        }
        json.endObject()
        return MmsRecord(
            date, dateSent, box, read, seen, subject, subjectCharset, messageType, messageId,
            contentType, threadAddresses, addresses, parts,
        )
    }

    private fun readMmsAddress(): MmsAddressRecord {
        var address = ""
        var type = 0
        var charset: Int? = null
        json.beginObject()
        while (json.hasNext()) {
            when (json.nextName()) {
                "address" -> address = nullableString().orEmpty()
                "type" -> type = json.nextInt()
                "charset" -> charset = nullableLong()?.toInt()
                else -> json.skipValue()
            }
        }
        json.endObject()
        return MmsAddressRecord(address, type, charset)
    }

    private fun readPart(): MmsPartRecord {
        var contentType = "application/octet-stream"
        var text: String? = null
        var name: String? = null
        var fileName: String? = null
        var contentId: String? = null
        var contentLocation: String? = null
        var charset: Int? = null
        var data: ByteArray? = null
        json.beginObject()
        while (json.hasNext()) {
            when (json.nextName()) {
                "contentType" -> contentType = nullableString() ?: contentType
                "text" -> text = nullableString()
                "name" -> name = nullableString()
                "fileName" -> fileName = nullableString()
                "contentId" -> contentId = nullableString()
                "contentLocation" -> contentLocation = nullableString()
                "charset" -> charset = nullableLong()?.toInt()
                "data" -> data = nullableString()?.let {
                    try {
                        Base64.getDecoder().decode(it)
                    } catch (e: IllegalArgumentException) {
                        throw BackupFormatException("Corrupt attachment data", e)
                    }
                }
                else -> json.skipValue()
            }
        }
        json.endObject()
        return MmsPartRecord(contentType, text, name, fileName, contentId, contentLocation, charset, data)
    }

    private fun readStrings(): List<String> {
        val list = ArrayList<String>()
        json.beginArray()
        while (json.hasNext()) nullableString()?.let(list::add)
        json.endArray()
        return list
    }

    private inline fun <T> readArray(item: () -> T): List<T> {
        val list = ArrayList<T>()
        json.beginArray()
        while (json.hasNext()) list += item()
        json.endArray()
        return list
    }

    private fun nullableString(): String? =
        if (json.peek() == JsonToken.NULL) json.nextNull().let { null } else json.nextString()

    private fun nullableLong(): Long? =
        if (json.peek() == JsonToken.NULL) json.nextNull().let { null } else json.nextLong()
}
