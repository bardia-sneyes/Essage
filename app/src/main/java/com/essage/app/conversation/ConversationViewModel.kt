package com.essage.app.conversation

import android.util.Log
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.net.toUri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.essage.app.R
import com.essage.app.inbox.InboxClassifier
import com.essage.app.inbox.judgeThread
import com.essage.app.ui.UndoNotice
import com.essage.app.ui.UndoNotices
import com.essage.app.util.Addresses
import com.essage.app.util.AppText
import com.essage.app.util.TimeFormat
import com.essage.core.data.Blocking
import com.essage.core.data.ConversationPrefs
import com.essage.core.data.OtpRuleSet
import com.essage.core.data.OtpSenderRules
import com.essage.core.data.Drafts
import com.essage.core.data.StarredMessages
import com.essage.core.data.ScheduleLogic
import com.essage.core.data.ScheduledMessage
import com.essage.core.data.ScheduledMessages
import com.essage.core.data.SpamLists
import com.essage.core.intelligence.AdsFilter
import com.essage.core.intelligence.Extraction
import com.essage.core.intelligence.Intelligence
import com.essage.core.intelligence.MessageCategory
import com.essage.core.intelligence.MessageInput
import com.essage.core.intelligence.SpamFilter
import com.essage.core.intelligence.StopAds
import com.essage.core.intelligence.withoutSpamLists
import com.essage.core.intelligence.ThreadSummary
import com.essage.core.otp.OtpDetector
import com.essage.core.otp.SenderOtpRule
import com.essage.core.telephony.AttachmentTooLargeException
import com.essage.core.telephony.Brand
import com.essage.core.telephony.Direction
import com.essage.core.telephony.Message
import com.essage.core.telephony.MessageStatus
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
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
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
    /** The listed business this conversation is with; never for a group. */
    val brand: Brand? = recipients.singleOrNull()?.brand,
) {
    /** Replies go out as one MMS to everyone. */
    val isGroup: Boolean get() = addresses.size > 1
}

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class ConversationViewModel(
    private val threadId: Long,
    private val fallbackAddresses: List<String>,
    /** The title the previous screen showed, used until the thread's own header loads. */
    titleHint: String?,
    /** The business the previous screen showed, used until the thread's own header loads. */
    brandHint: Brand? = null,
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
    /**
     * Keeps the reply target and the picked files over process death; null keeps nothing.
     * What it holds wins over [initialAttachments], which only seed a screen opened fresh.
     */
    private val savedState: SavedStateHandle? = null,
    /** The size in bytes of a shared file, or null when unknown. Called off the main thread. */
    private val attachmentSize: (OutgoingAttachment) -> Long? = { null },
    /** Start with the messages the spam filters hide showing; [toggleHidden] hides them again. */
    initialShowHidden: Boolean = false,
    /** In a bank's thread: what each text's payment was for, by message id. */
    movements: Flow<Map<Long, ChipAction.Movement>> = flowOf(emptyMap()),
) : ViewModel() {
    private val repository = telephony.repository

    private val _header = MutableStateFlow(
        ConversationHeader(
            title = titleHint ?: fallbackAddresses.joinToString(", "),
            subtitle = fallbackAddresses.joinToString(", "),
            addresses = fallbackAddresses,
            brand = brandHint,
        ),
    )
    /** The thread's own header, under the name the user gave it (a group's name) when there is one. */
    val header: StateFlow<ConversationHeader> = combine(
        _header,
        prefs.flags().map { it[threadId]?.name }.distinctUntilChanged().catch { emit(null) },
    ) { header, name ->
        if (name == null) header else header.copy(title = name, subtitle = header.recipients.joinToString(", ") { it.label }.ifEmpty { header.subtitle })
    }.stateIn(viewModelScope, SharingStarted.Eagerly, _header.value)

    private val reload = MutableStateFlow(0)
    private val _loadFailed = MutableStateFlow(false)

    /** The thread could not be read (the provider keeps failing); the screen offers [reloadThread]. */
    val loadFailed: StateFlow<Boolean> = _loadFailed.asStateFlow()

    /** Reads the thread again after [loadFailed]. */
    fun reloadThread() {
        _loadFailed.value = false
        reload.value += 1
    }

    // Reads the provider only while someone looks (the screen, or the collectors of [onScreenMessages]),
    // so a thread in the background stops watching it after a few seconds.
    private val messages: StateFlow<List<Message>?> = reload
        .flatMapLatest {
            repository.messages(threadId)
                .onEach { _loadFailed.value = false }
                .catch { e ->
                    // Not an empty thread: that would read "say hello" over a thread full of messages.
                    Log.e(TAG, "Could not load thread $threadId", e)
                    _loadFailed.value = true
                }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), null)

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

    private val _showHidden = MutableStateFlow(initialShowHidden)

    /** The user tapped Show, or came from the Spam section: messages hidden by "Hide each message" are back in the list. */
    val showHidden: StateFlow<Boolean> = _showHidden.asStateFlow()

    fun toggleHidden() {
        _showHidden.value = !_showHidden.value
    }

    /**
     * Whether the user has sent anything in this thread, from the provider (the message list may
     * be only its latest window at first). Null until known, and then the ad filter hides nothing.
     */
    private val wrote: Flow<Boolean?> = flow {
        emit(null)
        emit(
            try {
                repository.threadSample(threadId, 1).hasOutgoing
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "Could not read where the user wrote", e)
                null
            },
        )
    }

    /** Messages "Hide each message" or the ad filter take out of this thread, and the rest. Null while loading. */
    private val split: StateFlow<HiddenSplit?> = combine(messages, _header, spamFilter, wrote) { list, header, filter, wrote ->
        list?.let { HiddenSplit.of(it, header, filter, wrote) }
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), null)

    /** How many messages are hidden by "Hide each message" (shown or not). */
    val hiddenCount: StateFlow<Int> = split.map { it?.hiddenCount ?: 0 }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    private val listed: Flow<List<Message>?> = combine(split, _showHidden) { s, show -> s?.let { if (show) it.all else it.visible } }

    /** What the code detector found per message, kept while the sender rules stay the same. */
    private val detectCache = DetectCache()

    val entries: StateFlow<List<ConversationEntry>?> = combine(
        combine(listed, _header, codeRules) { list, header, rules -> Triple(list, header, rules) }
            .distinctUntilChanged { old, new ->
                old.first === new.first && old.second.isGroup == new.second.isGroup &&
                    old.second.recipients == new.second.recipients && old.third === new.third
            },
        // The texts don't wait for the money book.
        movements.onStart { emit(emptyMap()) }.distinctUntilChanged(),
        ::Pair,
    )
        .map { (shown, movements) ->
            val (list, header, rules) = shown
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
                    extract = extractions::get,
                    chips = { message, found ->
                        val movement = if (message.isMms) null else movements[message.id]
                        listOfNotNull(movement) + if (found.isEmpty()) {
                            emptyList()
                        } else {
                            ExtractionActions.chipsFor(
                                found, message.body, header.title, now, zone, dayFirst, chipLabels,
                                sentAt = LocalDateTime.ofInstant(Instant.ofEpochMilli(message.dateMillis), zone),
                            )
                        }
                    },
                    you = AppText.get(R.string.conv_you),
                    detectCache = detectCache,
                    detectScope = rules,
                ).also { built -> extractions.retain(built) }.asReversed()
            }
        }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), null)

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
    private val extractions = ExtractionCache { message ->
        try {
            Intelligence.extract(message.body, message.address)
        } catch (e: Exception) {
            Log.w(TAG, "Extraction failed", e)
            emptyList()
        }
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

    /** The ad whose sender can be told to stop, for "Stop these ads"; null when there is none (see [StopAds]). */
    val stoppableAd: StateFlow<Message?> = combine(messages, _header) { list, header ->
        list?.let { stoppableAd(it, header) }
    }
        .distinctUntilChanged()
        .catch { e ->
            Log.w(TAG, "Could not look for an ad to stop", e)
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

    /**
     * Up to three replies to the latest message of a 1:1 thread; empty when none apply. The latest
     * message is the newest one still on screen: a tapback ("Loved ...") folds into the message it
     * reacts to and isn't answered.
     */
    val replies: StateFlow<List<String>> = combine(entries, _header) { list, header ->
        replyInput(list?.let(::latestBubbleMessage).orEmpty(), header)
    }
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
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), emptyList())

    /** A short summary of a long thread, or null (short threads, or nothing worth quoting). */
    val summary: StateFlow<ThreadSummary?> = messages
        .filterNotNull()
        // A burst of changes (a thread loading in two steps, a flurry of tapbacks) is summarised once,
        // and a change that leaves the words alone (read, delivered) not at all.
        .debounce(SUMMARY_DEBOUNCE_MILLIS)
        .map { summaryInputs(it) }
        .distinctUntilChanged()
        .map { inputs ->
            try {
                Intelligence.summarize(inputs)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "Summary failed", e)
                null
            }
        }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), null)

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

    /** Every draft write goes through this one queue, so the last thing asked for is the last written. */
    private val draftWriter = drafts?.let { DraftWriter(it, persistScope ?: viewModelScope) }

    /** Messages picked by a long-press; empty when not selecting. */
    var selection by mutableStateOf(MessageSelection.None)
        private set

    private val replyState = mutableStateOf(SavedComposer.decodeReply(savedState?.get<ArrayList<String>>(KEY_REPLY)))

    /** The message the next send answers, quoted above the reply; null for a plain message. */
    var replyTo: ReplyTarget?
        get() = replyState.value
        private set(value) {
            replyState.value = value
            savedState?.set(KEY_REPLY, SavedComposer.encode(value))
        }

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

    /** Files shared into this screen that are still to be checked against the size cap. */
    private var sharedToCheck: List<OutgoingAttachment> = emptyList()

    /** Whether more files were shared in than the composer takes. */
    private val sharedOverCount: Boolean

    private val attachmentState: MutableState<List<OutgoingAttachment>>

    init {
        val restored = savedState?.get<ArrayList<String>>(KEY_ATTACHMENTS)
        sharedOverCount = restored == null && initialAttachments.size > MAX_ATTACHMENTS
        val seed = if (restored != null) {
            SavedComposer.decodeAttachments(restored)
        } else {
            initialAttachments.take(MAX_ATTACHMENTS).also { sharedToCheck = it }
        }
        attachmentState = mutableStateOf(seed)
        if (restored == null && seed.isNotEmpty()) savedState?.set(KEY_ATTACHMENTS, SavedComposer.encode(seed))
    }

    /** Pictures and videos waiting in the composer. */
    var attachments: List<OutgoingAttachment>
        get() = attachmentState.value
        private set(value) {
            attachmentState.value = value
            savedState?.set(KEY_ATTACHMENTS, SavedComposer.encode(value))
        }

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    /** A neutral confirmation for the snackbar, e.g. "Scheduled for Today 17:00". */
    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()

    /** What was just done and can still be undone: spam, unblocking, a canceled scheduled message. */
    val undoNotices = UndoNotices()

    private val visible = MutableStateFlow(false)

    /**
     * The messages while the thread is on screen. The collectors below listen to this and not to
     * [messages] itself: one that always listened would keep the provider watched in the background.
     */
    private val onScreenMessages: Flow<List<Message>> = visible.flatMapLatest { shown ->
        if (shown) messages.filterNotNull() else emptyFlow()
    }

    init {
        if (!draftLoaded) viewModelScope.launch { loadDraft() }
        if (sharedToCheck.isNotEmpty()) viewModelScope.launch { checkSharedSize() }
        if (sharedOverCount) _notice.value = AppText.get(R.string.conv_shared_trimmed)
        // Selected messages that disappear (deleted, retried) leave the selection.
        viewModelScope.launch {
            onScreenMessages.collect { list ->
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
            visible.flatMapLatest { isVisible ->
                if (!isVisible) {
                    flowOf(emptySet<String>())
                } else {
                    messages.filterNotNull().map { list ->
                        list.filter { it.direction == Direction.Incoming && !it.read }.mapTo(HashSet<String>()) { ConversationEntries.keyOf(it) }
                    }
                }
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
            onScreenMessages.collect { list ->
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
        val writer = draftWriter ?: return
        if (!draftLoaded) return
        draftSave?.cancel()
        val text = draft
        if (text == savedDraft || (savedDraft == null && text.isBlank())) return
        savedDraft = text
        writer.save(threadId, _header.value.addresses, text)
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
        draftWriter?.clear(threadId, _header.value.addresses)
    }

    override fun onCleared() {
        undoNotices.close()
        persistDraft()
        // Whatever is queued is still written; nothing more will be.
        draftWriter?.close()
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
        // A business's name can be turned off or change, so its number is what is kept.
        val header = _header.value
        val title = if (header.brand != null) header.addresses.singleOrNull() ?: header.title else header.title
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
            val removed = picked.filter { repository.deleteMessage(it.id, it.isMms) }
            if (removed.isNotEmpty()) starred?.unstar(removed.map { ConversationEntries.keyOf(it) })
            if (removed.size < picked.size) _error.value = AppText.get(R.string.conv_delete_failed)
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
                    // False: nothing was removed. When messages are still listed that is a failure, and
                    // the screen stays; an empty thread was already gone and is left as if deleted.
                    if (!repository.deleteThread(threadId) && messages.value.orEmpty().isNotEmpty()) {
                        _error.value = AppText.get(R.string.conv_delete_thread_failed)
                        return@launch
                    }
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
            undoNotices.offer(
                UndoNotice(AppText.get(R.string.conv_unblocked_address, address)) {
                    launchWrite(AppText.get(R.string.conv_block)) {
                        if (!blocking.block(address)) _error.value = AppText.get(R.string.conv_block_failed_address, address)
                    }
                },
            )
        }
    }

    /** Report spam (onto the spam numbers list) or, when it is spam now, mark it not spam (allow list). */
    fun toggleSpam() {
        val address = _header.value.addresses.singleOrNull() ?: return
        val wasSpam = isSpam.value == true
        launchWrite(AppText.get(if (wasSpam) R.string.conv_not_spam else R.string.conv_report_spam)) {
            val mark = spam.judgeThread(repository, threadId, address, spam = !wasSpam)
            undoNotices.offer(
                UndoNotice(AppText.get(if (wasSpam) R.string.conv_marked_not_spam else R.string.conv_reported_spam, address)) {
                    launchWrite(AppText.get(R.string.inbox_undo)) { spam.undo(mark) }
                },
            )
        }
    }

    /** Whether alarms fire on the minute; otherwise scheduled texts may go out a little late. */
    fun canScheduleExact(): Boolean = scheduler.canScheduleExact()

    fun exactAlarmSettingsIntent() = scheduler.exactAlarmSettingsIntent()

    /** Schedules the current draft and attachments for [sendAtMillis] and clears the composer. */
    fun schedule(sendAtMillis: Long) {
        // The picker checked when it was opened; time has passed since. Before the composer is emptied.
        if (!ScheduleLogic.validate(sendAtMillis, System.currentTimeMillis())) {
            _error.value = AppText.get(R.string.conv_time_passed)
            return
        }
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
        if (!ScheduleLogic.validate(sendAtMillis, System.currentTimeMillis())) {
            _error.value = AppText.get(R.string.conv_time_passed)
            return
        }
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
            val message = scheduler.withdraw(id)
            if (message == null) {
                _error.value = AppText.get(R.string.conv_too_late)
                return@launchWrite
            }
            // Either way it has to end, whatever happens to the screen.
            val outlives = persistScope ?: viewModelScope
            undoNotices.offer(
                UndoNotice(
                    AppText.get(R.string.conv_scheduled_canceled),
                    expired = { outlives.launch { scheduler.discard(message) } },
                    undo = { outlives.launch { scheduler.putBack(message) } },
                ),
            )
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

    /** Texts [ad]'s line the "stop" it asks for, from the SIM the ad came to. */
    fun stopAds(ad: Message) {
        viewModelScope.launch {
            try {
                val sim = ad.subscriptionId.takeIf { sub -> telephony.sims.active().any { it.subscriptionId == sub } } ?: subscriptionId.value
                telephony.sender.send(ad.address, StopAds.REPLY, sim)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.e(TAG, "Could not ask to stop the ads", e)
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
                // The SIM it first went on may be gone (swapped, or turned off): use the default then.
                val sim = message.subscriptionId.takeIf { sub ->
                    sub < 0 || telephony.sims.active().any { it.subscriptionId == sub }
                } ?: -1
                if (message.isMms) {
                    // Send first: the new MMS reads its media from the failed copy's parts.
                    val media = message.attachments.map { OutgoingAttachment(it.uri.toUri(), it.contentType, it.name) }
                    val addresses = _header.value.addresses.ifEmpty { listOf(message.address) }
                    // Sending has no subject of its own: it goes in front of the text instead of getting lost.
                    telephony.mms.send(addresses, ForwardText.join(listOf(message), withSubject = true), media, sim)
                    repository.deleteMessage(message.id, isMms = true)
                } else {
                    // Send first too: if it fails, the failed copy is still there to retry.
                    telephony.sender.send(message.address, message.body, sim)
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

    /**
     * Stops a message that is still waiting for service or sending. One still waiting never goes;
     * one the radio already has can't be called back, which the notice says.
     */
    fun cancelSending(message: Message) {
        val wasWithRadio = message.status == MessageStatus.Sending
        viewModelScope.launch {
            try {
                if (!telephony.sending.cancel(message.id, message.isMms)) {
                    _notice.value = AppText.get(R.string.conv_cancel_sending_too_late)
                } else if (wasWithRadio) {
                    _notice.value = AppText.get(R.string.conv_cancel_sending_radio)
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.e(TAG, "Cancel sending failed", e)
                _error.value = AppText.get(R.string.conv_action_failed, AppText.get(R.string.conv_cancel_sending), e.message.orEmpty()).trim()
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
                if (repository.deleteMessage(message.id, message.isMms)) {
                    starred?.unstar(listOf(ConversationEntries.keyOf(message)))
                } else {
                    _error.value = AppText.get(R.string.conv_delete_failed)
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.e(TAG, "Delete failed", e)
                _error.value = AppText.get(R.string.conv_delete_failed)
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
            /** [wrote]: the user has sent something in the thread, perhaps beyond [messages]; null if unknown. */
            fun of(messages: List<Message>, header: ConversationHeader, filter: SpamFilter, wrote: Boolean? = false): HiddenSplit {
                if (!filter.hidesAnything) return HiddenSplit(messages, messages)
                // The ad filter never hides texts in a thread the user has written in, nor (Balanced) a service's.
                val history = if (filter.options.ads == AdsFilter.Off) {
                    null
                } else {
                    val sample = InboxClassifier.sampleOf(messages.sortedByDescending { it.dateMillis })
                    InboxClassifier.history(
                        filter,
                        // Unknown and nothing sent in view: as good as written (see InboxClassifier.history).
                        if (wrote == null && !sample.hasOutgoing) null else sample.copy(hasOutgoing = sample.hasOutgoing || wrote == true),
                        header.recipients.firstOrNull()?.address,
                    )
                }
                val visible = messages.filterNot { m ->
                    m.direction == Direction.Incoming && m.body.isNotBlank() && filter.hides(
                        MessageInput(
                            body = m.body,
                            sender = m.address,
                            senderIsContact = header.recipients.any { it.displayName != null && Addresses.same(it.address, m.address) },
                            timestampMillis = m.dateMillis,
                            history = history,
                        ),
                    )
                }
                return HiddenSplit(messages, if (visible.size == messages.size) messages else visible)
            }
        }
    }

    /** Takes out of the composer the shared files that together are too large to send. */
    private suspend fun checkSharedSize() {
        val shared = sharedToCheck
        sharedToCheck = emptyList()
        val kept = withContext(Dispatchers.IO) { SharedAttachmentCap.fit(shared, MAX_SHARED_BYTES, attachmentSize) }
        val dropped = shared.filter { it !in kept }
        if (dropped.isEmpty()) return
        // The user may have removed or added files meanwhile: only the ones checked here are touched.
        attachments = attachments.filter { it !in dropped }
        _notice.value = AppText.get(R.string.conv_shared_trimmed)
    }

    companion object {
        /** What the composer accepts per message; carriers cap the total size anyway. */
        const val MAX_ATTACHMENTS = 5

        /** The most shared files may weigh together before the rest are left out of the composer. */
        const val MAX_SHARED_BYTES = 50L * 1024 * 1024
        const val MAX_REPLIES = 3
        const val DRAFT_DEBOUNCE_MILLIS = 600L
        const val SUMMARY_DEBOUNCE_MILLIS = 500L
        private const val STOP_TIMEOUT_MILLIS = 5_000L
        private const val KEY_REPLY = "replyTo"
        private const val KEY_ATTACHMENTS = "attachments"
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
         * The newest message among [entries] (newest first): what a reply answers. Tapbacks have
         * folded into the message they react to by now, and a quote line is left out of the words.
         */
        fun latestBubbleMessage(entries: List<ConversationEntry>): List<Message> =
            entries.firstNotNullOfOrNull { it as? ConversationEntry.Bubble }
                ?.let { listOf(it.message.copy(body = it.text)) }
                .orEmpty()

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

        /**
         * The newest of the latest few incoming texts (of [messages], oldest first) whose sender can
         * be told to stop. Null in a group, for a saved contact, and once the user has answered it.
         */
        fun stoppableAd(messages: List<Message>, header: ConversationHeader): Message? {
            if (header.isGroup || header.recipients.any { it.displayName != null }) return null
            val rules = Intelligence.engine.categorizer.withoutSpamLists()
            for (m in messages.asReversed().take(STOP_LOOKBACK)) {
                if (m.direction == Direction.Incoming) {
                    if (!m.isMms && StopAds.canReply(m.address, m.body, rules)) return m
                } else if (StopAds.isReply(m.body) && m.status != MessageStatus.Failed) {
                    return null
                }
            }
            return null
        }

        private const val STOP_LOOKBACK = 20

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

/**
 * What [Intelligence.extract] found per message, by message key and body: the provider re-emits
 * the whole thread on every change, and most messages are the same as a moment ago. Only messages
 * of the latest build are kept ([retain]), so the cache can't outgrow the thread.
 */
internal class ExtractionCache(private val extract: (Message) -> List<Extraction>) {
    private val found = HashMap<String, Pair<String, List<Extraction>>>()

    fun get(message: Message): List<Extraction> {
        val key = ConversationEntries.keyOf(message)
        synchronized(found) {
            found[key]?.let { (body, extractions) -> if (body == message.body) return extractions }
        }
        val extractions = extract(message)
        synchronized(found) { found[key] = message.body to extractions }
        return extractions
    }

    /** Forgets every message that is not among [entries]. */
    fun retain(entries: List<ConversationEntry>) {
        val present = HashSet<String>(entries.size * 2)
        for (entry in entries) if (entry is ConversationEntry.Bubble) present.add(entry.key)
        synchronized(found) { found.keys.retainAll(present) }
    }

    val size: Int get() = synchronized(found) { found.size }
}

/**
 * Writes drafts one at a time, in the order they were asked for, so that a "clear" after a send
 * can't be overtaken by an earlier "save" of the same text. Runs in [scope], which for a screen
 * being left should outlive it: [close] lets the queue drain and then ends the worker.
 */
internal class DraftWriter(private val store: Drafts, scope: CoroutineScope) {
    private sealed interface Write {
        class Save(val threadId: Long, val addresses: List<String>, val text: String) : Write
        class Clear(val threadId: Long, val addresses: List<String>) : Write
    }

    private val queue = Channel<Write>(Channel.UNLIMITED)

    init {
        scope.launch {
            for (write in queue) {
                try {
                    when (write) {
                        is Write.Save -> store.save(write.threadId, write.addresses, write.text)
                        is Write.Clear -> store.clear(write.threadId, write.addresses)
                    }
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Log.w("Conversation", "Could not write draft", e)
                }
            }
        }
    }

    fun save(threadId: Long, addresses: List<String>, text: String) {
        queue.trySend(Write.Save(threadId, addresses, text))
    }

    fun clear(threadId: Long, addresses: List<String>) {
        queue.trySend(Write.Clear(threadId, addresses))
    }

    /** No more writes will be asked for; those queued are still written. */
    fun close() {
        queue.close()
    }
}

/** Keeps files shared into the composer within what the composer can send. */
internal object SharedAttachmentCap {
    /**
     * The files of [shared], in order, that fit together within [maxTotalBytes]; one that would
     * pass the limit is left out and later, smaller ones may still fit. A file of unknown size
     * (or one whose size can't be read) counts as nothing: sending checks it again.
     */
    fun fit(
        shared: List<OutgoingAttachment>,
        maxTotalBytes: Long,
        sizeOf: (OutgoingAttachment) -> Long?,
    ): List<OutgoingAttachment> {
        var total = 0L
        val kept = ArrayList<OutgoingAttachment>(shared.size)
        for (attachment in shared) {
            val size = try {
                sizeOf(attachment)?.coerceAtLeast(0L) ?: 0L
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                0L
            }
            if (total + size > maxTotalBytes) continue
            total += size
            kept += attachment
        }
        return kept
    }
}

/**
 * The reply target and picked files as the lists of strings a [SavedStateHandle] can hold, so
 * they survive the process being killed behind the screen.
 */
internal object SavedComposer {
    fun encode(reply: ReplyTarget?): ArrayList<String>? = reply?.let { arrayListOf(it.key, it.snippet, it.author) }

    fun decodeReply(saved: List<String>?): ReplyTarget? =
        if (saved == null || saved.size != 3) null else ReplyTarget(saved[0], saved[1], saved[2])

    /** Three strings per file: its URI, its type and its name (empty when it has none). */
    fun encode(attachments: List<OutgoingAttachment>): ArrayList<String> {
        val out = ArrayList<String>(attachments.size * 3)
        for (a in attachments) {
            out += a.uri.toString()
            out += a.contentType
            out += a.name.orEmpty()
        }
        return out
    }

    fun decodeAttachments(saved: List<String>): List<OutgoingAttachment> =
        saved.chunked(3).filter { it.size == 3 }.map { (uri, type, name) ->
            OutgoingAttachment(uri.toUri(), type, name.ifEmpty { null })
        }
}
