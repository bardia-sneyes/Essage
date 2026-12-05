package com.essage.app.conversation

import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.essage.app.R
import com.essage.app.util.Addresses
import com.essage.app.util.AppText
import com.essage.app.util.TimeFormat
import com.essage.core.data.Blocking
import com.essage.core.data.ConversationPrefs
import com.essage.core.data.OtpRuleSet
import com.essage.core.data.OtpSenderRules
import com.essage.core.data.Drafts
import com.essage.core.data.StarredMessages
import com.essage.core.data.ScheduledMessage
import com.essage.core.data.ScheduledMessages
import com.essage.core.data.SpamLists
import com.essage.core.intelligence.Extraction
import com.essage.core.intelligence.Intelligence
import com.essage.core.intelligence.MessageCategory
import com.essage.core.intelligence.MessageInput
import com.essage.core.intelligence.SpamFilter
import com.essage.core.intelligence.withoutSpamLists
import com.essage.core.intelligence.ThreadSummary
import com.essage.core.otp.OtpDetector
import com.essage.core.otp.SenderOtpRule
import com.essage.core.telephony.AttachmentTooLargeException
import com.essage.core.telephony.Direction
import com.essage.core.telephony.Message
import com.essage.core.telephony.MessageDetails
import com.essage.core.telephony.OutgoingAttachment
import com.essage.core.telephony.Recipient
import com.essage.core.telephony.SimCard
import com.essage.core.telephony.Telephony
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale

