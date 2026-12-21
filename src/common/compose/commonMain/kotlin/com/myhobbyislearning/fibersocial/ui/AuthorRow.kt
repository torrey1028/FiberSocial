package com.myhobbyislearning.fibersocial.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.feed.relativeTimeOf
import com.myhobbyislearning.fibersocial.profile.UsernameLink
import kotlin.time.Instant

/**
 * An avatar next to a tappable username, with an optional timestamp below the name.
 * A null [username] shows [UiStrings.UNKNOWN_USER_LABEL] as plain text.
 *
 * This shared widget reaches up into `feed` ([relativeTimeOf]) and `profile` ([UsernameLink]);
 * moving `relativeTimeOf` into `ui` would remove the first of those upward edges.
 *
 * @param timestamp the decoded instant (wire format `yyyy/MM/dd HH:mm:ss Z`, read by
 *   `RavelryTimestampSerializer`); null when missing or unparseable. Shown as a relative time
 *   and omitted when null.
 */
@Composable
fun AuthorRow(
    avatarUrl: String?,
    username: Username?,
    nameStyle: TextStyle,
    avatarSize: Dp,
    modifier: Modifier = Modifier,
    avatarGap: Dp = 8.dp,
    timestamp: Instant? = null,
) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Avatar(url = avatarUrl, size = avatarSize)
        Spacer(Modifier.width(avatarGap))
        Column {
            if (username != null) {
                UsernameLink(username = username, style = nameStyle)
            } else {
                Text(text = UiStrings.UNKNOWN_USER_LABEL, style = nameStyle)
            }
            if (timestamp != null) {
                Text(
                    text = relativeTimeOf(timestamp),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
