package com.github.tvbox.osc.mobile.data

import android.app.Activity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.util.HawkConfig
import com.github.tvbox.osc.util.HistoryHelper
import com.orhanobut.hawk.Hawk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

sealed interface ApiStatus {
    data object Idle : ApiStatus
    data object Loading : ApiStatus
    data class Ok(val message: String) : ApiStatus
    data class Fail(val message: String) : ApiStatus
}

/** 一条已保存的接口，存储格式同 core：名字 + 制表符 + 地址 */
data class ApiLine(val name: String, val url: String, val raw: String)

class ApiConfigViewModel : ViewModel() {

    private val _lines = MutableStateFlow<List<ApiLine>>(emptyList())
    val lines: StateFlow<List<ApiLine>> = _lines.asStateFlow()

    private val _activeUrl = MutableStateFlow("")
    val activeUrl: StateFlow<String> = _activeUrl.asStateFlow()

    private val _name = MutableStateFlow("")
    val name: StateFlow<String> = _name.asStateFlow()

    private val _url = MutableStateFlow("")
    val url: StateFlow<String> = _url.asStateFlow()

    private val _status = MutableStateFlow<ApiStatus>(ApiStatus.Idle)
    val status: StateFlow<ApiStatus> = _status.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        _activeUrl.value = Hawk.get(HawkConfig.API_URL, "")
        _lines.value = Hawk.get(HawkConfig.API_LINE_LIST, ArrayList<String>())
            .filter { it.isNotBlank() }
            .map { ApiLine(HistoryHelper.getApiLineName(it), HistoryHelper.getApiLineUrl(it), it) }
    }

    /** 进「添加接口」时清空表单 */
    fun startNew() {
        _name.value = ""
        _url.value = ""
        _status.value = ApiStatus.Idle
    }

    fun onNameChange(value: String) {
        _name.value = value
    }

    fun onUrlChange(value: String) {
        _url.value = value
        if (_status.value is ApiStatus.Ok || _status.value is ApiStatus.Fail) {
            _status.value = ApiStatus.Idle
        }
    }

    fun add(activity: Activity, onDone: () -> Unit) {
        val target = _url.value.trim()
        if (target.isEmpty()) {
            _status.value = ApiStatus.Fail("接口地址不能为空")
            return
        }
        writeLines { list ->
            list.removeAll { HistoryHelper.getApiLineUrl(it) == target }
            list.add(0, HistoryHelper.buildApiLine(_name.value.trim(), target))
        }
        activate(activity, target, onDone)
    }

    /** 切换到某条已保存的接口 */
    fun apply(line: ApiLine, activity: Activity, onDone: () -> Unit) {
        activate(activity, line.url, onDone)
    }

    fun removeLine(line: ApiLine) {
        val remaining = mutableListOf<ApiLine>()
        writeLines { list ->
            list.remove(line.raw)
            remaining += list.map { ApiLine(HistoryHelper.getApiLineName(it), HistoryHelper.getApiLineUrl(it), it) }
        }
        // 删掉的是当前接口时，切到剩下的第一条；没有剩下就清空
        if (line.url == _activeUrl.value) {
            val next = remaining.firstOrNull()
            Hawk.put(HawkConfig.API_URL, next?.url.orEmpty())
        }
        refresh()
    }

    private fun writeLines(block: (MutableList<String>) -> Unit) {
        val list = Hawk.get(HawkConfig.API_LINE_LIST, ArrayList<String>()).toMutableList()
        block(list)
        Hawk.put(HawkConfig.API_LINE_LIST, ArrayList(list))
        refresh()
    }

    private fun activate(activity: Activity, target: String, onDone: () -> Unit) {
        viewModelScope.launch {
            _status.value = ApiStatus.Loading
            Hawk.put(HawkConfig.API_URL, target)
            HistoryHelper.setApiHistory(target)
            refresh()

            val ok = suspendCancellableCoroutine { cont ->
                ApiConfig.get().loadConfig(true, object : ApiConfig.LoadConfigCallback {
                    override fun success() {
                        if (cont.isActive) cont.resume(true)
                    }

                    override fun error(msg: String) {
                        if (cont.isActive) cont.resume(false)
                    }

                    override fun notice(msg: String) = Unit
                }, activity)
            }

            if (ok) {
                _status.value = ApiStatus.Ok("加载成功，共 ${ApiConfig.get().sourceBeanList.size} 个站点")
                onDone()
            } else {
                _status.value = ApiStatus.Fail("加载失败，检查地址或网络")
            }
        }
    }
}