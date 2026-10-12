package com.essage.core.agents

/**
 * The markdown agents write, parsed into blocks for the chat bubble: paragraphs, headings,
 * fenced code, bullet and numbered lists (with nesting and task boxes), quotes, rules and
 * tables. Inline: **bold**, *italic*, ~~strike~~, `code`, [links](https://...) and bare URLs.
 *
 * Forgiving by design: a reply still streaming has an unclosed fence or a dangling `**`, and
 * that must render sensibly (the open fence is a code block so far, the lone marker is text).
 */
object Markdown {

    data class Span(
        val text: String,
        val bold: Boolean = false,
        val italic: Boolean = false,
        val strike: Boolean = false,
        val code: Boolean = false,
        val link: String? = null,
    )

    sealed interface Block {
        data class Paragraph(val spans: List<Span>) : Block
        data class Heading(val level: Int, val spans: List<Span>) : Block
        data class Code(val language: String, val code: String, val closed: Boolean) : Block
        data class Quote(val blocks: List<Block>) : Block
        data class ListItem(
            val depth: Int,
            /** "•" for bullets, "3." for numbers. */
            val marker: String,
            val ordered: Boolean,
            /** null: not a task; true/false: a [x] / [ ] box. */
            val checked: Boolean?,
            val spans: List<Span>,
        ) : Block
        data class Table(val header: List<List<Span>>, val rows: List<List<List<Span>>>) : Block
        data object Rule : Block
    }

    fun parse(source: String): List<Block> = parseLines(source.replace("\r\n", "\n").split('\n'))

    private val fence = Regex("""^\s{0,3}(`{3,}|~{3,})\s*([\w+#.-]*).*$""")
    private val heading = Regex("""^\s{0,3}(#{1,6})\s+(.*?)\s*#*\s*$""")
    private val rule = Regex("""^\s{0,3}([-*_])(\s*\1){2,}\s*$""")
    private val bullet = Regex("""^(\s*)([-*+])\s+(.*)$""")
    private val ordered = Regex("""^(\s*)(\d{1,9})([.)])\s+(.*)$""")
    private val task = Regex("""^\[([ xX])]\s+(.*)$""")
    private val quote = Regex("""^\s{0,3}>\s?(.*)$""")
    private val tableDivider = Regex("""^\s*\|?\s*:?-{2,}:?\s*(\|\s*:?-{2,}:?\s*)*\|?\s*$""")

