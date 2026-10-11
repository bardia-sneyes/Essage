package com.essage.app.conversation

import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.essage.app.util.Addresses
import com.essage.app.util.TimeFormat
import com.essage.core.data.Blocking
import com.essage.core.data.ConversationPrefs
import com.essage.core.data.OtpRuleSet
import com.essage.core.data.OtpSenderRules
import com.essage.core.data.ScheduledMessage
import com.essage.core.data.ScheduledMessages
import com.essage.core.data.SpamLists
import com.essage.core.intelligence.Extraction
import com.essage.core.intelligence.Intelligence
import com.essage.core.intelligence.MessageCategory
import com.essage.core.intelligence.MessageInput
import com.essage.core.intelligence.withoutSpamLists
import com.essage.core.intelligence.ThreadSummary
import com.essage.core.otp.OtpDetector
import com.essage.core.otp.SenderOtpRule
import com.essage.core.telephony.AttachmentTooLargeException
import com.essage.core.telephony.Direction
import com.essage.core.telephony.Message
import com.essage.core.telephony.OutgoingAttachment
import com.essage.core.telephony.Recipient
import com.essage.core.telephony.SimCard
import com.essage.core.telephony.Telephony
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale

data class ConversationHeader(
    val title: String,
    val subtitle: String,
    /** Where replies go: one address, or everyone in a group. Empty until known. */
    val addresses: List<String>,
    /** Contact details for [addresses], used to name senders in a group. */
    val recipients: List<Recipient> = emptyList(),
) {
    /** Replies go out as one MMS to everyone. */
    val isGroup: Boolean get() = addresses.size > 1
}

