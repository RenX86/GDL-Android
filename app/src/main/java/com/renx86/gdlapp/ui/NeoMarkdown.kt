package com.renx86.gdlapp.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.renx86.gdlapp.ui.theme.*
import com.renx86.gdlapp.util.OriginAndUrlValidator

sealed interface MarkdownBlock {
    data class Heading(val level: Int, val text: String) : MarkdownBlock
    data class UnorderedList(val indent: Int, val text: String) : MarkdownBlock
    data class OrderedList(val indent: Int, val number: String, val text: String) : MarkdownBlock
    data class CodeBlock(val language: String, val code: String) : MarkdownBlock
    data class Blockquote(val text: String) : MarkdownBlock
    data object HorizontalRule : MarkdownBlock
    data class Paragraph(val text: String) : MarkdownBlock
}

private val HR_REGEX = Regex("""^(\-{3,}|\*{3,}|_{3,})$""")
private val HEADING_REGEX = Regex("""^(#{1,6})\s+(.*)$""")
private val UL_REGEX = Regex("""^(\s*)([\*\-\+])\s+(.*)$""")
private val OL_REGEX = Regex("""^(\s*)(\d+)[\.\)]\s+(.*)$""")

private fun isBlockStarter(line: String, trimmed: String): Boolean {
    return trimmed.isEmpty() ||
        trimmed.startsWith("```") ||
        trimmed.startsWith(">") ||
        HR_REGEX.matches(trimmed) ||
        HEADING_REGEX.containsMatchIn(trimmed) ||
        UL_REGEX.containsMatchIn(line) ||
        OL_REGEX.containsMatchIn(line)
}

fun parseMarkdownBlocks(markdown: String): List<MarkdownBlock> {
    val blocks = mutableListOf<MarkdownBlock>()
    val lines = markdown.lines()
    var i = 0

    while (i < lines.size) {
        val line = lines[i]
        val trimmed = line.trim()

        // 1. Code Block (```)
        if (trimmed.startsWith("```")) {
            val language = trimmed.removePrefix("```").trim()
            val codeLines = mutableListOf<String>()
            i++
            while (i < lines.size && !lines[i].trim().startsWith("```")) {
                codeLines.add(lines[i])
                i++
            }
            if (i < lines.size && lines[i].trim().startsWith("```")) {
                i++
            }
            blocks.add(MarkdownBlock.CodeBlock(language, codeLines.joinToString("\n")))
            continue
        }

        // 2. Blank Line
        if (trimmed.isEmpty()) {
            i++
            continue
        }

        // 3. Horizontal Rule (---, ***, ___)
        if (HR_REGEX.matches(trimmed)) {
            blocks.add(MarkdownBlock.HorizontalRule)
            i++
            continue
        }

        // 4. Heading (# to ######)
        val headingMatch = HEADING_REGEX.find(trimmed)
        if (headingMatch != null) {
            val level = headingMatch.groupValues[1].length
            val text = headingMatch.groupValues[2].trim()
            blocks.add(MarkdownBlock.Heading(level, text))
            i++
            continue
        }

        // 5. Blockquote (> ...)
        if (trimmed.startsWith(">")) {
            val quoteLines = mutableListOf<String>()
            while (i < lines.size && lines[i].trim().startsWith(">")) {
                quoteLines.add(lines[i].trim().removePrefix(">").trim())
                i++
            }
            blocks.add(MarkdownBlock.Blockquote(quoteLines.joinToString("\n")))
            continue
        }

        // 6. Unordered List (*, -, +)
        val ulMatch = UL_REGEX.find(line)
        if (ulMatch != null) {
            val indent = ulMatch.groupValues[1].replace("\t", "  ").length / 2
            val text = ulMatch.groupValues[3].trim()
            blocks.add(MarkdownBlock.UnorderedList(indent, text))
            i++
            continue
        }

        // 7. Ordered List (1. or 1))
        val olMatch = OL_REGEX.find(line)
        if (olMatch != null) {
            val indent = olMatch.groupValues[1].replace("\t", "  ").length / 2
            val number = olMatch.groupValues[2]
            val text = olMatch.groupValues[3].trim()
            blocks.add(MarkdownBlock.OrderedList(indent, number, text))
            i++
            continue
        }

        // 8. Paragraph — merge consecutive plain-text lines
        val paraLines = mutableListOf(trimmed)
        i++
        while (i < lines.size) {
            val nextLine = lines[i]
            val nextTrimmed = nextLine.trim()
            if (isBlockStarter(nextLine, nextTrimmed)) break
            paraLines.add(nextTrimmed)
            i++
        }
        blocks.add(MarkdownBlock.Paragraph(paraLines.joinToString(" ")))
    }

    return blocks
}

