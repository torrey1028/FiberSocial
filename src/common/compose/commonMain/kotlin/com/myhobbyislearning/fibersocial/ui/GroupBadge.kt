package com.myhobbyislearning.fibersocial.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.myhobbyislearning.fibersocial.feed.html.safeImageUrl
import com.myhobbyislearning.fibersocial.feed.models.Group

/**
 * Small rounded-square group icon for list rows (issue #167), from the group's Ravelry
 * badge image. Groups without one get a monogram tile (the name's first letter) rather
 * than an empty box. Decorative next to the visible group name, hence no content
 * description — same convention as [Avatar].
 */
@Composable
fun GroupBadge(group: Group, size: Dp, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(6.dp)
    val badgeUrl = safeImageUrl(group.badgeUrl)
    if (badgeUrl != null) {
        AsyncImage(
            model = badgeUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier
                .size(size)
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .testTag("GroupBadgeImage"),
        )
    } else {
        Box(
            contentAlignment = Alignment.Center,
            modifier = modifier
                .size(size)
                .clip(shape)
                .background(MaterialTheme.colorScheme.secondaryContainer)
                .testTag("GroupBadgeMonogram"),
        ) {
            val baseStyle = MaterialTheme.typography.labelLarge
            // sp text grows with the system font scale, but the tile is fixed dp. Cap the
            // glyph at half the tile height in dp terms so it fits at any font scale. At
            // scale 1.0 the cap is not reached for tiles of 28dp or more: no visible change.
            val fontSize = with(LocalDensity.current) {
                val wanted = baseStyle.fontSize.toPx()
                val cap = (size * MONOGRAM_MAX_TEXT_FRACTION).toPx()
                minOf(wanted, cap).toSp()
            }
            Text(
                text = monogramOf(group.name),
                style = baseStyle.copy(fontSize = fontSize, lineHeight = fontSize),
                maxLines = 1,
                softWrap = false,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
}

private const val MONOGRAM_MAX_TEXT_FRACTION = 0.5f

/**
 * Monogram text for [name], uppercased, or "#" when the name has no letter, digit or emoji.
 *
 * A leading emoji is kept whole: ZWJ sequences, flags, skin tones, variation selectors and
 * keycaps stay in one piece, not cut in the middle. A leading symbol that is not an emoji
 * (for example "[" or "~") draws as a poor tile, so the first letter or digit is used instead.
 */
internal fun monogramOf(name: String): String {
    val trimmed = name.trim()
    if (trimmed.isEmpty()) return "#"
    val first = codePointAt(trimmed, 0)
    if (isEmojiStart(first)) return emojiClusterAt(trimmed, 0).uppercase()
    var i = 0
    while (i < trimmed.length) {
        val cp = codePointAt(trimmed, i)
        val len = if (cp > 0xFFFF) 2 else 1
        if (cp <= 0xFFFF && trimmed[i].isLetterOrDigit()) return trimmed.substring(i, i + len).uppercase()
        i += len
    }
    return "#"
}

private fun codePointAt(s: String, i: Int): Int {
    val c = s[i]
    if (c.isHighSurrogate() && i + 1 < s.length && s[i + 1].isLowSurrogate()) {
        return 0x10000 + ((c.code - 0xD800) shl 10) + (s[i + 1].code - 0xDC00)
    }
    return c.code
}

private fun isRegionalIndicator(cp: Int) = cp in 0x1F1E6..0x1F1FF

private fun isEmojiStart(cp: Int): Boolean =
    cp in 0x1F300..0x1FAFF || // pictographs, emoticons, transport, supplemental
        isRegionalIndicator(cp) ||
        cp in 0x2600..0x27BF || // misc symbols and dingbats
        cp in 0x2B00..0x2BFF ||
        cp == 0x00A9 || cp == 0x00AE || cp == 0x203C || cp == 0x2049 || cp == 0x2122 ||
        cp == 0x2139 || cp in 0x2194..0x21AA || cp in 0x231A..0x23FF || cp in 0x25AA..0x25FE ||
        cp == 0x2934 || cp == 0x2935 || cp == 0x3030 || cp == 0x303D || cp == 0x3297 || cp == 0x3299

private fun isEmojiTail(cp: Int) =
    cp == 0xFE0F || cp == 0xFE0E || cp == 0x20E3 || cp in 0x1F3FB..0x1F3FF || cp in 0xE0020..0xE007F

/** The emoji sequence that starts at [start]: one base, its modifiers, and ZWJ-joined parts. */
private fun emojiClusterAt(s: String, start: Int): String {
    var i = start
    var cp = codePointAt(s, i)
    i += if (cp > 0xFFFF) 2 else 1
    if (isRegionalIndicator(cp) && i < s.length) {
        val next = codePointAt(s, i)
        if (isRegionalIndicator(next)) return s.substring(start, i + 2)
    }
    while (i < s.length) {
        cp = codePointAt(s, i)
        val len = if (cp > 0xFFFF) 2 else 1
        if (isEmojiTail(cp)) {
            i += len
        } else if (cp == 0x200D && i + len < s.length) {
            i += len
            val joined = codePointAt(s, i)
            i += if (joined > 0xFFFF) 2 else 1
        } else {
            break
        }
    }
    return s.substring(start, i)
}
