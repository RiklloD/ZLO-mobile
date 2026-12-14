package com.zlo.mobile.feature.thread.markdown

/**
 * One styled run of inline text. Inline Markdown is flattened into runs so the
 * renderer can turn it into an `AnnotatedString` in one pass and tests can
 * assert on plain data.
 */
data class InlineRun(
    val text: String,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val code: Boolean = false,
    val strike: Boolean = false,
    val url: String? = null,
) {
    internal fun sameStyle(other: InlineRun): Boolean =
        bold == other.bold && italic == other.italic && code == other.code &&
            strike == other.strike && url == other.url
}

fun List<InlineRun>.plainText(): String = joinToString("") { it.text }

data class ListItem(
    val inlines: List<InlineRun>,
    val children: List<MarkdownBlock> = emptyList(),
    /** `true`/`false` for `- [x]` / `- [ ]` task items, null otherwise. */
    val checked: Boolean? = null,
)

enum class TableAlign { START, CENTER, END }

sealed interface MarkdownBlock {
    data class Heading(val level: Int, val inlines: List<InlineRun>) : MarkdownBlock
    data class Paragraph(val inlines: List<InlineRun>) : MarkdownBlock
    data class CodeBlock(
        val language: String?,
        val code: String,
        /** False while a streamed fence has not been closed yet. */
        val isClosed: Boolean = true,
    ) : MarkdownBlock

    data class BulletList(val items: List<ListItem>) : MarkdownBlock
    data class NumberedList(val start: Int, val items: List<ListItem>) : MarkdownBlock
    data class BlockQuote(val blocks: List<MarkdownBlock>) : MarkdownBlock
    data object HorizontalRule : MarkdownBlock
    data class Table(
        val header: List<List<InlineRun>>,
        val rows: List<List<List<InlineRun>>>,
        val alignments: List<TableAlign>,
    ) : MarkdownBlock
}

/**
 * A small, dependency-free CommonMark-ish parser tuned for chat transcripts:
 * single newlines inside a paragraph are kept as line breaks, an unclosed code
 * fence (mid-stream) becomes an open [MarkdownBlock.CodeBlock], and nothing
 * ever throws on malformed input.
 */
object MarkdownParser {

    fun parse(text: String): List<MarkdownBlock> {
        if (text.isBlank()) return emptyList()
        val lines = text.replace("\r\n", "\n").replace('\r', '\n').split('\n').map(::expandTabs)
        return parseLines(lines, depth = 0)
    }

    /**
     * Splits [text] into top-level chunks at blank lines outside code fences.
     * Each chunk parses independently, so a streaming message only re-parses
     * its trailing chunk (see [MarkdownBlockCache]).
     */
    fun splitChunks(text: String): List<String> {
        if (text.isEmpty()) return emptyList()
        val lines = text.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        val chunks = ArrayList<String>()
        val current = StringBuilder()
        var fence: Fence? = null
        var hasContent = false
        fun flush() {
            if (hasContent) chunks += current.toString()
            current.setLength(0)
            hasContent = false
        }
        for (line in lines) {
            val open = fence
            if (open != null) {
                current.append(line).append('\n')
                if (open.closes(line)) fence = null
                continue
            }
            if (line.isBlank()) {
                // A blank line followed by an indented / list line can continue
                // a list; keep those together so numbering and nesting survive.
                if (hasContent) current.append('\n')
                continue
            }
            val startsFence = Fence.open(line)
            val continuesList = hasContent && current.endsWith("\n\n") &&
                (leadingSpaces(line) >= 2 || LIST_ITEM.matches(line)) && lastChunkIsList(current)
            if (hasContent && current.endsWith("\n\n") && !continuesList) flush()
            if (startsFence != null) fence = startsFence
            current.append(line).append('\n')
            hasContent = true
        }
        flush()
        return chunks.map { it.trimEnd('\n') }
    }

    private fun lastChunkIsList(sb: StringBuilder): Boolean {
        val firstLine = sb.lineSequence().firstOrNull { it.isNotBlank() } ?: return false
        return LIST_ITEM.matches(expandTabs(firstLine))
    }

    // ---------------------------------------------------------------- blocks

    private const val MAX_DEPTH = 12