    private fun parseLines(lines: List<String>): List<Block> {
        val blocks = ArrayList<Block>()
        val paragraph = ArrayList<String>()
        fun flush() {
            if (paragraph.isNotEmpty()) {
                blocks += Block.Paragraph(inline(paragraph.joinToString("\n")))
                paragraph.clear()
            }
        }
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val open = fence.matchEntire(line)
            if (open != null) {
                flush()
                val marker = open.groupValues[1]
                val body = ArrayList<String>()
                var closed = false
                i++
                while (i < lines.size) {
                    val inner = lines[i]
                    if (inner.trim().startsWith(marker) && inner.trim().trimStart(marker[0]).isBlank()) {
                        closed = true
                        i++
                        break
                    }
                    body += inner
                    i++
                }
                blocks += Block.Code(open.groupValues[2], body.joinToString("\n"), closed)
                continue
            }
            if (line.isBlank()) {
                flush()
                i++
                continue
            }
            val h = heading.matchEntire(line)
            if (h != null) {
                flush()
                blocks += Block.Heading(h.groupValues[1].length, inline(h.groupValues[2]))
                i++
                continue
            }
            if (rule.matches(line)) {
                flush()
                blocks += Block.Rule
                i++
                continue
            }
            if (quote.matches(line)) {
                flush()
                val inner = ArrayList<String>()
                while (i < lines.size) {
                    val q = quote.matchEntire(lines[i]) ?: break
                    inner += q.groupValues[1]
                    i++
                }
                blocks += Block.Quote(parseLines(inner))
                continue
            }
            val b = bullet.matchEntire(line)
            val o = ordered.matchEntire(line)
            if (b != null || o != null) {
                flush()
                val indent = (b?.groupValues?.get(1) ?: o!!.groupValues[1]).replace("\t", "    ").length
                var text = b?.groupValues?.get(3) ?: o!!.groupValues[4]
                // Lines that continue the item (indented, not a new item) join it.
                i++
                while (i < lines.size && lines[i].isNotBlank() && lines[i].startsWith("  ") &&
                    !bullet.matches(lines[i]) && !ordered.matches(lines[i]) && fence.matchEntire(lines[i]) == null
                ) {
                    text += "\n" + lines[i].trim()
                    i++
                }
                val box = task.matchEntire(text)
                blocks += Block.ListItem(
                    depth = (indent / 2).coerceAtMost(4),
                    marker = if (b != null) "•" else o!!.groupValues[2] + ".",
                    ordered = o != null && b == null,
                    checked = box?.let { it.groupValues[1] != " " },
                    spans = inline(box?.groupValues?.get(2) ?: text),
                )
                continue
            }
            if (line.contains('|') && i + 1 < lines.size && tableDivider.matches(lines[i + 1])) {
                flush()
                val header = cells(line)
                i += 2
                val rows = ArrayList<List<List<Span>>>()
                while (i < lines.size && lines[i].contains('|') && lines[i].isNotBlank()) {
                    rows += cells(lines[i])
                    i++
                }
                blocks += Block.Table(header, rows)
                continue
            }
            paragraph += line
            i++
        }
        flush()
        return blocks
    }

    private fun cells(line: String): List<List<Span>> {
        var row = line.trim()
        if (row.startsWith("|")) row = row.substring(1)
        if (row.endsWith("|")) row = row.dropLast(1)
        return row.split('|').map { inline(it.trim()) }
    }

    private val autolink = Regex("""(?i)\bhttps?://[^\s<>"]+""")

    /** Inline markup of one block. */
    fun inline(text: String): List<Span> {
        val out = ArrayList<Span>()
        val buffer = StringBuilder()
        var bold = false
        var italic = false
        var strike = false

        fun emit() {
            if (buffer.isEmpty()) return
            out += Span(buffer.toString(), bold = bold, italic = italic, strike = strike)
            buffer.clear()
        }

        // A marker only toggles when its partner exists further on (or it is closing one).
        fun hasCloser(from: Int, marker: String): Boolean = text.indexOf(marker, from).let { it > from }

        var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                c == '\\' && i + 1 < text.length && text[i + 1] in ESCAPABLE -> {
                    buffer.append(text[i + 1])
                    i += 2
                }
                c == '`' -> {
                    val ticks = text.drop(i).takeWhile { it == '`' }.length
                    val marker = "`".repeat(ticks)
                    val end = text.indexOf(marker, i + ticks)
                    if (end < 0) {
                        buffer.append(marker)
                        i += ticks
                    } else {
                        emit()
                        out += Span(text.substring(i + ticks, end).trim(), code = true)
                        i = end + ticks
                    }
                }
                c == '[' -> {
                    val close = findClosing(text, i)
                    if (close > 0 && close + 1 < text.length && text[close + 1] == '(') {
                        val end = text.indexOf(')', close + 2)
                        if (end > 0) {
                            emit()
                            val label = text.substring(i + 1, close)
                            val url = text.substring(close + 2, end).trim().substringBefore(' ')
                            inline(label).forEach { span ->
                                out += span.copy(
                                    bold = span.bold || bold,
                                    italic = span.italic || italic,
                                    strike = span.strike || strike,
                                    link = url,
                                )
                            }
                            i = end + 1
                            continue
                        }
                    }
                    buffer.append(c)
                    i++
                }
                (c == '*' || c == '_') && text.startsWith("$c$c", i) -> {
                    val marker = "$c$c"
                    if (bold || hasCloser(i + 2, marker)) {
                        emit()
                        bold = !bold
                    } else {
                        buffer.append(marker)
                    }
                    i += 2
                }
                c == '*' || (c == '_' && isWordEdge(text, i)) -> {
                    val opening = !italic
                    val next = text.getOrNull(i + 1)
                    // "* " and "a * b" are plain asterisks, not emphasis.
                    if (opening && (next == null || next.isWhitespace() || !hasCloser(i + 1, c.toString()))) {
                        buffer.append(c)
                    } else {
                        emit()
                        italic = !italic
                    }
                    i++
                }
                c == '~' && text.startsWith("~~", i) -> {
                    if (strike || hasCloser(i + 2, "~~")) {
                        emit()
                        strike = !strike
                    } else {
                        buffer.append("~~")
                    }
                    i += 2
                }
                (c == 'h' || c == 'H') && (i == 0 || !text[i - 1].isLetterOrDigit()) -> {
                    val match = autolink.find(text, i)?.takeIf { it.range.first == i }
                    if (match != null) {
                        val url = match.value.trimEnd { it in TRAILING }
                        emit()
                        out += Span(url, bold = bold, italic = italic, strike = strike, link = url)
                        i += url.length
                    } else {
                        buffer.append(c)
                        i++
                    }
                }
                else -> {
                    buffer.append(c)
                    i++
                }
            }
        }
        emit()
        return merge(out)
    }

    /** Joins neighbors with the same style, so a bubble holds as few spans as it can. */
    private fun merge(spans: List<Span>): List<Span> {
        val out = ArrayList<Span>()
        for (span in spans) {
            if (span.text.isEmpty()) continue
            val last = out.lastOrNull()
            if (last != null && last.copy(text = "") == span.copy(text = "") && !span.code && span.link == null) {
                out[out.size - 1] = last.copy(text = last.text + span.text)
            } else {
                out += span
            }
        }
        return out
    }

    private fun findClosing(text: String, open: Int): Int {
        var depth = 0
        for (j in open until text.length) {
            when (text[j]) {
                '[' -> depth++
                ']' -> {
                    depth--
                    if (depth == 0) return j
                }
                '\n' -> return -1
            }
        }
        return -1
    }

    /** `_` only marks emphasis at a word edge, so snake_case_names stay as they are. */
    private fun isWordEdge(text: String, i: Int): Boolean {
        val before = text.getOrNull(i - 1)
        val after = text.getOrNull(i + 1)
        return before == null || !before.isLetterOrDigit() || after == null || !after.isLetterOrDigit()
    }

    /** Plain text of [source] for previews and notifications: markers gone, one line. */
    fun plain(source: String): String = parse(source).joinToString(" ") { block ->
        when (block) {
            is Block.Paragraph -> block.spans.joinToString("") { it.text }
            is Block.Heading -> block.spans.joinToString("") { it.text }
            is Block.Code -> block.code
            is Block.Quote -> plain(block.blocks.joinToString("\n") { b -> if (b is Block.Paragraph) b.spans.joinToString("") { it.text } else "" })
            is Block.ListItem -> block.spans.joinToString("") { it.text }
            is Block.Table -> (listOf(block.header) + block.rows).joinToString(" ") { row -> row.joinToString(" ") { cell -> cell.joinToString("") { it.text } } }
            Block.Rule -> ""
        }
    }.replace(Regex("\\s+"), " ").trim()

    private const val ESCAPABLE = "\\`*_{}[]()#+-.!|~>"
    private const val TRAILING = ".,;:!?)]}'\""
}
