package com.essage.app.inbox

import android.app.Application
import com.essage.core.intelligence.MessageCategory
import com.essage.core.telephony.Conversation
import com.essage.core.telephony.Recipient
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class InboxSnapshotTest {
    private val dir: File = Files.createTempDirectory("inbox").toFile()

    private fun item(id: Long, category: MessageCategory, vararg people: Recipient, code: String? = null, draft: String? = null) = InboxItem(
        conversation = Conversation(id, people.toList(), "Snippet $id \"quoted\"\nline", 1_000L + id, unreadCount = id.toInt() % 3),
        code = code,
        category = category,
        isPinned = id == 1L,
        isMuted = id == 2L,
        draft = draft,
        draftMillis = draft?.let { 5_000L },
    )

    @Test
    fun whatIsWrittenReadsBackTheSame() {
        val lists = InboxLists(
            pinned = listOf(item(1, MessageCategory.Personal, Recipient("+15550101", "Ana", "content://photo/1"))),
            inbox = listOf(
                item(2, MessageCategory.Otp, Recipient("BANK", null, null), code = "123456"),
                item(3, MessageCategory.Personal, Recipient("+15550102", null, null), Recipient("+15550103", "Ben", null), draft = "On my way"),
            ),
            archived = listOf(item(4, MessageCategory.Promotion, Recipient("SHOP", null, null))),
            hideCodes = true,
        )
        val snapshot = InboxSnapshot(File(dir, "inbox.json"))
        snapshot.write(lists)
        // Everything but the code and its digits in the text comes back.
        val read = snapshot.read()!!
        assertEquals(lists.pinned, read.pinned)
        assertEquals(lists.archived, read.archived)
        assertEquals(lists.inbox[1], read.inbox[1])
        assertEquals(lists.hideCodes, read.hideCodes)
        val code = read.inbox[0]
        assertNull(code.code)
        assertEquals(MessageCategory.Otp, code.category)
        assertEquals(lists.inbox[0].conversation, code.conversation)
    }

    @Test
    fun aCodeNeverReachesTheFile() {
        val file = File(dir, "codes.json")
        val lists = InboxLists(
            pinned = emptyList(),
            inbox = listOf(
                InboxItem(
                    conversation = Conversation(9, listOf(Recipient("BANK", null, null)), "Your code is 123456. Never share it.", 1_000L, 1),
                    code = "123456",
                    category = MessageCategory.Otp,
                ),
            ),
            archived = emptyList(),
        )
        InboxSnapshot(file).write(lists)
        assertTrue(!file.readText().contains("123456"))
        assertEquals("Your code is ••••. Never share it.", InboxSnapshot(file).read()!!.inbox.single().conversation.snippet)
    }

    @Test
    fun codesInAnOlderFileAreIgnored() {
        val file = File(dir, "older.json").apply {
            writeText(
                """{"v":1,"pinned":[],"archived":[],"inbox":[{"t":1,"d":5,"s":"x","u":0,"r":[{"a":"BANK"}],"c":"123456","k":"Otp","pin":false,"mute":false,"h":false}]}""",
            )
        }
        assertNull(InboxSnapshot(file).read()!!.inbox.single().code)
    }

    @Test
    fun maskingHidesTheCodeInAnyScript() {
        assertEquals("code ••••", InboxSnapshot.maskCode("code 123456", "123456"))
        assertEquals("code ••••", InboxSnapshot.maskCode("code 123 456", "123456"))
        assertEquals("کد ••••", InboxSnapshot.maskCode("کد ۱۲۳۴۵۶", "123456"))
        assertEquals("pin •••• now", InboxSnapshot.maskCode("pin AB12CD now", "AB12CD"))
        assertEquals("room 12 at 5", InboxSnapshot.maskCode("room 12 at 5", "999"))
    }

    @Test
    fun onlyTheTopRowsAreKept() {
        val many = (1L..200L).map { item(it + 10, MessageCategory.Personal, Recipient("+1555$it", null, null)) }
        val snapshot = InboxSnapshot(File(dir, "top.json"))
        snapshot.write(InboxLists(pinned = many.take(3), inbox = many, archived = many))
        val read = snapshot.read()!!
        assertEquals(3, read.pinned.size)
        assertEquals(InboxSnapshot.INBOX_ROWS, read.inbox.size)
        assertEquals(InboxSnapshot.ARCHIVED_ROWS, read.archived.size)
        assertEquals(many.first().threadId, read.inbox.first().threadId)
    }

    @Test
    fun anUnchangedInboxIsNotWrittenAgain() {
        val file = File(dir, "same.json")
        val lists = InboxLists(listOf(item(1, MessageCategory.Personal, Recipient("+15550101", "Ana", null))), emptyList(), emptyList())
        val snapshot = InboxSnapshot(file)
        snapshot.write(lists)
        // A marker in the file stands in for "the file was touched": an equal write must leave it.
        file.writeText("marker")
        snapshot.write(lists)
        assertEquals("marker", file.readText())
        snapshot.write(lists.copy(hideCodes = true))
        assertEquals(lists.copy(hideCodes = true), snapshot.read())
        // A file that vanished is written again.
        file.delete()
        snapshot.write(lists.copy(hideCodes = true))
        assertTrue(file.exists())
    }

    @Test
    fun nothingSavedReadsAsNothing() {
        assertNull(InboxSnapshot(File(dir, "missing.json")).read())
    }

    @Test
    fun aFileFromAnotherVersionIsIgnored() {
        val file = File(dir, "old.json").apply { writeText("""{"v":0,"pinned":[],"inbox":[],"archived":[]}""") }
        assertNull(InboxSnapshot(file).read())
    }
}
