package com.essage.core.data

import android.util.JsonReader
import android.util.JsonToken
import android.util.JsonWriter
import com.essage.core.intelligence.MoneyCategory
import com.essage.core.intelligence.MoneyData
import com.essage.core.intelligence.MoneyLook
import com.essage.core.intelligence.MoneyMark
import com.essage.core.intelligence.MoneyPart
import com.essage.core.intelligence.MoneyRule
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
 *     "spam": { "words": [ "<phrase>" ],
 *               "senders": [ { "pattern", "prefix" } ], "allowed": [ { "pattern", "prefix" } ],
 *               "learned": [ { "body", "sender", "hide" } ] },  (learned: the texts the ad filter learned from; optional)
 *     "drafts": [ { "addresses": [ ... ], "text", "updatedAt" } ],            (optional, only when present)
 *     "scheduled": [ { "addresses": [ ... ], "text", "sendAt", "createdAt" } ], (optional; pending, text only)
 *     "otpRules": [ { "key": "<normalized sender>", "kind": "never" | "pick", "index", "length" } ], (optional)
 *     "money": { "marks": [ { "key", "category", "payee", "card", "note", "updatedAt" } ],   (optional; labels on bank movements)
 *                "accounts": [ { "key", "business" } ], "categories": [ { "id", "name", "incoming" } ] }
 *   },
 *   "sms": [ { "address", "body", "date", "dateSent", "type", "read", "seen", "status",
 *              "subject", "serviceCenter", "protocol", "locked" } ],
 *   "mms": [ { "date" (seconds), "dateSent" (seconds), "box", "read", "seen", "subject",
 *              "subjectCharset", "messageType", "messageId", "contentType",
 *              "threadAddresses": [ ... ],
 *              "addresses": [ { "address", "type", "charset" } ],
 *              "parts": [ { "contentType", "text", "name", "fileName", "contentId",
 *                           "contentLocation", "charset", "data" (base64, optional) } ] } ],
 *   "threads": [ { ...analysis... } ]    (optional, only in an "export for analysis" file)
 * }
 *
 * An "export for analysis" file is a normal backup plus an optional "analysis" object on each sms and
 * mms record and the top-level "threads" array; their fields come from a [BackupAnnotator] and are
 * ignored on import.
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

/** A text the user judged ("Spam" or "Not spam"), which the ad filter learned from. */
internal data class LearnedRecord(val body: String, val sender: String?, val hide: Boolean)

/** The spam lists. (Older backups also carry "removedDefaults", from when there were curated words; ignored.) */
internal data class BackupSpam(
    val words: List<String> = emptyList(),
    val senders: List<SpamSenderRecord> = emptyList(),
    val allowed: List<SpamSenderRecord> = emptyList(),
    /** Oldest first. Empty in backups made before the ad filter. */
    val learned: List<LearnedRecord> = emptyList(),
)

internal data class DraftRecord(val addresses: List<String>, val text: String, val updatedAtMillis: Long)

/** A scheduled message still waiting to go out; attachments are not kept (their uris belong to this phone). */
internal data class ScheduledRecord(
    val addresses: List<String>,
    val text: String,
    val sendAtMillis: Long,
    val createdAtMillis: Long,
)

/** What the user said about one sender's codes: [never] sends codes, or take number [index] of [length] digits. */
internal data class OtpRuleRecord(val key: String, val never: Boolean, val index: Int = 0, val length: Int = 0)

