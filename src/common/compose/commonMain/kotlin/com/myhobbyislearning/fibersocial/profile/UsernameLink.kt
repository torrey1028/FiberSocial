package com.myhobbyislearning.fibersocial.profile

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import com.myhobbyislearning.fibersocial.feed.models.Username

/**
 * Handler for a tapped username (issue #194). When set, [UsernameLink] opens the user's
 * in-app profile through it; when null (previews, tests, or surfaces that don't provide
 * one) the username renders as plain, non-interactive text.
 */
val LocalProfileOpener = staticCompositionLocalOf<((Username) -> Unit)?> { null }

/**
 * A `@username` rendered as a tappable link to the user's profile when an opener is
 * available, and as plain text otherwise. [username] is the bare handle (no `@`).
 *
 * @param minTouchHeight The least height of the tap area. It applies only when the link can be
 *   tapped (plain text gets no extra height), it sits inside the click, and the text is centred
 *   in it, so a row that also holds other text keeps both on one line.
 */
@Composable
fun UsernameLink(
    username: Username,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
    minTouchHeight: Dp = Dp.Unspecified,
) {
    val opener = LocalProfileOpener.current
    val clickable = if (opener != null) {
        Modifier.clickable(
            onClickLabel = "Open profile",
            role = Role.Button,
        ) { opener(username) }
    } else {
        Modifier
    }
    val text: @Composable (Modifier) -> Unit = { textModifier ->
        Text(
            text = "@$username",
            modifier = textModifier,
            style = style,
            maxLines = maxLines,
            overflow = overflow,
        )
    }
    if (opener != null && minTouchHeight != Dp.Unspecified) {
        // The tap area is a box of its own around the text, so the text is a layout of its own,
        // centred in the box. A minimum height on the text itself would draw it at the top.
        Box(
            modifier = modifier.then(clickable).heightIn(min = minTouchHeight),
            contentAlignment = Alignment.CenterStart,
        ) { text(Modifier) }
    } else {
        text(modifier.then(clickable))
    }
}
