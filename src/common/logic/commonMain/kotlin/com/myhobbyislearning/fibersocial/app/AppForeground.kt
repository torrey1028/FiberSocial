package com.myhobbyislearning.fibersocial.app

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Whether the app is in the foreground, as a state a holder can follow (chat-7f). iOS keeps no
 * socket in the background, so [com.myhobbyislearning.fibersocial.chat.ForegroundChatRoom] opens
 * the joined room's connection while this is true and closes it when it is false.
 *
 * [ForegroundActivations] is a counter of activations and cannot say "now in the background",
 * so this is a separate state. Emitters: iOS `UIApplicationDidBecomeActiveNotification` (true) and
 * `UIApplicationDidEnterBackgroundNotification` (false), in `AppSetup`. It starts true: the
 * process that builds the models was started with a scene, and a join needs a screen. A moment
 * of "inactive" (a system dialog, the app switcher) is not a background.
 */
object AppForeground {
    private val _active = MutableStateFlow(true)

    /** True while the app is in the foreground. */
    val active: StateFlow<Boolean> = _active.asStateFlow()

    private val _resumes = MutableStateFlow(0)

    /**
     * Counts the returns from the background. [active] is a state, so a collector that is
     * suspended while the app is away (iOS freezes the process) can miss the "false" and see only
     * "true" again; a counter cannot be missed. A holder that sees it rise knows its socket
     * lived through a background, where the system may have killed it without a word, and opens
     * a new one.
     */
    val resumes: StateFlow<Int> = _resumes.asStateFlow()

    /** Called by the platform's lifecycle hooks. Safe to call from any thread. */
    fun set(active: Boolean) {
        // The count first: a collector that sees "true" then reads the count of this return.
        if (active && !_active.value) _resumes.update { it + 1 }
        _active.value = active
    }
}
