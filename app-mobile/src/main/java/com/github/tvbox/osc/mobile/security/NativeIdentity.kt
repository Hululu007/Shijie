package com.github.tvbox.osc.mobile.security

import android.content.Context

internal object NativeIdentity {
    init { System.loadLibrary("mobile_guard") }
    external fun verify(context: Context): Boolean
    external fun payloadKey(context: Context): ByteArray
}
