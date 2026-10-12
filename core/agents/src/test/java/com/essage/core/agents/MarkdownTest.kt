package com.essage.core.agents

import com.essage.core.agents.Markdown.Block
import com.essage.core.agents.Markdown.Span
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownTest {
    @Test
    fun inlineStyles() {
        assertEquals(
            listOf(
                Span("A "),
                Span("bold", bold = true),
                Span(" and "),
                Span("italic", italic = true),
                Span(" and "),
                Span("x = 1", code = true),
                Span(" and "),
                Span("gone", strike = true),
                Span("."),
            ),
            Markdown.inline("A **bold** and *italic* and `x = 1` and ~~gone~~."),
        )
    }

    @Test
    fun linksAndBareUrls() {
        assertEquals(
            listOf(Span("See "), Span("the docs", link = "https://x.dev/a"), Span(" or "), Span("https://y.dev/b", link = "https://y.dev/b"), Span(".")),
            Markdown.inline("See [the docs](https://x.dev/a) or https://y.dev/b."),
        )
    }

    @Test
    fun loneMarkersStayText() {
        assertEquals(listOf(Span("2 * 3 = 6 and **still typing")), Markdown.inline("2 * 3 = 6 and **still typing"))
        assertEquals(listOf(Span("snake_case_name stays")), Markdown.inline("snake_case_name stays"))
        assertEquals(listOf(Span("literal *star*")), Markdown.inline("literal \\*star\\*"))
    }

    @Test
    fun blocks() {
        val blocks = Markdown.parse(
            """
            # Title
            Some text
            on two lines.

            - one
              continued
            - [x] done
              1. nested
            > quoted **bit**

            ---
            | a | b |
            |---|---|
            | 1 | 2 |
            """.trimIndent(),
        )
        assertEquals(Block.Heading(1, listOf(Span("Title"))), blocks[0])
        assertEquals(Block.Paragraph(listOf(Span("Some text\non two lines."))), blocks[1])
        assertEquals(Block.ListItem(0, "•", false, null, listOf(Span("one\ncontinued"))), blocks[2])
        assertEquals(Block.ListItem(0, "•", false, true, listOf(Span("done"))), blocks[3])
        assertEquals(Block.ListItem(1, "1.", true, null, listOf(Span("nested"))), blocks[4])
        assertEquals(Block.Quote(listOf(Block.Paragraph(listOf(Span("quoted "), Span("bit", bold = true))))), blocks[5])
        assertEquals(Block.Rule, blocks[6])
        val table = blocks[7] as Block.Table
        assertEquals(listOf(listOf(Span("a")), listOf(Span("b"))), table.header)
        assertEquals(listOf(listOf(listOf(Span("1")), listOf(Span("2")))), table.rows)
    }

    @Test
    fun fencedCodeEvenWhileStreaming() {
        val done = Markdown.parse("Run:\n```bash\nls -la\necho **hi**\n```\nafter")
        assertEquals(Block.Code("bash", "ls -la\necho **hi**", closed = true), done[1])
        assertEquals(Block.Paragraph(listOf(Span("after"))), done[2])
        val open = Markdown.parse("Run:\n```kotlin\nval x = 1")
        assertEquals(Block.Code("kotlin", "val x = 1", closed = false), open[1])
    }

    @Test
    fun plainPreview() {
        assertEquals("Done. Changed main.kt and tests", Markdown.plain("**Done.** Changed `main.kt`\n\n- and tests"))
        assertTrue(Markdown.plain("# Hi").startsWith("Hi"))
    }
}
