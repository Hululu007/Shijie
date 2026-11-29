package com.github.tvbox.osc.mobile.plugins.manager

import android.content.Context
import android.os.Build
import android.os.Process
import com.github.tvbox.osc.mobile.bootstrap.CapabilityBootstrap
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 运行时自检：把插件挂载、WebView、Chaquopy 的关键状态拼成一段可复制的文本，
 * 方便远端用户把问题现场发回来，不用等日志。
 */
internal object RuntimeSelfCheck {

    private val pythonModules = listOf("jsonpath", "requests", "lxml", "ujson", "Crypto", "bs4", "pyquery", "cachetools", "urllib3")

    suspend fun collect(context: Context): String {
        val lines = mutableListOf<String>()
        val app = context.applicationContext
        val now = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
        lines += "自检 $now"

        val info = runCatching { app.packageManager.getPackageInfo(app.packageName, 0) }.getOrNull()
        lines += "应用 ${info?.versionName ?: "?"} (${info?.let { if (Build.VERSION.SDK_INT >= 28) it.longVersionCode else @Suppress("DEPRECATION") it.versionCode.toLong() } ?: 0L})"
        lines += "设备 ${Build.MANUFACTURER} ${Build.MODEL} / Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
        lines += "ABI ${if (Process.is64Bit()) "arm64-v8a" else "armeabi-v7a"}"

        lines += ""
        lines += "[插件]"
        lines += "已加载 ${CapabilityBootstrap.installedCapabilities().sorted().joinToString(",")}"
        lines += "资源包挂载 ${CapabilityBootstrap.mountedAssetPackCount()} 个"
        val failures = CapabilityBootstrap.pluginFailures()
        if (failures.isNotEmpty()) {
            lines += "被拒 ${failures.size} 个"
            failures.forEach { (id, reason) -> lines += "  $id: $reason" }
        }
        val pluginDir = File(app.noBackupFilesDir, "plugins")
        val installed = pluginDir.listFiles()?.filter { it.name.endsWith(".koreplugin") }?.sortedBy { it.name } ?: emptyList()
        if (installed.isEmpty()) {
            lines += "安装包 无"
        } else {
            lines += "安装包 ${installed.size} 个"
            installed.forEach { file ->
                lines += "  ${file.name} ${file.length() / 1024}KB"
            }
        }

        val nativeWarnings = CapabilityBootstrap.nativeLoadWarnings()
        if (nativeWarnings.isNotEmpty()) {
            lines += ""
            lines += "[本地库兼容性]"
            lines += "FFmpeg 依赖预加载异常，Media3 系统解码仍保留；强制软解可能不可用"
            nativeWarnings.forEach { (name, reason) -> lines += "  $name: $reason" }
        }

        lines += ""
        lines += "[WebView]"
        lines += "包 ${runCatching { android.webkit.WebSettings.getDefaultUserAgent(app) }.fold(
            onSuccess = { "就绪" },
            onFailure = { "初始化失败：${it.cause?.message ?: it.message}" },
        )}"
        lines += "版本 ${runCatching {
            if (Build.VERSION.SDK_INT >= 26) {
                android.webkit.WebView.getCurrentWebViewPackage()?.let { "${it.packageName} ${it.versionName}" }
            } else null
        }.getOrNull() ?: "未知"}"

        lines += ""
        lines += "[Python]"
        val imy = runCatching { app.assets.list("chaquopy")?.filter { it.endsWith(".imy") }.orEmpty() }.getOrDefault(emptyList())
        lines += "chaquopy 资源 ${if (imy.isEmpty()) "缺失" else imy.joinToString(",")}"
        lines += pythonReport()

        return lines.joinToString("\n")
    }

    /** 全部走反射：python 运行时只装在 python 插件里，宿主编译期不能直接引用。 */
    private fun pythonReport(): String {
        val pythonClass = runCatching { Class.forName("com.chaquo.python.Python") }.getOrNull()
            ?: return "运行时 未安装 python 插件"
        val started = runCatching { pythonClass.getMethod("isStarted").invoke(null) as Boolean }.getOrDefault(false)
        if (!started) return "运行时 未启动（没有加载过 py 源）"
        val instance = runCatching { pythonClass.getMethod("getInstance").invoke(null) }.getOrNull()
            ?: return "运行时 启动异常"
        val getModule = runCatching { pythonClass.getMethod("getModule", String::class.java) }.getOrNull()
            ?: return "运行时 接口不匹配"
        val version = runCatching {
            val sys = getModule.invoke(instance, "sys")
            sys.javaClass.getMethod("toString").invoke(sys).toString()
        }.getOrNull()
        val builtins = runCatching { getModule.invoke(instance, "builtins") }.getOrNull()
            ?: return "运行时 无 builtins"
        val callAttr = runCatching {
            builtins.javaClass.getMethod("callAttr", String::class.java, Array<Any>::class.java)
        }.getOrNull() ?: return "运行时 无 callAttr"

        val lines = mutableListOf<String>()
        if (version != null) lines += "运行时 已启动"
        pythonModules.forEach { name ->
            val result = runCatching { callAttr.invoke(builtins, "__import__", arrayOf<Any>(name)) }
            lines += if (result.isSuccess) "  import $name ok" else "  import $name 失败：${result.exceptionOrNull()?.cause?.message ?: result.exceptionOrNull()?.message}"
        }
        return lines.joinToString("\n")
    }
}
