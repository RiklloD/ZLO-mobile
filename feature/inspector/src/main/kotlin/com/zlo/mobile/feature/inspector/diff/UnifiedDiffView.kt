package com.zlo.mobile.feature.inspector.diff

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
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
    lineHeight = 19.sp,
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
            val count = minOf(budget, hunk.lines.size)
            if (count < hunk.lines.size) clipped = true
            budget -= count
            val prefix = "file-$fileIndex-hunk-$hunkIndex"
            item(key = prefix) {
                Text(hunk.header + if (hunk.incomplete) "  (incomplete)" else "",
                    Modifier.fillMaxWidth().background(ZloTheme.colors.surfaceElevated).padding(8.dp),
                    style = DiffTextStyle, color = ZloTheme.colors.textSecondary)
            }
            val digits = maxOf(hunk.oldStart + hunk.oldCount, hunk.newStart + hunk.newCount).toString().length
            items(count, key = { "$prefix-$it" }) { DiffLineRow(hunk.lines[it], digits) }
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
private fun DiffLineRow(line: DiffLine, digits: Int) {
    val colors = ZloTheme.colors
    val (bg, fg, sign) = when (line.type) {
        DiffLineType.Added -> Triple(colors.diffAddedBg, colors.diffAdded, "+")
        DiffLineType.Removed -> Triple(colors.diffRemovedBg, colors.diffRemoved, "−")
        DiffLineType.Context -> Triple(Color.Transparent, colors.textPrimary, " ")
        DiffLineType.Meta -> Triple(Color.Transparent, colors.textTertiary, " ")
    }
    val gutterWidth = with(LocalDensity.current) { (digits * 8).sp.toDp() + 8.dp }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(bg),
    ) {
        GutterNumber(line.newLineNumber ?: line.oldLineNumber, gutterWidth)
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
            color = lerp(colors.textPrimary, fg, .55f),
            softWrap = true,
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
        color = ZloTheme.colors.textSecondary,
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