private val inlineRegex = Regex(
    """(?<codePart>`(?<code>[^`]+)`)""" +
    """|(?<linkPart>(?<!!)\[(?<linkText>[^\]]+)\]\((?<linkUrl>(?:[^()\s]++|\([^()\s]*+\))+)\))""" +
    """|(?<urlPart>https?://[^\s<>"{}|\\^`\[\]]+)""" +
    """|(?<mentionPart>(?<![\w.])@(?<user>[a-zA-Z0-9](?:[a-zA-Z0-9-]*[a-zA-Z0-9])?)(?![\w]|(?:\.\w)))""" +
    """|(?<boldItalicPart>\*\*\*(?<boldItalicText>(?:(?!\*\*\*|\n).)+)\*\*\*|(?<!\w)___(?<boldItalicText2>(?:(?!___|\n).)+)___(?!\w))""" +
    """|(?<boldPart>\*\*(?<boldText>(?:(?!\*\*|\n).)+)\*\*|(?<!\w)__(?<boldText2>(?:(?!__|\n).)+)__(?!\w))""" +
    """|(?<italicPart>\*(?<italicText>[^*\n]+)\*|(?<!\w)_(?<italicText2>[^_\n]+)_(?!\w))""" +
    """|(?<strikePart>~~(?<strikeText>[^~\n]+)~~)"""
)

private val TRAILING_PUNCTUATION = setOf('.', ',', ';', ':', '!', '?')

private fun trimBareUrl(rawUrl: String): Pair<String, String> {
    var end = rawUrl.length
    while (end > 0) {
        val ch = rawUrl[end - 1]
        if (ch in TRAILING_PUNCTUATION) {
            end--
        } else if (ch == ')') {
            val candidate = rawUrl.substring(0, end)
            val opens = candidate.count { it == '(' }
            val closes = candidate.count { it == ')' }
            if (closes > opens) end-- else break
        } else {
            break
        }
    }
    return rawUrl.substring(0, end) to rawUrl.substring(end)
}

