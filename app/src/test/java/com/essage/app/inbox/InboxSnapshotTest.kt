package com.essage.app.inbox

import android.app.Application
import com.essage.core.intelligence.MessageCategory
import com.essage.core.telephony.Conversation
import com.essage.core.telephony.Recipient
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
        assertEquals(lists, snapshot.read())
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
