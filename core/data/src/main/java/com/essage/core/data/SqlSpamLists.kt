package com.essage.core.data

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import com.essage.core.data.DataDatabase.SpamAllowed
import com.essage.core.data.DataDatabase.SpamFeedback
import com.essage.core.data.DataDatabase.SpamSenders
import com.essage.core.data.DataDatabase.SpamWords
import com.essage.core.intelligence.AdsFilter
import com.essage.core.intelligence.AdsJudge
import com.essage.core.intelligence.Feedback
import com.essage.core.intelligence.MessagePurpose
import com.essage.core.intelligence.PersonalLayer
import com.essage.core.intelligence.PurposeFeatures
import com.essage.core.intelligence.PurposeModel
import com.essage.core.intelligence.SenderPattern
import com.essage.core.intelligence.SpamFilter
import com.essage.core.intelligence.SpamOptions
import com.essage.core.otp.OtpDetector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext

/**
 * [SpamLists] over the module database. The lists are small, so the rows are kept in memory too:
 * a write changes the database and the in-memory rows together, and the published state is built
 * from those rows instead of reading the tables again.
 */
internal class SqlSpamLists(
    private val db: DataDatabase,
    /** The ad model the user's feedback is learned against. */
    private val model: () -> PurposeModel? = { PurposeModel.bundled },
    private val clock: () -> Long = System::currentTimeMillis,
) : SpamLists {

    private val state = MutableStateFlow<SpamListsState?>(null)

    /** Guards [rows], [sequence] and the database writes. */
    private val dataLock = Any()

    /** Guards [options], [published] and the writes of [state]; never held while touching the database. */
    private val publishLock = Any()

    /** Null until first loaded. Replaced, never mutated, so a snapshot taken under [dataLock] stays valid. */
    private var rows: Rows? = null
    private var sequence = 0L
    private var published = -1L
    private var options = SpamOptions()

    override fun changes(): Flow<SpamListsState> = flow {
        current()
        emitAll(state.filterNotNull())
    }.flowOn(Dispatchers.IO)

    override fun current(): SpamListsState {
        state.value?.let { return it }
        val (snapshot, seq) = synchronized(dataLock) { loaded().toState() to sequence }
        publish(snapshot, seq)
        return state.value ?: snapshot
    }

    override suspend fun addWord(phrase: String): Boolean = write {
        val tidy = SpamFilter.tidyPhrase(phrase)
        val key = SpamFilter.normalizeWord(tidy)
        if (key.isEmpty()) return@write false
        insertWord(tidy, key)
        true
    }

    override suspend fun removeWord(phrase: String) {
        write { deleteWord(SpamFilter.normalizeWord(phrase)) }
    }

    override fun setOptions(options: SpamOptions) {
        synchronized(publishLock) {
            if (options == this.options) return
            this.options = options
            state.value?.let { state.value = it.copy(options = options) }
        }
    }

    override suspend fun addSender(pattern: SenderPattern): Boolean = write {
        if (pattern.key.isEmpty()) return@write false
        if (!pattern.isPrefix) deleteMatchingAllowed(pattern.value)
        insertSender(pattern)
        true
    }

    override suspend fun removeSender(pattern: SenderPattern) {
        write { deleteSender(pattern.key) }
    }

    override suspend fun addAllowed(pattern: SenderPattern): Boolean = write {
        if (pattern.key.isEmpty()) return@write false
        if (!pattern.isPrefix) deleteMatchingSenders(pattern.value)
        insertAllowed(pattern)
        true
    }

    override suspend fun removeAllowed(pattern: SenderPattern) {
        write { deleteAllowed(pattern.key) }
    }

    override suspend fun learn(texts: List<FeedbackText>, hide: Boolean) {
        val kept = learnable(texts, hide)
        if (kept.isEmpty()) return
        write {
            kept.forEach { insertFeedback(it, hide) }
            trimFeedback()
        }
    }

    override suspend fun judge(address: String, spam: Boolean, texts: List<FeedbackText>): SpamMark {
        val pattern = SenderPattern.parse(address)?.copy(isPrefix = false)?.takeIf { it.key.isNotEmpty() }
        val kept = learnable(texts, hide = spam)
        return write {
            val before = rows()
            if (pattern != null && spam) {
                deleteMatchingAllowed(pattern.value)
                insertSender(pattern)
            } else if (pattern != null) {
                deleteMatchingSenders(pattern.value)
                insertAllowed(pattern)
            }
            kept.forEach { insertFeedback(it, spam) }
            trimFeedback()
            Mark(before, rows())
        }
    }

    override suspend fun undo(mark: SpamMark) {
        if (mark !is Mark) return
        write {
            mark.addedSenders.forEach { deleteSender(it) }
            mark.addedAllowed.forEach { deleteAllowed(it) }
            mark.removedSenders.forEach { insertSender(it.value, it.createdAt) }
            mark.removedAllowed.forEach { insertAllowed(it.value, it.createdAt) }
            restoreFeedback(drop = mark.addedFeedback, add = mark.removedFeedback)
        }
    }

    override suspend fun forgetLearned() {
        write { clearFeedback() }
    }

    private fun learnable(texts: List<FeedbackText>, hide: Boolean): List<FeedbackText> {
        if (texts.isEmpty()) return emptyList()
        val m = model()
        return texts.filter { it.body.isNotBlank() && learnable(it, hide, m) }.distinctBy { it.body }
    }

    /** Whether the filter may learn from [text]; see [SpamLists.learn]. */
    private fun learnable(text: FeedbackText, hide: Boolean, m: PurposeModel?): Boolean {
        val otp = OtpDetector.detect(text.body, text.sender)
        if (otp != null && otp.confidence >= OtpDetector.POPUP_THRESHOLD) return false
        if (AdsJudge.looksPersonalAccount(text.body)) return false
        if (!hide) return true
        val guess = m?.guess(text.body, text.sender) ?: return true
        return !(guess.purpose in SERVICE && guess.probabilities[guess.purpose.ordinal] >= SERVICE_SURE)
    }

    // region Backup support

    internal fun backup(): BackupSpam {
        val s = current()
        return BackupSpam(
            words = s.words.map { it.phrase },
            senders = s.senders.map { SpamSenderRecord(it.value, it.isPrefix) },
            allowed = s.allowed.map { SpamSenderRecord(it.value, it.isPrefix) },
            learned = synchronized(dataLock) { loaded().feedback }.sortedBy { it.id }.map { LearnedRecord(it.body, it.sender, it.hide) },
        )
    }

    /**
     * Merges a backup into the lists: its words, senders and allowed senders are added. Returns
     * how many entries were added. (Older backups also name curated defaults the user had
     * removed; there are no defaults any more, so those are ignored.)
     */
    internal suspend fun restore(backup: BackupSpam): Int = write {
        var changed = 0
        for (phrase in backup.words) {
            val tidy = SpamFilter.tidyPhrase(phrase)
            val key = SpamFilter.normalizeWord(tidy)
            if (key.isNotEmpty() && insertWord(tidy, key)) changed++
        }
        for (r in backup.senders) {
            val p = SenderPattern(r.pattern, r.isPrefix)
            if (p.key.isNotEmpty() && insertSender(p)) changed++
        }
        for (r in backup.allowed) {
            val p = SenderPattern(r.pattern, r.isPrefix)
            if (p.key.isNotEmpty() && insertAllowed(p)) changed++
        }
        // What the ad filter learned, unless this phone already has the same judgement of the text.
        val known = feedbackKeys()
        for (r in backup.learned) {
            if (r.body.isBlank() || !known.add(r.body to r.hide)) continue
            insertFeedback(FeedbackText(r.body, r.sender), r.hide)
            changed++
        }
        trimFeedback()
        changed
    }

    // endregion

    /**
     * Runs [block] in a transaction on the IO dispatcher. The block changes the database and the
     * in-memory rows together; the new state is published after the data lock is released.
     */
    private suspend fun <T> write(block: Edit.() -> T): T = withContext(Dispatchers.IO) {
        val outcome = synchronized(dataLock) {
            val database = db.writableDatabase
            val edit = Edit(loaded(), database)
            var result: T? = null
            database.transaction { result = edit.block() }
            // Only reached when the transaction committed; a throw above leaves `rows` untouched.
            val after = edit.rows()
            rows = after
            Triple(result, after.toState(), ++sequence)
        }
        publish(outcome.second, outcome.third)
        @Suppress("UNCHECKED_CAST")
        outcome.first as T
    }

    /** Publishes [snapshot] unless a newer write already did (writers publish outside [dataLock]). */
    private fun publish(snapshot: SpamListsState, seq: Long) {
        synchronized(publishLock) {
            if (seq <= published) return
            published = seq
            state.value = snapshot.copy(options = options)
        }
    }

    /** The rows, read from the database on first use. Call with [dataLock] held. */
    private fun loaded(): Rows = rows ?: read().also { rows = it }

    /** One write: SQL and the matching change of the in-memory rows. */
    private inner class Edit(start: Rows, private val database: SQLiteDatabase) {
        private val words = LinkedHashMap(start.words)
        private val senders = LinkedHashMap(start.senders)
        private val allowed = LinkedHashMap(start.allowed)
        private var feedback = start.feedback
        private val learnedBefore = start

        // Copies: a snapshot taken midway ([judge]) must not change with the rest of the edit.
        // What was learned is only retrained when the feedback changed.
        fun rows() = Rows(LinkedHashMap(words), LinkedHashMap(senders), LinkedHashMap(allowed), feedback, model, if (feedback === learnedBefore.feedback) learnedBefore.personal else null)

        fun insertFeedback(text: FeedbackText, hide: Boolean) {
            val at = clock()
            val values = ContentValues().apply {
                put(SpamFeedback.BODY, text.body)
                put(SpamFeedback.SENDER, text.sender)
                put(SpamFeedback.HIDE, if (hide) 1 else 0)
                put(SpamFeedback.CREATED_AT, at)
            }
            val id = database.insert(SpamFeedback.TABLE, null, values)
            if (id != -1L) feedback = feedback + FeedbackRow(id, text.body, text.sender, hide, at)
        }

        /** Takes the rows [drop] out and puts the rows [add] back under their own ids, in their old order. */
        fun restoreFeedback(drop: Set<Long>, add: List<FeedbackRow>) {
            if (drop.isEmpty() && add.isEmpty()) return
            drop.forEach { database.delete(SpamFeedback.TABLE, "${SpamFeedback.ID} = ?", arrayOf(it.toString())) }
            // Everything learned was forgotten since: what it had pushed out stays forgotten too.
            val wanted = if (feedback.isEmpty()) emptyList() else add
            wanted.forEach { row ->
                val values = ContentValues().apply {
                    put(SpamFeedback.ID, row.id)
                    put(SpamFeedback.BODY, row.body)
                    put(SpamFeedback.SENDER, row.sender)
                    put(SpamFeedback.HIDE, if (row.hide) 1 else 0)
                    put(SpamFeedback.CREATED_AT, row.createdAt)
                }
                database.insertWithOnConflict(SpamFeedback.TABLE, null, values, SQLiteDatabase.CONFLICT_IGNORE)
            }
            feedback = (feedback.filter { it.id !in drop } + wanted).distinctBy { it.id }.sortedBy { it.id }
        }

        /** Keeps the newest [SpamLists.MAX_FEEDBACK] texts. */
        fun feedbackKeys(): HashSet<Pair<String, Boolean>> = feedback.mapTo(HashSet()) { it.body to it.hide }

        fun trimFeedback() {
            if (feedback.size <= SpamLists.MAX_FEEDBACK) return
            val drop = feedback.sortedBy { it.id }.take(feedback.size - SpamLists.MAX_FEEDBACK)
            val cutoff = drop.last().id
            database.delete(SpamFeedback.TABLE, "${SpamFeedback.ID} <= ?", arrayOf(cutoff.toString()))
            feedback = feedback.filter { it.id > cutoff }
        }

        fun clearFeedback() {
            database.delete(SpamFeedback.TABLE, null, null)
            feedback = emptyList()
        }

        fun insertWord(phrase: String, key: String): Boolean {
            val at = clock()
            val values = ContentValues().apply {
                put(SpamWords.KEY, key)
                put(SpamWords.PHRASE, phrase)
                put(SpamWords.IS_DEFAULT, 0)
                put(SpamWords.CREATED_AT, at)
            }
            val inserted = database.insertWithOnConflict(SpamWords.TABLE, null, values, SQLiteDatabase.CONFLICT_IGNORE) != -1L
            if (inserted) words[key] = Stamped(phrase, at)
            return inserted
        }

        fun deleteWord(key: String) {
            database.delete(SpamWords.TABLE, "${SpamWords.KEY} = ?", arrayOf(key))
            words.remove(key)
        }

        fun insertSender(pattern: SenderPattern, at: Long = clock()): Boolean {
            val values = ContentValues().apply {
                put(SpamSenders.KEY, pattern.key)
                put(SpamSenders.PATTERN, pattern.value)
                put(SpamSenders.IS_PREFIX, if (pattern.isPrefix) 1 else 0)
                put(SpamSenders.CREATED_AT, at)
            }
            val inserted = database.insertWithOnConflict(SpamSenders.TABLE, null, values, SQLiteDatabase.CONFLICT_IGNORE) != -1L
            if (inserted) senders[pattern.key] = Stamped(pattern, at)
            return inserted
        }

        fun deleteSender(key: String) {
            database.delete(SpamSenders.TABLE, "${SpamSenders.KEY} = ?", arrayOf(key))
            senders.remove(key)
        }

        fun insertAllowed(pattern: SenderPattern, at: Long = clock()): Boolean {
            val values = ContentValues().apply {
                put(SpamAllowed.KEY, pattern.key)
                put(SpamAllowed.ADDRESS, storedAllowed(pattern))
                put(SpamAllowed.CREATED_AT, at)
            }
            val inserted = database.insertWithOnConflict(SpamAllowed.TABLE, null, values, SQLiteDatabase.CONFLICT_IGNORE) != -1L
            if (inserted) allowed[pattern.key] = Stamped(pattern, at)
            return inserted
        }

        fun deleteAllowed(key: String) {
            database.delete(SpamAllowed.TABLE, "${SpamAllowed.KEY} = ?", arrayOf(key))
            allowed.remove(key)
        }

        /** Takes the exact (non-prefix) allow entries that match [address] off the allow list. */
        fun deleteMatchingAllowed(address: String) {
            allowed.values.map { it.value }.filter { !it.isPrefix && it.matches(address) }.forEach { deleteAllowed(it.key) }
        }

        /** Takes the exact (non-prefix) spam entries that match [address] off the spam list. */
        fun deleteMatchingSenders(address: String) {
            senders.values.map { it.value }.filter { !it.isPrefix && it.matches(address) }.forEach { deleteSender(it.key) }
        }
    }

    private class Stamped<T>(val value: T, val createdAt: Long)

    private class FeedbackRow(val id: Long, val body: String, val sender: String?, val hide: Boolean, val createdAt: Long)

    /** The difference one [judge] made between [before] and [after]. */
    private class Mark(before: Rows, after: Rows) : SpamMark {
        val addedSenders: Set<String> = after.senders.keys - before.senders.keys
        val removedSenders: List<Stamped<SenderPattern>> = (before.senders - after.senders.keys).values.toList()
        val addedAllowed: Set<String> = after.allowed.keys - before.allowed.keys
        val removedAllowed: List<Stamped<SenderPattern>> = (before.allowed - after.allowed.keys).values.toList()
        private val idsBefore = before.feedback.mapTo(HashSet()) { it.id }
        private val idsAfter = after.feedback.mapTo(HashSet()) { it.id }
        val addedFeedback: Set<Long> = idsAfter - idsBefore
        val removedFeedback: List<FeedbackRow> = before.feedback.filter { it.id !in idsAfter }
    }

    /** The tables as they are stored, keyed by their key column. */
    private class Rows(
        val words: Map<String, Stamped<String>>,
        val senders: Map<String, Stamped<SenderPattern>>,
        val allowed: Map<String, Stamped<SenderPattern>>,
        val feedback: List<FeedbackRow>,
        private val model: () -> PurposeModel?,
        /** [personal] when it is already known (the feedback did not change). */
        private val known: PersonalLayer? = null,
    ) {
        /** What the feedback teaches; trained once per set of feedback, off the main thread (writes run on IO). */
        val personal: PersonalLayer by lazy {
            known ?: run {
                val m = model()
                PersonalLayer.train(feedback.map { Feedback(PurposeFeatures.of(it.body, it.sender), it.hide) }) {
                    // Learned against "hide all ads", the setting's own threshold aside.
                    AdsJudge.margin(it, AdsFilter.All, m)
                }
            }
        }

        /** Newest first, ties by name: the order the tables used to be read in. */
        fun toState() = SpamListsState(
            words = words.values.sortedWith(compareByDescending<Stamped<String>> { it.createdAt }.thenBy { it.value })
                .map { SpamWord(it.value) },
            senders = sortedPatterns(senders.values) { it.value },
            allowed = sortedPatterns(allowed.values) { storedAllowed(it) },
            personal = personal,
        )

        private fun sortedPatterns(
            list: Collection<Stamped<SenderPattern>>,
            name: (SenderPattern) -> String,
        ): List<SenderPattern> =
            list.sortedWith(compareByDescending<Stamped<SenderPattern>> { it.createdAt }.thenBy { name(it.value) })
                .map { it.value }
    }

    private fun read(): Rows {
        val database = db.readableDatabase
        val words = LinkedHashMap<String, Stamped<String>>()
        database.query(
            SpamWords.TABLE, arrayOf(SpamWords.KEY, SpamWords.PHRASE, SpamWords.CREATED_AT), null, null, null, null, null,
        ).use { c ->
            while (c.moveToNext()) words[c.getString(0)] = Stamped(c.getString(1), c.getLong(2))
        }
        val senders = LinkedHashMap<String, Stamped<SenderPattern>>()
        database.query(
            SpamSenders.TABLE, arrayOf(SpamSenders.KEY, SpamSenders.PATTERN, SpamSenders.IS_PREFIX, SpamSenders.CREATED_AT),
            null, null, null, null, null,
        ).use { c ->
            while (c.moveToNext()) senders[c.getString(0)] = Stamped(SenderPattern(c.getString(1), c.getInt(2) != 0), c.getLong(3))
        }
        val allowed = LinkedHashMap<String, Stamped<SenderPattern>>()
        database.query(
            SpamAllowed.TABLE, arrayOf(SpamAllowed.KEY, SpamAllowed.ADDRESS, SpamAllowed.CREATED_AT), null, null, null, null, null,
        ).use { c ->
            while (c.moveToNext()) {
                val raw = c.getString(1)
                val pattern = if (raw.endsWith("*")) SenderPattern(raw.dropLast(1), true) else SenderPattern(raw)
                allowed[c.getString(0)] = Stamped(pattern, c.getLong(2))
            }
        }
        val feedback = ArrayList<FeedbackRow>()
        database.query(
            SpamFeedback.TABLE, arrayOf(SpamFeedback.ID, SpamFeedback.BODY, SpamFeedback.SENDER, SpamFeedback.HIDE, SpamFeedback.CREATED_AT),
            null, null, null, null, SpamFeedback.ID,
        ).use { c ->
            while (c.moveToNext()) feedback += FeedbackRow(c.getLong(0), c.getString(1), c.getString(2), c.getInt(3) != 0, c.getLong(4))
        }
        return Rows(words, senders, allowed, feedback, model)
    }

    private companion object {
        /** Purposes of a service's texts, not learned from when its thread is reported as spam. */
        val SERVICE = setOf(MessagePurpose.Otp, MessagePurpose.Transaction, MessagePurpose.Account, MessagePurpose.Delivery)
        const val SERVICE_SURE = 0.5f
    }

}

/** The allow list's stored text for [pattern]: prefixes keep their trailing star. */
private fun storedAllowed(pattern: SenderPattern) = if (pattern.isPrefix) "${pattern.value}*" else pattern.value
