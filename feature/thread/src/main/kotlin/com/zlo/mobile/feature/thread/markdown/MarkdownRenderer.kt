package com.zlo.mobile.feature.thread.markdown

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.toClipEntry
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zlo.mobile.core.ui.theme.GeistMono
import com.zlo.mobile.core.ui.theme.ZloTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun MarkdownContent(
    blocks: List<MarkdownBlock>,
    modifier: Modifier = Modifier,
    color: Color = ZloTheme.colors.textPrimary,
    baseStyle: TextStyle = MaterialTheme.typography.bodyLarge.copy(lineHeight = 25.sp),
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        blocks.forEach { block -> MarkdownBlockView(block, color, baseStyle) }
    }
}

@Composable
private fun MarkdownBlockView(block: MarkdownBlock, color: Color, baseStyle: TextStyle) {
    val colors = ZloTheme.colors
    when (block) {
        is MarkdownBlock.Heading -> {
            val style = when (block.level) {
                1 -> MaterialTheme.typography.headlineSmall
                2 -> MaterialTheme.typography.titleLarge
                3 -> MaterialTheme.typography.titleMedium
                else -> MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
            }
            InlineText(block.inlines, style, color, modifier = Modifier.padding(top = if (block.level <= 2) 4.dp else 0.dp))
        }
        is MarkdownBlock.Paragraph -> InlineText(block.inlines, baseStyle, color)
        is MarkdownBlock.CodeBlock -> CodeBlockView(block.language, block.code, block.isClosed)
        is MarkdownBlock.BulletList -> ListView(block.items, ordered = false, start = 1, color = color, baseStyle = baseStyle)
        is MarkdownBlock.NumberedList -> ListView(block.items, ordered = true, start = block.start, color = color, baseStyle = baseStyle)
        is MarkdownBlock.BlockQuote -> Row(Modifier.height(IntrinsicSize.Min)) {
            Box(
                Modifier
                    .width(3.dp)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(2.dp))
                    .background(colors.hairline),
            )
            Spacer(Modifier.width(10.dp))
            MarkdownContent(block.blocks, color = colors.textSecondary, baseStyle = baseStyle)
        }
        MarkdownBlock.HorizontalRule -> HorizontalDivider(thickness = 0.5.dp, color = colors.hairline)
        is MarkdownBlock.Table -> TableView(block, color)
    }
}

@Composable
private fun ListView(items: List<ListItem>, ordered: Boolean, start: Int, color: Color, baseStyle: TextStyle) {
    val colors = ZloTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        items.forEachIndexed { index, item ->
            Row {
                val markerWidth = if (ordered) 26.dp else 16.dp
                Box(Modifier.width(markerWidth), contentAlignment = Alignment.TopStart) {
                    when {
                        item.checked != null -> Icon(
                            imageVector = if (item.checked) Icons.Outlined.CheckBox else Icons.Outlined.CheckBoxOutlineBlank,
                            contentDescription = if (item.checked) "Done" else "Not done",
                            tint = if (item.checked) colors.statusDone else colors.textSecondary,
                            modifier = Modifier.padding(top = 3.dp).size(14.dp),
                        )
                        ordered -> Text("${start + index}.", style = baseStyle, color = colors.textSecondary)
                        else -> Text("•", style = baseStyle, color = colors.textSecondary)
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (item.inlines.isNotEmpty()) InlineText(item.inlines, baseStyle, color)
                    item.children.forEach { child -> MarkdownBlockView(child, color, baseStyle) }
                }
            }
        }
    }
}

@Composable
private fun TableView(table: MarkdownBlock.Table, color: Color) {
    val colors = ZloTheme.colors
    val columnWidths = remember(table) {
        table.header.indices.map { col ->
            val longest = (listOf(table.header[col]) + table.rows.map { it.getOrElse(col) { emptyList() } })
                .maxOf { it.plainText().length }
            (longest * 8 + 24).coerceIn(64, 240).dp
        }
    }
    Box(
        Modifier
            .clip(RoundedCornerShape(10.dp))
            .border(0.5.dp, colors.hairline, RoundedCornerShape(10.dp))
            .horizontalScroll(rememberScrollState()),
    ) {
        Column {
            Row(Modifier.background(colors.surfaceElevated)) {
                table.header.forEachIndexed { i, cell ->
                    TableCell(cell, columnWidths[i], table.alignments.getOrNull(i), color, header = true)
                }
            }
            table.rows.forEach { row ->
                HorizontalDivider(thickness = 0.5.dp, color = colors.hairline, modifier = Modifier.width(columnWidths.fold(0.dp) { a, b -> a + b }))
                Row {
                    row.forEachIndexed { i, cell ->
                        TableCell(cell, columnWidths.getOrElse(i) { 96.dp }, table.alignments.getOrNull(i), color, header = false)
                    }
                }
            }
        }
    }
}

@Composable
private fun TableCell(cell: List<InlineRun>, width: androidx.compose.ui.unit.Dp, align: TableAlign?, color: Color, header: Boolean) {
    val style = MaterialTheme.typography.bodyMedium.copy(
        fontWeight = if (header) FontWeight.SemiBold else FontWeight.Normal,
        textAlign = when (align) {
            TableAlign.CENTER -> TextAlign.Center
            TableAlign.END -> TextAlign.End
            else -> TextAlign.Start
        },
    )
    InlineText(cell, style, color, modifier = Modifier.width(width).padding(horizontal = 10.dp, vertical = 7.dp))
}

