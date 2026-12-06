package com.essage.app.attachments

/**
 * A thread-safe least-recently-used map of at most [maxSize] entries, for metadata the bubbles
 * would otherwise read again each time they scroll back into view. Plain JVM, so it is testable
 * without Android's LruCache.
 */
internal class SmallLru<K : Any, V : Any>(private val maxSize: Int) {
    private val map = object : LinkedHashMap<K, V>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?): Boolean = size > maxSize
    }

    init {
        require(maxSize > 0) { "maxSize must be positive" }
    }

    operator fun get(key: K): V? = synchronized(map) { map[key] }

    operator fun set(key: K, value: V) {
        synchronized(map) { map[key] = value }
    }

    val size: Int get() = synchronized(map) { map.size }
}