    private fun parseLines(lines: List<String>, depth: Int): List<MarkdownBlock> {
        val blocks = ArrayList<MarkdownBlock>()
        val paragraph = ArrayList<String>()
        fun flushParagraph() {
            if (paragraph.isNotEmpty()) {
                blocks += MarkdownBlock.Paragraph(InlineParser.parse(paragraph.joinToString("\n") { it.trim() }))
                paragraph.clear()
            }
        }

        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            if (line.isBlank()) {
                flushParagraph()
                i++
                continue
            }

            val fence = Fence.open(line)
            if (fence != null) {
                flushParagraph()
                val code = ArrayList<String>()
                var j = i + 1
                var closed = false
                while (j < lines.size) {
                    if (fence.closes(lines[j])) {
                        closed = true
                        break
                    }
                    code += stripIndent(lines[j], fence.indent)
                    j++
                }
                blocks += MarkdownBlock.CodeBlock(
                    language = fence.info.takeIf { it.isNotBlank() },
                    code = code.joinToString("\n"),
                    isClosed = closed,
                )
                i = if (closed) j + 1 else j
                continue
            }

            if (paragraph.isNotEmpty()) {
                val trimmed = line.trim()
                if (SETEXT_H1.matches(trimmed) || SETEXT_H2.matches(trimmed)) {
                    val level = if (trimmed.startsWith("=")) 1 else 2
                    blocks += MarkdownBlock.Heading(level, InlineParser.parse(paragraph.joinToString(" ") { it.trim() }))
                    paragraph.clear()
                    i++
                    continue
                }
            }

            val heading = ATX_HEADING.matchEntire(line)
            if (heading != null) {
                flushParagraph()
                val content = heading.groupValues[2].replace(ATX_CLOSING, "").trim()
                blocks += MarkdownBlock.Heading(heading.groupValues[1].length, InlineParser.parse(content))
                i++
                continue
            }

            if (HR.matches(line)) {
                flushParagraph()
                blocks += MarkdownBlock.HorizontalRule
                i++
                continue
            }

            if (BLOCKQUOTE.containsMatchIn(line) && leadingSpaces(line) < 4) {
                flushParagraph()
                val inner = ArrayList<String>()
                var j = i
                while (j < lines.size) {
                    val l = lines[j]
                    if (l.isBlank()) break
                    val m = BLOCKQUOTE.find(l)
                    if (m != null && leadingSpaces(l) < 4) {
                        inner += l.substring(m.range.last + 1).removePrefix(" ")
                    } else if (startsNewBlock(l)) {
                        break
                    } else {
                        inner += l // lazy continuation
                    }
                    j++
                }
                val nested = if (depth < MAX_DEPTH) parseLines(inner, depth + 1) else listOf(
                    MarkdownBlock.Paragraph(listOf(InlineRun(inner.joinToString("\n")))),
                )
                blocks += MarkdownBlock.BlockQuote(nested)
                i = j
                continue
            }

            if (LIST_ITEM.matches(line) && (paragraph.isEmpty() || canInterruptParagraph(line))) {
                flushParagraph()
                val (list, next) = parseList(lines, i, depth)
                blocks += list
                i = next
                continue
            }

            if (i + 1 < lines.size && line.contains('|') && TABLE_DELIMITER.matches(lines[i + 1])) {
                val header = splitRow(line)
                val delim = splitRow(lines[i + 1])
                if (header.isNotEmpty() && header.size == delim.size) {
                    flushParagraph()
                    val alignments = delim.map { cell ->
                        val c = cell.trim()
                        when {
                            c.startsWith(":") && c.endsWith(":") -> TableAlign.CENTER
                            c.endsWith(":") -> TableAlign.END
                            else -> TableAlign.START
                        }
                    }
                    val rows = ArrayList<List<List<InlineRun>>>()
                    var j = i + 2
                    while (j < lines.size && lines[j].isNotBlank() && lines[j].contains('|')) {
                        val cells = splitRow(lines[j])
                        rows += List(header.size) { idx -> InlineParser.parse(cells.getOrElse(idx) { "" }.trim()) }
                        j++
                    }
                    blocks += MarkdownBlock.Table(
                        header = header.map { InlineParser.parse(it.trim()) },
                        rows = rows,
                        alignments = alignments,
                    )
                    i = j
                    continue
                }
            }

            paragraph += line
            i++
        }
        flushParagraph()
        return blocks
    }

    private fun canInterruptParagraph(line: String): Boolean {
        // Like CommonMark: only bullets or "1." can interrupt a paragraph, so
        // "in 2024. we" style wrapped prose doesn't become a list.
        val m = LIST_ITEM_PARTS.matchEntire(line) ?: return false
        val marker = m.groupValues[2]
        return marker.first() in "-*+" || marker.dropLast(1) == "1"
    }

    private class ItemBuilder(val firstLine: String, val contentIndent: Int) {
        val textLines = arrayListOf(firstLine)
        val subLines = ArrayList<String>()
        var sawBlank = false
    }

    private fun parseList(lines: List<String>, start: Int, depth: Int): Pair<MarkdownBlock, Int> {
        val first = LIST_ITEM_PARTS.matchEntire(lines[start])!!
        val baseIndent = first.groupValues[1].length
        val ordered = first.groupValues[2].first().isDigit()
        val startNumber = if (ordered) first.groupValues[2].dropLast(1).toIntOrNull() ?: 1 else 1
        val items = ArrayList<ItemBuilder>()
        var i = start
        while (i < lines.size) {
            val line = lines[i]
            if (line.isBlank()) {
                // Continue only if the next non-blank line still belongs to this list.
                var k = i + 1
                while (k < lines.size && lines[k].isBlank()) k++
                if (k >= lines.size) break
                val next = lines[k]
                val nm = LIST_ITEM_PARTS.matchEntire(next)
                val nextIndent = leadingSpaces(next)
                val belongs = (nm != null && nextIndent >= baseIndent && nextIndent < baseIndent + 2 &&
                    nm.groupValues[2].first().isDigit() == ordered) ||
                    (items.isNotEmpty() && nextIndent >= items.last().contentIndent)
                if (!belongs) break
                items.lastOrNull()?.let {
                    it.sawBlank = true
                    if (nextIndent >= it.contentIndent) it.subLines += ""
                }
                i = k
                continue
            }
            val indent = leadingSpaces(line)
            val m = LIST_ITEM_PARTS.matchEntire(line)
            val current = items.lastOrNull()
            if (m != null && indent < baseIndent + 2 && indent >= baseIndent - 1) {
                if (m.groupValues[2].first().isDigit() != ordered) break
                val marker = m.groupValues[1].length + m.groupValues[2].length
                val contentIndent = marker + m.groupValues[3].length.coerceIn(1, 4)
                items += ItemBuilder(m.groupValues[4], contentIndent)
                i++
                continue
            }
            if (m != null && indent < baseIndent) break
            if (current == null) break
            if (indent >= current.contentIndent || (m != null && indent > baseIndent)) {
                val stripped = stripIndent(line, minOf(indent, current.contentIndent))
                if (current.subLines.isEmpty() && !current.sawBlank && !startsNewBlock(stripped)) {
                    current.textLines += stripped
                } else {
                    current.subLines += stripped
                }
                i++
                continue
            }
            // Lazy paragraph continuation (unindented text right under an item).
            if (!current.sawBlank && current.subLines.isEmpty() && !startsNewBlock(line)) {
                current.textLines += line.trim()
                i++
                continue
            }
            break
        }

        val built = items.map { builder ->
            var text = builder.textLines.joinToString("\n") { it.trim() }
            var checked: Boolean? = null
            val task = TASK_PREFIX.find(text)
            if (task != null) {
                checked = task.groupValues[1].lowercase() == "x"
                text = text.substring(task.range.last + 1)
            }
            val children = if (builder.subLines.any { it.isNotBlank() } && depth < MAX_DEPTH) {
                parseLines(builder.subLines, depth + 1)
            } else {
                emptyList()
            }
            ListItem(InlineParser.parse(text), children, checked)
        }
        val block = if (ordered) MarkdownBlock.NumberedList(startNumber, built) else MarkdownBlock.BulletList(built)
        return block to i
    }

    private fun startsNewBlock(line: String): Boolean =
        Fence.open(line) != null || ATX_HEADING.matches(line) || HR.matches(line) ||
            LIST_ITEM.matches(line) || (BLOCKQUOTE.containsMatchIn(line) && leadingSpaces(line) < 4)

    private fun splitRow(line: String): List<String> {
        var s = line.trim()
        if (s.startsWith("|")) s = s.substring(1)
        if (s.endsWith("|") && !s.endsWith("\\|")) s = s.dropLast(1)
        val cells = ArrayList<String>()
        val cell = StringBuilder()
        var inCode = false
        var idx = 0
        while (idx < s.length) {
            val c = s[idx]
            when {
                c == '\\' && idx + 1 < s.length && s[idx + 1] == '|' -> {
                    cell.append('|')
                    idx++
                }
                c == '`' -> {
                    inCode = !inCode
                    cell.append(c)
                }
                c == '|' && !inCode -> {
                    cells += cell.toString()
                    cell.setLength(0)
                }
                else -> cell.append(c)
            }
            idx++
        }
        cells += cell.toString()
        return cells
    }

    private class Fence(val char: Char, val length: Int, val indent: Int, val info: String) {
        fun closes(line: String): Boolean {
            if (leadingSpaces(line) > 3) return false
            val t = line.trim()
            if (t.length < length) return false
            return t.all { it == char }
        }

        companion object {
            fun open(line: String): Fence? {
                val m = FENCE_OPEN.matchEntire(line) ?: return null
                val marker = m.groupValues[2]
                val info = m.groupValues[3].trim()
                if (marker[0] == '`' && info.contains('`')) return null
                val lang = info.split(Regex("\\s+")).firstOrNull().orEmpty().removePrefix("{.").removeSuffix("}")
                return Fence(marker[0], marker.length, m.groupValues[1].length, lang)
            }
        }
    }

    private fun leadingSpaces(line: String): Int {
        var n = 0
        while (n < line.length && line[n] == ' ') n++
        return n
    }

    private fun stripIndent(line: String, count: Int): String {
        var n = 0
        while (n < count && n < line.length && line[n] == ' ') n++
        return line.substring(n)
    }

    private fun expandTabs(line: String): String =
        if (line.indexOf('\t') < 0) line else buildString {
            for (c in line) if (c == '\t') append("    ".substring(length % 4)) else append(c)
        }

    private val FENCE_OPEN = Regex("^( {0,3})(`{3,}|~{3,})(.*)$")
    private val ATX_HEADING = Regex("^ {0,3}(#{1,6})(?:[ \\t]+(.*))?$")
    private val ATX_CLOSING = Regex("[ \\t]+#+[ \\t]*$")
    private val HR = Regex("^ {0,3}(?:(?:\\*[ \\t]*){3,}|(?:-[ \\t]*){3,}|(?:_[ \\t]*){3,})$")
    private val SETEXT_H1 = Regex("^=+$")
    private val SETEXT_H2 = Regex("^-{2,}$")
    private val BLOCKQUOTE = Regex("^ {0,3}>")
    private val LIST_ITEM = Regex("^ *(?:[-*+]|\\d{1,9}[.)])(?:[ \\t]+.*|)$")
    private val LIST_ITEM_PARTS = Regex("^( *)([-*+]|\\d{1,9}[.)])([ \\t]+|$)(.*)$")
    private val TASK_PREFIX = Regex("^\\[([ xX])]\\s+")
    private val TABLE_DELIMITER = Regex("^ *\\|? *:?-+:? *(?:\\| *:?-+:? *)*\\|? *$")
}