private fun AnnotatedString.Builder.appendInline(
    rawText: String,
    linkColor: Color,
    codeBgColor: Color,
    onLinkClick: ((String) -> Unit)?,
    depth: Int,
    allowLinks: Boolean = true
) {
    if (depth > 4) {
        append(rawText)
        return
    }
    var lastIndex = 0

    inlineRegex.findAll(rawText).forEach { match ->
        if (match.range.first > lastIndex) {
            append(rawText.substring(lastIndex, match.range.first))
        }

        val code = match.groups["code"]?.value
        val linkText = match.groups["linkText"]?.value
        val linkUrl = match.groups["linkUrl"]?.value
        val url = match.groups["urlPart"]?.value
        val user = match.groups["user"]?.value
        val boldItalic = match.groups["boldItalicText"]?.value ?: match.groups["boldItalicText2"]?.value
        val bold = match.groups["boldText"]?.value ?: match.groups["boldText2"]?.value
        val italic = match.groups["italicText"]?.value ?: match.groups["italicText2"]?.value
        val strike = match.groups["strikeText"]?.value

        when {
            code != null -> {
                val start = length
                append(code)
                addStyle(
                    SpanStyle(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        background = codeBgColor,
                        fontWeight = FontWeight.Medium
                    ),
                    start,
                    length
                )
            }

            linkText != null && linkUrl != null -> {
                val isSafeUrl = allowLinks && OriginAndUrlValidator.isValidHttpOrHttpsUrl(linkUrl)
                val start = length
                appendInline(linkText, linkColor, codeBgColor, onLinkClick = null, depth = depth + 1, allowLinks = false)
                if (isSafeUrl) {
                    addLink(
                        LinkAnnotation.Url(
                            url = linkUrl,
                            styles = TextLinkStyles(
                                style = SpanStyle(
                                    color = linkColor,
                                    fontWeight = FontWeight.Bold,
                                    textDecoration = TextDecoration.Underline
                                )
                            ),
                            linkInteractionListener = onLinkClick?.let { onClick ->
                                { onClick(linkUrl) }
                            }
                        ),
                        start,
                        length
                    )
                }
            }

            url != null -> {
                val (cleanUrl, trailing) = trimBareUrl(url)
                val start = length
                append(cleanUrl)
                if (allowLinks) {
                    addLink(
                        LinkAnnotation.Url(
                            url = cleanUrl,
                            styles = TextLinkStyles(
                                style = SpanStyle(
                                    color = linkColor,
                                    fontWeight = FontWeight.Bold,
                                    textDecoration = TextDecoration.Underline
                                )
                            ),
                            linkInteractionListener = onLinkClick?.let { onClick ->
                                { onClick(cleanUrl) }
                            }
                        ),
                        start,
                        length
                    )
                }
                if (trailing.isNotEmpty()) append(trailing)
            }

            user != null -> {
                val profileUrl = "https://github.com/$user"
                val start = length
                append("@$user")
                if (allowLinks) {
                    addLink(
                        LinkAnnotation.Url(
                            url = profileUrl,
                            styles = TextLinkStyles(
                                style = SpanStyle(
                                    color = linkColor,
                                    fontWeight = FontWeight.Bold,
                                    textDecoration = TextDecoration.Underline
                                )
                            ),
                            linkInteractionListener = onLinkClick?.let { onClick ->
                                { onClick(profileUrl) }
                            }
                        ),
                        start,
                        length
                    )
                }
            }

            boldItalic != null -> {
                val start = length
                appendInline(boldItalic, linkColor, codeBgColor, onLinkClick, depth + 1, allowLinks)
                addStyle(
                    SpanStyle(fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic),
                    start,
                    length
                )
            }

            bold != null -> {
                val start = length
                appendInline(bold, linkColor, codeBgColor, onLinkClick, depth + 1, allowLinks)
                addStyle(
                    SpanStyle(fontWeight = FontWeight.Bold),
                    start,
                    length
                )
            }

            italic != null -> {
                val start = length
                appendInline(italic, linkColor, codeBgColor, onLinkClick, depth + 1, allowLinks)
                addStyle(
                    SpanStyle(fontStyle = FontStyle.Italic),
                    start,
                    length
                )
            }

            strike != null -> {
                val start = length
                appendInline(strike, linkColor, codeBgColor, onLinkClick, depth + 1, allowLinks)
                addStyle(
                    SpanStyle(textDecoration = TextDecoration.LineThrough),
                    start,
                    length
                )
            }
        }

        lastIndex = match.range.last + 1
    }

    if (lastIndex < rawText.length) {
        append(rawText.substring(lastIndex))
    }
}

fun parseInlineMarkdown(
    rawText: String,
    linkColor: Color,
    codeBgColor: Color,
    onLinkClick: ((String) -> Unit)? = null
): AnnotatedString {
    return buildAnnotatedString {
        appendInline(rawText, linkColor, codeBgColor, onLinkClick, depth = 0)
    }
}

