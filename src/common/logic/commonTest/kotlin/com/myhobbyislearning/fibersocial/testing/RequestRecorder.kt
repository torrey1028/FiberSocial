package com.myhobbyislearning.fibersocial.testing

import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi

/**
 * A list that many threads can append to safely.
 *
 * A raw Ktor `MockEngine` runs its handler on `Dispatchers.IO`, and the engines of
 * `inlineMockEngine` can still continue on another thread after a handler that suspends.
 * When the code under test sends two requests at once, a plain `mutableListOf` loses
 * entries or throws (#452). Use
 * `requestRecorder<T>()` instead and add with `+=`. The recorder is append-only. Each read
 * loads the current entries separately, so read it after the work is joined (`awaitChildren`),
 * not while other threads still add. Then it works with `size`, `single()`, `sorted()` and
 * similar.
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

    /** Removes every entry. Call it only when no other thread still adds. */
    fun clear() = entries.store(emptyList())

    override val size: Int get() = entries.load().size

    override fun get(index: Int): T = entries.load()[index]
}

fun <T> requestRecorder(): RequestRecorder<T> = RequestRecorder()

/** A map that many threads can write safely. Same rules as [RequestRecorder]: read it after the work is joined. */
@OptIn(ExperimentalAtomicApi::class)
class RequestMap<K, V> {
    private val entries = AtomicReference<Map<K, V>>(emptyMap())

    operator fun set(key: K, value: V) {
        while (true) {
            val current = entries.load()
            if (entries.compareAndSet(current, current + (key to value))) return
        }
    }

    operator fun get(key: K): V? = entries.load()[key]

    fun getValue(key: K): V = entries.load().getValue(key)
}

fun <K, V> requestMap(): RequestMap<K, V> = RequestMap()

/** A counter that many threads can increment safely. See [RequestRecorder] for why. */
@OptIn(ExperimentalAtomicApi::class)
class RequestCounter {
    private val value = AtomicInt(0)

    /** Adds one and returns the new count. */
    fun increment(): Int = value.addAndFetch(1)

    val count: Int get() = value.load()
}