internal data class BackupPrefs(
    val conversations: List<PrefRecord> = emptyList(),
    val blocked: List<String> = emptyList(),
    /** Null in backups made before the spam lists existed. */
    val spam: BackupSpam? = null,
    /** The sections below are absent from older backups. */
    val drafts: List<DraftRecord> = emptyList(),
    val scheduled: List<ScheduledRecord> = emptyList(),
    val otpRules: List<OtpRuleRecord> = emptyList(),
    val money: MoneyData = MoneyData(),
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

/** Streams a backup out. Call in order: [begin], [prefs], sms*, [startMms], mms*, [threads], [end]. */
internal class BackupWriter(private val json: JsonWriter) {
    private var inSms = false
    private var inMms = false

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
            json.name("senders")
            senders(spam.senders)
            json.name("allowed")
            senders(spam.allowed)
            if (spam.learned.isNotEmpty()) {
                json.name("learned").beginArray()
                spam.learned.forEach { l ->
                    json.beginObject()
                    json.name("body").value(l.body)
                    json.optional("sender", l.sender)
                    json.name("hide").value(l.hide)
                    json.endObject()
                }
                json.endArray()
            }
            json.endObject()
        }
        if (prefs.drafts.isNotEmpty()) {
            json.name("drafts").beginArray()
            prefs.drafts.forEach { d ->
                json.beginObject()
                json.name("addresses").beginArray()
                d.addresses.forEach { json.value(it) }
                json.endArray()
                json.name("text").value(d.text)
                json.name("updatedAt").value(d.updatedAtMillis)
                json.endObject()
            }
            json.endArray()
        }
        if (prefs.scheduled.isNotEmpty()) {
            json.name("scheduled").beginArray()
            prefs.scheduled.forEach { m ->
                json.beginObject()
                json.name("addresses").beginArray()
                m.addresses.forEach { json.value(it) }
                json.endArray()
                json.name("text").value(m.text)
                json.name("sendAt").value(m.sendAtMillis)
                json.name("createdAt").value(m.createdAtMillis)
                json.endObject()
            }
            json.endArray()
        }
        if (prefs.otpRules.isNotEmpty()) {
            json.name("otpRules").beginArray()
            prefs.otpRules.forEach { r ->
                json.beginObject()
                json.name("key").value(r.key)
                json.name("kind").value(if (r.never) "never" else "pick")
                if (!r.never) {
                    json.name("index").value(r.index.toLong())
                    json.name("length").value(r.length.toLong())
                }
                json.endObject()
            }
            json.endArray()
        }
        if (prefs.money != MoneyData()) money(prefs.money)
        json.endObject()
        json.name("sms").beginArray()
        inSms = true
    }

    private fun money(money: MoneyData) {
        json.name("money").beginObject()
        json.name("marks").beginArray()
        money.marks.values.forEach { m ->
            json.beginObject()
            json.name("key").value(m.key)
            json.optional("category", m.category)
            json.optional("payee", m.payee)
            json.optional("card", m.card)
            json.optional("note", m.note)
            json.name("updatedAt").value(m.updatedAtMillis)
            json.optional("name", m.name)
            m.business?.let { json.name("business").value(it) }
            if (m.parts.isNotEmpty()) {
                json.name("parts").beginArray()
                m.parts.forEach { json.beginObject().name("category").value(it.category).name("rials").value(it.rials).endObject() }
                json.endArray()
            }
            json.endObject()
        }
        json.endArray()
        json.name("accounts").beginArray()
        (money.business.keys + money.accountNames.keys + money.leftOut).forEach { key ->
            json.beginObject().name("key").value(key)
            json.name("business").value(money.business[key] == true)
            json.optional("name", money.accountNames[key])
            if (key in money.leftOut) json.name("leftOut").value(true)
            json.endObject()
        }
        json.endArray()
        json.name("categories").beginArray()
        money.custom.forEach { c ->
            json.beginObject().name("id").value(c.id).name("name").value(c.name).name("incoming").value(c.side == MoneyCategory.Side.In).endObject()
        }
        json.endArray()
        json.name("looks").beginArray()
        money.looks.values.forEach { l ->
            json.beginObject().name("id").value(l.id)
            json.optional("name", l.name)
            json.optional("icon", l.icon)
            json.name("hidden").value(l.hidden)
            l.position?.let { json.name("position").value(it) }
            l.limitRials?.let { json.name("limit").value(it) }
            json.endObject()
        }
        json.endArray()
        json.name("rules").beginArray()
        money.rules.forEach { r ->
            json.beginObject().name("kind").value(r.kind.name).name("key").value(r.key)
            json.optional("category", r.category)
            json.optional("contact", r.contact)
            json.optional("title", r.title)
            json.endObject()
        }
        json.endArray()
        json.endObject()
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

    /** [analysis]: extra fields for an "export for analysis" file; null or empty writes none. */
    fun sms(r: SmsRecord, analysis: Map<String, Any?>? = null) {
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
        writeAnalysis(analysis)
        json.endObject()
    }

    fun startMms() {
        check(inSms) { "prefs() first" }
        json.endArray()
        inSms = false
        json.name("mms").beginArray()
        inMms = true
    }

    fun mms(r: MmsRecord, analysis: Map<String, Any?>? = null) {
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
        writeAnalysis(analysis)
        json.endObject()
    }

    /** The top-level "threads" array of an "export for analysis" file; call after the last [mms]. */
    fun threads(threads: List<Map<String, Any?>>) {
        closeMessages()
        json.name("threads").beginArray()
        threads.forEach { tree(it) }
        json.endArray()
    }

    /** Closes the arrays and the root object (also fine when [startMms] was never called). */
    fun end() {
        closeMessages()
        json.endObject()
        json.flush()
    }

    private fun closeMessages() {
        if (inSms) startMms()
        if (inMms) {
            json.endArray()
            inMms = false
        }
    }

    private fun writeAnalysis(fields: Map<String, Any?>?) {
        if (fields.isNullOrEmpty()) return
        json.name("analysis")
        tree(fields)
    }

    /** Writes a value tree: maps, lists, strings, numbers, booleans, enums; nulls inside maps are left out. */
    private fun tree(value: Any?) {
        when (value) {
            null -> json.nullValue()
            is Boolean -> json.value(value)
            is String -> json.value(value)
            is Enum<*> -> json.value(value.name)
            is Double -> if (value.isFinite()) json.value(value) else json.nullValue()
            is Float -> if (value.isFinite()) json.value(value.toDouble()) else json.nullValue()
            is Number -> json.value(value)
            is Map<*, *> -> {
                json.beginObject()
                for ((k, v) in value) if (v != null) {
                    json.name(k.toString())
                    tree(v)
                }
                json.endObject()
            }
            is Iterable<*> -> {
                json.beginArray()
                value.forEach { tree(it) }
                json.endArray()
            }
            else -> json.value(value.toString())
        }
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
        var drafts: List<DraftRecord> = emptyList()
        var scheduled: List<ScheduledRecord> = emptyList()
        var otpRules: List<OtpRuleRecord> = emptyList()
        var money = MoneyData()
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
                "drafts" -> drafts = readArray(::readDraft)
                "scheduled" -> scheduled = readArray(::readScheduled)
                "otpRules" -> otpRules = readArray(::readOtpRule).filterNotNull()
                "money" -> money = readMoney()
                else -> json.skipValue()
            }
        }
        json.endObject()
        return BackupPrefs(conversations, blocked, spam, drafts, scheduled, otpRules, money)
    }

    private fun readMoney(): MoneyData {
        var money = MoneyData()
        json.beginObject()
        while (json.hasNext()) {
            when (json.nextName()) {
                "marks" -> money = money.copy(marks = readArray(::readMark).filterNotNull().associateBy { it.key })
                "accounts" -> {
                    val accounts = readArray(::readAccount).filterNotNull()
                    money = money.copy(
                        business = accounts.associate { it.key to it.business },
                        accountNames = accounts.mapNotNull { a -> a.name?.let { a.key to it } }.toMap(),
                        leftOut = accounts.filter { it.leftOut }.mapTo(HashSet()) { it.key },
                    )
                }
                "categories" -> money = money.copy(custom = readArray(::readCategory).filterNotNull())
                "looks" -> money = money.copy(looks = readArray(::readLook).filterNotNull().associateBy { it.id })
                "rules" -> money = money.copy(rules = readArray(::readRule).filterNotNull())
                else -> json.skipValue()
            }
        }
        json.endObject()
        return money
    }

    private fun readMark(): MoneyMark? {
        var mark = MoneyMark("")
        json.beginObject()
        while (json.hasNext()) {
            when (json.nextName()) {
                "key" -> mark = mark.copy(key = nullableString().orEmpty())
                "category" -> mark = mark.copy(category = nullableString())
                "payee" -> mark = mark.copy(payee = nullableString())
                "card" -> mark = mark.copy(card = nullableString())
                "note" -> mark = mark.copy(note = nullableString())
                "name" -> mark = mark.copy(name = nullableString())
                "business" -> mark = mark.copy(business = json.nextBoolean())
                "parts" -> mark = mark.copy(parts = readArray(::readSplit).filterNotNull())
                "updatedAt" -> mark = mark.copy(updatedAtMillis = json.nextLong())
                else -> json.skipValue()
            }
        }
        json.endObject()
        return mark.takeIf { it.key.isNotEmpty() }
    }

    private fun readSplit(): MoneyPart? {
        var part = MoneyPart("", 0)
        json.beginObject()
        while (json.hasNext()) {
            when (json.nextName()) {
                "category" -> part = part.copy(category = nullableString().orEmpty())
                "rials" -> part = part.copy(rials = json.nextLong())
                else -> json.skipValue()
            }
        }
        json.endObject()
        return part.takeIf { it.category.isNotEmpty() && it.rials > 0 }
    }

    private class Account(val key: String, val business: Boolean, val name: String?, val leftOut: Boolean)

    private fun readAccount(): Account? {
        var key: String? = null
        var business = false
        var name: String? = null
        var leftOut = false
        json.beginObject()
        while (json.hasNext()) {
            when (json.nextName()) {
                "key" -> key = nullableString()
                "business" -> business = json.nextBoolean()
                "name" -> name = nullableString()
                "leftOut" -> leftOut = json.nextBoolean()
                else -> json.skipValue()
            }
        }
        json.endObject()
        return key?.takeIf { it.isNotEmpty() }?.let { Account(it, business, name, leftOut) }
    }

    private fun readLook(): MoneyLook? {
        var look = MoneyLook("")
        json.beginObject()
        while (json.hasNext()) {
            when (json.nextName()) {
                "id" -> look = look.copy(id = nullableString().orEmpty())
                "name" -> look = look.copy(name = nullableString())
                "icon" -> look = look.copy(icon = nullableString())
                "hidden" -> look = look.copy(hidden = json.nextBoolean())
                "position" -> look = look.copy(position = json.nextInt())
                "limit" -> look = look.copy(limitRials = json.nextLong())
                else -> json.skipValue()
            }
        }
        json.endObject()
        return look.takeIf { it.id.isNotEmpty() }
    }

    private fun readRule(): MoneyRule? {
        var kind: MoneyRule.Kind? = null
        var rule = MoneyRule(MoneyRule.Kind.Contact, "")
        json.beginObject()
        while (json.hasNext()) {
            when (json.nextName()) {
                "kind" -> kind = nullableString().let { name -> MoneyRule.Kind.entries.firstOrNull { it.name == name } }
                "key" -> rule = rule.copy(key = nullableString().orEmpty())
                "category" -> rule = rule.copy(category = nullableString())
                "contact" -> rule = rule.copy(contact = nullableString())
                "title" -> rule = rule.copy(title = nullableString())
                else -> json.skipValue()
            }
        }
        json.endObject()
        return kind?.takeIf { rule.key.isNotEmpty() }?.let { rule.copy(kind = it) }
    }

    private fun readCategory(): MoneyCategory? {
        var id: String? = null
        var name: String? = null
        var incoming = false
        json.beginObject()
        while (json.hasNext()) {
            when (json.nextName()) {
                "id" -> id = nullableString()
                "name" -> name = nullableString()
                "incoming" -> incoming = json.nextBoolean()
                else -> json.skipValue()
            }
        }
        json.endObject()
        if (id.isNullOrEmpty() || name.isNullOrBlank()) return null
        return MoneyCategory(id, if (incoming) MoneyCategory.Side.In else MoneyCategory.Side.Out, name = name)
    }

    private fun readDraft(): DraftRecord {
        var addresses: List<String> = emptyList()
        var text = ""
        var updatedAt = 0L
        json.beginObject()
        while (json.hasNext()) {
            when (json.nextName()) {
                "addresses" -> addresses = readStrings()
                "text" -> text = nullableString().orEmpty()
                "updatedAt" -> updatedAt = json.nextLong()
                else -> json.skipValue()
            }
        }
        json.endObject()
        return DraftRecord(addresses, text, updatedAt)
    }

    private fun readScheduled(): ScheduledRecord {
        var addresses: List<String> = emptyList()
        var text = ""
        var sendAt = 0L
        var createdAt = 0L
        json.beginObject()
        while (json.hasNext()) {
            when (json.nextName()) {
                "addresses" -> addresses = readStrings()
                "text" -> text = nullableString().orEmpty()
                "sendAt" -> sendAt = json.nextLong()
                "createdAt" -> createdAt = json.nextLong()
                else -> json.skipValue()
            }
        }
        json.endObject()
        return ScheduledRecord(addresses, text, sendAt, createdAt)
    }

    private fun readOtpRule(): OtpRuleRecord? {
        var key: String? = null
        var never = false
        var index = 0
        var length = 0
        json.beginObject()
        while (json.hasNext()) {
            when (json.nextName()) {
                "key" -> key = nullableString()
                "kind" -> never = nullableString() == "never"
                "index" -> index = json.nextInt()
                "length" -> length = json.nextInt()
                else -> json.skipValue()
            }
        }
        json.endObject()
        return key?.takeIf { it.isNotEmpty() }?.let { OtpRuleRecord(it, never, index, length) }
    }

    private fun readSpam(): BackupSpam {
        var spam = BackupSpam()
        json.beginObject()
        while (json.hasNext()) {
            when (json.nextName()) {
                "words" -> spam = spam.copy(words = readStrings())
                "senders" -> spam = spam.copy(senders = readArray(::readSpamSender).filterNotNull())
                "allowed" -> spam = spam.copy(allowed = readArray(::readSpamSender).filterNotNull())
                "learned" -> spam = spam.copy(learned = readArray(::readLearned).filterNotNull())
                else -> json.skipValue()
            }
        }
        json.endObject()
        return spam
    }

    private fun readLearned(): LearnedRecord? {
        var body: String? = null
        var sender: String? = null
        var hide: Boolean? = null
        json.beginObject()
        while (json.hasNext()) {
            when (json.nextName()) {
                "body" -> body = nullableString()
                "sender" -> sender = nullableString()
                "hide" -> hide = json.nextBoolean()
                else -> json.skipValue()
            }
        }
        json.endObject()
        return if (body.isNullOrBlank() || hide == null) null else LearnedRecord(body, sender, hide)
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
