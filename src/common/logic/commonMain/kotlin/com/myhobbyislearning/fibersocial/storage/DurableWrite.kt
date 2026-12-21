package com.myhobbyislearning.fibersocial.storage

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Starts [write] in this scope and lets it finish even when this scope is cancelled while the
 * write runs. The scope should be an app-lifetime scope: a composition scope ends when the
 * user leaves the screen, and the write must not end with it.
 */
internal fun CoroutineScope.launchDurable(write: suspend () -> Unit): Job =
    launch { withContext(NonCancellable) { write() } }