/** Inline Markdown → flattened [InlineRun]s. */
object InlineParser {

    private data class Style(
        val bold: Boolean = false,
        val italic: Boolean = false,
        val strike: Boolean = false,
        val url: String? = null,
    )

    fun parse(text: String): List<InlineRun> {
        if (text.isEmpty()) return emptyList()
        val out = ArrayList<InlineRun>()
        parseInto(text, Style(), out, depth = 0)
        return merge(out)
    }

    private fun parseInto(text: String, style: Style, out: MutableList<InlineRun>, depth: Int) {
        val buf = StringBuilder()
        fun flushText() {
            if (buf.isNotEmpty()) {
                out += InlineRun(buf.toString(), style.bold, style.italic, false, style.strike, style.url)
                buf.setLength(0)
            }
        }

        var i = 0
        val n = text.length
        while (i < n) {
            val c = text[i]

            if (c == '\\' && i + 1 < n && text[i + 1] in ESCAPABLE) {
                buf.append(text[i + 1])
                i += 2
                continue
            }

            if (c == '`') {
                var ticks = 0
                while (i + ticks < n && text[i + ticks] == '`') ticks++
                val fence = "`".repeat(ticks)
                val close = findClosingTicks(text, i + ticks, ticks)
                if (close >= 0) {
                    flushText()
                    var code = text.substring(i + ticks, close)
                    if (code.length >= 2 && code.startsWith(" ") && code.endsWith(" ") && code.isNotBlank()) {
                        code = code.substring(1, code.length - 1)
                    }
                    out += InlineRun(code, style.bold, style.italic, true, style.strike, style.url)
                    i = close + ticks
                } else {
                    buf.append(fence)
                    i += ticks
                }
                continue
            }

            if (depth < 8) {
                if ((c == '*' || c == '_') && i + 1 < n && text[i + 1] == c) {
                    val delim = "$c$c"
                    if (canOpen(text, i, 2, c)) {
                        val close = findClosing(text, i + 2, delim, c)
                        if (close > i + 2) {
                            flushText()
                            parseInto(text.substring(i + 2, close), style.copy(bold = true), out, depth + 1)
                            i = close + 2
                            continue
                        }
                    }
                }
                if (c == '~' && i + 1 < n && text[i + 1] == '~') {
                    val close = text.indexOf("~~", i + 2)
                    if (close > i + 2) {
                        flushText()
                        parseInto(text.substring(i + 2, close), style.copy(strike = true), out, depth + 1)
                        i = close + 2
                        continue
                    }
                }
                if ((c == '*' || c == '_') && canOpen(text, i, 1, c)) {
                    val close = findClosing(text, i + 1, c.toString(), c)
                    if (close > i + 1) {
                        flushText()
                        parseInto(text.substring(i + 1, close), style.copy(italic = true), out, depth + 1)
                        i = close + 1
                        continue
                    }
                }
                if (c == '[') {
                    val link = parseLink(text, i)
                    if (link != null) {
                        flushText()
                        parseInto(link.label, style.copy(url = link.url), out, depth + 1)
                        i = link.end
                        continue
                    }
                }
                if (c == '<') {
                    val close = text.indexOf('>', i + 1)
                    if (close > i) {
                        val inner = text.substring(i + 1, close)
                        if (AUTOLINK.matches(inner)) {
                            flushText()
                            out += InlineRun(inner, style.bold, style.italic, false, style.strike, inner)
                            i = close + 1
                            continue
                        }
                    }
                }
                if (style.url == null && (c == 'h' || c == 'H') && (i == 0 || !text[i - 1].isLetterOrDigit()) &&
                    text.regionMatches(i, "http", 0, 4, ignoreCase = true)
                ) {
                    val m = BARE_URL.find(text, i)?.takeIf { it.range.first == i }
                    if (m != null) {
                        val url = m.value.trimEnd('.', ',', ';', ':', '!', '?', ')', '\'', '"')
                        flushText()
                        out += InlineRun(url, style.bold, style.italic, false, style.strike, url)
                        i += url.length
                        continue
                    }
                }
            }

            buf.append(c)
            i++
        }
        flushText()
    }

