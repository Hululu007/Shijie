package com.github.tvbox.osc.mobile.data

import androidx.lifecycle.LiveData
import androidx.lifecycle.Observer
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/** 等 LiveData 的下一次回调，跳过注册时已有的旧值。需在主线程调用 */
suspend fun <T> LiveData<T>.awaitNext(): T = suspendCancellableCoroutine { cont ->
    var registered = false
    val observer = object : Observer<T> {
        override fun onChanged(value: T) {
            if (!registered) return
            removeObserver(this)
            if (cont.isActive) cont.resume(value)
        }
    }
    observeForever(observer)
    registered = true
    cont.invokeOnCancellation { removeObserver(observer) }
}
