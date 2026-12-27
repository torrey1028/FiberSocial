package com.myhobbyislearning.fibersocial.feed.html

import com.fleeksoft.ksoup.Ksoup
import com.fleeksoft.ksoup.nodes.Element
import com.fleeksoft.ksoup.nodes.Node
import com.fleeksoft.ksoup.nodes.TextNode
import com.myhobbyislearning.fibersocial.debug.AppLog

/**
 * Parses Ravelry `body_html` into a [PostDocument].
 *
 * The parser is deliberately lenient: unknown block-level tags are unwrapped and their
 * children parsed in place, and unknown inline tags degrade to their inner content, so a
 * post never disappears outright if Ravelry's renderer output shifts.
 */
object HtmlPostParser {

    /** Tags with dedicated block handling in [parseBlock]. */
    private val BLOCK_TAGS = setOf(
        "p", "h1", "h2", "h3", "h4", "h5", "h6",
        "ul", "ol", "blockquote", "pre", "table", "hr", "div",
    )

    /**
     * Tags with dedicated inline handling in [parseInlineNode]. An element at block
     * position that is in neither set is treated as an unknown block container and
     * unwrapped, so nested structure survives (e.g. paragraphs inside a `<section>`).
     */
    private val INLINE_TAGS = setOf(
        "strong", "b", "em", "i", "del", "s", "strike", "small", "big",
        "sub", "sup", "code", "a", "img", "br", "span",
    )

    /** Parses [bodyHtml] (the API's `body_html` field) into a structured document. */
    fun parse(bodyHtml: String): PostDocument =
        PostDocument(parseBlocks(Ksoup.parse(bodyHtml).body()))

    /**
     * Parses the children of [container] as a sequence of blocks. Consecutive inline
     * content (text nodes, `<strong>`, bare `<br>`, …) is gathered into an implicit
     * paragraph, which also handles "tight" Markdown list items whose `<li>` holds
     * inline content directly.
     */
    private fun parseBlocks(container: Element): List<PostBlock> {
        val blocks = mutableListOf<PostBlock>()
        val pendingInline = mutableListOf<Node>()

        fun flushParagraph() {
            val content = trimEdges(parseInlineNodes(pendingInline))
            if (content.isNotEmpty()) blocks += PostBlock.Paragraph(content)
            pendingInline.clear()
        }

        for (node in container.childNodes()) {
            val element = node as? Element
            when {
                element != null && element.tagName() in BLOCK_TAGS -> {
                    flushParagraph()
                    blocks += parseBlock(element)
                }
                element != null && element.tagName() in INLINE_TAGS &&
                    element.selectFirst("blockquote") != null -> {
                    // An inline wrapper around a quote (`<span><blockquote>…`): unwrap it so
                    // the quote stays a `Quote` block that `previewInlines` can skip.
                    flushParagraph()
                    blocks += parseBlocks(element)
                }
                element != null && element.tagName() !in INLINE_TAGS -> {
                    // Unknown container at block position: unwrap in place.
                    flushParagraph()
                    blocks += parseBlocks(element)
                }
                else -> pendingInline += node
            }
        }
        flushParagraph()
        return blocks
    }

    /** Parses one block element. Returns a list because unknown wrappers may unwrap to several. */
    private fun parseBlock(element: Element): List<PostBlock> = when (element.tagName()) {
        "p" -> listOfNotNull(
            trimEdges(parseInlineChildren(element))
                .takeIf { it.isNotEmpty() }
                ?.let { PostBlock.Paragraph(it) }
        )
        "h1", "h2", "h3", "h4", "h5", "h6" -> listOf(
            PostBlock.Heading(
                level = element.tagName().substring(1).toInt(),
                content = trimEdges(parseInlineChildren(element)),
            )
        )
        "ul" -> listOf(PostBlock.BulletList(parseListItems(element)))
        "ol" -> listOf(PostBlock.OrderedList(parseListItems(element)))
        "blockquote" -> listOf(PostBlock.Quote(parseBlocks(element)))
        "pre" -> listOf(PostBlock.CodeBlock(codeText(element)))
        "table" -> listOf(parseTable(element))
        "hr" -> listOf(PostBlock.Divider)
        // Wrapper divs (e.g. the site's `div.forum_post_body`) and future unknown
        // containers: parse children in place.
        else -> parseBlocks(element)
    }

