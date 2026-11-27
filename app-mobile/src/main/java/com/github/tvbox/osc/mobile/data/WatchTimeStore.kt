package com.github.tvbox.osc.mobile.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 实际播放的累计时间，独立于续播位置和可删除、合并的历史记录。 */
object WatchTimeStore {
    private const val SAVE_INTERVAL_MS = 15_000L
    private const val TOTAL_KEY = "total_watched_ms"
    private var preferences: SharedPreferences? = null
    private var savedTotalMs = 0L
    private val _totalWatchedMs = MutableStateFlow(0L)
    val totalWatchedMs = _totalWatchedMs.asStateFlow()

    @Synchronized
    fun initialize(context: Context) {
        if (preferences != null) return
        val store = context.applicationContext.getSharedPreferences("watch_time", Context.MODE_PRIVATE)
        preferences = store
        // 旧版只有续播位置，不能据此还原实看时间；首次使用从零开始记录。
        savedTotalMs = store.getLong(TOTAL_KEY, 0L).coerceAtLeast(0L)
        _totalWatchedMs.value = savedTotalMs
    }

    @Synchronized
    fun addWatchedTime(deltaMs: Long) {
        if (deltaMs <= 0L) return
        checkNotNull(preferences) { "WatchTimeStore must be initialized before recording playback" }
        _totalWatchedMs.value += deltaMs
        if (_totalWatchedMs.value - savedTotalMs >= SAVE_INTERVAL_MS) flush()
    }

    /** SharedPreferences 在独立写入队列落盘，不随播放器会话的协程取消而丢弃。 */
    @Synchronized
    fun flush() {
        val store = preferences ?: return
        val totalMs = _totalWatchedMs.value
        if (totalMs == savedTotalMs) return
        store.edit().putLong(TOTAL_KEY, totalMs).apply()
        savedTotalMs = totalMs
    }
}
