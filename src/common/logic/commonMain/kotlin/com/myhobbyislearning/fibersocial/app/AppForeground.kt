package com.myhobbyislearning.fibersocial.app

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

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

    /** Called by the platform's lifecycle hooks. Safe to call from any thread. */
    fun set(active: Boolean) {
        _active.value = active
    }
}
