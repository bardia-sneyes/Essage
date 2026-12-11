package com.essage.app.inbox

import android.util.Log
import com.essage.app.R
import com.essage.app.util.AppText
import com.essage.core.data.ConversationItem
import com.essage.core.data.ConversationPrefs
import com.essage.core.data.Draft
import com.essage.core.data.Drafts
import com.essage.core.data.OrganizedConversations
import com.essage.core.data.OtpRuleSet
import com.essage.core.data.OtpSenderRules
import com.essage.core.data.SpamLists
import com.essage.core.intelligence.Intelligence
import com.essage.core.intelligence.SpamFilter
import com.essage.core.intelligence.withoutSpamLists
import com.essage.core.otp.OtpDetector
import com.essage.core.telephony.Conversation
import com.essage.core.telephony.MessagesRepository
import com.essage.core.telephony.Recipient
import com.essage.core.telephony.ThreadSample
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Every thread sorted into its section, with drafts attached: what the inbox and archive draw. */
data class InboxLists(
    /** Pinned threads, in pin order. */
    val pinned: List<InboxItem>,
    /** Neither pinned nor archived, newest first. */
    val inbox: List<InboxItem>,
    /** Archived threads, newest first. */
    val archived: List<InboxItem>,
    /** "Hide codes from the main inbox". */
    val hideCodes: Boolean = false,
    /**
     * True when every thread was read for real from the live store, none left to a saved or
     * latest-message-only guess. Never saved; irreversible actions (spam auto-delete) wait for it.
     */
    val settled: Boolean = false,
)