    private fun parseListItems(list: Element): List<List<PostBlock>> =
        list.children()
            .filter { it.tagName() == "li" }
            .map { parseBlocks(it) }

    /** Extracts verbatim code from a `<pre>`, preferring its inner `<code>` if present. */
    private fun codeText(pre: Element): String {
        val code = pre.children().firstOrNull { it.tagName() == "code" } ?: pre
        return code.wholeText().trim('\n')
    }

    private fun parseTable(table: Element): PostBlock.Table {
        val headerTr = table.selectFirst("thead tr")
        val headerRow = if (headerTr == null) {
            emptyList()
        } else {
            headerTr.children()
                .filter { it.tagName() == "th" || it.tagName() == "td" }
                .map { parseCell(it) }
        }
        val rows = table.select("tr")
            .filter { tr -> tr.parents().none { it.tagName() == "thead" } }
            .map { tr ->
                tr.children()
                    .filter { it.tagName() == "td" || it.tagName() == "th" }
                    .map { parseCell(it) }
            }
            .filter { it.isNotEmpty() }
        return PostBlock.Table(headerRow = headerRow, rows = rows)
    }

    private fun parseCell(cell: Element): TableCell = TableCell(
        content = trimEdges(parseInlineChildren(cell)),
        alignment = cellAlignment(cell),
    )

    private fun cellAlignment(cell: Element): CellAlignment {
        val match = TEXT_ALIGN.find(cell.attr("style")) ?: return CellAlignment.LEFT
        return when (match.groupValues[1].lowercase()) {
            "center" -> CellAlignment.CENTER
            "right" -> CellAlignment.RIGHT
            else -> CellAlignment.LEFT
        }
    }

    private val TEXT_ALIGN = Regex("text-align\\s*:\\s*(left|center|right)", RegexOption.IGNORE_CASE)

    /** Parses a pixel-ish HTML size attribute (e.g. `"20"`, `"20px"`) to its integer value. */
    private fun parsePixelAttr(value: String): Int? {
        val match = PIXEL_VALUE.matchEntire(value) ?: return null
        return match.groupValues[1].toIntOrNull()
    }

    // Anchored to the whole value so "1.5" or "auto15" don't parse as pixel sizes.
    private val PIXEL_VALUE = Regex("(\\d+)(?:px)?")

    private fun parseInlineChildren(element: Element): List<Inline> =
        parseInlineNodes(element.childNodes())

    private fun parseInlineNodes(nodes: List<Node>): List<Inline> {
        val out = mutableListOf<Inline>()
        var prevEdged = false
        for (node in nodes) {
            val parsed = parseInlineNode(node)
            // A nested block brings a break at each edge. Two adjacent ones keep one
            // break between them, not two (and not one more for blank text in between).
            val edged = node is Element && node.tagName() != "br" &&
                parsed.firstOrNull() == Inline.HardBreak && parsed.lastOrNull() == Inline.HardBreak
            if (edged && prevEdged) {
                while ((out.lastOrNull() as? Inline.Text)?.text?.isBlank() == true) out.removeAt(out.lastIndex)
                out += parsed.drop(1)
            } else {
                out += parsed
            }
            val blankText = parsed.singleOrNull().let { it is Inline.Text && it.text.isBlank() }
            if (!blankText && parsed.isNotEmpty()) prevEdged = edged
        }
        return out
    }

