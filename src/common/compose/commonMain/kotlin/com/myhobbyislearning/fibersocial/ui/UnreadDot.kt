package com.myhobbyislearning.fibersocial.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/**
 * A small filled dot marking unread activity — the drawer's unread indicator, shown via
 * `IconWithUnreadDot` on a "Posts" / group row whose posts have unread replies, and the
 * unread marker on a conversation row in the messages list.
 *
 * @param description What the dot announces to a screen reader: "Unread posts" by default,
 * "Unread messages" on a conversation row. `null` makes the dot decorative, for a row whose own
 * description already says it is unread (TalkBack would read it twice otherwise).
 */
@Composable
internal fun UnreadDot(modifier: Modifier = Modifier, description: String? = UiStrings.UNREAD_POSTS) {
    Box(
        modifier = modifier
            .size(9.dp)
            .background(MaterialTheme.colorScheme.primary, CircleShape)
            .semantics { if (description != null) contentDescription = description },
    )
}
