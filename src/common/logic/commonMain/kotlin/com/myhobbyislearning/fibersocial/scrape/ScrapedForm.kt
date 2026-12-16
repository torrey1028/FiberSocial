package com.myhobbyislearning.fibersocial.scrape

import com.fleeksoft.ksoup.nodes.Element

/** One `<option>` of a scraped `<select>`. [element] stays available for callers that need its `<optgroup>`. */
internal data class ScrapedOption(
    val value: String,
    /** The option's visible text, trimmed. */
    val label: String,
    val selected: Boolean,
    val element: Element,
)

/**
 * The one place that reads CSRF tokens, hidden inputs and `<option>`s from Ravelry's
 * scraped HTML. The scrapers share these so they cannot read the same markup in
 * different ways.
 */
internal object ScrapedForm {

    private const val CSRF_META_SELECTOR =
        "meta#authenticity-token, meta[name=authenticity-token], meta[name=csrf-token]"

    /**
     * The `<input type=hidden>` name/value pairs of [forms], in document order. An input
     * without a name is skipped, because a browser never submits it. A name can repeat:
     * the caller decides which copy wins ([List.toMap] keeps the last, `distinctBy` the first).
     */
    fun hiddenFields(vararg forms: Element): List<Pair<String, String>> =
        forms.flatMap { form ->
            form.select("input[type=hidden]").mapNotNull { input ->
                val name = input.attr("name")
                if (name.isEmpty()) null else name to input.attr("value")
            }
        }

    /** The `<option>`s of [select], in document order. */
    fun options(select: Element): List<ScrapedOption> =
        select.select("option").map { option ->
            ScrapedOption(
                value = option.attr("value"),
                label = option.text().trim(),
                selected = option.hasAttr("selected"),
                element = option,
            )
        }

    /**
     * The CSRF token that a page carries in a `<meta>` tag, or null when there is none.
     * [root] is a parsed document or any element that contains the tag.
     */
    fun csrfToken(root: Element): String? =
        root.selectFirst(CSRF_META_SELECTOR)?.attr("content")
}