    /** Parses one node in inline position. Returns a list: unknown tags unwrap to children. */
    private fun parseInlineNode(node: Node): List<Inline> = when {
        // Ksoup never produces empty text nodes, so the collapsed text is never empty;
        // whitespace-only nodes become " " and get dropped by trimEdges at block edges.
        node is TextNode -> listOf(Inline.Text(collapseWhitespace(node.getWholeText())))
        node !is Element -> emptyList() // comments etc.
        else -> when (val tag = node.tagName()) {
            "strong", "b" -> styled(InlineStyle.BOLD, node)
            "em", "i" -> styled(InlineStyle.ITALIC, node)
            "del", "s", "strike" -> styled(InlineStyle.STRIKETHROUGH, node)
            "small" -> styled(InlineStyle.SMALL, node)
            "big" -> styled(InlineStyle.BIG, node)
            "sub" -> styled(InlineStyle.SUBSCRIPT, node)
            "sup" -> styled(InlineStyle.SUPERSCRIPT, node)
            "code" -> listOf(Inline.Code(node.text()))
            "a" -> wrapLiftingEdges(parseInlineChildren(node)) {
                Inline.Link(href = node.attr("href"), children = it)
            }
            // An image whose source fails the scheme allow-list is dropped, not kept
            // with a bad URL: an author controls `src` (Markdown path) and must not
            // steer the image loader to `file:`, `content:`, `data:` or cleartext URLs.
            "img" -> safeImageUrl(node.attr("src"))?.let { url ->
                listOf(
                    Inline.Image(
                        url = url,
                        alt = node.attr("alt"),
                        cssClass = node.attr("class"),
                        width = parsePixelAttr(node.attr("width")),
                        height = parsePixelAttr(node.attr("height")),
                    )
                )
            } ?: emptyList()
            "br" -> listOf(Inline.HardBreak)
            // Purely presentational wrapper; unwrap without noise.
            "span" -> parseInlineChildren(node)
            // A block tag in inline position (e.g. a `<div>` inside a `<span>` or `<a>`)
            // keeps its edges as line breaks, so its text does not run into its neighbours.
            // `li` is only reachable here as a stray item outside a list.
            // `trimEdges` drops the breaks at the edges of the enclosing block.
            in BLOCK_TAGS, "li" -> listOf(Inline.HardBreak) + parseInlineChildren(node) +
                Inline.HardBreak
            else -> {
                // Once per parse of an affected post (parses are remember-cached by
                // callers); flags Ravelry renderer drift worth adding support for.
                AppLog.d("HtmlPostParser unwrapping unknown inline tag <$tag>")
                parseInlineChildren(node)
            }
        }
    }

    private fun styled(style: InlineStyle, element: Element): List<Inline> =
        wrapLiftingEdges(parseInlineChildren(element)) { Inline.Styled(style, it) }

    /**
     * Wraps [children] in a container but moves the hard breaks at their edges (from a nested
     * block) outside it. The enclosing block then treats them like the breaks of a block in a
     * `span`: `trimEdges` drops them at its edges and two adjacent blocks keep one break.
     */
    private fun wrapLiftingEdges(children: List<Inline>, wrap: (List<Inline>) -> Inline): List<Inline> {
        val start = children.indexOfFirst { it != Inline.HardBreak }.let { if (it < 0) children.size else it }
        val end = children.indexOfLast { it != Inline.HardBreak } + 1
        if (start == 0 && end == children.size) return listOf(wrap(children))
        val inner = if (start < end) children.subList(start, end) else emptyList()
        val lead = if (start > 0) listOf(Inline.HardBreak) else emptyList()
        val trail = if (children.size > end) listOf(Inline.HardBreak) else emptyList()
        return lead + wrap(inner) + trail
    }

    /**
     * Collapses whitespace runs (including the newlines HTML source wraps at) to single
     * spaces. Interior single spaces between inline elements are preserved.
     */
    private fun collapseWhitespace(text: String): String = text.replace(WHITESPACE_RUN, " ")

    private val WHITESPACE_RUN = Regex("\\s+")

    /**
     * Strips leading/trailing whitespace and hard breaks at the edges of a block's inline
     * content. A break at an edge would show as an empty line above or below the block.
     */
    private fun trimEdges(content: List<Inline>): List<Inline> {
        val result = content.toMutableList()
        while (result.isNotEmpty()) {
            val first = result.first()
            if (first is Inline.HardBreak) { result.removeAt(0); continue }
            if (first !is Inline.Text) break
            val trimmed = first.text.trimStart()
            if (trimmed.isEmpty()) { result.removeAt(0); continue }
            result[0] = Inline.Text(trimmed)
            break
        }
        while (result.isNotEmpty()) {
            val last = result.last()
            if (last is Inline.HardBreak) { result.removeAt(result.lastIndex); continue }
            if (last !is Inline.Text) break
            val trimmed = last.text.trimEnd()
            if (trimmed.isEmpty()) { result.removeAt(result.lastIndex); continue }
            result[result.lastIndex] = Inline.Text(trimmed)
            break
        }
        return result
    }
}
