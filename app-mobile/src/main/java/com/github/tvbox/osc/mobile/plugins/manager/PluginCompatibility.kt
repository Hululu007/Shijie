package com.github.tvbox.osc.mobile.plugins.manager

import java.util.Base64
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.util.zip.GZIPInputStream

/** Compatibility is signed by the issuer; APK build numbers are informational. */
object PluginCompatibility {
    @JvmStatic
    fun check(plugin: JSONObject, catalog: JSONObject) {
        require(plugin.getInt("schema") == 2) { "此插件为旧测试格式，请更新一次插件；新版支持保留插件升级本体" }
        val system = catalog.getJSONObject("pluginSystem")
        require(system.getInt("schema") == 2) { "请更新本体以支持此插件格式" }
        val compatibility = plugin.getJSONObject("compatibility")
        val minimum = compatibility.getInt("hostApiMin")
        val maximum = compatibility.getInt("hostApiMax")
        require(minimum > 0 && maximum >= minimum && system.getInt("hostApi") in minimum..maximum) {
            "插件接口与本体不兼容，请更新本体或此插件"
        }
        val id = plugin.getString("pluginId")
        if (plugin.optString("kind") == "extension") {
            // Extensions are not listed in the host catalog; they share one extension interface version.
            require(!system.getJSONObject("apis").has(id) && id.matches(Regex("[a-z][a-z0-9]{0,39}"))) { "扩展插件编号无效" }
            require(system.optInt("extensionApi", -1) == compatibility.getInt("pluginApi")) {
                "此扩展插件需要更新本体后才能使用"
            }
        } else {
            require(system.getJSONObject("apis").optInt(id, -1) == compatibility.getInt("pluginApi")) {
                "此插件接口版本不受本体支持"
            }
        }
        require(compatibility.getString("keyId") == system.getString("keyId")) { "此插件使用了不受支持的加密密钥版本" }
        checkSymbols(compatibility.getJSONObject("imports").optString("host"), system.getString("exports"), "插件需要的本体接口不可用，请更新此插件或本体")
        checkSymbols(system.getJSONObject("imports").optString(id), compatibility.getString("exports"), "插件缺少本体需要的接口，请更新此插件")
        checkSymbols(compatibility.optString("resources"), system.optString("resources"), "插件需要的界面资源不可用，请更新此插件或本体")
    }

    internal fun checkGuard(plugin: JSONObject, catalog: JSONObject, abi: String) {
        val path = "lib/$abi/libmobile_guard.so"
        val entries = catalog.getJSONArray("files")
        val guard = (0 until entries.length()).asSequence().map(entries::getJSONObject).firstOrNull { it.getString("path") == path }
        require(guard != null && guard.getString("sha256") == plugin.getString("guardSha256")) {
            "${plugin.getString("pluginId")} 插件与当前本体的原生库不匹配，请从同一发布页选择对应架构的插件"
        }
    }

    @JvmStatic
    fun checkPair(consumer: JSONObject, provider: JSONObject) {
        val required = consumer.getJSONObject("compatibility").getJSONObject("imports").optString(provider.getString("pluginId"))
        checkSymbols(required, provider.getJSONObject("compatibility").getString("exports"),
            "${consumer.getString("pluginId")} 与 ${provider.getString("pluginId")} 插件接口不兼容，请更新受影响的插件")
    }

    private fun checkSymbols(required: String?, provided: String, message: String) {
        if (required.isNullOrEmpty()) return
        val available = symbols(provided)
        require(symbols(required).entries.all { symbol ->
            symbol in available.entries || when {
                symbol.startsWith("C|") -> available.classes[symbol.substringAfter('|').substringBefore('|')]?.let {
                    compatibleClassSymbol(symbol, it)
                } == true
                symbol.startsWith("M|") -> available.methods[symbol.substringAfter('|').substringBefore('|')]?.let {
                    compatibleMethodSymbol(symbol, it)
                } == true
                else -> false
            }
        }) { message }
    }

    // Startup checks every installed plugin against the host and each other, so the same ~30k-symbol
    // sets would otherwise be decompressed again for every pair. Keyed by the encoded string itself.
    private data class BinarySymbols(
        val entries: Set<String>,
        val classes: Map<String, String>,
        val methods: Map<String, String>,
    )