@Composable
fun NeoMarkdown(
    content: String,
    modifier: Modifier = Modifier,
    textColor: Color = NeoText,
    linkColor: Color = when {
        NeoTheme.colors.isMonochrome -> NeoText
        NeoTheme.colors.isDark -> NeoYellow
        else -> Color(0xFF0B57D0)
    },
    codeBgColor: Color = NeoTheme.colors.background,
    codeTextColor: Color = NeoText,
    bulletColor: Color = when {
        NeoTheme.colors.isMonochrome -> NeoText
        NeoTheme.colors.isDark -> NeoYellow
        else -> NeoText
    }
) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val onLinkClick: (String) -> Unit = remember(context, uriHandler) {
        { url ->
            if (OriginAndUrlValidator.isValidHttpOrHttpsUrl(url)) {
                try {
                    uriHandler.openUri(url)
                } catch (_: Exception) {
                    try {
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        context.startActivity(intent)
                    } catch (_: Exception) {}
                }
            }
        }
    }

    val blocks = remember(content) { parseMarkdownBlocks(content) }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        blocks.forEach { block ->
            when (block) {
                is MarkdownBlock.Heading -> {
                    val (fontSize, fontWeight, topPadding) = when (block.level) {
                        1 -> Triple(18.sp, FontWeight.Black, 10.dp)
                        2 -> Triple(16.sp, FontWeight.Black, 8.dp)
                        3 -> Triple(14.5.sp, FontWeight.Bold, 6.dp)
                        else -> Triple(13.5.sp, FontWeight.Bold, 4.dp)
                    }
                    val annotated = remember(block.text, linkColor, codeBgColor, onLinkClick) {
                        parseInlineMarkdown(block.text, linkColor, codeBgColor, onLinkClick)
                    }
                    Text(
                        text = annotated,
                        fontSize = fontSize,
                        fontWeight = fontWeight,
                        color = textColor,
                        modifier = Modifier.padding(top = topPadding, bottom = 2.dp)
                    )
                }

                is MarkdownBlock.UnorderedList -> {
                    val annotated = remember(block.text, linkColor, codeBgColor, onLinkClick) {
                        parseInlineMarkdown(block.text, linkColor, codeBgColor, onLinkClick)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = (block.indent * 12).dp, top = 2.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(
                            text = "•",
                            fontWeight = FontWeight.Black,
                            fontSize = 14.sp,
                            color = bulletColor,
                            modifier = Modifier.padding(end = 8.dp)
                        )
                        Text(
                            text = annotated,
                            fontSize = 13.5.sp,
                            color = textColor,
                            lineHeight = 18.sp,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                    }
                }

                is MarkdownBlock.OrderedList -> {
                    val annotated = remember(block.text, linkColor, codeBgColor, onLinkClick) {
                        parseInlineMarkdown(block.text, linkColor, codeBgColor, onLinkClick)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = (block.indent * 12).dp, top = 2.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(
                            text = "${block.number}.",
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            color = NeoTextSecondary,
                            modifier = Modifier.padding(end = 6.dp)
                        )
                        Text(
                            text = annotated,
                            fontSize = 13.5.sp,
                            color = textColor,
                            lineHeight = 18.sp,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                    }
                }

                is MarkdownBlock.CodeBlock -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                            .neoBrutalist(
                                backgroundColor = codeBgColor,
                                borderWidth = 1.5.dp,
                                shadowOffset = 2.dp
                            )
                            .horizontalScroll(rememberScrollState())
                            .padding(10.dp)
                    ) {
                        Text(
                            text = block.code,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            color = codeTextColor,
                            lineHeight = 16.sp
                        )
                    }
                }

                is MarkdownBlock.Blockquote -> {
                    val annotated = remember(block.text, linkColor, codeBgColor, onLinkClick) {
                        parseInlineMarkdown(block.text, linkColor, codeBgColor, onLinkClick)
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                            .drawBehind {
                                drawLine(
                                    color = bulletColor,
                                    start = Offset(0f, 0f),
                                    end = Offset(0f, size.height),
                                    strokeWidth = 10f
                                )
                            }
                            .padding(start = 12.dp, top = 4.dp, bottom = 4.dp)
                    ) {
                        Text(
                            text = annotated,
                            fontSize = 13.sp,
                            color = NeoTextSecondary,
                            fontStyle = FontStyle.Italic,
                            lineHeight = 18.sp
                        )
                    }
                }

                is MarkdownBlock.HorizontalRule -> {
                    HorizontalDivider(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp),
                        thickness = 1.5.dp,
                        color = NeoBorder.copy(alpha = 0.25f)
                    )
                }

                is MarkdownBlock.Paragraph -> {
                    val annotated = remember(block.text, linkColor, codeBgColor, onLinkClick) {
                        parseInlineMarkdown(block.text, linkColor, codeBgColor, onLinkClick)
                    }
                    Text(
                        text = annotated,
                        fontSize = 13.5.sp,
                        color = textColor,
                        lineHeight = 18.sp,
                        modifier = Modifier.padding(vertical = 1.dp)
                    )
                }
            }
        }
    }
}
