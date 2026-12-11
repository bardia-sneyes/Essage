package com.essage.app.inbox

import android.app.Application
import com.essage.core.data.Blocking
import com.essage.core.data.ConversationFlags
import com.essage.core.data.ConversationItem
import com.essage.core.data.ConversationPrefs
import com.essage.core.data.OrganizedConversations
import com.essage.core.data.SpamLists
import com.essage.core.data.SpamListsState
import com.essage.core.data.SpamMark
import com.essage.core.telephony.Conversation
import com.essage.core.telephony.MessagesRepository
import com.essage.core.telephony.Recipient
import com.essage.core.telephony.ThreadSample
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy
import java.util.concurrent.CopyOnWriteArrayList

/** What the thread menu and the bulk menu do to many threads at once, and how Undo takes it back. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class InboxViewModelTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** The message store and the flags, as the app would keep them. */
    private val threads = MutableStateFlow(
        listOf(thread(1, "+15550101"), thread(2, "+15550102"), thread(3, "+15550103", "+15550104"), thread(4, "+15550105", unread = 2)),
    )
    private val archived = MutableStateFlow<Set<Long>>(emptySet())
    private val pinned = MutableStateFlow<Set<Long>>(setOf(1L))

    /** Every change asked of the stores, in order. */
    private val log = CopyOnWriteArrayList<String>()
    private val blockedSenders = CopyOnWriteArrayList<String>()
    private var undeletable = emptySet<Long>()
    private var unblockable = emptySet<String>()

    private data class Mark(val sender: String) : SpamMark

    private val repository = fake<MessagesRepository> { name, args ->
        when (name) {
            "conversations" -> threads
            "threadSample" -> ThreadSample.EMPTY
            "threadSamples" -> (args[0] as Collection<*>).associateWith { ThreadSample.EMPTY }
            "deleteThread" -> {
                val id = args[0] as Long
                log += "delete $id"
                if (id in undeletable) false else true.also { threads.value = threads.value.filterNot { it.threadId == id } }
            }
            "markThreadRead", "markThreadUnread" -> Unit.also { log += "$name ${args[0]}" }
            "sentThreadIds" -> null
            else -> error("unexpected repository.$name")
        }
    }

    private val prefs = fake<ConversationPrefs> { name, args ->
        when (name) {
            "organize" -> {
                @Suppress("UNCHECKED_CAST")
                combine(args[0] as Flow<List<Conversation>>, archived, pinned, ::organized)
            }
            "archive" -> Unit.also {
                log += "archive ${args[0]}"
                pinned.value -= args[0] as Long
                archived.value += args[0] as Long
            }
            "unarchive" -> Unit.also {
                log += "unarchive ${args[0]}"
                archived.value -= args[0] as Long
            }
            "pin" -> Unit.also { pinned.value += args[0] as Long }
            "unpin" -> Unit.also { pinned.value -= args[0] as Long }
            "forget" -> Unit
            else -> error("unexpected prefs.$name")
        }
    }

    private val spam = fake<SpamLists> { name, args ->
        when (name) {
            "changes" -> flowOf(SpamListsState())
            "judge" -> Mark(args[0] as String).also { log += "judge ${args[0]} ${args[1]}" }
            "undo" -> Unit.also { log += "undo ${(args[0] as Mark).sender}" }
            else -> error("unexpected spam.$name")
        }
    }

    private val blocking = fake<Blocking> { name, args ->
        val address = args[0] as String
        when (name) {
            "isBlocked" -> address in blockedSenders
            "block" -> (address !in unblockable).also { if (it) blockedSenders += address }
            "unblock" -> Unit.also { blockedSenders -= address }
            else -> error("unexpected blocking.$name")
        }
    }

    private lateinit var viewModel: InboxViewModel

    @Before
    fun open() {
        val source = InboxSource(
            repository, prefs, spam,
            otpRules = null, hideCodes = flowOf(false), drafts = null, scope = scope, snapshot = null, canRead = { true },
        )
        viewModel = InboxViewModel(source, repository, prefs, spam, scope, blocking = blocking)
        scope.launch { viewModel.state.collect {} }
        until { !it.loading && shown(it) == setOf(1L, 2L, 3L, 4L) }
    }

    @After
    fun close() = scope.cancel()

    @Test
    fun `deleted threads hide at once and stay until the undo runs out`() {
        val going = items(1, 2)
        viewModel.requestDelete(going)
        until { shown(it) == setOf(3L, 4L) }
        assertTrue(log.isEmpty())
        viewModel.commitDelete(listOf(1, 2))
        settle { log.size == 2 }
        assertEquals(listOf("delete 1", "delete 2"), log)
        until { shown(it) == setOf(3L, 4L) }
    }

    @Test
    fun `an undone delete brings every thread back and deletes none`() {
        viewModel.requestDelete(items(1, 2, 4))
        until { shown(it) == setOf(3L) }
        viewModel.undoDelete(listOf(1, 2, 4))
        viewModel.commitDelete(listOf(1, 2, 4))
        until { shown(it) == setOf(1L, 2L, 3L, 4L) }
        assertTrue(log.isEmpty())
    }

    @Test
    fun `a thread that could not be deleted comes back, the others go`() {
        undeletable = setOf(2L)
        viewModel.requestDelete(items(1, 2))
        viewModel.commitDelete(listOf(1, 2))
        assertEquals(2L, runBlocking { withTimeout(WAIT) { viewModel.deleteFailures.first() } })
        until { shown(it) == setOf(2L, 3L, 4L) }
    }

    @Test
    fun `archive undone right away leaves nothing hidden and puts the pin back`() {
        val moving = items(1, 2)
        viewModel.archive(moving)
        viewModel.undoArchive(moving)
        // The inbox looks right from the start, so wait for both writes before looking at the stores.
        settle { log.count { it.startsWith("unarchive") } == 2 && pinned.value == setOf(1L) }
        assertEquals(listOf("archive 1", "archive 2", "unarchive 1", "unarchive 2"), log)
        until { shown(it) == setOf(1L, 2L, 3L, 4L) && it.archived.isEmpty() && it.pinned.map { row -> row.threadId } == listOf(1L) }
        assertEquals(setOf(1L), pinned.value)
    }

    @Test
    fun `archive moves them all, and undo later brings them all back`() {
        val moving = items(1, 3)
        viewModel.archive(moving)
        until { shown(it) == setOf(2L, 4L) && it.archived.map { row -> row.threadId }.toSet() == setOf(1L, 3L) }
        viewModel.undoArchive(moving)
        until { shown(it) == setOf(1L, 2L, 3L, 4L) && it.archived.isEmpty() }
    }

    @Test
    fun `blocking passes over groups and undo spares those blocked before`() {
        blockedSenders += "+15550101"
        val result = runBlocking { viewModel.block(items(1, 2, 3)).await() }
        assertEquals(listOf("+15550102"), result.added)
        assertTrue(result.failed.isEmpty())
        viewModel.unblock(result.added)
        settle { blockedSenders.size == 1 }
        assertEquals(listOf("+15550101"), blockedSenders)
    }

    @Test
    fun `a sender that could not be blocked is reported`() {
        unblockable = setOf("+15550102")
        val result = runBlocking { viewModel.block(items(1, 2)).await() }
        assertEquals(listOf("+15550101"), result.added)
        assertEquals(setOf("+15550102"), result.failed)
    }

    @Test
    fun `spam reports are taken back last first, groups left out`() {
        val marks = viewModel.judgeSpam(items(1, 2, 3), isSpam = true)
        viewModel.undoJudgeSpam(marks)
        settle { log.size == 4 }
        assertEquals(listOf("judge +15550101 true", "judge +15550102 true", "undo +15550102", "undo +15550101"), log)
    }

    @Test
    fun `only unread threads are marked read`() {
        viewModel.markRead(items(1, 2, 4), read = true)
        settle { log.isNotEmpty() }
        assertEquals(listOf("markThreadRead 4"), log)
    }

    private fun shown(state: InboxUiState): Set<Long> = (state.pinned + state.items).mapTo(HashSet()) { it.threadId }

    private fun items(vararg ids: Long): List<InboxItem> {
        val rows = viewModel.state.value.let { it.pinned + it.items }.associateBy { it.threadId }
        return ids.map(rows::getValue)
    }

    private fun until(condition: (InboxUiState) -> Boolean) {
        runBlocking { withTimeout(WAIT) { viewModel.state.first(condition) } }
    }

    private fun settle(condition: () -> Boolean) {
        val end = System.nanoTime() + WAIT * 1_000_000
        while (!condition()) {
            check(System.nanoTime() < end) { "Never settled: $log $blockedSenders" }
            Thread.sleep(5)
        }
    }

    private companion object {
        const val WAIT = 10_000L

        fun thread(id: Long, vararg addresses: String, unread: Int = 0) = Conversation(
            threadId = id,
            recipients = addresses.map { Recipient(it, null, null) },
            snippet = "hello",
            dateMillis = 1_000L * id,
            unreadCount = unread,
        )

        fun organized(all: List<Conversation>, archived: Set<Long>, pinned: Set<Long>): OrganizedConversations {
            val rows = all.map {
                val flags = ConversationFlags(
                    threadId = it.threadId,
                    participantKey = it.recipients.joinToString { r -> r.address },
                    pinnedAtMillis = if (it.threadId in pinned) 1L else null,
                    archivedAtMillis = if (it.threadId in archived) 1L else null,
                )
                ConversationItem(it, flags, isMuted = false)
            }
            return OrganizedConversations(
                pinned = rows.filter { it.isPinned },
                inbox = rows.filter { !it.isPinned && !it.isArchived },
                archived = rows.filter { it.isArchived },
            )
        }

        /** A stand-in for [T] answering by method name; suspend functions answer without suspending. */
        inline fun <reified T : Any> fake(crossinline answer: (String, Array<out Any?>) -> Any?): T =
            Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { proxy, method, args ->
                when (method.name) {
                    "equals" -> proxy === args[0]
                    "hashCode" -> System.identityHashCode(proxy)
                    "toString" -> "fake ${T::class.java.simpleName}"
                    else -> answer(method.name, args ?: emptyArray())
                }
            } as T
    }
}