    private val decoded = java.util.Collections.synchronizedMap(object : LinkedHashMap<String, BinarySymbols>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, BinarySymbols>?) = size > 32
    })

    private fun symbols(encoded: String): BinarySymbols = decoded[encoded] ?: decode(encoded).also { decoded[encoded] = it }

    private fun decode(encoded: String): BinarySymbols {
        require(encoded.length <= 8 * 1024 * 1024) { "插件接口信息过大" }
        val result = HashSet<String>()
        var total = 0L
        GZIPInputStream(ByteArrayInputStream(Base64.getDecoder().decode(encoded))).bufferedReader(Charsets.UTF_8).use { reader ->
            while (true) {
                val line = reader.readLine() ?: break
                total += line.length + 1
                require(total <= 64L * 1024 * 1024 && result.size < 1_000_000) { "插件接口信息过大" }
                if (line.isNotEmpty()) result.add(canonicalSymbol(line))
            }
        }
        fun indexed(prefix: String) = result.asSequence().filter { it.startsWith(prefix) }
            .associateBy { it.substringAfter('|').substringBefore('|') }
        return BinarySymbols(result, indexed("C|"), indexed("M|"))
    }

    /** Same class/parent and existing interfaces must survive. Provider additions are compatible. */
    private fun compatibleClassSymbol(required: String, provided: String): Boolean {
        val old = required.split('|')
        val new = provided.split('|')
        if (old.size != 5 || new.size != 5 || old[0] != "C" || old.take(2) != new.take(2) || old[3] != new[3]) return false
        val oldFlags = old[2].toIntOrNull() ?: return false
        val newFlags = new[2].toIntOrNull() ?: return false
        // Public widening, removal of final, and abstract -> concrete are safe.
        // Visibility narrowing or new inheritance/instantiation restrictions are not.
        if (oldFlags < 0 || newFlags < 0 || ((oldFlags xor newFlags) and 0x411.inv()) != 0) return false
        if ((oldFlags and 0x1) != 0 && (newFlags and 0x1) == 0) return false
        if ((oldFlags and 0x10) == 0 && (newFlags and 0x10) != 0) return false
        if ((oldFlags and 0x400) == 0 && (newFlags and 0x400) != 0) return false
        return new[4].split(',').filter { it.isNotEmpty() }.toSet()
            .containsAll(old[4].split(',').filter { it.isNotEmpty() })
    }

    /** Implementation/access widening must preserve invocation and overriding semantics. */
    private fun compatibleMethodSymbol(required: String, provided: String): Boolean {
        val old = required.split('|')
        val new = provided.split('|')
        if (old.size != 3 || new.size != 3 || old[0] != "M" || old.take(2) != new.take(2)) return false
        val oldFlags = old[2].toIntOrNull() ?: return false
        val newFlags = new[2].toIntOrNull() ?: return false
        if (oldFlags < 0 || newFlags < 0 || ((oldFlags xor newFlags) and 0x417.inv()) != 0) return false
        val oldAccess = oldFlags and 7
        val newAccess = newFlags and 7
        if (oldAccess !in setOf(0, 1, 2, 4) || newAccess !in setOf(0, 1, 2, 4)) return false
        // Private methods use invoke-direct; changed visibility may change dispatch.
        if (oldAccess == 2) return oldFlags == newFlags
        if (newAccess == 2 || oldAccess == 1 && newAccess != 1) return false
        if (oldAccess == 4 && newAccess !in setOf(1, 4)) return false
        if ((oldFlags and 0x10) == 0 && (newFlags and 0x10) != 0) return false
        if ((oldFlags and 0x400) == 0 && (newFlags and 0x400) != 0) return false
        return true
    }

    /**
     * ACC_FINAL (0x10) on static methods (ACC_STATIC = 0x08) has no invoke-static binary compatibility
     * impact; R8 may clear or preserve it on static facades (such as Kotlin stdlib StringsKt) between host builds.
     */
    private fun canonicalSymbol(symbol: String): String {
        if (!symbol.startsWith("M|")) return symbol
        val lastSep = symbol.lastIndexOf('|')
        if (lastSep <= 1) return symbol
        val flags = symbol.substring(lastSep + 1).toIntOrNull() ?: return symbol
        if ((flags and 0x08) == 0 || (flags and 0x10) == 0) return symbol
        return symbol.substring(0, lastSep + 1) + (flags and 0x10.inv())
    }
}
