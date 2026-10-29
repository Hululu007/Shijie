package com.github.tvbox.osc.mobile.data.shortdrama

import java.io.IOException
import kotlinx.coroutines.withTimeoutOrNull

/** A source request timing out is a retryable load failure, not cancellation of the screen. */
internal class ShortDramaRequestTimeoutException(operation: String, timeoutMs: Long) :
    IOException("短剧 $operation 请求超时（${timeoutMs / 1000}秒），请重试")

private data class RequestResult<T>(val value: T)

internal suspend fun <T> withShortDramaRequestTimeout(
    timeoutMs: Long,
    operation: String,
    block: suspend () -> T,
): T {
    // withTimeoutOrNull catches only its own timeout; a parent job's cancellation still escapes.
    val result = withTimeoutOrNull(timeoutMs) { RequestResult(block()) }
        ?: throw ShortDramaRequestTimeoutException(operation, timeoutMs)
    return result.value
}
