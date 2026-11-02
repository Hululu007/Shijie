package com.github.tvbox.osc.mobile.data.shortdrama

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/**
 * Shares an in-flight request between prefetch and foreground callers. Each caller owns only
 * its wait: the underlying request is cancelled after the last waiter has left for [idleGraceMs].
 * Invalidating a key detaches its old request without interrupting remaining foreground waiters.
 */
internal class SharedRequestCache<K, V>(
    private val scope: CoroutineScope,
    private val capacity: Int,
    private val ttlMs: Long,
    private val idleGraceMs: Long = 200L,
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000L },
    private val valueTtlMs: (V) -> Long = { ttlMs },
) {
    init {
        require(capacity > 0)
        require(ttlMs >= 0 && idleGraceMs >= 0)
    }

    private data class Cached<V>(val value: V, val expiresAt: Long)
    private class Flight<V> {
        lateinit var task: Deferred<V>
        var waiters = 0
        var invalidated = false
        var idleJob: Job? = null
    }

    private val lock = Any()
    private val cached = LinkedHashMap<K, Cached<V>>(capacity, .75f, true)
    private val flights = mutableMapOf<K, Flight<V>>()

    suspend fun get(key: K, loader: suspend () -> V): V {
        currentCoroutineContext().ensureActive()
        val flight = synchronized(lock) {
            cached[key]?.let { value ->
                if (value.expiresAt > nowMs()) return value.value
                cached.remove(key)
            }
            val current = flights[key]?.takeUnless { it.task.isCancelled }
                ?: newFlight(key, loader).also { flights[key] = it }
            current.waiters++
            current.idleJob?.cancel()
            current.idleJob = null
            current
        }
        try {
            flight.task.start()
            return flight.task.await()
        } finally {
            release(key, flight)
        }
    }

    /** 未过期的缓存命中，供后台预热跳过重复请求。 */
    fun cached(key: K): Boolean = synchronized(lock) {
        val entry = cached[key]
        if (entry != null && entry.expiresAt > nowMs()) true
        else { cached.remove(key); false }
    }

    /** New callers resolve again; existing waiters can still consume their original result. */
    fun invalidate(key: K) = invalidateWhere { it == key }

    fun invalidateWhere(predicate: (K) -> Boolean) {
        synchronized(lock) {
            cached.keys.removeAll(predicate)
            val affected = flights.keys.filter(predicate)
            affected.forEach { key -> flights.remove(key)?.invalidated = true }
        }
    }

    private fun newFlight(key: K, loader: suspend () -> V): Flight<V> {
        val flight = Flight<V>()
        // LAZY publishes the flight before the loader can finish, including synchronous loaders.
        flight.task = scope.async(start = CoroutineStart.LAZY) {
            try {
                val value = loader()
                currentCoroutineContext().ensureActive()
                synchronized(lock) {
                    if (!flight.invalidated && flights[key] === flight) {
                        val ttl = minOf(ttlMs, valueTtlMs(value)).coerceAtLeast(0L)
                        if (ttl > 0) {
                            val now = nowMs()
                            cached.entries.removeAll { it.value.expiresAt <= now }
                            cached[key] = Cached(value, now + ttl)
                            while (cached.size > capacity) cached.remove(cached.keys.first())
                        }
                    }
                }
                value
            } finally {
                synchronized(lock) {
                    if (flights[key] === flight) flights.remove(key)
                    flight.idleJob?.cancel()
                    flight.idleJob = null
                }
            }
        }
        return flight
    }

    private fun release(key: K, flight: Flight<V>) {
        synchronized(lock) {
            flight.waiters--
            if (flight.waiters != 0 || flight.task.isCompleted) return
            flight.idleJob?.cancel()
            flight.idleJob = scope.launch {
                delay(idleGraceMs)
                val cancel = synchronized(lock) {
                    if (flight.waiters != 0 || flight.task.isCompleted) false else {
                        flight.invalidated = true
                        if (flights[key] === flight) flights.remove(key)
                        true
                    }
                }
                if (cancel) flight.task.cancel()
            }
        }
    }
}
