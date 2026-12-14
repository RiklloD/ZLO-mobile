package com.zlo.mobile.feature.inspector.diff

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UnifiedDiffParserTest {

    private val multiFile = """
        diff --git a/core/net/ZloSseClient.kt b/core/net/ZloSseClient.kt
        index 1234567..89abcde 100644
        --- a/core/net/ZloSseClient.kt
        +++ b/core/net/ZloSseClient.kt
        @@ -40,5 +40,6 @@ class ZloSseClient {
             fun connect(threadId: String) {
        -        val timeout = 10_000L
        +        val timeout = 60_000L
        +        sendAuthorizationHeaderOnly()
             }

             fun close() = Unit
        @@ -90,3 +91,2 @@ fun backoff() {
         val a = 1
        -val b = 2
         val c = 3
        diff --git a/docs/NEW.md b/docs/NEW.md
        new file mode 100644
        index 0000000..e69de29
        --- /dev/null
        +++ b/docs/NEW.md
        @@ -0,0 +1,2 @@
        +# New
        +hello
        diff --git a/old.txt b/old.txt
        deleted file mode 100644
        --- a/old.txt
        +++ /dev/null
        @@ -1 +0,0 @@
        -bye
        \ No newline at end of file
    """.trimIndent()

    @Test
    fun emptyPatchYieldsNoFiles() {
        assertTrue(UnifiedDiffParser.parse("").isEmpty())
        assertTrue(UnifiedDiffParser.parse("   \n\n").isEmpty())
    }

    @Test
    fun splitsMultiFilePatch() {
        val files = UnifiedDiffParser.parse(multiFile)
        assertEquals(3, files.size)
        assertEquals("core/net/ZloSseClient.kt", files[0].newPath)
        assertEquals("core/net/ZloSseClient.kt", files[0].oldPath)
        assertEquals(2, files[0].hunks.size)

        assertTrue(files[1].isNew)
        assertNull(files[1].oldPath)
        assertEquals("docs/NEW.md", files[1].displayPath)
        assertEquals(2, files[1].additions)

        assertTrue(files[2].isDeleted)
        assertEquals("old.txt", files[2].displayPath)
        assertEquals(1, files[2].deletions)
        assertEquals(DiffLineType.Meta, files[2].hunks.single().lines.last().type)
    }

    @Test
    fun parsesHunkHeaders() {
        val hunks = UnifiedDiffParser.parse(multiFile)[0].hunks
        val first = hunks[0]
        assertEquals(40, first.oldStart)
        assertEquals(5, first.oldCount)
        assertEquals(40, first.newStart)
        assertEquals(6, first.newCount)
        assertEquals("class ZloSseClient {", first.section)
        assertFalse(first.incomplete)

        // Omitted counts default to 1.
        val deleted = UnifiedDiffParser.parse(multiFile)[2].hunks.single()
        assertEquals(1, deleted.oldStart)
        assertEquals(1, deleted.oldCount)
        assertEquals(0, deleted.newCount)
    }

    @Test
    fun assignsOldAndNewLineNumbers() {
        val lines = UnifiedDiffParser.parse(multiFile)[0].hunks[0].lines
        assertEquals(7, lines.size)

        val ctx = lines[0]
        assertEquals(DiffLineType.Context, ctx.type)
        assertEquals(40, ctx.oldLineNumber)
        assertEquals(40, ctx.newLineNumber)

        val removed = lines[1]
        assertEquals(DiffLineType.Removed, removed.type)
        assertEquals("        val timeout = 10_000L", removed.content)
        assertEquals(41, removed.oldLineNumber)
        assertNull(removed.newLineNumber)

        val added1 = lines[2]
        assertEquals(DiffLineType.Added, added1.type)
        assertNull(added1.oldLineNumber)
        assertEquals(41, added1.newLineNumber)
        assertEquals(42, lines[3].newLineNumber)

        val closing = lines[4]
        assertEquals(DiffLineType.Context, closing.type)
        assertEquals(42, closing.oldLineNumber)
        assertEquals(43, closing.newLineNumber)

        // Blank context line (space stripped by trimIndent) still counts.
        assertEquals(DiffLineType.Context, lines[5].type)
        assertEquals("", lines[5].content)
        assertEquals(44, lines[6].oldLineNumber)
        assertEquals(45, lines[6].newLineNumber)

        val second = UnifiedDiffParser.parse(multiFile)[0].hunks[1].lines
        assertEquals(listOf(90, 91, 92), second.mapNotNull { it.oldLineNumber })
        assertEquals(listOf(91, 92), second.mapNotNull { it.newLineNumber })
    }

    @Test
    fun removedLineThatLooksLikeHeaderStaysInHunk() {
        val patch = """
            --- a/notes.md
            +++ b/notes.md
            @@ -1,2 +1,2 @@
            --- old separator
            ++++ new separator
             tail
        """.trimIndent()
        val file = UnifiedDiffParser.parse(patch).single()
        assertEquals("notes.md", file.newPath)
        val lines = file.hunks.single().lines
        assertEquals(DiffLineType.Removed, lines[0].type)
        assertEquals("-- old separator", lines[0].content)
        assertEquals(DiffLineType.Added, lines[1].type)
        assertEquals("+++ new separator", lines[1].content)
        assertEquals(DiffLineType.Context, lines[2].type)
    }

    @Test
    fun plainUnifiedDiffWithoutGitPreambleSplitsFiles() {
        val patch = """
            --- a/one.txt
            +++ b/one.txt
            @@ -1 +1 @@
            -a
            +b
            --- a/two.txt
            +++ b/two.txt
            @@ -3 +3 @@
            -c
            +d
        """.trimIndent()
        val files = UnifiedDiffParser.parse(patch)
        assertEquals(listOf("one.txt", "two.txt"), files.map { it.displayPath })
        assertEquals(3, files[1].hunks.single().lines.first().oldLineNumber)
    }

    @Test
    fun truncatedPatchKeepsPartialHunk() {
        val truncated = multiFile.lines().take(9).joinToString("\n")
        val files = UnifiedDiffParser.parse(truncated)
        assertEquals(1, files.size)
        val hunk = files.single().hunks.single()
        assertTrue(hunk.incomplete)
        assertEquals(4, hunk.lines.size)
        assertEquals(DiffLineType.Added, hunk.lines.last().type)
    }

    @Test
    fun handlesRenamesBinaryAndCrlf() {
        val patch = listOf(
            "diff --git a/src/Old.kt b/src/New.kt",
            "similarity index 100%",
            "rename from src/Old.kt",
            "rename to src/New.kt",
            "diff --git a/logo.png b/logo.png",
            "index 111..222 100644",
            "Binary files a/logo.png and b/logo.png differ",
        ).joinToString("\r\n")
        val files = UnifiedDiffParser.parse(patch)
        assertEquals(2, files.size)
        assertTrue(files[0].isRename)
        assertEquals("src/Old.kt → src/New.kt", files[0].displayPath)
        assertTrue(files[1].isBinary)
        assertTrue(files[1].hunks.isEmpty())
        assertEquals("logo.png", files[1].displayPath)
    }
}