/**
 * The inbox for the whole process: built once, kept up to date while the app lives, and saved
 * so the next cold start draws the last known inbox at once. Screens only filter what it holds,
 * so opening the inbox, coming back to it or opening the archive never waits on the provider.
 *
 * A thread is put into its smart section by [InboxClassifier], which reads the thread's last few
 * texts. Results are cached per thread and latest message, so only threads with something new
 * are read again. When many threads need reading at once (the first start, new spam rules) the
 * list is shown right away, sorted by the latest message alone or by the saved result, and every
 * thread is then read properly in the background, newest first.
 *
 * @param canRead whether the message store may be read now (Essage is the SMS app); checked
 * again on [refresh].
 */
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class InboxSource(
    private val repository: MessagesRepository,
    prefs: ConversationPrefs,
    spam: SpamLists,
    /** What the user said about each sender's codes; null applies no rules. */
    otpRules: OtpSenderRules?,
    hideCodes: Flow<Boolean>,
    /** Unsent drafts, shown on their rows; null shows none. */
    drafts: Drafts?,
    scope: CoroutineScope,
    /** Where the last inbox is kept between runs; null keeps nothing. */
    private val snapshot: InboxSnapshot?,
    private val canRead: () -> Boolean,
    /** Changes when contacts become readable, so names are looked up again. */
    private val canReadContacts: () -> Boolean = { true },
    /** What a row shows in place of a latest message hidden by "Hide each message". */
    private val hiddenNote: () -> String = { AppText.get(R.string.inbox_hidden_snippet).ifEmpty { "Hidden by spam filters" } },
) {
    private val _lists = MutableStateFlow<InboxLists?>(null)

    /** Null only until the saved inbox (or, without one, the first live one) is ready. */
    val lists: StateFlow<InboxLists?> = _lists.asStateFlow()

    /** True once the live lists replaced the saved ones. */
    @Volatile var live: Boolean = false
        private set

    private data class Access(val messages: Boolean, val contacts: Boolean)

    private val access = MutableStateFlow(Access(canRead(), canReadContacts()))

    private val cache = ClassificationCache()

    /**
     * Everything a classification depends on besides the thread itself. The cache is keyed on
     * [version], which moves on only when the lists really changed.
     */
    private class Rules(val version: Long, val spam: SpamFilter, val codes: OtpRuleSet)

    private val rulesVersion = java.util.concurrent.atomic.AtomicLong()

    private val rules = combine(
        // Re-saving the same lists (or the options coming in at start-up) must not reclassify everything.
        spam.changes().distinctUntilChanged().map { it.filter }.catch { e ->
            Log.w(TAG, "Could not read the spam lists", e)
            emit(SpamFilter.EMPTY)
        },
        (otpRules?.changes() ?: flowOf(OtpRuleSet.EMPTY)).catch { e ->
            Log.w(TAG, "Could not read the code rules", e)
            emit(OtpRuleSet.EMPTY)
        },
    ) { filter, codes -> Rules(rulesVersion.incrementAndGet(), filter, codes) }

    private val classified: Flow<Organized> = access
        .flatMapLatest { if (it.messages) combine(prefs.organize(repository.conversations()), rules, ::Pair) else emptyFlow() }
        .transformLatest { (organized, rules) -> classify(organized, rules) }
        .flowOn(Dispatchers.Default)
        // A failed pipeline starts over after a pause instead of ending: the lists keep the last
        // good inbox meanwhile, and an empty fallback is never shown or saved over it.
        .retryWhen { e, attempt ->
            if (e is CancellationException) return@retryWhen false
            Log.e(TAG, "Could not load conversations", e)
            delay(retryDelayMillis(attempt))
            true
        }

    /** Contact names of draft recipients, for rows of drafts to numbers never texted. */
    private val draftLabels = java.util.concurrent.ConcurrentHashMap<String, Recipient>()

    private val draftList: Flow<List<Draft>> = (drafts?.changes() ?: flowOf(emptyList()))
        .map { list ->
            list.flatMap { it.addresses }.distinct().forEach { address ->
                if (!draftLabels.containsKey(address)) {
                    draftLabels[address] = try {
                        repository.recipient(address)
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        Recipient(address, null, null)
                    }
                }
            }
            list
        }
        .catch { e ->
            Log.w(TAG, "Could not read drafts", e)
            emit(emptyList())
        }

    init {
        scope.launch(Dispatchers.IO) {
            val saved = try {
                snapshot?.read()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "Could not read the saved inbox", e)
                null
            }
            if (saved != null) {
                // Live data that beat the file stays; otherwise the saved inbox shows until it comes.
                _lists.compareAndSet(null, saved)
                // A saved thread with the same latest message keeps its section until read again.
                withContext(Dispatchers.Default) {
                    (saved.pinned + saved.inbox + saved.archived).forEach { item ->
                        // A row showing an earlier message in place of a hidden one is keyed by the real latest one.
                        val latest = item.latestMillis
                        val preview = latest?.let { Preview(item.conversation.snippet, item.conversation.dateMillis) }
                        val conversation = if (latest == null) item.conversation else item.conversation.copy(dateMillis = latest)
                        cache.seed(conversation, Classification(item.code, item.category, item.hidden, preview))
                    }
                }
            }
        }
        scope.launch {
            combine(classified, draftList, hideCodes.distinctUntilChanged()) { lists, list, hide ->
                val listed = lists.pinned + lists.inbox + lists.archived
                val orphans = InboxDrafts.orphans(list, listed) { draftLabels[it] ?: Recipient(it, null, null) }
                InboxLists(
                    pinned = InboxDrafts.attach(lists.pinned, list, resort = false),
                    inbox = InboxDrafts.attach(lists.inbox + orphans, list, resort = true),
                    archived = InboxDrafts.attach(lists.archived, list, resort = false),
                    hideCodes = hide,
                    settled = lists.settled,
                )
            }
                .flowOn(Dispatchers.Default)
                .collect {
                    live = true
                    _lists.value = it
                }
        }
        if (snapshot != null) {
            scope.launch(Dispatchers.IO) {
                // Saved a moment after the lists settle; a burst of changes writes once.
                _lists.filterNotNull().debounce(SAVE_DELAY_MILLIS).collect { lists ->
                    if (!live) return@collect
                    try {
                        snapshot.write(lists)
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        Log.w(TAG, "Could not save the inbox", e)
                    }
                }
            }
        }
    }

    /** Re-checks access, e.g. back from the permission dialog: a change reloads everything. */
    fun refresh() {
        access.value = Access(canRead(), canReadContacts())
    }

    private class Organized(
        val pinned: List<InboxItem>,
        val inbox: List<InboxItem>,
        val archived: List<InboxItem>,
        val settled: Boolean = false,
    )

    private suspend fun FlowCollector<Organized>.classify(organized: OrganizedConversations, rules: Rules) {
        val all = organized.pinned + organized.inbox + organized.archived
        cache.retain(all.mapTo(HashSet()) { it.threadId })
        val stale = all.filter { cache.peek(it.conversation, rules.version) == null }.map { it.conversation }
        // New lists or rules for threads already read: judged again from the saved reading, no provider query.
        val (known, unread) = stale.partition { cache.sample(it) != null }
        known.forEach { conversation ->
            val sample = cache.sample(conversation)
            cache.put(conversation, rules.version, judge(conversation, rules, sample), sample)
        }
        val gradual = unread.size > READ_AT_ONCE
        if (gradual) {
            // Too many to read before showing anything: show now, sorted as well as already known.
            emit(organized.map { cache.peek(it, rules.version) ?: cache.provisional(it) ?: quick(it, rules) })
        }
        // False once any thread went unread: its result is a guess, so the lists are not "settled".
        var allRead = true
        // Where the user wrote is found once for the whole pass, not once per chunk of threads.
        val sent = if (unread.isEmpty()) null else try {
            repository.sentThreadIds()
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "Could not find sent threads", e)
            null
        }
        unread.chunked(READ_CHUNK).forEachIndexed { i, chunk ->
            val samples = try {
                repository.threadSamples(chunk.map { it.threadId }, InboxClassifier.RECENT, sent)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "Could not read threads", e)
                emptyMap()
            }
            chunk.forEach {
                val sample = samples[it.threadId]
                // Without a sample the result is a guess: keep it provisional so the next pass reads again.
                if (sample == null) {
                    allRead = false
                    quick(it, rules)
                } else {
                    cache.put(it, rules.version, judge(it, rules, sample), sample)
                }
            }
            if (gradual && (i + 1) % EMIT_EVERY_CHUNKS == 0) {
                emit(organized.map { cache.peek(it, rules.version) ?: cache.provisional(it) ?: quick(it, rules) })
            }
        }
        emit(organized.map(settled = allRead) { cache.peek(it, rules.version) ?: full(it, rules, null) })
    }

    /**
     * [full], and for a thread whose latest message is hidden, the newest message that is not, so
     * the row shows and sorts by that one instead (a few hidden spam texts don't lift the thread).
     */
    private suspend fun judge(conversation: Conversation, rules: Rules, sample: ThreadSample?): Classification {
        val found = full(conversation, rules, sample)
        if (!found.hidden) return found
        val recent = try {
            repository.recentMessages(conversation.threadId, PREVIEW_LOOKBACK)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "Could not read the thread for its preview", e)
            return found
        }
        return found.copy(preview = InboxClassifier.preview(conversation, recent, rules.spam, sample))
    }

    /** By the latest message alone; remembered until the full reading replaces it. */
    private fun quick(conversation: Conversation, rules: Rules): Classification =
        full(conversation, rules, null).also { cache.seed(conversation, it) }

    private fun full(conversation: Conversation, rules: Rules, sample: ThreadSample?): Classification =
        InboxClassifier.classify(
            conversation = conversation,
            recent = sample,
            detect = { body, sender -> OtpDetector.detect(body, sender, rules.codes.ruleFor(sender)) },
            threshold = OtpDetector.POPUP_THRESHOLD,
            categorize = { input -> rules.spam.categorize(input, Intelligence.engine.categorizer.withoutSpamLists()).category },
            spam = rules.spam,
        )

    private fun OrganizedConversations.map(settled: Boolean = false, classification: (Conversation) -> Classification): Organized {
        val note = hiddenNote()
        return Organized(
            // Pinned threads keep the user's order; the others are newest first by what their rows show.
            pinned = inboxRows(pinned, note, resort = false, classification),
            inbox = inboxRows(inbox, note, resort = true, classification),
            archived = inboxRows(archived, note, resort = true, classification),
            settled = settled,
        )
    }

    private companion object {
        const val TAG = "InboxSource"

        /** Up to this many threads to read, the list waits for them (a new message or two). */
        const val READ_AT_ONCE = 24

        /** Threads read per round of provider queries. */
        const val READ_CHUNK = 60

        /** While reading many threads, the list refreshes after this many rounds. */
        const val EMIT_EVERY_CHUNKS = 5

        /** How far back a thread with a hidden latest message is searched for one that shows. */
        const val PREVIEW_LOOKBACK = 30

        /** The saved copy is only for the next cold start, so it waits for the lists to stay still this long. */
        const val SAVE_DELAY_MILLIS = 5_000L
    }
}

