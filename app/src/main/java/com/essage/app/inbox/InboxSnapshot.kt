package com.essage.app.inbox

import com.essage.core.intelligence.MessageCategory
import com.essage.core.telephony.Brand
import com.essage.core.telephony.Conversation
import com.essage.core.telephony.Recipient
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/**
 * The last inbox, kept in a private file so a cold start can draw it before the message store
 * answers. Only what the first screen shows is kept: the pinned threads and the first rows of
 * the inbox and the archive. One-time codes are not kept: the code is left out and its digits are
 * masked in the saved text. Blocking: call off the main thread.
 */
class InboxSnapshot(
    private val file: File,
    /** The business an address is listed as now: looked up again rather than saved, so a name turned off never comes back. */
    private val brandOf: (address: String) -> Brand? = { null },
) {

    /** The text last read or written, so an unchanged inbox is not written again. */
    @Volatile private var lastText: String? = null

    fun read(): InboxLists? {
        if (!file.exists()) return null
        val text = file.readText()
        val root = JSONObject(text)
        if (root.optInt("v") != VERSION) return null
        lastText = text
        return InboxLists(
            pinned = root.getJSONArray("pinned").items(),
            inbox = root.getJSONArray("inbox").items(),
            archived = root.getJSONArray("archived").items(),
            hideCodes = root.optBoolean("hideCodes"),
        )
    }

    /** Saves the top of [lists]; does nothing when that is what the file already holds. */
    fun write(lists: InboxLists) {
        val text = JSONObject()
            .put("v", VERSION)
            .put("pinned", lists.pinned.json())
            .put("inbox", lists.inbox.take(INBOX_ROWS).json())
            .put("archived", lists.archived.take(ARCHIVED_ROWS).json())
            .put("hideCodes", lists.hideCodes)
            .toString()
        if (text == lastText && file.exists()) return
        file.parentFile?.mkdirs()
        // Written aside and moved into place, so a crash mid-write never leaves half a file.
        val temp = File(file.parentFile, file.name + ".tmp")
        temp.writeText(text)
        if (!temp.renameTo(file)) {
            file.delete()
            temp.renameTo(file)
        }
        lastText = text
    }

    fun delete() {
        lastText = null
        file.delete()
    }

    private fun List<InboxItem>.json(): JSONArray = JSONArray().also { array ->
        forEach { item ->
            val c = item.conversation
            array.put(
                JSONObject()
                    .put("t", c.threadId)
                    .put("d", c.dateMillis)
                    .put("s", if (item.code != null) maskCode(c.snippet, item.code) else c.snippet)
                    .put("u", c.unreadCount)
                    .putOpt("nm", c.customTitle)
                    .put(
                        "r",
                        JSONArray().also { people ->
                            c.recipients.forEach { r ->
                                people.put(JSONObject().put("a", r.address).putOpt("n", r.displayName).putOpt("p", r.photoUri))
                            }
                        },
                    )
                    .put("k", item.category.name)
                    .put("pin", item.isPinned)
                    .put("mute", item.isMuted)
                    .putOpt("dr", item.draft)
                    .putOpt("dm", item.draftMillis)
                    .put("h", item.hidden)
                    .putOpt("ld", item.latestMillis),
            )
        }
    }

    private fun JSONArray.items(): List<InboxItem> = (0 until length()).map { i ->
        val o = getJSONObject(i)
        val people = o.getJSONArray("r")
        InboxItem(
            conversation = Conversation(
                threadId = o.getLong("t"),
                recipients = (0 until people.length()).map { j ->
                    val p = people.getJSONObject(j)
                    val address = p.getString("a")
                    val name = p.optStringOrNull("n")
                    Recipient(address, name, p.optStringOrNull("p"), brand = if (name == null) brandOf(address) else null)
                },
                snippet = o.getString("s"),
                dateMillis = o.getLong("d"),
                unreadCount = o.getInt("u"),
                customTitle = o.optStringOrNull("nm"),
            ),
            // Codes are never kept (older files may hold them: ignored).
            code = null,
            category = MessageCategory.entries.firstOrNull { it.name == o.optString("k") } ?: MessageCategory.Personal,
            isPinned = o.optBoolean("pin"),
            isMuted = o.optBoolean("mute"),
            draft = o.optStringOrNull("dr"),
            draftMillis = if (o.has("dm")) o.getLong("dm") else null,
            hidden = o.optBoolean("h"),
            latestMillis = if (o.has("ld")) o.getLong("ld") else null,
        )
    }

    private fun JSONObject.optStringOrNull(key: String): String? = if (has(key) && !isNull(key)) getString(key) else null

    internal companion object {
        const val VERSION = 1

        /** About five screens of the inbox; the rest comes from the live lists a moment later. */
        const val INBOX_ROWS = 60
        const val ARCHIVED_ROWS = 30

        private const val MASK = "••••"

        /** Any run of four or more digits (single spaces or hyphens inside), in any script. */
        private val DIGIT_RUN = Regex("""\p{Nd}(?:[ \-]?\p{Nd}){3,}""")

        /**
         * [snippet] with [code] and every other long run of digits hidden. Safe to keep on disk:
         * the code of a message must not outlive its time-out in a file.
         */
        fun maskCode(snippet: String, code: String): String {
            val literal = if (code.isBlank()) snippet else snippet.replace(code, MASK, ignoreCase = true)
            return DIGIT_RUN.replace(literal, MASK)
        }
    }
}
