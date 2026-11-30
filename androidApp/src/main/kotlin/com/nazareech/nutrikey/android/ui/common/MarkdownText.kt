package com.nazareech.nutrikey.android.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * Lightweight, zero-dependency Markdown renderer built on Jetpack Compose [AnnotatedString]
 * for AI assistant messages and weekly digests, compatible with Material 3 light & dark themes.
 *
 * Supports:
 * - Headings (`#`, `##`, `###`)
 * - Bullet lists (`* `, `- `, `+ `) with nested indentation (`  * `, `    - `)
 * - Numbered lists (`1. `, `2. `) with nested indentation
 * - Horizontal rules (`---`, `***`, `___`)
 * - Inline `***bold italic***`, `**bold**`, `__bold__`, `*italic*`, `_italic_`, `` `code` ``
 * - Safe literal fallback for unclosed/malformed markers and snake_case identifiers
 */
@Composable
fun MarkdownText(
    markdown: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyLarge,
    color: Color = LocalContentColor.current,
) {
    val blocks = remember(markdown) { parseMarkdownBlocks(markdown) }
    val codeBackground = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
    val codeColor = MaterialTheme.colorScheme.onSurfaceVariant
    val dividerColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
    val heading1Style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
    val heading2Style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
    val heading3Style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)

    if (blocks.isEmpty()) {
        Text(
            text = markdown,
            style = style,
            color = color,
            modifier = modifier,
        )
        return
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        blocks.forEachIndexed { index, block ->
            val topPadding = when {
                index == 0 -> 0.dp
                block is MarkdownBlock.Heading -> 6.dp
                block is MarkdownBlock.Divider -> 4.dp
                block is MarkdownBlock.Paragraph && blocks[index - 1] !is MarkdownBlock.Heading -> 4.dp
                else -> 0.dp
            }

            when (block) {
                is MarkdownBlock.Heading -> {
                    val headingStyle = when (block.level) {
                        1 -> heading1Style
                        2 -> heading2Style
                        else -> heading3Style
                    }
                    val annotated = remember(block.text, codeBackground, codeColor) {
                        parseMarkdownInline(
                            text = block.text,
                            codeBackground = codeBackground,
                            codeColor = codeColor,
                        )
                    }
                    Text(
                        text = annotated,
                        style = headingStyle,
                        color = color,
                        modifier = Modifier.padding(top = topPadding),
                    )
                }

                is MarkdownBlock.BulletItem -> {
                    val bulletGlyph = when (block.indentLevel) {
                        0 -> "•"
                        1 -> "◦"
                        else -> "▪"
                    }
                    val annotated = remember(block.text, codeBackground, codeColor) {
                        parseMarkdownInline(
                            text = block.text,
                            codeBackground = codeBackground,
                            codeColor = codeColor,
                        )
                    }
                    Row(
                        modifier = Modifier.padding(
                            start = (block.indentLevel * 14).dp,
                            top = topPadding,
                        ),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Text(
                            text = bulletGlyph,
                            style = style,
                            color = color.copy(alpha = 0.8f),
                        )
                        Text(
                            text = annotated,
                            style = style,
                            color = color,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                    }
                }

                is MarkdownBlock.NumberedItem -> {
                    val annotated = remember(block.text, codeBackground, codeColor) {
                        parseMarkdownInline(
                            text = block.text,
                            codeBackground = codeBackground,
                            codeColor = codeColor,
                        )
                    }
                    Row(
                        modifier = Modifier.padding(
                            start = (block.indentLevel * 14).dp,
                            top = topPadding,
                        ),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Text(
                            text = "${block.number}.",
                            style = style.copy(fontWeight = FontWeight.Medium),
                            color = color.copy(alpha = 0.85f),
                        )
                        Text(
                            text = annotated,
                            style = style,
                            color = color,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                    }
                }

                is MarkdownBlock.Paragraph -> {
                    val annotated = remember(block.text, codeBackground, codeColor) {
                        parseMarkdownInline(
                            text = block.text,
                            codeBackground = codeBackground,
                            codeColor = codeColor,
                        )
                    }
                    Text(
                        text = annotated,
                        style = style,
                        color = color,
                        modifier = Modifier.padding(top = topPadding),
                    )
                }

                MarkdownBlock.Divider -> {
                    HorizontalDivider(
                        color = dividerColor,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                    )
                }
            }
        }
    }
}

internal sealed interface MarkdownBlock {
    data class Heading(val level: Int, val text: String) : MarkdownBlock
    data class BulletItem(val indentLevel: Int, val text: String) : MarkdownBlock
    data class NumberedItem(val indentLevel: Int, val number: String, val text: String) : MarkdownBlock
    data class Paragraph(val text: String) : MarkdownBlock
    data object Divider : MarkdownBlock
}

private val HEADING_REGEX = Regex("^(#{1,6})\\s+(.+?)\\s*#*$")
private val BULLET_REGEX = Regex("^([ \\t]*)[*\\-+]\\s+(.*)$")
private val NUMBERED_REGEX = Regex("^([ \\t]*)(\\d+)[.)]\\s+(.*)$")
private val HORIZONTAL_RULE_REGEX = Regex("^([-*_])(?:\\s*\\1){2,}\\s*$")

private const val MAX_INLINE_DEPTH = 6

internal fun parseMarkdownBlocks(raw: String): List<MarkdownBlock> {
    if (raw.isBlank()) return emptyList()
    val normalized = raw.replace("\r\n", "\n").replace('\r', '\n')
    val blocks = mutableListOf<MarkdownBlock>()
    val paragraphLines = mutableListOf<String>()

    fun flushParagraph() {
        if (paragraphLines.isNotEmpty()) {
            blocks += MarkdownBlock.Paragraph(paragraphLines.joinToString("\n"))
            paragraphLines.clear()
        }
    }

    for (line in normalized.split('\n')) {
        val trimmed = line.trim()
        if (trimmed.isEmpty()) {
            flushParagraph()
            continue
        }

        if (HORIZONTAL_RULE_REGEX.matches(trimmed)) {
            flushParagraph()
            blocks += MarkdownBlock.Divider
            continue
        }

        val headingMatch = HEADING_REGEX.matchEntire(trimmed)
        if (headingMatch != null) {
            flushParagraph()
            val level = headingMatch.groupValues[1].length.coerceIn(1, 3)
            val content = headingMatch.groupValues[2].trim()
            if (content.isNotEmpty()) {
                blocks += MarkdownBlock.Heading(level = level, text = content)
            }
            continue
        }

        val bulletMatch = BULLET_REGEX.matchEntire(line)
        if (bulletMatch != null) {
            flushParagraph()
            val indentLevel = computeIndentLevel(bulletMatch.groupValues[1])
            blocks += MarkdownBlock.BulletItem(
                indentLevel = indentLevel,
                text = bulletMatch.groupValues[2].trim(),
            )
            continue
        }

        val numberedMatch = NUMBERED_REGEX.matchEntire(line)
        if (numberedMatch != null) {
            flushParagraph()
            val indentLevel = computeIndentLevel(numberedMatch.groupValues[1])
            blocks += MarkdownBlock.NumberedItem(
                indentLevel = indentLevel,
                number = numberedMatch.groupValues[2],
                text = numberedMatch.groupValues[3].trim(),
            )
            continue
        }

        paragraphLines += trimmed
    }

    flushParagraph()
    return blocks
}

private fun computeIndentLevel(rawIndent: String): Int {
    var spaces = 0
    for (ch in rawIndent) {
        spaces += if (ch == '\t') 2 else 1
    }
    return (spaces / 2).coerceIn(0, 4)
}

internal fun parseMarkdownInline(
    text: String,
    codeBackground: Color = Color.Unspecified,
    codeColor: Color = Color.Unspecified,
): AnnotatedString = buildAnnotatedString {
    appendMarkdownInline(
        builder = this,
        text = text,
        codeBackground = codeBackground,
        codeColor = codeColor,
        depth = 0,
    )
}

private fun appendMarkdownInline(
    builder: AnnotatedString.Builder,
    text: String,
    codeBackground: Color,
    codeColor: Color,
    depth: Int,
) {
    if (depth > MAX_INLINE_DEPTH) {
        builder.append(text)
        return
    }

    var i = 0
    val len = text.length
    while (i < len) {
        val ch = text[i]

        // Escaped markdown syntax characters
        if (ch == '\\' && i + 1 < len && text[i + 1] in ESCAPABLE_CHARS) {
            builder.append(text[i + 1])
            i += 2
            continue
        }

        // Inline code: `code`
        if (ch == '`') {
            val close = text.indexOf('`', startIndex = i + 1)
            if (close > i + 1) {
                builder.pushStyle(
                    SpanStyle(
                        fontFamily = FontFamily.Monospace,
                        background = codeBackground,
                        color = codeColor,
                    ),
                )
                builder.append(text.substring(i + 1, close))
                builder.pop()
                i = close + 1
                continue
            }
            builder.append(ch)
            i++
            continue
        }

        // Bold + Italic: ***text*** or ___text___
        if ((text.startsWith("***", i) || (text.startsWith("___", i) && !isPrecededByWordChar(text, i))) &&
            i + 3 < len &&
            !text[i + 3].isWhitespace()
        ) {
            val delim = text.substring(i, i + 3)
            val close = findClosingMultiDelimiter(
                text = text,
                delim = delim,
                fromIndex = i + 3,
                requireWordBoundaryAfter = delim[0] == '_',
            )
            if (close > i + 3) {
                builder.pushStyle(SpanStyle(fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic))
                appendMarkdownInline(
                    builder = builder,
                    text = text.substring(i + 3, close),
                    codeBackground = codeBackground,
                    codeColor = codeColor,
                    depth = depth + 1,
                )
                builder.pop()
                i = close + 3
                continue
            }
        }

        // Bold: **text** or __text__
        if ((text.startsWith("**", i) || (text.startsWith("__", i) && !isPrecededByWordChar(text, i))) &&
            i + 2 < len &&
            !text[i + 2].isWhitespace()
        ) {
            val delim = text.substring(i, i + 2)
            val marker = delim[0]
            var close = findClosingMultiDelimiter(
                text = text,
                delim = delim,
                fromIndex = i + 2,
                requireWordBoundaryAfter = marker == '_',
            )
            if (close > i + 2) {
                // Handle bold wrapping a trailing italic such as `**Total: *~275***`
                if (close + 2 < len && text[close + 2] == marker) {
                    val innerCandidate = text.substring(i + 2, close)
                    if (countSingleMarkers(innerCandidate, marker) % 2 == 1) {
                        close += 1
                    }
                }
                builder.pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
                appendMarkdownInline(
                    builder = builder,
                    text = text.substring(i + 2, close),
                    codeBackground = codeBackground,
                    codeColor = codeColor,
                    depth = depth + 1,
                )
                builder.pop()
                i = close + 2
                continue
            }
        }

        // Italic: *text* or _text_
        if ((ch == '*' || (ch == '_' && !isPrecededByWordChar(text, i))) &&
            i + 1 < len &&
            text[i + 1] != ch &&
            !text[i + 1].isWhitespace()
        ) {
            val close = findClosingSingleDelimiter(
                text = text,
                marker = ch,
                fromIndex = i + 1,
                requireWordBoundaryAfter = ch == '_',
            )
            if (close > i + 1) {
                builder.pushStyle(SpanStyle(fontStyle = FontStyle.Italic))
                appendMarkdownInline(
                    builder = builder,
                    text = text.substring(i + 1, close),
                    codeBackground = codeBackground,
                    codeColor = codeColor,
                    depth = depth + 1,
                )
                builder.pop()
                i = close + 1
                continue
            }
        }

        builder.append(ch)
        i++
    }
}

private val ESCAPABLE_CHARS = charArrayOf('*', '_', '`', '\\')

private fun isPrecededByWordChar(text: String, index: Int): Boolean =
    index > 0 && text[index - 1].isLetterOrDigit()

private fun isFollowedByWordChar(text: String, index: Int): Boolean =
    index + 1 < text.length && text[index + 1].isLetterOrDigit()

private fun findClosingMultiDelimiter(
    text: String,
    delim: String,
    fromIndex: Int,
    requireWordBoundaryAfter: Boolean,
): Int {
    var search = fromIndex
    val dLen = delim.length
    while (search <= text.length - dLen) {
        val idx = text.indexOf(delim, startIndex = search)
        if (idx < 0) return -1
        val precededByEscape = idx > 0 && text[idx - 1] == '\\'
        val validBoundary = !requireWordBoundaryAfter || !isFollowedByWordChar(text, idx + dLen - 1)
        if (!precededByEscape && validBoundary && idx > fromIndex) {
            return idx
        }
        search = idx + 1
    }
    return -1
}

private fun findClosingSingleDelimiter(
    text: String,
    marker: Char,
    fromIndex: Int,
    requireWordBoundaryAfter: Boolean,
): Int {
    var i = fromIndex
    val len = text.length
    while (i < len) {
        val c = text[i]
        if (c == '\\') {
            i += 2
            continue
        }
        if (c == '`') {
            val codeEnd = text.indexOf('`', startIndex = i + 1)
            i = if (codeEnd > i) codeEnd + 1 else i + 1
            continue
        }
        if (c == marker) {
            // Skip double delimiter runs (`**` / `__`) when scanning for a single italic closer
            if (i + 1 < len && text[i + 1] == marker) {
                i += 2
                continue
            }
            val precededBySpace = i > 0 && text[i - 1].isWhitespace()
            val validBoundary = !requireWordBoundaryAfter || !isFollowedByWordChar(text, i)
            if (!precededBySpace && validBoundary && i > fromIndex) {
                return i
            }
        }
        i++
    }
    return -1
}

private fun countSingleMarkers(text: String, marker: Char): Int {
    var count = 0
    var i = 0
    while (i < text.length) {
        if (text[i] == '\\') {
            i += 2
            continue
        }
        if (text[i] == marker) {
            if (i + 1 < text.length && text[i + 1] == marker) {
                i += 2
                continue
            }
            count++
        }
        i++
    }
    return count
}
