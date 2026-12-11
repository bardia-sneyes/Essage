package com.essage.core.data

import android.content.Context
import com.essage.core.intelligence.AdsFilter
import com.essage.core.intelligence.MessageInput
import com.essage.core.intelligence.SenderPattern
import com.essage.core.intelligence.SpamOptions
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** What the ad filter learns from "Spam" / "Not spam" is stored, survives a restart and can be forgotten. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SpamFeedbackTest {

    private lateinit var context: Context
    private lateinit var db: DataDatabase

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        context.deleteDatabase(DataDatabase.NAME)
        db = DataDatabase(context)
    }

    @After
    fun tearDown() {
        db.close()
        context.deleteDatabase(DataDatabase.NAME)
    }

    // Made up: a seminar invitation the shipped model is unsure about.
    private val seminar = "سمینار رایگان توسعه کسب و کار با حضور اساتید برجسته، ثبت نام محدود، همین امروز تماس بگیرید"
    private val sender = "+989990011223"

    @Test
    fun learningIsKeptAndForgotten() = runTest {
        val lists = SqlSpamLists(db)
        lists.setOptions(SpamOptions(ads = AdsFilter.All))
        repeat(3) { lists.learn(listOf(FeedbackText("$seminar ${"!".repeat(it)}", sender)), hide = false) }
        assertEquals(3, lists.current().learned)
        assertFalse(lists.current().filter.hides(MessageInput(seminar, sender)))

        // Read back by a fresh instance, as after a restart.
        val again = SqlSpamLists(db)
        assertEquals(3, again.current().learned)

        again.forgetLearned()
        assertEquals(0, again.current().learned)
        assertTrue(again.current().personal.isEmpty)
    }

    @Test
    fun whatWasLearnedGoesIntoBackupsAndComesBackOnce() = runTest {
        val lists = SqlSpamLists(db)
        lists.learn(listOf(FeedbackText(seminar, sender)), hide = false)
        lists.learn(listOf(FeedbackText("$seminar!", sender)), hide = true)
        val backup = lists.backup()
        assertEquals(listOf(seminar to false, "$seminar!" to true), backup.learned.map { it.body to it.hide })

        lists.forgetLearned()
        assertEquals(2, lists.restore(backup))
        assertEquals(2, lists.current().learned)
        // Restoring the same backup again adds nothing.
        assertEquals(0, lists.restore(backup))
        assertEquals(2, lists.current().learned)
    }

    /** Everything the lists hold, with the order the user sees. */
    private fun SqlSpamLists.contents() = current().let { s -> Triple(s.senders, s.allowed, backup().learned) }

    @Test
    fun undoingAReportTakesBackExactlyWhatItDid() = runTest {
        var now = 1_000L
        val lists = SqlSpamLists(db, clock = { now++ })
        lists.addAllowed(checkNotNull(SenderPattern.parse(sender)))
        lists.addAllowed(checkNotNull(SenderPattern.parse("+989990099887")))
        lists.learn(listOf(FeedbackText(seminar, sender)), hide = false)
        val before = lists.contents()

        val mark = lists.judge(sender, spam = true, listOf(FeedbackText("$seminar!", sender)))
        assertEquals(listOf(sender), lists.current().senders.map { it.value })
        assertEquals(listOf("+989990099887"), lists.current().allowed.map { it.value })
        assertEquals(2, lists.current().learned)

        // Something else the user did meanwhile stays.
        lists.addWord("raffle")
        lists.undo(mark)
        assertEquals(before, lists.contents())
        assertEquals(listOf("raffle"), lists.current().words.map { it.phrase })
        // The same from the database, as after a restart.
        assertEquals(before, SqlSpamLists(db).contents())
        // A second undo changes nothing.
        lists.undo(mark)
        assertEquals(before, lists.contents())
    }

    @Test
    fun undoingNotSpamPutsTheSenderBackOnTheSpamList() = runTest {
        val lists = SqlSpamLists(db)
        lists.reportSpam(sender)
        val before = lists.contents()
        val mark = lists.judge(sender, spam = false, listOf(FeedbackText(seminar, sender)))
        assertTrue(lists.current().senders.isEmpty())
        assertEquals(1, lists.current().learned)
        lists.undo(mark)
        assertEquals(before, lists.contents())
    }

    @Test
    fun undoBringsBackTheOldTextsTheReportPushedOut() = runTest {
        val lists = SqlSpamLists(db)
        lists.learn(List(SpamLists.MAX_FEEDBACK) { FeedbackText("$seminar $it", sender) }, hide = false)
        val before = lists.contents()
        val mark = lists.judge(sender, spam = true, listOf(FeedbackText("$seminar!", sender)))
        assertEquals(SpamLists.MAX_FEEDBACK, lists.current().learned)
        lists.undo(mark)
        assertEquals(before, lists.contents())
        assertEquals(before, SqlSpamLists(db).contents())
    }

    @Test
    fun codesAndBillsAreNeverLearnedFrom() = runTest {
        val lists = SqlSpamLists(db)
        lists.learn(
            listOf(
                FeedbackText("کد تایید شما 482913 است", "BANK"),
                FeedbackText("بدهی شما ۲,۴۰۰,۰۰۰ تومان است. لطفا تا ۵ دی تسویه کنید", "PAY"),
            ),
            hide = true,
        )
        assertEquals(0, lists.current().learned)
    }
}
