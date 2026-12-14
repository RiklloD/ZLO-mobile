package com.zlo.mobile.feature.thread.markdown

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownParserTest {

    private fun parse(s: String) = MarkdownParser.parse(s)

    @Test
    fun headingsAtxAndSetext() {
        val blocks = parse("# One\n## Two ##\n###### Six\n\nTitle\n=====\n\nSub\n---")
        assertEquals(
            listOf(1 to "One", 2 to "Two", 6 to "Six", 1 to "Title", 2 to "Sub"),
            blocks.map { (it as MarkdownBlock.Heading).let { h -> h.level to h.inlines.plainText() } },
        )
        // `#hashtag` without a space is not a heading.
        assertTrue(parse("#hashtag").single() is MarkdownBlock.Paragraph)
    }

    @Test
    fun fencedCodeBlockWithLanguageKeepsContentVerbatim() {
        val src = "Intro\n```kotlin\nval x = 1\n\n  // **not bold**\n```\nAfter"
        val blocks = parse(src)
        assertEquals(3, blocks.size)
        val code = blocks[1] as MarkdownBlock.CodeBlock
        assertEquals("kotlin", code.language)
        assertEquals("val x = 1\n\n  // **not bold**", code.code)
        assertTrue(code.isClosed)
        assertEquals("After", (blocks[2] as MarkdownBlock.Paragraph).inlines.plainText())
    }

    @Test
    fun tildeFenceAndLongerBacktickFence() {
        val blocks = parse("~~~\nplain\n~~~\n\n````md\n```\ninner\n```\n````")
        val a = blocks[0] as MarkdownBlock.CodeBlock
        assertNull(a.language)
        assertEquals("plain", a.code)
        val b = blocks[1] as MarkdownBlock.CodeBlock
        assertEquals("md", b.language)
        assertEquals("```\ninner\n```", b.code)
    }

    @Test
    fun streamingIncompleteFenceIsResilient() {
        val partial = "Here you go:\n\n```python\ndef f():\n    return 1\n\n# still typing"
        val blocks = parse(partial)
        val code = blocks.last() as MarkdownBlock.CodeBlock
        assertFalse(code.isClosed)
        assertEquals("python", code.language)
        assertEquals("def f():\n    return 1\n\n# still typing", code.code)

        // Chunking keeps the open fence together even across blank lines.
        val chunks = MarkdownParser.splitChunks(partial)
        assertEquals(2, chunks.size)
        assertTrue(chunks[1].startsWith("```python"))

        // A lone opening fence with nothing yet, and a bare backtick run, never crash.
        assertEquals(MarkdownBlock.CodeBlock("js", "", isClosed = false), parse("```js").single())
        assertTrue(parse("`` ` unclosed").single() is MarkdownBlock.Paragraph)
    }

    @Test
    fun nestedBulletAndNumberedLists() {
        val src = """
            - one
            - two
              - two.a
              - two.b
                1. deep
            - three
              continued
        """.trimIndent()
        val list = parse(src).single() as MarkdownBlock.BulletList
        assertEquals(listOf("one", "two", "three\ncontinued"), list.items.map { it.inlines.plainText() })
        val nested = list.items[1].children.single() as MarkdownBlock.BulletList
        assertEquals(listOf("two.a", "two.b"), nested.items.map { it.inlines.plainText() })
        val deep = nested.items[1].children.single() as MarkdownBlock.NumberedList
        assertEquals("deep", deep.items.single().inlines.plainText())

        val numbered = parse("3. c\n4. d\n\n5. e").single() as MarkdownBlock.NumberedList
        assertEquals(3, numbered.start)
        assertEquals(listOf("c", "d", "e"), numbered.items.map { it.inlines.plainText() })
    }

    @Test
    fun taskListItemsAndListAfterParagraph() {
        val blocks = parse("Todo:\n- [x] done\n- [ ] open")
        assertTrue(blocks[0] is MarkdownBlock.Paragraph)
        val list = blocks[1] as MarkdownBlock.BulletList
        assertEquals(listOf(true, false), list.items.map { it.checked })
        assertEquals("done", list.items[0].inlines.plainText())
        // Wrapped prose with "2024." does not become a list.
        assertEquals(1, parse("Released in\n2024. It was great").size)
    }

    @Test
    fun inlineBoldItalicCodeLinksAndStrike() {
        val runs = InlineParser.parse("A **bold** and *it* plus `co*de*` see [docs](https://x.dev) ~~gone~~")
        assertEquals("A bold and it plus co*de* see docs gone", runs.plainText())
        assertTrue(runs.first { it.text == "bold" }.bold)
        assertTrue(runs.first { it.text == "it" }.italic)
        val code = runs.first { it.code }
        assertEquals("co*de*", code.text)
        assertEquals("https://x.dev", runs.first { it.text == "docs" }.url)
        assertTrue(runs.first { it.text == "gone" }.strike)
    }

    @Test
    fun inlineEdgeCases() {
        // snake_case is not italic; unmatched markers stay literal.
        assertEquals(listOf(InlineRun("read_file and file_name")), InlineParser.parse("read_file and file_name"))
        assertEquals("2 * 3 * 4", InlineParser.parse("2 * 3 * 4").plainText())
        assertTrue(InlineParser.parse("2 * 3 * 4").none { it.italic })
        assertEquals("**unclosed", InlineParser.parse("**unclosed").plainText())
        // Triple emphasis and nesting.
        val triple = InlineParser.parse("***both***").single()
        assertTrue(triple.bold && triple.italic)
        val nested = InlineParser.parse("**bold *and italic***")
        assertTrue(nested.first { it.text == "and italic" }.let { it.bold && it.italic })
        // Escapes and bare URLs.
        assertEquals("*literal*", InlineParser.parse("\\*literal\\*").plainText())
        val url = InlineParser.parse("go to https://zlo.dev/a, now").first { it.url != null }
        assertEquals("https://zlo.dev/a", url.text)
    }

    @Test
    fun blockquoteNestsBlocks() {
        val quote = parse("> # Note\n> keep **this**\n>\n> - a\n> - b").single() as MarkdownBlock.BlockQuote
        assertTrue(quote.blocks[0] is MarkdownBlock.Heading)
        assertEquals("keep this", (quote.blocks[1] as MarkdownBlock.Paragraph).inlines.plainText())
        assertTrue(quote.blocks[2] is MarkdownBlock.BulletList)
    }

    @Test
    fun horizontalRuleAndTable() {
        val blocks = parse(
            "Above\n\n---\n\n| Name | Size |\n|:-----|-----:|\n| a.kt | 12 |\n| `b|c` | 3 |\n\nBelow",
        )
        assertEquals(MarkdownBlock.HorizontalRule, blocks[1])
        val table = blocks[2] as MarkdownBlock.Table
        assertEquals(listOf("Name", "Size"), table.header.map { it.plainText() })
        assertEquals(listOf(TableAlign.START, TableAlign.END), table.alignments)
        assertEquals(listOf("a.kt", "12"), table.rows[0].map { it.plainText() })
        assertEquals("b|c", table.rows[1][0].plainText())
        assertEquals("Below", (blocks[3] as MarkdownBlock.Paragraph).inlines.plainText())
    }

    @Test
    fun paragraphsKeepSingleNewlinesAsBreaks() {
        val p = parse("line one\nline two").single() as MarkdownBlock.Paragraph
        assertEquals("line one\nline two", p.inlines.plainText())
        assertTrue(parse("   \n\n ").isEmpty())
    }

    @Test
    fun cacheReusesCompletedBlocksAndMergesLooseLists() {
        val cache = MarkdownBlockCache()
        val first = cache.parse("# H\n\npara\n\n- a\n\n- b")
        assertEquals(3, first.size)
        assertEquals(2, (first[2] as MarkdownBlock.BulletList).items.size)
        val before = cache.parseCount
        cache.parse("# H\n\npara\n\n- a\n\n- b\n\nnew tail")
        assertEquals(before + 1, cache.parseCount)
    }

    @Test
    fun syntaxHighlighterTokenKinds() {
        val code = "val s = \"hi // not comment\" // real\nreturn 42"
        val tokens = SyntaxHighlighter.tokenize(code, "kotlin")
        fun textOf(kind: TokenKind) = tokens.filter { it.kind == kind }.map { code.substring(it.start, it.end) }
        assertEquals(listOf("val", "return"), textOf(TokenKind.KEYWORD))
        assertEquals(listOf("\"hi // not comment\""), textOf(TokenKind.STRING))
        assertEquals(listOf("// real"), textOf(TokenKind.COMMENT))
        assertEquals(listOf("42"), textOf(TokenKind.NUMBER))

        val py = "x = 1  # note\nprint('it''s')"
        assertEquals(listOf("# note"), SyntaxHighlighter.tokenize(py, "python").filter { it.kind == TokenKind.COMMENT }.map { py.substring(it.start, it.end) })
        // URLs in unknown languages are not comments; plain text is untouched.
        assertTrue(SyntaxHighlighter.tokenize("see https://a.b/c", null).none { it.kind == TokenKind.COMMENT })
        assertTrue(SyntaxHighlighter.tokenize("if x", "text").isEmpty())
        // Unterminated strings / comments never throw.
        SyntaxHighlighter.tokenize("\"open\n/* open", "js")
    }
}
