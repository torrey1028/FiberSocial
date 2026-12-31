package com.myhobbyislearning.fibersocial.chat

import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Which chat room was joined in this process, if any (chat-7g; owner decision of 2026-12-28:
 * iOS clears the joined room on a cold start, so after a kill nothing is joined until the user
 * joins again).
 *
 * The stored room outlives the process, but the cold-start clear ([ColdStartChatClear]) runs only
 * when the app's screen starts. A background refresh can launch the process with no screen, so the
 * stored room alone does not say the user joined it in this run. [ForegroundChatRoom] sets this
 * marker when a room is joined here and clears it when the room is left, so the iOS background
 * check looks at the stored room only while the marker names it.
 */
class JoinedInProcess {
    private val joined = MutableStateFlow<Long?>(null)

    /** Marks [chatId] as joined in this process (replaces another room). */
    fun set(chatId: Long) {
        joined.value = chatId
    }

    /** Marks that no room is joined in this process. */
    fun clear() {
        joined.value = null
    }

    /** True when [chatId] was joined in this process and not left since. */
    fun isJoinedHere(chatId: Long): Boolean = joined.value == chatId

    companion object {
        /** The marker of the process: [ForegroundChatRoom] writes it, the sync reads it. */
        val shared = JoinedInProcess()
    }
}
