package com.github.tvbox.osc.mobile.data

import androidx.lifecycle.LiveData
import androidx.lifecycle.Observer
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/** 等 LiveData 第一次回调，需在主线程调用 */
suspend fun <T> LiveData<T>.awaitValue(): T = suspendCancellableCoroutine { cont ->
    val observer = object : Observer<T> {
        override fun onChanged(value: T) {
            removeObserver(this)
            if (cont.isActive) cont.resume(value)
        }
    }
    observeForever(observer)
    cont.invokeOnCancellation { removeObserver(observer) }
}