/** The message a reply quotes: its key, its first words and who wrote it. */
data class ReplyTarget(val key: String, val snippet: String, val author: String)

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
    /** Where the composer text is kept between visits; null keeps nothing. */
    private val drafts: Drafts? = null,
    private val starred: StarredMessages? = null,
    /** Outlives this screen, so a draft saved on the way out is still written (the app scope). */
    private val persistScope: CoroutineScope? = null,
) : ViewModel() {
    private val repository = telephony.repository

    private val _header = MutableStateFlow(
        ConversationHeader(
            title = titleHint ?: fallbackAddresses.joinToString(", "),
            subtitle = fallbackAddresses.joinToString(", "),
            addresses = fallbackAddresses,
        ),
    )
    /** The thread's own header, under the name the user gave it (a group's name) when there is one. */
    val header: StateFlow<ConversationHeader> = combine(
        _header,
        prefs.flags().map { it[threadId]?.name }.distinctUntilChanged().catch { emit(null) },
    ) { header, name ->
        if (name == null) header else header.copy(title = name, subtitle = header.recipients.joinToString(", ") { it.label }.ifEmpty { header.subtitle })
    }.stateIn(viewModelScope, SharingStarted.Eagerly, _header.value)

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

    private val spamFilter: Flow<SpamFilter> = spam.changes().map { it.filter }.catch { e ->
        Log.w(TAG, "Could not read the spam lists", e)
        emit(SpamFilter.EMPTY)
    }

    private val _showHidden = MutableStateFlow(false)

    /** The user tapped Show: messages hidden by "Hide each message" are back in the list. */
    val showHidden: StateFlow<Boolean> = _showHidden.asStateFlow()

    fun toggleHidden() {
        _showHidden.value = !_showHidden.value
    }

    /** Messages "Hide each message" takes out of this thread, and the rest. Null while loading. */
    private val split: StateFlow<HiddenSplit?> = combine(messages, _header, spamFilter) { list, header, filter ->
        list?.let { HiddenSplit.of(it, header, filter) }
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** How many messages are hidden by "Hide each message" (shown or not). */
    val hiddenCount: StateFlow<Int> = split.map { it?.hiddenCount ?: 0 }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    private val listed: Flow<List<Message>?> = combine(split, _showHidden) { s, show -> s?.let { if (show) it.all else it.visible } }

    val entries: StateFlow<List<ConversationEntry>?> = combine(listed, _header, codeRules) { list, header, rules -> Triple(list, header, rules) }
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
                val chipLabels = ChipLabels.localized()
                ConversationEntries.build(
                    messages = it,
                    detect = { body, sender -> OtpDetector.detect(body, sender, rules.ruleFor(sender)) },
                    threshold = OtpDetector.POPUP_THRESHOLD,
                    senderLabel = labels,
                    extract = ::extractCached,
                    chips = { message, found ->
                        ExtractionActions.chipsFor(
                            found, message.body, header.title, now, zone, dayFirst, chipLabels,
                            sentAt = LocalDateTime.ofInstant(Instant.ofEpochMilli(message.dateMillis), zone),
                        )
                    },
                    you = AppText.get(R.string.conv_you),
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
     * the latest incoming text. Drives "Report spam" / "Not spam" in the menu. Null until the
     * messages and the address are loaded: link previews wait for the verdict, so a spam thread
     * never fetches its links from this device.
     */
    val isSpam: StateFlow<Boolean?> = combine(messages, _header, spam.changes()) { list, header, lists ->
        if (list == null || header.addresses.isEmpty()) return@combine null
        spamInput(list, header)?.let { input ->
            lists.filter.categorize(input, Intelligence.engine.categorizer.withoutSpamLists()).category == MessageCategory.Spam
        } ?: false
    }
        .distinctUntilChanged()
        .catch { e ->
            Log.w(TAG, "Spam check failed", e)
            emit(null)
        }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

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

    /**
     * The stored draft was read (or there was none to read); until then nothing is saved over it.
     * A forwarded or shared text in the composer does not count: it is merged with the stored one.
     */
    private var draftLoaded = drafts == null

    /** What the draft store holds for this thread as far as we know, to skip needless writes. */
    private var savedDraft: String? = null
    private var draftSave: Job? = null

    /** Messages picked by a long-press; empty when not selecting. */
    var selection by mutableStateOf(MessageSelection.None)
        private set

    /** The message the next send answers, quoted above the reply; null for a plain message. */
    var replyTo by mutableStateOf<ReplyTarget?>(null)
        private set

    /** Quotes [message] in the next send. */
    fun replyTo(message: Message) {
        val snippet = Quotes.snippet(message.body).ifEmpty {
            if (message.attachments.isNotEmpty()) kindLabel(message.attachments.first().contentType) else return
        }
        val header = _header.value
        val author = when {
            message.direction == Direction.Outgoing -> AppText.get(R.string.conv_you)
            else -> header.recipients.firstOrNull { Addresses.same(it.address, message.address) }?.label
                ?: header.title.takeIf { !header.isGroup }
                ?: message.address
        }
        replyTo = ReplyTarget(ConversationEntries.keyOf(message), snippet, author)
    }

    fun cancelReply() {
        replyTo = null
    }

    /** The message whose details sheet is open, with what the provider added (null while loading). */
    var details by mutableStateOf<Pair<Message, MessageDetails?>?>(null)
        private set

    /** Keys ([ConversationEntries.keyOf]) of every starred message. */
    val starredKeys: StateFlow<Set<String>> = (starred?.changes() ?: flowOf(emptyList()))
        .map<List<com.essage.core.data.StarredMessage>, Set<String>> { list -> list.mapTo(HashSet()) { it.key } }
        .catch { e ->
            Log.w(TAG, "Could not read starred messages", e)
            emit(emptySet())
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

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
        if (!draftLoaded) viewModelScope.launch { loadDraft() }
        // Selected messages that disappear (deleted, retried) leave the selection.
        viewModelScope.launch {
            messages.filterNotNull().collect { list ->
                if (selection.isActive) selection = selection.retain(list.mapTo(HashSet()) { ConversationEntries.keyOf(it) })
            }
        }
        viewModelScope.launch { loadHeader() }
        // A contact saved (or renamed) while the thread is open shows its name at once.
        viewModelScope.launch {
            repository.contactsChanges()
                .catch { e -> Log.w(TAG, "Could not watch contacts", e) }
                .collect { loadHeader(_header.value.addresses.ifEmpty { null }) }
        }
        viewModelScope.launch { refreshSims() }
        // Anything that arrives while the thread is on screen counts as read.
        viewModelScope.launch {
            // Keyed on which messages are unread, not on "any unread": a second text that arrives
            // while the first is being marked must still trigger another mark.
            combine(messages.filterNotNull(), visible) { list, isVisible ->
                if (!isVisible) emptySet<String>()
                else list.filter { it.direction == Direction.Incoming && !it.read }.mapTo(HashSet<String>()) { ConversationEntries.keyOf(it) }
            }
                .distinctUntilChanged()
                .collect { unread ->
                    if (unread.isNotEmpty()) {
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
        draftLoaded = true
        // Saved once typing pauses; leaving the thread or the app saves at once.
        draftSave?.cancel()
        draftSave = viewModelScope.launch {
            delay(DRAFT_DEBOUNCE_MILLIS)
            persistDraft()
        }
    }

    /** Writes the composer text to the draft store now (blank text clears it). */
    fun persistDraft() {
        val store = drafts ?: return
        if (!draftLoaded) return
        draftSave?.cancel()
        val text = draft
        if (text == savedDraft || (savedDraft == null && text.isBlank())) return
        savedDraft = text
        val addresses = _header.value.addresses
        (persistScope ?: viewModelScope).launch {
            try {
                store.save(threadId, addresses, text)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "Could not save draft", e)
            }
        }
    }

    private suspend fun loadDraft() {
        val store = drafts ?: return
        try {
            var stored = withContext(Dispatchers.IO) { store.find(threadId, fallbackAddresses) }
            if (stored == null && fallbackAddresses.isEmpty()) {
                // Opened by id alone: a draft saved under a re-created thread id is matched by its
                // participants, which the header knows once it has loaded.
                val addresses = withTimeoutOrNull(HEADER_WAIT_MILLIS) { _header.first { it.addresses.isNotEmpty() } }?.addresses
                if (!addresses.isNullOrEmpty()) stored = withContext(Dispatchers.IO) { store.find(threadId, addresses) }
            }
            savedDraft = stored?.text
            // Something typed (or a suggested reply taken) meanwhile wins over the stored text.
            // What is in the composer before that is empty or the text this screen was opened with.
            if (!draftLoaded && stored != null && stored.text.isNotBlank()) {
                val seed = draft
                draft = when {
                    seed.isBlank() -> stored.text
                    // After process death the stored draft already holds the seed (and any edits).
                    stored.text.contains(seed) -> stored.text
                    else -> stored.text.trimEnd() + "\n" + seed
                }
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "Could not read draft", e)
        } finally {
            draftLoaded = true
        }
    }

    /** The composer was emptied by a send or a schedule: the stored draft goes too. */
    private fun clearStoredDraft() {
        draftSave?.cancel()
        draftLoaded = true
        savedDraft = ""
        val store = drafts ?: return
        val addresses = _header.value.addresses
        (persistScope ?: viewModelScope).launch {
            try {
                store.clear(threadId, addresses)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "Could not clear draft", e)
            }
        }
    }

    override fun onCleared() {
        persistDraft()
    }

    // region Selection

    fun longPress(message: Message) {
        selection = selection.longPress(ConversationEntries.keyOf(message))
    }

    fun toggleSelected(message: Message) {
        selection = selection.toggle(ConversationEntries.keyOf(message))
    }

    fun clearSelection() {
        selection = MessageSelection.None
    }

    /** The selected messages, oldest first. */
    fun selectedMessages(): List<Message> = selection.pick(messages.value.orEmpty())

    /** Stars the selection, or unstars it when every selected message is starred already. */
    fun toggleStarSelected() {
        val store = starred ?: return
        val picked = selectedMessages()
        val keys = starredKeys.value
        val allStarred = picked.isNotEmpty() && picked.all { ConversationEntries.keyOf(it) in keys }
        val title = _header.value.title
        clearSelection()
        launchWrite(AppText.get(if (allStarred) R.string.conv_unstar else R.string.conv_star)) {
            if (allStarred) {
                store.unstar(picked.map { ConversationEntries.keyOf(it) })
                _notice.value = if (picked.size == 1) AppText.get(R.string.conv_unstarred) else AppText.plural(R.plurals.conv_unstarred_many, picked.size)
            } else {
                store.star(picked.filter { ConversationEntries.keyOf(it) !in keys }, title)
                _notice.value = if (picked.size == 1) AppText.get(R.string.conv_starred) else AppText.plural(R.plurals.conv_starred_many, picked.size)
            }
        }
    }

    fun deleteSelected() {
        val picked = selectedMessages()
        clearSelection()
        launchWrite(AppText.get(R.string.conv_delete)) {
            picked.forEach { repository.deleteMessage(it.id, it.isMms) }
            starred?.unstar(picked.map { ConversationEntries.keyOf(it) })
        }
    }

    /** Opens the details sheet of [message] and fills it in once the provider answers. */
    fun showDetails(message: Message) {
        details = message to null
        viewModelScope.launch {
            val extra = try {
                repository.details(message)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "Could not read message details", e)
                null
            }
            if (details?.first == message) details = message to extra
        }
    }

    fun hideDetails() {
        details = null
    }

    // endregion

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
        updateDraft(text)
    }

    fun mute(duration: MuteDuration) {
        val addresses = _header.value.addresses
        launchWrite(AppText.get(R.string.conv_mute)) { prefs.mute(threadId, addresses, duration.untilMillis(System.currentTimeMillis())) }
    }

    fun unmute() {
        launchWrite(AppText.get(R.string.conv_unmute)) { prefs.unmute(threadId) }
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
                    _error.value = AppText.get(R.string.conv_block_failed_address, address)
                    return@launch
                }
                if (deleteThread) {
                    repository.deleteThread(threadId)
                    // Nothing scheduled to the blocked number may still fire.
                    for (pending in scheduler.forAddresses(listOf(address)).first()) scheduler.cancel(pending.id)
                    // The thread is gone: so is its unsent draft, or it would reappear in the list.
                    draft = ""
                    clearStoredDraft()
                    prefs.forget(threadId)
                    onThreadDeleted(threadId)
                    onDeleted()
                } else {
                    _notice.value = AppText.get(R.string.conv_blocked_address, address)
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.e(TAG, "Block failed", e)
                _error.value = AppText.get(R.string.conv_block_failed, e.message.orEmpty()).trim()
            }
        }
    }

    fun unblock() {
        val address = _header.value.addresses.singleOrNull() ?: return
        launchWrite(AppText.get(R.string.conv_unblock)) {
            blocking.unblock(address)
            _notice.value = AppText.get(R.string.conv_unblocked_address, address)
        }
    }

    /** Report spam (onto the spam numbers list) or, when it is spam now, mark it not spam (allow list). */
    fun toggleSpam() {
        val address = _header.value.addresses.singleOrNull() ?: return
        val wasSpam = isSpam.value == true
        launchWrite(AppText.get(if (wasSpam) R.string.conv_not_spam else R.string.conv_report_spam)) {
            if (wasSpam) spam.markNotSpam(address) else spam.reportSpam(address)
            _notice.value = AppText.get(if (wasSpam) R.string.conv_marked_not_spam else R.string.conv_reported_spam, address)
        }
    }

    /** Whether alarms fire on the minute; otherwise scheduled texts may go out a little late. */
    fun canScheduleExact(): Boolean = scheduler.canScheduleExact()

    fun exactAlarmSettingsIntent() = scheduler.exactAlarmSettingsIntent()

    /** Schedules the current draft and attachments for [sendAtMillis] and clears the composer. */
    fun schedule(sendAtMillis: Long) {
        val typed = draft.trim()
        val media = attachments
        val addresses = _header.value.addresses
        if ((typed.isEmpty() && media.isEmpty()) || addresses.isEmpty()) return
        val subscription = subscriptionId.value
        val quoting = replyTo?.takeIf { typed.isNotEmpty() }
        val body = if (quoting != null) Quotes.compose(quoting.snippet, typed) else typed
        draft = ""
        attachments = emptyList()
        replyTo = null
        clearStoredDraft()
        // Outlives the screen: leaving mid-copy must not drop the message the composer just gave up.
        (persistScope ?: viewModelScope).launch {
            try {
                val message = scheduler.schedule(addresses, body, sendAtMillis, media, subscription)
                _notice.value = AppText.get(R.string.conv_scheduled_for, TimeFormat.scheduleLabel(message.sendAtMillis, System.currentTimeMillis()))
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.e(TAG, "Schedule failed", e)
                if (draft.isEmpty()) updateDraft(typed)
                if (attachments.isEmpty()) attachments = media
                if (replyTo == null) replyTo = quoting
                _error.value = AppText.get(R.string.conv_schedule_failed, e.message.orEmpty()).trim()
            }
        }
    }

    fun reschedule(id: Long, sendAtMillis: Long) {
        launchWrite(AppText.get(R.string.conv_reschedule)) {
            if (scheduler.update(id, sendAtMillis = sendAtMillis) == null) _error.value = AppText.get(R.string.conv_already_on_way)
        }
    }

    fun sendScheduledNow(id: Long) {
        launchWrite(AppText.get(R.string.conv_send_now)) {
            if (!scheduler.sendNow(id)) _error.value = AppText.get(R.string.conv_already_on_way)
        }
    }

    fun cancelScheduled(id: Long) {
        launchWrite(AppText.get(R.string.conv_cancel_scheduled)) {
            if (!scheduler.cancel(id)) _error.value = AppText.get(R.string.conv_too_late)
        }
    }

    private fun launchWrite(what: String, block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.e(TAG, "$what failed", e)
                _error.value = AppText.get(R.string.conv_action_failed, what, e.message.orEmpty()).trim()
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
        if (merged.size > MAX_ATTACHMENTS) _error.value = AppText.get(R.string.conv_max_attachments, MAX_ATTACHMENTS)
        attachments = merged.take(MAX_ATTACHMENTS)
    }

    fun removeAttachment(attachment: OutgoingAttachment) {
        attachments = attachments - attachment
    }

    /** Texts go out as SMS; anything with attachments, or to a group, as MMS. */
    val sendsAsMms: Boolean get() = attachments.isNotEmpty() || _header.value.isGroup

    fun send() {
        val typed = draft.trim()
        val media = attachments
        val addresses = _header.value.addresses
        if ((typed.isEmpty() && media.isEmpty()) || addresses.isEmpty()) return
        val subscription = subscriptionId.value
        val mms = sendsAsMms
        val quoting = replyTo?.takeIf { typed.isNotEmpty() }
        val body = if (quoting != null) Quotes.compose(quoting.snippet, typed) else typed
        draft = ""
        attachments = emptyList()
        replyTo = null
        clearStoredDraft()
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
                if (draft.isEmpty()) updateDraft(typed)
                if (attachments.isEmpty()) attachments = media
                if (replyTo == null) replyTo = quoting
                _error.value = sendError(e)
            }
        }
    }

    /** Failed messages being re-sent right now (by key), so a second tap doesn't send them twice. */
    private val retrying = HashSet<String>()

    /** Re-sends a failed message and drops the failed copy. */
    fun retry(message: Message) {
        val key = ConversationEntries.keyOf(message)
        if (!retrying.add(key)) return
        viewModelScope.launch {
            try {
                if (message.isMms) {
                    // Send first: the new MMS reads its media from the failed copy's parts.
                    val media = message.attachments.map { OutgoingAttachment(it.uri.toUri(), it.contentType, it.name) }
                    val addresses = _header.value.addresses.ifEmpty { listOf(message.address) }
                    telephony.mms.send(addresses, message.body, media, message.subscriptionId)
                    repository.deleteMessage(message.id, isMms = true)
                } else {
                    // Send first too: if it fails, the failed copy is still there to retry.
                    telephony.sender.send(message.address, message.body, message.subscriptionId)
                    repository.deleteMessage(message.id, isMms = false)
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.e(TAG, "Retry failed", e)
                _error.value = sendError(e)
            } finally {
                retrying.remove(key)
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
                _error.value = AppText.get(R.string.conv_download_failed, e.message.orEmpty()).trim()
            }
        }
    }

    fun delete(message: Message) {
        viewModelScope.launch {
            try {
                repository.deleteMessage(message.id, message.isMms)
                starred?.unstar(listOf(ConversationEntries.keyOf(message)))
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
            e.message ?: AppText.get(R.string.conv_attachment_too_large)
        } else {
            AppText.get(R.string.conv_send_failed, e.message.orEmpty()).trim()
        }

    /** A thread's messages with and without the ones "Hide each message" hides. */
    internal class HiddenSplit(val all: List<Message>, val visible: List<Message>) {
        val hiddenCount: Int get() = all.size - visible.size

        companion object {
            fun of(messages: List<Message>, header: ConversationHeader, filter: SpamFilter): HiddenSplit {
                if (!filter.options.hideEachMessage || filter.words.isEmpty()) return HiddenSplit(messages, messages)
                val visible = messages.filterNot { m ->
                    m.direction == Direction.Incoming && m.body.isNotBlank() && filter.hides(
                        MessageInput(
                            body = m.body,
                            sender = m.address,
                            senderIsContact = header.recipients.any { it.displayName != null && Addresses.same(it.address, m.address) },
                            timestampMillis = m.dateMillis,
                        ),
                    )
                }
                return HiddenSplit(messages, if (visible.size == messages.size) messages else visible)
            }
        }
    }

    companion object {
        /** What the composer accepts per message; carriers cap the total size anyway. */
        const val MAX_ATTACHMENTS = 5
        const val MAX_REPLIES = 3
        const val DRAFT_DEBOUNCE_MILLIS = 600L
        /** How long the draft lookup waits for the header's addresses when the screen was opened by id alone. */
        const val HEADER_WAIT_MILLIS = 3000L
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
