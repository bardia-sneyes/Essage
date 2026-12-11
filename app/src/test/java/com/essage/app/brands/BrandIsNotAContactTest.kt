package com.essage.app.brands

import android.app.Application
import com.essage.app.conversation.ConversationHeader
import com.essage.app.inbox.InboxClassifier
import com.essage.app.inbox.InboxItem
import com.essage.app.inbox.InboxLists
import com.essage.app.inbox.InboxSnapshot
import com.essage.core.intelligence.MessageCategory
import com.essage.core.telephony.Brand
import com.essage.core.telephony.Conversation
import com.essage.core.telephony.Recipient
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A business's name is only for show: everything that trusts contacts must still see a stranger. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class BrandIsNotAContactTest {
    private val bank = Brand("example-bank", "Example Bank", -1, -1, null)
    private val listed = Recipient("+98700012", null, null, bank)
    private val thread = Conversation(1, listOf(listed), "Hello", 1_000L, 0)

    @Test
    fun aListedBusinessIsNamedButStillAStranger() {
        assertEquals("Example Bank", thread.title)
        assertEquals(bank, thread.brand)
        assertNull(listed.displayName)
        assertFalse(InboxClassifier.isContact(thread))
    }

    @Test
    fun contactsAndCustomNamesComeFirst() {
        assertEquals("Ana", listed.copy(displayName = "Ana").label)
        assertEquals("My bank", thread.copy(customTitle = "My bank").title)
        assertNull(thread.copy(recipients = listOf(listed, Recipient("+15550101", "Ana", null))).brand)
    }

    /** The header a conversation opens with carries the business; a group's never does. */
    @Test
    fun aHeaderTakesTheBusinessFromItsOneRecipient() {
        assertEquals(bank, ConversationHeader("Example Bank", "+98700012", listOf("+98700012"), listOf(listed)).brand)
        assertNull(ConversationHeader("Two", "", listOf("+98700012", "4321"), listOf(listed, Recipient("4321", null, null, bank))).brand)
    }

    /** The saved inbox never holds the name: turned off, the next start shows the number. */
    @Test
    fun theSavedInboxLooksTheBusinessUpAgain() {
        val file = File(Files.createTempDirectory("inbox").toFile(), "inbox.json")
        val lists = InboxLists(pinned = emptyList(), inbox = listOf(InboxItem(thread, null, MessageCategory.Personal)), archived = emptyList(), hideCodes = false)
        InboxSnapshot(file).write(lists)
        assertFalse(file.readText().contains("Example"))
        assertEquals(thread, InboxSnapshot(file) { bank }.read()!!.inbox.single().conversation)
        val off = InboxSnapshot(file) { null }.read()!!.inbox.single().conversation
        assertEquals("+98700012", off.title)
        assertFalse(InboxClassifier.isContact(InboxSnapshot(file) { bank }.read()!!.inbox.single().conversation))
    }
}