private const val RETRY_FIRST_MILLIS = 1_000L
private const val RETRY_MAX_MILLIS = 30_000L

/** Pause before the pipeline's [attempt]th restart (0-based): 1 s, doubling, up to 30 s. */
internal fun retryDelayMillis(attempt: Long): Long =
    minOf(RETRY_MAX_MILLIS, RETRY_FIRST_MILLIS shl attempt.coerceIn(0L, 5L).toInt())

/**
 * The rows for [entries] as [classification] judged them. A row whose latest message is hidden
 * shows the newest message that is not ([Classification.preview]) with its time, or [note] when
 * there is none; the hidden text itself shows only under Spam ([InboxItem.hiddenText]). With [resort], rows that
 * now show an earlier time move down to where that time puts them.
 */
internal fun inboxRows(
    entries: List<ConversationItem>,
    note: String,
    resort: Boolean,
    classification: (Conversation) -> Classification,
): List<InboxItem> {
    var moved = false
    val rows = entries.map { entry ->
        val found = classification(entry.conversation)
        val preview = found.preview?.takeIf { found.hidden }
        if (preview != null) moved = true
        InboxItem(
            conversation = when {
                preview != null -> entry.conversation.copy(snippet = preview.text, dateMillis = preview.dateMillis)
                found.hidden -> entry.conversation.copy(snippet = note)
                else -> entry.conversation
            },
            code = found.code,
            category = found.category,
            isPinned = entry.isPinned,
            isMuted = entry.isMuted,
            hidden = found.hidden,
            latestMillis = if (preview != null) entry.conversation.dateMillis else null,
            hiddenText = if (found.hidden) entry.conversation.snippet else null,
        )
    }
    // Stable: threads with the same time keep the order they came in.
    return if (resort && moved) rows.sortedByDescending { it.sortMillis } else rows
}
