package com.myhobbyislearning.fibersocial.profile

import androidx.compose.foundation.clickable
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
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
 */
@Composable
fun UsernameLink(
    username: Username,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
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
    Text(
        text = "@$username",
        modifier = modifier.then(clickable),
        style = style,
        maxLines = maxLines,
        overflow = overflow,
    )
}
