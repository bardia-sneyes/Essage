package com.essage.core.intelligence

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReactionParserTest {
    private fun parse(s: String) = ReactionParser.parse(s)

    // ------------------------------------------------------------------ iPhone

    @Test
    fun iphoneVerbs() {
        val cases = mapOf(
            "Liked “hello there”" to "👍",
            "Loved “hello there”" to "❤️",
            "Disliked “hello there”" to "👎",
            "Laughed at “hello there”" to "😂",
            "Emphasized “hello there”" to "‼️",
            "Questioned “hello there”" to "❓",
        )
        for ((text, emoji) in cases) {
            val r = parse(text)
            assertEquals(text, Reaction(emoji, "hello there"), r)
        }
    }

    @Test
    fun iphoneRemovedForms() {
        val cases = mapOf(
            "Removed a like from “hi”" to "👍",
            "Removed a heart from “hi”" to "❤️",
            "Removed a dislike from “hi”" to "👎",
            "Removed a laugh from “hi”" to "😂",
            "Removed an emphasis from “hi”" to "‼️",
            "Removed a question mark from “hi”" to "❓",
        )
        for ((text, emoji) in cases) {
            assertEquals(text, Reaction(emoji, "hi", removed = true), parse(text))
        }
    }

    @Test
    fun straightAndCurlyQuotesAreBothAccepted() {
        assertEquals("👍", parse("Liked \"see you\"")?.emoji)
        assertEquals("see you", parse("Liked \"see you\"")?.quoted)
        assertEquals("see you", parse("Liked “see you”")?.quoted)
        assertEquals("see you", parse("Liked «see you»")?.quoted)
        assertTrue(parse("Removed a like from \"see you\"")!!.removed)
    }

    @Test
    fun quotedTextMayContainQuotesAndLineBreaks() {
        val r = parse("Loved “he said \"ok\"\nand left”")
        assertEquals("he said \"ok\"\nand left", r?.quoted)
    }

    @Test
    fun verbIsCaseInsensitive() {
        assertEquals("👍", parse("liked “ok”")?.emoji)
    }

    @Test
    fun truncatedQuotesAreFlagged() {
        val r = parse("Liked “A very long message that was cut…”")
        assertEquals("A very long message that was cut", r?.quoted)
        assertTrue(r!!.truncated)
        val dots = parse("Liked “A very long message that was cut...”")
        assertTrue(dots!!.truncated)
        assertFalse(parse("Liked “short”")!!.truncated)
    }

    // ------------------------------------------------------------------ Google Messages

    @Test
    fun googleBareEmojiForm() {
        assertEquals(Reaction("👍", "on my way"), parse("👍 to “on my way”"))
        assertEquals(Reaction("😂", "on my way"), parse("😂 to \"on my way\""))
    }

    @Test
    fun googleReactedForm() {
        assertEquals(Reaction("😂", "on my way"), parse("Reacted 😂 to “on my way”"))
        assertEquals(Reaction("❤️", "on my way"), parse("Reacted ❤️ to \"on my way\""))
        assertEquals(Reaction("👍🏽", "ok"), parse("Reacted 👍🏽 to “ok”"))
    }

    @Test
    fun googleRemovedForms() {
        assertEquals(Reaction("👍", "on my way", removed = true), parse("Removed 👍 from “on my way”"))
        assertEquals(Reaction("😂", "on my way", removed = true), parse("Removed a 😂 from “on my way”"))
        assertEquals(Reaction("😮", "on my way", removed = true), parse("Removed a 😮 reaction from “on my way”"))
    }

    // ------------------------------------------------------------------ not reactions

    @Test
    fun ordinaryTextIsNotAReaction() {
        assertNull(parse("Liked your photo"))
        assertNull(parse("I liked “the movie”"))
        assertNull(parse("Thanks to “John”"))
        assertNull(parse("ok to \"go\""))
        assertNull(parse("Removed from \"list\""))
        assertNull(parse("Loved it"))
        assertNull(parse(""))
        assertNull(parse("Liked “”"))
        assertNull(parse("Liked “…”"))
    }

    @Test
    fun previewText() {
        assertEquals("Reacted 👍 to “see you”", ReactionParser.preview("Liked “see you”"))
        assertEquals("Reacted 😂 to “long one…”", ReactionParser.preview("😂 to “long one…”"))
        assertEquals("Removed 👍 from “hi”", ReactionParser.preview("Removed a like from “hi”"))
        assertNull(ReactionParser.preview("Hello"))
    }

    // ------------------------------------------------------------------ matching

    @Test
    fun exactMatchIgnoresQuoteStyleAndWhitespace() {
        val r = parse("Liked “it’s  fine”")!!
        assertTrue(ReactionParser.matches("it's fine", r))
        assertTrue(ReactionParser.matches("  it’s fine ", r))
        assertFalse(ReactionParser.matches("it's fine, really", r))
    }

    @Test
    fun truncatedMatchIsAPrefixMatch() {
        val r = parse("Liked “A very long message that was cut…”")!!
        assertTrue(ReactionParser.matches("A very long message that was cut off by the phone", r))
        assertFalse(ReactionParser.matches("Another message", r))
    }

    private fun entries(vararg items: Pair<String, String>) = items.map { ReactionParser.Entry(it.first, it.second) }

    @Test
    fun reactionFoldsOntoTheMostRecentEarlierEqualMessage() {
        val r = ReactionParser.resolve(
            entries(
                "ok" to "me",
                "see you" to "a",
                "see you" to "me",
                "Liked “see you”" to "a",
            ),
        )
        assertEquals(setOf(3), r.hidden)
        assertEquals(mapOf(2 to listOf(ReactionParser.Chip("👍", 1))), r.chips)
    }

    @Test
    fun aReactionNeverTargetsALaterMessage() {
        val r = ReactionParser.resolve(entries("Liked “see you”" to "a", "see you" to "me"))
        assertTrue(r.hidden.isEmpty())
        assertTrue(r.chips.isEmpty())
    }

    @Test
    fun withoutATargetTheReactionStaysAMessage() {
        val r = ReactionParser.resolve(entries("hello" to "me", "Liked “something else”" to "a"))
        assertTrue(r.hidden.isEmpty())
        assertTrue(r.chips.isEmpty())
    }

    @Test
    fun truncatedReactionFindsItsTarget() {
        val long = "This is a long message that the phone will cut when quoting it back"
        val r = ReactionParser.resolve(entries(long to "me", "Loved “This is a long message that the phone will cut…”" to "a"))
        assertEquals(setOf(1), r.hidden)
        assertEquals(listOf(ReactionParser.Chip("❤️", 1)), r.chips[0])
    }

    @Test
    fun sameEmojiFromTwoPeopleCounts() {
        val r = ReactionParser.resolve(
            entries(
                "party at 8" to "me",
                "Liked “party at 8”" to "a",
                "Liked “party at 8”" to "b",
                "Loved “party at 8”" to "c",
            ),
        )
        assertEquals(listOf(ReactionParser.Chip("👍", 2), ReactionParser.Chip("❤️", 1)), r.chips[0])
        assertEquals(setOf(1, 2, 3), r.hidden)
    }

    @Test
    fun aNewReactionFromTheSamePersonReplacesTheOldOne() {
        val r = ReactionParser.resolve(
            entries("hi" to "me", "Liked “hi”" to "a", "Loved “hi”" to "a"),
        )
        assertEquals(listOf(ReactionParser.Chip("❤️", 1)), r.chips[0])
    }

    @Test
    fun removedTakesTheReactionAway() {
        val r = ReactionParser.resolve(
            entries("hi" to "me", "Liked “hi”" to "a", "Removed a like from “hi”" to "a"),
        )
        assertEquals(setOf(1, 2), r.hidden)
        assertTrue(r.chips.isEmpty())
    }

    @Test
    fun removedOnlyTakesAwayTheMatchingEmoji() {
        val r = ReactionParser.resolve(
            entries(
                "hi" to "me",
                "Liked “hi”" to "a",
                "Loved “hi”" to "b",
                "Removed a like from “hi”" to "a",
            ),
        )
        assertEquals(listOf(ReactionParser.Chip("❤️", 1)), r.chips[0])
    }

    @Test
    fun yourOwnReactionsCountToo() {
        val r = ReactionParser.resolve(entries("hi" to "a", "😂 to “hi”" to "me"))
        assertEquals(listOf(ReactionParser.Chip("😂", 1)), r.chips[0])
    }

    @Test
    fun threadWithoutReactionsIsUntouched() {
        assertEquals(ReactionParser.Resolved.NONE, ReactionParser.resolve(entries("a" to "x", "b" to "y")))
    }
}