    private class Link(val label: String, val url: String, val end: Int)

    private fun parseLink(text: String, start: Int): Link? {
        var depth = 0
        var j = start
        while (j < text.length) {
            when (text[j]) {
                '\\' -> j++
                '[' -> depth++
                ']' -> {
                    depth--
                    if (depth == 0) break
                }
            }
            j++
        }
        if (j >= text.length || j + 1 >= text.length || text[j + 1] != '(') return null
        val close = text.indexOf(')', j + 2)
        if (close < 0) return null
        val target = text.substring(j + 2, close).trim()
        val url = target.substringBefore(' ').removePrefix("<").removeSuffix(">")
        if (url.isEmpty() || url.contains('\n')) return null
        return Link(text.substring(start + 1, j), url, close + 1)
    }

    private fun findClosingTicks(text: String, from: Int, ticks: Int): Int {
        var i = from
        while (i < text.length) {
            if (text[i] == '`') {
                var run = 0
                while (i + run < text.length && text[i + run] == '`') run++
                if (run == ticks) return i
                i += run
            } else {
                i++
            }
        }
        return -1
    }

    /** Opening delimiters must be followed by non-space; `_` must not be intraword. */
    private fun canOpen(text: String, i: Int, len: Int, c: Char): Boolean {
        val after = text.getOrNull(i + len) ?: return false
        if (after.isWhitespace()) return false
        if (c == '_') {
            val before = text.getOrNull(i - 1)
            if (before != null && before.isLetterOrDigit()) return false
        }
        return true
    }

