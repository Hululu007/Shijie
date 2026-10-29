package com.github.tvbox.osc.mobile.ui.shortdrama

/** Main-thread pool: one foreground resource, with a bounded number of speculative resources. */
internal class DramaResourcePool<K, V>(private val capacity: Int = 2, private val dispose: (V) -> Unit) {
    private data class Entry<V>(val value: V, var foreground: Boolean)
    private val entries = LinkedHashMap<K, Entry<V>>()
    val size: Int get() = entries.size
    var peakSize: Int = 0
        private set

    init { require(capacity > 0) }

    fun acquire(key: K, foreground: Boolean, create: () -> V): V? {
        // Promoting a prepared item transfers the foreground lease without recreating it.
        if (foreground) entries.values.forEach { it.foreground = false }
        entries.remove(key)?.let { entry ->
            entry.foreground = entry.foreground || foreground
            entries[key] = entry
            return entry.value
        }
        if (entries.size >= capacity) {
            val victim = entries.entries.firstOrNull { !it.value.foreground } ?: return null
            entries.remove(victim.key)
            dispose(victim.value.value)
        }
        val resource = create()
        entries[key] = Entry(resource, foreground)
        peakSize = maxOf(peakSize, entries.size)
        return resource
    }

    fun release(value: V) {
        val key = entries.entries.firstOrNull { it.value.value === value }?.key ?: return
        entries.remove(key)?.let { dispose(it.value) }
    }

    fun clear() {
        val resources = entries.values.map { it.value }
        entries.clear()
        resources.forEach(dispose)
    }
}