@OptIn(ExperimentalCoroutinesApi::class)
class ConversationViewModel(
    private val threadId: Long,
    private val fallbackAddresses: List<String>,
    /** The title the previous screen showed, used until the thread's own header loads. */
    titleHint: String?,
    initialDraft: String?,
    initialAttachments: List<OutgoingAttachment>,
    private val telephony: Telephony,
    private val preferredSubscriptionId: () -> Int,
    private val prefs: ConversationPrefs,
    private val blocking: Blocking,
    private val spam: SpamLists,
    private val scheduler: ScheduledMessages,
    /** What the user said about each sender's codes ("That's not the code"). */
    private val otpRules: OtpSenderRules? = null,
    /** Called after the thread was deleted (e.g. "block and delete"), to drop its notification. */
    private val onThreadDeleted: (Long) -> Unit = {},
) : ViewModel() {
    private val repository = telephony.repository

    private val _header = MutableStateFlow(
        ConversationHeader(
            title = titleHint ?: fallbackAddresses.joinToString(", "),
            subtitle = fallbackAddresses.joinToString(", "),
            addresses = fallbackAddresses,
        ),
    )
    val header: StateFlow<ConversationHeader> = _header.asStateFlow()

    private val messages: StateFlow<List<Message>?> = repository.messages(threadId)
        .catch { e ->
            Log.e(TAG, "Could not load thread $threadId", e)
            emit(emptyList())
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Newest first, for a reverseLayout list. Null while loading. */
    private val codeRules: Flow<OtpRuleSet> = (otpRules?.changes() ?: flowOf(OtpRuleSet.EMPTY))
        .catch { e ->
            Log.w(TAG, "Could not read the code rules", e)
            emit(OtpRuleSet.EMPTY)
        }

    val entries: StateFlow<List<ConversationEntry>?> = combine(messages, _header, codeRules) { list, header, rules -> Triple(list, header, rules) }
        .distinctUntilChanged { old, new ->
            old.first === new.first && old.second.isGroup == new.second.isGroup &&
                old.second.recipients == new.second.recipients && old.third === new.third
        }
        .map { (list, header, rules) ->
            list?.let {
                val labels = if (header.isGroup) senderLabels(header.recipients) else null
                val now = LocalDateTime.now()
                val zone = ZoneId.systemDefault()
                val dayFirst = dayFirst(Locale.getDefault())
                ConversationEntries.build(
                    messages = it,
                    detect = { body, sender -> OtpDetector.detect(body, sender, rules.ruleFor(sender)) },
                    threshold = OtpDetector.POPUP_THRESHOLD,
                    senderLabel = labels,
                    extract = ::extractCached,
                    chips = { message, found ->
                        ExtractionActions.chipsFor(found, message.body, header.title, now, zone, dayFirst)
                    },
                ).asReversed()
            }
        }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** "That's not the code": take number [index] from now on, or (null) never detect for [address]. */
    fun setCodeRule(address: String, rule: SenderOtpRule) {
        val store = otpRules ?: return
        viewModelScope.launch {
            try {
                store.set(address, rule)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "Could not save the code rule", e)
            }
        }
    }

    /** Extractions by message key and body; messages re-emit on every provider change. */
    private val extractionCache = HashMap<String, Pair<String, List<Extraction>>>()

    private fun extractCached(message: Message): List<Extraction> {
        val key = ConversationEntries.keyOf(message)
        synchronized(extractionCache) {
            extractionCache[key]?.let { (body, found) -> if (body == message.body) return found }
        }
        val found = try {
            Intelligence.extract(message.body, message.address)
        } catch (e: Exception) {
            Log.w(TAG, "Extraction failed", e)
            emptyList()
        }
        synchronized(extractionCache) { extractionCache[key] = message.body to found }
        return found
    }

    /** Until when notifications of this thread are silenced; null when not muted. */
    val mutedUntil: StateFlow<Long?> = prefs.flags()
        .map { flags -> flags[threadId]?.mutedUntilMillis?.takeIf { it > System.currentTimeMillis() } }
        .catch { e ->
            Log.w(TAG, "Could not read mute state", e)
            emit(null)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** The one other person of a 1:1 thread is on the block list. */
    val blocked: StateFlow<Boolean> = combine(blocking.blocked(), _header) { list, header ->
        val address = header.addresses.singleOrNull()
        address != null && list.any { Addresses.same(it, address) }
    }
        .catch { e ->
            Log.w(TAG, "Could not read block list", e)
            emit(false)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /**
     * Whether this one-to-one thread counts as spam right now: the spam lists, then the rules on
     * the latest incoming text. Drives "Report spam" / "Not spam" in the menu.
     */
    val isSpam: StateFlow<Boolean> = combine(messages, _header, spam.changes()) { list, header, lists ->
        spamInput(list.orEmpty(), header)?.let { input ->
            lists.filter.categorize(input, Intelligence.engine.categorizer.withoutSpamLists()).category == MessageCategory.Spam
        } ?: false
    }
        .distinctUntilChanged()
        .catch { e ->
            Log.w(TAG, "Spam check failed", e)
            emit(false)
        }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /** Messages waiting to be sent later in this thread, soonest first. */
    val scheduled: StateFlow<List<ScheduledMessage>> = _header
        .map { it.addresses }
        .distinctUntilChanged()
        .flatMapLatest { addresses -> if (addresses.isEmpty()) flowOf(emptyList()) else scheduler.forAddresses(addresses) }
        .catch { e ->
            Log.w(TAG, "Could not read scheduled messages", e)
            emit(emptyList())
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Up to three replies to the latest message of a 1:1 thread; empty when none apply. */
    val replies: StateFlow<List<String>> = combine(messages, _header) { list, header -> replyInput(list.orEmpty(), header) }
        .distinctUntilChanged()
        .map { input ->
            if (input == null) {
                emptyList()
            } else {
                try {
                    Intelligence.suggestReplies(input).take(MAX_REPLIES)
                } catch (e: Exception) {
                    Log.w(TAG, "Reply suggestions failed", e)
                    emptyList()
                }
            }
        }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** A short summary of a long thread, or null (short threads, or nothing worth quoting). */
    val summary: StateFlow<ThreadSummary?> = messages
        .filterNotNull()
        .map { list ->
            try {
                Intelligence.summarize(summaryInputs(list))
            } catch (e: Exception) {
                Log.w(TAG, "Summary failed", e)
                null
            }
        }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _sims = MutableStateFlow<List<SimCard>>(emptyList())

    /** Active SIMs; the SIM picker and markers only show with two or more. */
    val sims: StateFlow<List<SimCard>> = _sims.asStateFlow()

    /** A SIM the user picked in the composer; null follows [SimChoice.pick]. */
    private val chosenSim = MutableStateFlow<Int?>(null)

    /** The subscription the next message goes out on (-1: system default). */
    val subscriptionId: StateFlow<Int> = combine(_sims, messages, chosenSim) { sims, list, chosen ->
        chosen?.takeIf { id -> sims.any { it.subscriptionId == id } }
            ?: SimChoice.pick(sims, list.orEmpty(), preferredSubscriptionId(), telephony.sims.defaultSmsSubscriptionId())
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), -1)

    var draft by mutableStateOf(initialDraft.orEmpty())
        private set

    /** Pictures and videos waiting in the composer. */
    var attachments by mutableStateOf(initialAttachments.take(MAX_ATTACHMENTS))
        private set

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    /** A neutral confirmation for the snackbar, e.g. "Scheduled for Today 17:00". */
    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()

    private val visible = MutableStateFlow(false)

    init {
        viewModelScope.launch { loadHeader() }
        viewModelScope.launch { refreshSims() }
        // Anything that arrives while the thread is on screen counts as read.
        viewModelScope.launch {
            combine(messages.filterNotNull(), visible) { list, isVisible ->
                isVisible && list.any { it.direction == Direction.Incoming && !it.read }
            }
                .distinctUntilChanged()
                .collect { hasUnread ->
                    if (hasUnread) {
                        try {
                            repository.markThreadRead(threadId)
                        } catch (e: Exception) {
                            if (e is CancellationException) throw e
                            Log.w(TAG, "Mark read failed", e)
                        }
                    }
                }
        }
        // A thread opened from a bare id learns its address from its first message.
        viewModelScope.launch {
            messages.filterNotNull().collect { list ->
                if (_header.value.addresses.isEmpty() && list.isNotEmpty()) loadHeader(listOf(list.first().address))
            }
        }
    }

    fun setVisible(value: Boolean) {
        visible.value = value
    }

    fun updateDraft(value: String) {
        draft = value
    }

    fun clearError() {
        _error.value = null
    }

    fun showError(message: String) {
        _error.value = message
    }

    fun clearNotice() {
        _notice.value = null
    }

    /** Fills the composer with a suggested reply; the user still decides to send it. */
    fun useReply(text: String) {
        draft = text
    }

    fun mute(duration: MuteDuration) {
        val addresses = _header.value.addresses
        launchWrite("Mute") { prefs.mute(threadId, addresses, duration.untilMillis(System.currentTimeMillis())) }
    }

    fun unmute() {
        launchWrite("Unmute") { prefs.unmute(threadId) }
    }

    /**
     * Blocks the other person of a 1:1 thread. With [deleteThread] the conversation is deleted
     * too and [onDeleted] runs afterwards (to leave the screen).
     */
    fun block(deleteThread: Boolean, onDeleted: () -> Unit = {}) {
        val address = _header.value.addresses.singleOrNull() ?: return
        viewModelScope.launch {
            try {
                if (!blocking.block(address)) {
                    _error.value = "Couldn't block $address"
                    return@launch
                }
                if (deleteThread) {
                    repository.deleteThread(threadId)
                    prefs.forget(threadId)
                    onThreadDeleted(threadId)
                    onDeleted()
                } else {
                    _notice.value = "Blocked $address"
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.e(TAG, "Block failed", e)
                _error.value = "Couldn't block. ${e.message.orEmpty()}".trim()
            }
        }
    }

    fun unblock() {
        val address = _header.value.addresses.singleOrNull() ?: return
        launchWrite("Unblock") {
            blocking.unblock(address)
            _notice.value = "Unblocked $address"
        }
    }

    /** Report spam (onto the spam numbers list) or, when it is spam now, mark it not spam (allow list). */
    fun toggleSpam() {
        val address = _header.value.addresses.singleOrNull() ?: return
        val wasSpam = isSpam.value
        launchWrite(if (wasSpam) "Not spam" else "Report spam") {
            if (wasSpam) spam.markNotSpam(address) else spam.reportSpam(address)
            _notice.value = if (wasSpam) "Marked $address as not spam" else "Reported $address as spam"
        }
    }

    /** Whether alarms fire on the minute; otherwise scheduled texts may go out a little late. */
    fun canScheduleExact(): Boolean = scheduler.canScheduleExact()

    fun exactAlarmSettingsIntent() = scheduler.exactAlarmSettingsIntent()

    /** Schedules the current draft and attachments for [sendAtMillis] and clears the composer. */
    fun schedule(sendAtMillis: Long) {
        val body = draft.trim()
        val media = attachments
        val addresses = _header.value.addresses
        if ((body.isEmpty() && media.isEmpty()) || addresses.isEmpty()) return
        val subscription = subscriptionId.value
        draft = ""
        attachments = emptyList()
        viewModelScope.launch {
            try {
                val message = scheduler.schedule(addresses, body, sendAtMillis, media, subscription)
                _notice.value = "Scheduled for " + TimeFormat.scheduleLabel(message.sendAtMillis, System.currentTimeMillis())
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.e(TAG, "Schedule failed", e)
                if (draft.isEmpty()) draft = body
                if (attachments.isEmpty()) attachments = media
                _error.value = "Couldn't schedule. ${e.message.orEmpty()}".trim()
            }
        }
    }

    fun reschedule(id: Long, sendAtMillis: Long) {
        launchWrite("Reschedule") {
            if (scheduler.update(id, sendAtMillis = sendAtMillis) == null) _error.value = "That message is already on its way"
        }
    }

    fun sendScheduledNow(id: Long) {
        launchWrite("Send now") {
            if (!scheduler.sendNow(id)) _error.value = "That message is already on its way"
        }
    }

    fun cancelScheduled(id: Long) {
        launchWrite("Cancel scheduled") {
            if (!scheduler.cancel(id)) _error.value = "Too late: it is being sent"
        }
    }

    private fun launchWrite(what: String, block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.e(TAG, "$what failed", e)
                _error.value = "$what failed. ${e.message.orEmpty()}".trim()
            }
        }
    }

    /** Re-reads the SIM list, e.g. after the phone permission was granted. */
    fun refreshSims() {
        viewModelScope.launch {
            _sims.value = try {
                withContext(Dispatchers.IO) { telephony.sims.active() }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "Could not list SIMs", e)
                emptyList()
            }
        }
    }

    fun chooseSim(subscriptionId: Int) {
        chosenSim.value = subscriptionId
    }

    fun addAttachments(picked: List<OutgoingAttachment>) {
        val merged = (attachments + picked).distinctBy { it.uri }
        if (merged.size > MAX_ATTACHMENTS) _error.value = "Up to $MAX_ATTACHMENTS attachments per message"
        attachments = merged.take(MAX_ATTACHMENTS)
    }

    fun removeAttachment(attachment: OutgoingAttachment) {
        attachments = attachments - attachment
    }

    /** Texts go out as SMS; anything with attachments, or to a group, as MMS. */
    val sendsAsMms: Boolean get() = attachments.isNotEmpty() || _header.value.isGroup

    fun send() {
        val body = draft.trim()
        val media = attachments
        val addresses = _header.value.addresses
        if ((body.isEmpty() && media.isEmpty()) || addresses.isEmpty()) return
        val subscription = subscriptionId.value
        val mms = sendsAsMms
        draft = ""
        attachments = emptyList()
        viewModelScope.launch {
            try {
                if (mms) {
                    telephony.mms.send(addresses, body, media, subscription)
                } else {
                    telephony.sender.send(addresses.first(), body, subscription)
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.e(TAG, "Send failed", e)
                // Give the message back so nothing typed or picked is lost.
                if (draft.isEmpty()) draft = body
                if (attachments.isEmpty()) attachments = media
                _error.value = sendError(e)
            }
        }
    }

    /** Re-sends a failed message and drops the failed copy. */
    fun retry(message: Message) {
        viewModelScope.launch {
            try {
                if (message.isMms) {
                    // Send first: the new MMS reads its media from the failed copy's parts.
                    val media = message.attachments.map { OutgoingAttachment(it.uri.toUri(), it.contentType, it.name) }
                    val addresses = _header.value.addresses.ifEmpty { listOf(message.address) }
                    telephony.mms.send(addresses, message.body, media, message.subscriptionId)
                    repository.deleteMessage(message.id, isMms = true)
                } else {
                    repository.deleteMessage(message.id, isMms = false)
                    telephony.sender.send(message.address, message.body, message.subscriptionId)
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.e(TAG, "Retry failed", e)
                _error.value = sendError(e)
            }
        }
    }

    /** Fetches an MMS that is still waiting on the carrier's server. */
    fun download(message: Message) {
        viewModelScope.launch {
            try {
                telephony.mms.download(message.id)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.e(TAG, "Download failed", e)
                _error.value = "Couldn't download. ${e.message.orEmpty()}".trim()
            }
        }
    }

    fun delete(message: Message) {
        viewModelScope.launch {
            try {
                repository.deleteMessage(message.id, message.isMms)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.e(TAG, "Delete failed", e)
            }
        }
    }

    private suspend fun loadHeader(knownAddresses: List<String>? = null) {
        try {
            val conversation = repository.conversation(threadId)
            if (conversation != null && conversation.recipients.isNotEmpty()) {
                _header.value = ConversationHeader(
                    title = conversation.title,
                    subtitle = conversation.recipients.joinToString(", ") { it.address },
                    addresses = conversation.recipients.map { it.address },
                    recipients = conversation.recipients,
                )
                return
            }
            val addresses = knownAddresses ?: fallbackAddresses.takeIf { it.isNotEmpty() } ?: return
            val recipients = addresses.map { repository.recipient(it) }
            _header.value = ConversationHeader(
                title = recipients.joinToString(", ") { it.label },
                subtitle = addresses.joinToString(", "),
                addresses = addresses,
                recipients = recipients,
            )
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "Could not load thread header", e)
        }
    }

    private fun sendError(e: Exception): String =
        if (e is AttachmentTooLargeException) {
            e.message ?: "Attachment too large"
        } else {
            "Couldn't send. ${e.message.orEmpty()}".trim()
        }

    companion object {
        /** What the composer accepts per message; carriers cap the total size anyway. */
        const val MAX_ATTACHMENTS = 5
        const val MAX_REPLIES = 3
        private const val TAG = "Conversation"

        /**
         * The message to suggest replies to: the latest one of a 1:1 thread, when it came in and
         * has text. Null otherwise (groups, our own last word, a picture without text).
         */
        fun replyInput(messages: List<Message>, header: ConversationHeader): MessageInput? {
            if (header.isGroup) return null
            val latest = messages.lastOrNull() ?: return null
            if (latest.direction != Direction.Incoming || latest.body.isBlank()) return null
            return MessageInput(
                body = latest.body,
                sender = latest.address,
                senderIsContact = header.recipients.any { it.displayName != null },
                isIncoming = true,
                timestampMillis = latest.dateMillis,
            )
        }

        /**
         * What the spam check judges for a 1:1 thread: its latest incoming text, or just the
         * sender when nothing came in yet. Null for groups.
         */
        fun spamInput(messages: List<Message>, header: ConversationHeader): MessageInput? {
            if (header.isGroup) return null
            val address = header.addresses.singleOrNull() ?: return null
            val latest = messages.lastOrNull { it.direction == Direction.Incoming }
            return MessageInput(
                body = latest?.body.orEmpty(),
                sender = latest?.address ?: address,
                senderIsContact = header.recipients.any { it.displayName != null },
                isIncoming = true,
                timestampMillis = latest?.dateMillis ?: 0L,
            )
        }

        /** Oldest-first messages as the summarizer reads them; media-only messages are skipped. */
        fun summaryInputs(messages: List<Message>): List<MessageInput> = messages
            .filter { it.body.isNotBlank() }
            .map {
                MessageInput(
                    body = it.body,
                    sender = it.address,
                    isIncoming = it.direction == Direction.Incoming,
                    timestampMillis = it.dateMillis,
                )
            }

        /** Whether "05/06" reads day-first in this locale (everywhere but a few, like the US). */
        fun dayFirst(locale: Locale): Boolean = locale.country !in MONTH_FIRST_COUNTRIES

        private val MONTH_FIRST_COUNTRIES = setOf("US", "PH", "FM", "MH", "PW", "BZ")

        /** Names a group sender from the thread's recipients, falling back to the raw address. */
        fun senderLabels(recipients: List<Recipient>): (String) -> String = { address ->
            recipients.firstOrNull { Addresses.same(it.address, address) }?.label ?: address
        }
    }
}