    private fun findClosing(text: String, from: Int, delim: String, c: Char): Int {
        var i = from
        while (i < text.length) {
            val ch = text[i]
            if (ch == '\\') {
                i += 2
                continue
            }
            if (ch == '`') {
                var ticks = 0
                while (i + ticks < text.length && text[i + ticks] == '`') ticks++
                val close = findClosingTicks(text, i + ticks, ticks)
                i = if (close >= 0) close + ticks else i + ticks
                continue
            }
            if (text.startsWith(delim, i)) {
                val before = text[i - 1]
                val after = text.getOrNull(i + delim.length)
                val validClose = !before.isWhitespace() && (c != '_' || after == null || !after.isLetterOrDigit())
                // A single `*` must not close on the first half of `**`.
                val isDoubled = delim.length == 1 && after == c
                if (validClose && !isDoubled) {
                    // `***x***`: close on the last `**` of the run so the inner `*x*` stays balanced.
                    var at = i
                    if (delim.length == 2) while (text.getOrNull(at + 2) == c) at++
                    return at
                }
                if (isDoubled) {
                    // Skip a nested strong run entirely.
                    val nested = text.indexOf("$c$c", i + 2)
                    if (nested > 0) {
                        i = nested + 2
                        continue
                    }
                }
            }
            i++
        }
        return -1
    }

