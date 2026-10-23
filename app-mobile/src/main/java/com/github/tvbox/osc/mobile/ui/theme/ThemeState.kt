package com.github.tvbox.osc.mobile.ui.theme

import com.orhanobut.hawk.Hawk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 深色开关，存 Hawk，默认浅色 */
object ThemeState {

    private const val KEY = "darkTheme"

    private val _dark = MutableStateFlow(Hawk.get<Boolean>(KEY, false) ?: false)
    val dark: StateFlow<Boolean> = _dark.asStateFlow()

    fun setDark(value: Boolean) {
        _dark.value = value
        Hawk.put(KEY, value)
    }
}
