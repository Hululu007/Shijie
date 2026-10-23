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

/** 接口配置列表，交互对齐 T4ApiConfigPage 与 _ApiConfigSelectorDialog */
class ApiConfigViewModel : ViewModel() {

    private val _lines = MutableStateFlow<List<ApiLine>>(emptyList())
    val lines: StateFlow<List<ApiLine>> = _lines.asStateFlow()

    private val _activeUrl = MutableStateFlow("")
    val activeUrl: StateFlow<String> = _activeUrl.asStateFlow()

    private val _status = MutableStateFlow<ApiStatus>(ApiStatus.Idle)
    val status: StateFlow<ApiStatus> = _status.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        _activeUrl.value = Hawk.get(HawkConfig.API_URL, "")
        _lines.value = readLines().map { ApiLine(HistoryHelper.getApiLineName(it), HistoryHelper.getApiLineUrl(it), it) }
    }

    /** original 为空是新增，否则是编辑那条 */
    fun save(
        original: ApiLine?,
        name: String,
        url: String,
        activity: Activity,
        onDone: () -> Unit,
    ) {
        val wasActive = original != null && original.url == _activeUrl.value
        writeLines { list ->
            val line = HistoryHelper.buildApiLine(name, url)
            if (original == null) {
                list.removeAll { HistoryHelper.getApiLineUrl(it) == url }
                list.add(0, line)
            } else {
                val index = list.indexOfFirst { it == original.raw }
                if (index >= 0) list[index] = line else list.add(0, line)
            }
        }
        if (original == null || wasActive) activate(activity, url, onDone) else onDone()
    }

    /** 切换到某条已保存的接口 */
    fun apply(line: ApiLine, activity: Activity, onDone: () -> Unit) {
        if (line.url == _activeUrl.value) return
        activate(activity, line.url, onDone)
    }

    fun remove(line: ApiLine, activity: Activity, onDone: () -> Unit) {
        val remaining = mutableListOf<String>()
        writeLines { list ->
            list.remove(line.raw)
            remaining += list
        }
        if (line.url != _activeUrl.value) return
        val next = remaining.firstOrNull()
        if (next == null) {
            Hawk.put(HawkConfig.API_URL, "")
            refresh()
            onDone()
        } else {
            activate(activity, HistoryHelper.getApiLineUrl(next), onDone)
        }
    }

    /** 拖拽排序，结果立即落盘 */
    fun move(from: Int, to: Int) {
        val list = _lines.value
        if (from !in list.indices || to !in list.indices || from == to) return
        writeLines { raw ->
            val moved = raw.removeAt(from)
            raw.add(to, moved)
        }
    }

    fun clearStatus() {
        _status.value = ApiStatus.Idle
    }

    private fun readLines(): MutableList<String> =
        Hawk.get(HawkConfig.API_LINE_LIST, ArrayList<String>())
            .filter { it.isNotBlank() }
            .toMutableList()

    private fun writeLines(block: (MutableList<String>) -> Unit) {
        val list = readLines()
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
