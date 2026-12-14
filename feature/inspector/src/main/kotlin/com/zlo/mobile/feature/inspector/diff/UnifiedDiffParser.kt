package com.zlo.mobile.feature.inspector.diff

enum class DiffLineType { Added, Removed, Context, Meta }

data class DiffLine(
    val type: DiffLineType,
    val content: String,
    val oldLineNumber: Int? = null,
    val newLineNumber: Int? = null,
)

data class DiffHunk(
    val header: String,
    val oldStart: Int,
    val oldCount: Int,
    val newStart: Int,
    val newCount: Int,
    val section: String?,
    val lines: List<DiffLine>,
    /** True when the patch ended before the hunk's declared line counts were reached. */
    val incomplete: Boolean = false,
)

data class DiffFile(
    val oldPath: String?,
    val newPath: String?,
    val metaLines: List<String> = emptyList(),
    val hunks: List<DiffHunk> = emptyList(),
    val isBinary: Boolean = false,
) {
    val isNew: Boolean get() = oldPath == null && newPath != null
    val isDeleted: Boolean get() = newPath == null && oldPath != null
    val isRename: Boolean get() = oldPath != null && newPath != null && oldPath != newPath

    val displayPath: String
        get() = when {
            isRename -> "$oldPath → $newPath"
            else -> newPath ?: oldPath ?: "(unknown file)"
        }

    val additions: Int get() = hunks.sumOf { h -> h.lines.count { it.type == DiffLineType.Added } }
    val deletions: Int get() = hunks.sumOf { h -> h.lines.count { it.type == DiffLineType.Removed } }
}

/**
 * Parses a raw unified patch (as produced by `git diff`) into files, hunks and lines.
 *
 * Hunk bodies are consumed by their declared line counts, so a removed line whose text starts
 * with `-- ` is never confused with a `--- a/file` header. Truncated patches yield whatever
 * was parsed, with the trailing hunk marked [DiffHunk.incomplete].
 */
object UnifiedDiffParser {
    private val HUNK_HEADER = Regex("""^@@ -(\d+)(?:,(\d+))? \+(\d+)(?:,(\d+))? @@ ?(.*)$""")
    private val DIFF_GIT = Regex("""^diff --git (?:"?a/)(.+?)"? (?:"?b/)(.+?)"?$""")

    fun parse(patch: String): List<DiffFile> {
        if (patch.isBlank()) return emptyList()
        val files = mutableListOf<DiffFile>()
        var builder: FileBuilder? = null
        var hunk: HunkBuilder? = null

        fun closeHunk() {
            val h = hunk ?: return
            builder?.hunks?.add(h.build())
            hunk = null
        }

        fun closeFile() {
            closeHunk()
            builder?.let { files += it.build() }
            builder = null
        }

        for (rawLine in patch.split('\n')) {
            val line = rawLine.removeSuffix("\r")
            val current = hunk
            if (current != null && !current.isComplete) {
                if (current.consume(line)) continue
                // A line that cannot belong to the hunk ends it early (malformed / truncated).
                closeHunk()
            } else if (current != null && line.startsWith("\\")) {
                // "\ No newline at end of file" trails the final line of a hunk.
                current.lines += DiffLine(DiffLineType.Meta, line)
                continue
            } else if (current != null) {
                closeHunk()
            }

            when {
                line.startsWith("diff --git ") -> {
                    closeFile()
                    val match = DIFF_GIT.find(line)
                    builder = FileBuilder(
                        oldPath = match?.groupValues?.get(1),
                        newPath = match?.groupValues?.get(2),
                    ).also { it.meta += line }
                }

                line.startsWith("--- ") && (builder == null || builder!!.hunks.isNotEmpty() || builder!!.sawOldHeader) -> {
                    // Plain unified diff without a `diff --git` preamble: each `---` starts a file.
                    closeFile()
                    builder = FileBuilder(null, null).also { it.applyOldHeader(line) }
                }

                line.startsWith("--- ") -> builder!!.applyOldHeader(line)

                line.startsWith("+++ ") && builder != null -> builder!!.applyNewHeader(line)

                line.startsWith("@@") -> {
                    val match = HUNK_HEADER.find(line)
                    if (match == null) {
                        builder?.meta?.add(line)
                    } else {
                        val fb = builder ?: FileBuilder(null, null).also { builder = it }
                        val (oldStart, oldCount, newStart, newCount, section) = match.destructured
                        hunk = HunkBuilder(
                            header = line,
                            oldStart = oldStart.toInt(),
                            oldCount = oldCount.ifEmpty { "1" }.toInt(),
                            newStart = newStart.toInt(),
                            newCount = newCount.ifEmpty { "1" }.toInt(),
                            section = section.trim().ifEmpty { null },
                        )
                    }
                }

                builder != null -> {
                    val fb = builder!!
                    when {
                        line.startsWith("new file mode") -> fb.isNew = true
                        line.startsWith("deleted file mode") -> fb.isDeleted = true
                        line.startsWith("rename from ") -> fb.oldPath = line.removePrefix("rename from ")
                        line.startsWith("rename to ") -> fb.newPath = line.removePrefix("rename to ")
                        line.startsWith("Binary files ") || line == "GIT binary patch" -> fb.isBinary = true
                    }
                    if (line.isNotEmpty()) fb.meta += line
                }

                else -> Unit // Preamble noise before the first file is ignored.
            }
        }
        closeFile()
        return files
    }

