package com.zlo.mobile.feature.inspector.diff

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zlo.mobile.core.ui.theme.ZloTheme

/** Lines beyond this budget are not rendered, to keep huge patches responsive on a phone. */
private const val MAX_RENDERED_LINES = 4_000

private val DiffTextStyle = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontSize = 12.sp,
    lineHeight = 17.sp,
)

/** Standalone scrollable diff for a raw patch. */
@Composable
fun UnifiedDiffView(
    patch: String,
    truncated: Boolean,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(12.dp),
) {
    val files = remember(patch) { UnifiedDiffParser.parse(patch) }
    LazyColumn(modifier = modifier, contentPadding = contentPadding) {
        unifiedDiffItems(files, truncated)
    }
}

/** Emits diff items into an existing lazy list (file headers, hunks, notices). */
fun LazyListScope.unifiedDiffItems(files: List<DiffFile>, truncated: Boolean) {
    if (files.isEmpty()) {
        item(key = "diff-empty") {
            DiffNotice(if (truncated) "Diff was truncated before any changes." else "No changes in this scope.")
        }
        return
    }
    var budget = MAX_RENDERED_LINES
    var clipped = false
    files.forEachIndexed { fileIndex, file ->
        item(key = "file-$fileIndex") { DiffFileHeader(file) }
        if (file.isBinary) {
            item(key = "file-$fileIndex-binary") { DiffNotice("Binary file — no text diff.") }
        } else if (file.hunks.isEmpty() && !clipped) {
            item(key = "file-$fileIndex-meta") { DiffNotice(fileMetaSummary(file)) }
        }
        file.hunks.forEachIndexed { hunkIndex, hunk ->
            if (budget <= 0) {
                clipped = true
                return@forEachIndexed
            }
            val shown = if (hunk.lines.size > budget) hunk.copy(lines = hunk.lines.take(budget)) else hunk
            if (shown.lines.size < hunk.lines.size) clipped = true
            budget -= shown.lines.size
            item(key = "file-$fileIndex-hunk-$hunkIndex") { DiffHunkBlock(shown) }
        }
    }
    if (clipped) {
        item(key = "diff-clipped") { DiffNotice("Diff is very large — showing the first $MAX_RENDERED_LINES lines.") }
    }
    if (truncated) {
        item(key = "diff-truncated") {
            DiffNotice("Patch truncated by the server. Open the thread on desktop for the full diff.")
        }
    }
}

private fun fileMetaSummary(file: DiffFile): String = when {
    file.isRename -> "Renamed without content changes."
    file.isNew -> "New empty file."
    file.isDeleted -> "File deleted."
    else -> "Mode or metadata change only."
}

@Composable
private fun DiffFileHeader(file: DiffFile) {
    val colors = ZloTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 10.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = file.displayPath,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
            fontWeight = FontWeight.SemiBold,
            color = colors.textPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (file.additions > 0) {
            Text("+${file.additions}", style = MaterialTheme.typography.labelSmall, color = colors.diffAdded)
        }
        if (file.deletions > 0) {
            Text("−${file.deletions}", style = MaterialTheme.typography.labelSmall, color = colors.diffRemoved)
        }
    }
}

@Composable
private fun DiffHunkBlock(hunk: DiffHunk) {
    val colors = ZloTheme.colors
    val shape = RoundedCornerShape(10.dp)
    val digits = remember(hunk) {
        val maxNo = maxOf(hunk.oldStart + hunk.oldCount, hunk.newStart + hunk.newCount)
        maxNo.toString().length.coerceAtLeast(2)
    }
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
            .clip(shape)
            .background(colors.codeBg)
            .border(0.5.dp, colors.hairline, shape),
    ) {
        val viewport = maxWidth
        Column(
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .widthIn(min = viewport)
                .width(IntrinsicSize.Max)
                .padding(vertical = 4.dp),
        ) {
            Text(
                text = hunk.header + if (hunk.incomplete) "  (incomplete)" else "",
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.surfaceElevated)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                style = DiffTextStyle,
                color = colors.textTertiary,
                maxLines = 1,
                softWrap = false,
            )
            hunk.lines.forEach { line -> DiffLineRow(line, digits) }
        }
    }
}

@Composable
private fun DiffLineRow(line: DiffLine, digits: Int) {
    val colors = ZloTheme.colors
    val (bg, fg, sign) = when (line.type) {
        DiffLineType.Added -> Triple(colors.diffAddedBg, colors.diffAdded, "+")
        DiffLineType.Removed -> Triple(colors.diffRemovedBg, colors.diffRemoved, "−")
        DiffLineType.Context -> Triple(Color.Transparent, colors.textPrimary, " ")
        DiffLineType.Meta -> Triple(Color.Transparent, colors.textTertiary, " ")
    }
    val gutterWidth = (digits * 7 + 8).dp
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(bg),
    ) {
        GutterNumber(line.oldLineNumber, gutterWidth)
        GutterNumber(line.newLineNumber, gutterWidth)
        Text(
            text = sign,
            modifier = Modifier.padding(horizontal = 4.dp),
            style = DiffTextStyle,
            color = fg,
        )
        Text(
            text = line.content.replace("\t", "    "),
            modifier = Modifier.padding(end = 12.dp),
            style = DiffTextStyle,
            color = if (line.type == DiffLineType.Context) colors.textPrimary else fg,
            softWrap = false,
            maxLines = 1,
        )
    }
}

@Composable
private fun GutterNumber(number: Int?, width: androidx.compose.ui.unit.Dp) {
    Text(
        text = number?.toString() ?: "",
        modifier = Modifier
            .width(width)
            .padding(end = 4.dp),
        style = DiffTextStyle,
        color = ZloTheme.colors.textTertiary,
        textAlign = TextAlign.End,
        maxLines = 1,
    )
}

@Composable
private fun DiffNotice(text: String) {
    val colors = ZloTheme.colors
    Text(
        text = text,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(colors.surfaceElevated)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        style = MaterialTheme.typography.bodySmall,
        color = colors.textSecondary,
    )
}
