package com.essage.app.inbox

import com.essage.core.intelligence.MessageCategory
import com.essage.core.telephony.Conversation
import com.essage.core.telephony.Recipient
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/**
 * The last inbox, kept in a private file so a cold start can draw it before the message store
 * answers. Only what the rows show is kept. Blocking: call off the main thread.
 */
class InboxSnapshot(private val file: File) {

    fun read(): InboxLists? {
        if (!file.exists()) return null
        val root = JSONObject(file.readText())
        if (root.optInt("v") != VERSION) return null
        return InboxLists(
            pinned = root.getJSONArray("pinned").items(),
            inbox = root.getJSONArray("inbox").items(),
            archived = root.getJSONArray("archived").items(),
            hideCodes = root.optBoolean("hideCodes"),
        )
    }

    fun write(lists: InboxLists) {
        val root = JSONObject()
            .put("v", VERSION)
            .put("pinned", lists.pinned.json())
            .put("inbox", lists.inbox.json())
            .put("archived", lists.archived.json())
            .put("hideCodes", lists.hideCodes)
        file.parentFile?.mkdirs()
        // Written aside and moved into place, so a crash mid-write never leaves half a file.
        val temp = File(file.parentFile, file.name + ".tmp")
        temp.writeText(root.toString())
        if (!temp.renameTo(file)) {
            file.delete()
            temp.renameTo(file)
        }
    }

    fun delete() {
        file.delete()
    }

    private fun List<InboxItem>.json(): JSONArray = JSONArray().also { array ->
        forEach { item ->
            val c = item.conversation
            array.put(
                JSONObject()
                    .put("t", c.threadId)
                    .put("d", c.dateMillis)
                    .put("s", c.snippet)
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
                    .putOpt("c", item.code)
                    .put("k", item.category.name)
                    .put("pin", item.isPinned)
                    .put("mute", item.isMuted)
                    .putOpt("dr", item.draft)
                    .putOpt("dm", item.draftMillis)
                    .put("h", item.hidden),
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
                    Recipient(p.getString("a"), p.optStringOrNull("n"), p.optStringOrNull("p"))
                },
                snippet = o.getString("s"),
                dateMillis = o.getLong("d"),
                unreadCount = o.getInt("u"),
                customTitle = o.optStringOrNull("nm"),
            ),
            code = o.optStringOrNull("c"),
            category = MessageCategory.entries.firstOrNull { it.name == o.optString("k") } ?: MessageCategory.Personal,
            isPinned = o.optBoolean("pin"),
            isMuted = o.optBoolean("mute"),
            draft = o.optStringOrNull("dr"),
            draftMillis = if (o.has("dm")) o.getLong("dm") else null,
            hidden = o.optBoolean("h"),
        )
    }

    private fun JSONObject.optStringOrNull(key: String): String? = if (has(key) && !isNull(key)) getString(key) else null

    private companion object {
        const val VERSION = 1
    }
}
