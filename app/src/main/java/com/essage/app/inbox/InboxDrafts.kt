package com.essage.app.inbox

import com.essage.core.data.Draft
import com.essage.core.data.DraftBook
import com.essage.core.data.ParticipantKey
import com.essage.core.intelligence.MessageCategory
import com.essage.core.telephony.Conversation
import com.essage.core.telephony.Recipient

/** Puts unsent drafts onto inbox rows. Pure, so the ordering can be tested. */
object InboxDrafts {

    /** [items] with their drafts attached. With [resort], rows move up to their draft's time when it is newer. */
    fun attach(items: List<InboxItem>, drafts: List<Draft>, resort: Boolean): List<InboxItem> {
        if (drafts.isEmpty()) return items.map { if (it.draft != null) it.copy(draft = null, draftMillis = null) else it }
        val attached = items.map { item ->
            val found = DraftBook.find(drafts, item.threadId, ParticipantKey.of(item.addresses))
            item.copy(draft = found?.text, draftMillis = found?.updatedAtMillis)
        }
        return if (resort) attached.sortedByDescending { it.sortMillis } else attached
    }

    /**
     * Drafts no listed thread owns: typed to a number that has never been texted (the provider
     * keeps no thread without messages). Shown as rows of their own so the text isn't lost.
     */
    fun orphans(drafts: List<Draft>, listed: List<InboxItem>, label: (String) -> Recipient): List<InboxItem> =
        drafts
            .filter { d -> d.threadId >= 0 && d.addresses.isNotEmpty() && listed.none { owns(it, d) } }
            .map { d ->
                InboxItem(
                    conversation = Conversation(
                        threadId = d.threadId,
                        recipients = d.addresses.map(label),
                        snippet = "",
                        dateMillis = d.updatedAtMillis,
                        unreadCount = 0,
                    ),
                    code = null,
                    category = MessageCategory.Personal,
                    draft = d.text,
                    draftMillis = d.updatedAtMillis,
                )
            }

    private fun owns(item: InboxItem, draft: Draft): Boolean =
        (draft.threadId >= 0 && item.threadId == draft.threadId) ||
            (draft.participantKey.isNotEmpty() && ParticipantKey.of(item.addresses) == draft.participantKey)
}
