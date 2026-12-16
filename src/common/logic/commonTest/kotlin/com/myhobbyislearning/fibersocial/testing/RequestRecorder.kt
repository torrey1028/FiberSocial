package com.myhobbyislearning.fibersocial.testing

import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi

/**
 * A list that many threads can append to safely.
 *
 * Ktor's `MockEngine` runs its handler on `Dispatchers.IO`. When the code under test sends
 * two requests at once, a plain `mutableListOf` loses entries or throws (#452). Use
 * `requestRecorder<T>()` instead and add with `+=`. Reads see a snapshot of the entries that
 * were added so far, so the recorder works with `size`, `single()`, `sorted()` and similar.
 */
@OptIn(ExperimentalAtomicApi::class)
class RequestRecorder<T> : AbstractList<T>() {
    private val entries = AtomicReference<List<T>>(emptyList())

    operator fun plusAssign(item: T) = add(item)

    fun add(item: T) {
        while (true) {
            val current = entries.load()
            if (entries.compareAndSet(current, current + item)) return
        }
    }

    override val size: Int get() = entries.load().size

    override fun get(index: Int): T = entries.load()[index]
}

fun <T> requestRecorder(): RequestRecorder<T> = RequestRecorder()

/** A counter that many threads can increment safely. See [RequestRecorder] for why. */
@OptIn(ExperimentalAtomicApi::class)
class RequestCounter {
    private val value = kotlin.concurrent.atomics.AtomicInt(0)

    /** Adds one and returns the new count. */
    fun increment(): Int = value.addAndFetch(1)

    val count: Int get() = value.load()
}