    private class FileBuilder(var oldPath: String?, var newPath: String?) {
        val meta = mutableListOf<String>()
        val hunks = mutableListOf<DiffHunk>()
        var isNew = false
        var isDeleted = false
        var isBinary = false
        var sawOldHeader = false

        fun applyOldHeader(line: String) {
            sawOldHeader = true
            val path = headerPath(line.removePrefix("--- "))
            if (path == null) isNew = true else oldPath = path.removePrefix("a/")
        }

        fun applyNewHeader(line: String) {
            val path = headerPath(line.removePrefix("+++ "))
            if (path == null) isDeleted = true else newPath = path.removePrefix("b/")
        }

        private fun headerPath(raw: String): String? {
            val trimmed = raw.substringBefore('\t').trim().removeSurrounding("\"")
            return if (trimmed == "/dev/null") null else trimmed
        }

        fun build() = DiffFile(
            oldPath = if (isNew) null else oldPath,
            newPath = if (isDeleted) null else newPath,
            metaLines = meta.toList(),
            hunks = hunks.toList(),
            isBinary = isBinary,
        )
    }

    private class HunkBuilder(
        val header: String,
        val oldStart: Int,
        val oldCount: Int,
        val newStart: Int,
        val newCount: Int,
        val section: String?,
    ) {
        val lines = mutableListOf<DiffLine>()
        private var oldSeen = 0
        private var newSeen = 0

        val isComplete: Boolean get() = oldSeen >= oldCount && newSeen >= newCount

        /** Returns false when [line] cannot be part of this hunk body. */
        fun consume(line: String): Boolean {
            val first = line.firstOrNull()
            when {
                first == '+' && newSeen < newCount -> {
                    lines += DiffLine(DiffLineType.Added, line.substring(1), newLineNumber = newStart + newSeen)
                    newSeen++
                }

                first == '-' && oldSeen < oldCount -> {
                    lines += DiffLine(DiffLineType.Removed, line.substring(1), oldLineNumber = oldStart + oldSeen)
                    oldSeen++
                }

                // Some tools strip the single space from blank context lines.
                (first == ' ' || first == null) && oldSeen < oldCount && newSeen < newCount -> {
                    lines += DiffLine(
                        DiffLineType.Context,
                        if (first == null) "" else line.substring(1),
                        oldLineNumber = oldStart + oldSeen,
                        newLineNumber = newStart + newSeen,
                    )
                    oldSeen++
                    newSeen++
                }

                first == '\\' -> lines += DiffLine(DiffLineType.Meta, line)
                else -> return false
            }
            return true
        }

        fun build() = DiffHunk(
            header = header,
            oldStart = oldStart,
            oldCount = oldCount,
            newStart = newStart,
            newCount = newCount,
            section = section,
            lines = lines.toList(),
            incomplete = !isComplete,
        )
    }
}