    private fun merge(runs: List<InlineRun>): List<InlineRun> {
        if (runs.size < 2) return runs
        val out = ArrayList<InlineRun>(runs.size)
        for (r in runs) {
            if (r.text.isEmpty()) continue
            val last = out.lastOrNull()
            if (last != null && last.sameStyle(r) && !r.code) {
                out[out.size - 1] = last.copy(text = last.text + r.text)
            } else {
                out += r
            }
        }
        return out
    }

    private const val ESCAPABLE = "\\`*_{}[]()#+-.!|~<>"
    private val AUTOLINK = Regex("^(?:https?|mailto):[^\\s<>]+$", RegexOption.IGNORE_CASE)
    private val BARE_URL = Regex("https?://[^\\s<>()\\[\\]`]+", RegexOption.IGNORE_CASE)
}

/**
 * Chunk-level parse cache. Completed chunks (everything but the trailing one
 * of a streaming message) hit the cache, so a high-TPS stream only re-parses
 * the block that is still growing.
 */
class MarkdownBlockCache(private val maxEntries: Int = 600) {
    private val cache = object : LinkedHashMap<String, List<MarkdownBlock>>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<MarkdownBlock>>?): Boolean =
            size > maxEntries
    }

    var parseCount: Int = 0
        private set

    @Synchronized
    fun parse(text: String): List<MarkdownBlock> {
        val chunks = MarkdownParser.splitChunks(text)
        if (chunks.isEmpty()) return emptyList()
        val out = ArrayList<MarkdownBlock>()
        for (chunk in chunks) {
            val blocks = cache[chunk] ?: MarkdownParser.parse(chunk).also {
                parseCount++
                cache[chunk] = it
            }
            out += blocks
        }
        return mergeAdjacentLists(out)
    }

    /** Re-join lists that were split into chunks by loose blank lines. */
    private fun mergeAdjacentLists(blocks: List<MarkdownBlock>): List<MarkdownBlock> {
        if (blocks.size < 2) return blocks
        val out = ArrayList<MarkdownBlock>(blocks.size)
        for (b in blocks) {
            val last = out.lastOrNull()
            when {
                last is MarkdownBlock.BulletList && b is MarkdownBlock.BulletList ->
                    out[out.size - 1] = MarkdownBlock.BulletList(last.items + b.items)
                last is MarkdownBlock.NumberedList && b is MarkdownBlock.NumberedList &&
                    b.start == last.start + last.items.size ->
                    out[out.size - 1] = MarkdownBlock.NumberedList(last.start, last.items + b.items)
                else -> out += b
            }
        }
        return out
    }
}
