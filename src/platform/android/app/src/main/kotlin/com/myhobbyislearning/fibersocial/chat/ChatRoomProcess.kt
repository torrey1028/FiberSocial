package com.myhobbyislearning.fibersocial.chat

import com.myhobbyislearning.fibersocial.chat.ChatRoomHolder

/**
 * The one [ChatRoomHolder] of the app process. The foreground service publishes the joined room's
 * connection here and the feed's models read it, so the service and the screens agree on the one
 * socket. A process-wide object is the only way they meet: the service has no view model.
 */
object ChatRoomProcess {
    val holder: ChatRoomHolder = ChatRoomHolder()
}