@Composable
fun InlineText(runs: List<InlineRun>, style: TextStyle, color: Color, modifier: Modifier = Modifier) {
    val colors = ZloTheme.colors
    val linkColor = MaterialTheme.colorScheme.primary
    val annotated = remember(runs, linkColor, colors.codeBg) { runs.toAnnotatedString(linkColor, colors.codeBg) }
    Text(text = annotated, style = style, color = color, modifier = modifier)
}

fun List<InlineRun>.toAnnotatedString(linkColor: Color, codeBg: Color): AnnotatedString = buildAnnotatedString {
    for (run in this@toAnnotatedString) {
        val style = SpanStyle(
            fontWeight = if (run.bold) FontWeight.SemiBold else null,
            fontStyle = if (run.italic) FontStyle.Italic else null,
            fontFamily = if (run.code) GeistMono else null,
            fontSize = if (run.code) 13.sp else androidx.compose.ui.unit.TextUnit.Unspecified,
            background = if (run.code) codeBg else Color.Unspecified,
            textDecoration = if (run.strike) TextDecoration.LineThrough else null,
        )
        val url = run.url
        if (url != null) {
            withLink(
                LinkAnnotation.Url(
                    url,
                    TextLinkStyles(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)),
                ),
            ) { withStyle(style) { append(run.text) } }
        } else {
            withStyle(style) { append(run.text) }
        }
    }
}

// ------------------------------------------------------------------ code

private data class SyntaxPalette(val keyword: Color, val string: Color, val comment: Color, val number: Color, val plain: Color)

private val DarkSyntax = SyntaxPalette(
    keyword = Color(0xFFC792EA),
    string = Color(0xFFA5D6A7),
    comment = Color(0xFF9AA2B1),
    number = Color(0xFFF2B880),
    plain = Color(0xFFD7DEE9),
)
private val LightSyntax = SyntaxPalette(
    keyword = Color(0xFF7C3AED),
    string = Color(0xFF15803D),
    comment = Color(0xFF596576),
    number = Color(0xFFB45309),
    plain = Color(0xFF1E293B),
)

fun highlightCode(code: String, language: String?, keyword: Color, string: Color, comment: Color, number: Color): AnnotatedString {
    val tokens = SyntaxHighlighter.tokenize(code, language)
    if (tokens.isEmpty()) return AnnotatedString(code)
    return buildAnnotatedString {
        append(code)
        for (t in tokens) {
            val color = when (t.kind) {
                TokenKind.KEYWORD -> keyword
                TokenKind.STRING -> string
                TokenKind.COMMENT -> comment
                TokenKind.NUMBER -> number
            }
            addStyle(
                SpanStyle(color = color, fontStyle = if (t.kind == TokenKind.COMMENT) FontStyle.Italic else null),
                t.start,
                t.end,
            )
        }
    }
}

@Composable
fun CodeBlockView(language: String?, code: String, isClosed: Boolean = true, modifier: Modifier = Modifier) {
    val colors = ZloTheme.colors
    val palette = if (colors.codeBg.luminance() < 0.5f) DarkSyntax else LightSyntax
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1_600)
            copied = false
        }
    }
    // Re-tint only when the fence content changes (completed blocks are stable).
    val highlighted = remember(code, language, palette) {
        highlightCode(code, language, palette.keyword, palette.string, palette.comment, palette.number)
    }
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.codeBg)
            .border(0.5.dp, colors.hairline, RoundedCornerShape(12.dp)),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = language?.lowercase() ?: "code",
                style = MaterialTheme.typography.labelSmall,
                color = colors.textSecondary,
                modifier = Modifier.weight(1f),
            )
            if (!isClosed) {
                Text("streaming…", style = MaterialTheme.typography.labelSmall, color = colors.statusWorking)
                Spacer(Modifier.width(8.dp))
            }
            Row(
                Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(enabled = code.isNotEmpty()) {
                        scope.launch {
                            clipboard.setClipEntry(android.content.ClipData.newPlainText("code", code).toClipEntry())
                        }
                        copied = true
                    }
                    .heightIn(min = 48.dp).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AnimatedContent(
                    targetState = copied,
                    transitionSpec = { fadeIn() togetherWith fadeOut() },
                    label = "copy",
                ) { isCopied ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = if (isCopied) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                            contentDescription = null,
                            tint = if (isCopied) colors.statusDone else colors.textSecondary,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = if (isCopied) "Copied" else "Copy",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isCopied) colors.statusDone else colors.textSecondary,
                        )
                    }
                }
            }
        }
        HorizontalDivider(thickness = 0.5.dp, color = colors.hairline)
        // Horizontal scroll only: vertical gestures pass through to the transcript.
        SelectionContainer {
            Text(
                text = highlighted,
                style = TextStyle(fontFamily = GeistMono, fontSize = 13.sp, lineHeight = 20.sp),
                color = palette.plain,
                softWrap = false,
                modifier = Modifier
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .widthIn(min = 120.dp),
            )
        }
    }
}
