package com.github.tvbox.osc.mobile.plugins.manager

import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.GZIPOutputStream
import org.json.JSONObject
import org.junit.Assert.assertThrows
import org.junit.Test

class PluginCompatibilityTest {
    private fun symbols(vararg values: String): String {
        val bytes = ByteArrayOutputStream()
        GZIPOutputStream(bytes).use { it.write(values.joinToString("\n").toByteArray()) }
        return Base64.getEncoder().encodeToString(bytes.toByteArray())
    }

    private fun plugin() = JSONObject().put("schema", 2).put("pluginId", "python").put("pluginVersion", "1.0.0")
        .put("builtWithHostVersion", 10).put("compatibility", JSONObject()
            .put("hostApiMin", 1).put("hostApiMax", 1).put("pluginApi", 1).put("keyId", "a".repeat(64))
            .put("exports", symbols("eval()V")).put("imports", JSONObject().put("host", symbols("request()V")))
            .put("resources", symbols("string/title=0x7f010001")))

    private fun catalog() = JSONObject().put("versionCode", 900).put("plugins", org.json.JSONArray())
        .put("pluginSystem", JSONObject().put("schema", 2).put("hostApi", 1).put("keyId", "a".repeat(64))
            .put("apis", JSONObject().put("python", 1)).put("exports", symbols("request()V"))
            .put("imports", JSONObject().put("python", symbols("eval()V")))
            .put("resources", symbols("string/title=0x7f010001")))

    @Test fun differentHostBuildAndCatalogStillLoadInstalledPlugin() {
        PluginCompatibility.check(plugin(), catalog())
    }

    @Test fun addingHostMethodsAndResourcesIsCompatible() {
        val host = catalog()
        host.getJSONObject("pluginSystem").put("exports", symbols("request()V", "newSetting()V"))
            .put("resources", symbols("string/title=0x7f010001", "string/new_setting=0x7f010002"))
        PluginCompatibility.check(plugin(), host)
    }

    @Test fun missingRequiredHostMethodIsRejected() {
        val host = catalog()
        host.getJSONObject("pluginSystem").put("exports", symbols("different()V"))
        assertThrows(IllegalArgumentException::class.java) { PluginCompatibility.check(plugin(), host) }
    }

    private fun checkHostSymbols(required: String, provided: String) {
        val candidate = plugin()
        candidate.getJSONObject("compatibility").getJSONObject("imports").put("host", symbols(required))
        val host = catalog()
        host.getJSONObject("pluginSystem").put("exports", symbols(provided))
        PluginCompatibility.check(candidate, host)
    }

    @Test fun kotlinUtilityClassCanBecomeConcreteButMustKeepPublicAccess() {
        val required = "C|Lkotlin/collections/CollectionsKt___CollectionsKt;|1025|Lkotlin/collections/CollectionsKt___CollectionsJvmKt;|"
        checkHostSymbols(required, required.replace("|1025|", "|1|"))
        listOf("|0|", "|17|").forEach { flags ->
            assertThrows(IllegalArgumentException::class.java) {
                checkHostSymbols(required, required.replace("|1025|", flags))
            }
        }
    }

    @Test fun addedIntRangeInterfaceKeepsExistingPluginsCompatible() {
        val required = "C|Lkotlin/ranges/IntRange;|17|Lkotlin/ranges/IntProgression;|Lkotlin/ranges/ClosedRange;"
        val provided = required + ",Lkotlin/ranges/OpenEndRange;"
        checkHostSymbols(required, provided)
        assertThrows(IllegalArgumentException::class.java) { checkHostSymbols(provided, required) }
    }

    @Test fun classChangesCannotNarrowAccessAddRestrictionsOrChangeKindAndParents() {
        val required = "C|Lexample/Api;|1|Ljava/lang/Object;|Lexample/First;"
        listOf(
            "C|Lexample/Api;|0|Ljava/lang/Object;|Lexample/First;",
            "C|Lexample/Api;|17|Ljava/lang/Object;|Lexample/First;",
            "C|Lexample/Api;|1025|Ljava/lang/Object;|Lexample/First;",
            "C|Lexample/Api;|513|Ljava/lang/Object;|Lexample/First;",
            "C|Lexample/Api;|1|Lexample/Other;|Lexample/First;",
            "C|Lexample/Api;|1|Ljava/lang/Object;|",
            "C|Lexample/Other;|1|Ljava/lang/Object;|Lexample/First;",
        ).forEach { provided ->
            assertThrows(IllegalArgumentException::class.java) { checkHostSymbols(required, provided) }
        }
        checkHostSymbols(required.replace("|1|", "|17|"), required)
        checkHostSymbols(required.replace("|1|", "|0|"), required)
    }

    @Test fun classComparisonDoesNotRelaxMethodOrFieldContracts() {
        listOf(
            "M|Lexample/Api;->run()V|1" to "M|Lexample/Api;->run()V|2",
            "M|Lexample/Api;->run()V|1" to "M|Lexample/Api;->run()V|9",
            "F|Lexample/Api;->value:I|1" to "F|Lexample/Api;->value:I|9",
        ).forEach { (required, provided) ->
            assertThrows(IllegalArgumentException::class.java) { checkHostSymbols(required, provided) }
        }
        checkHostSymbols("M|Lexample/Api;->run()V|25", "M|Lexample/Api;->run()V|9")
    }

    @Test fun methodImplementationsAndAccessCanWidenInTheProvider() {
        val method = "M|Lkotlin/random/Random;->nextInt()I|"
        listOf(1025 to 1, 1028 to 4, 1028 to 1, 17 to 1, 4 to 1, 0 to 4, 0 to 1).forEach { (old, new) ->
            checkHostSymbols(method + old, method + new)
        }
    }

    @Test fun methodChangesCannotNarrowAccessOrAddDispatchRestrictions() {
        val method = "M|Lexample/Api;->run()V|"
        listOf(1 to 0, 1 to 4, 1 to 2, 4 to 0, 4 to 2, 0 to 2,
            1 to 17, 1 to 1025, 1 to 9, 9 to 1, 1 to 513, 1 to -1).forEach { (old, new) ->
            assertThrows(IllegalArgumentException::class.java) { checkHostSymbols(method + old, method + new) }
        }
    }

    @Test fun privateMethodsRetainExactInvocationContracts() {
        val method = "M|Lexample/Api;->run()V|"
        checkHostSymbols(method + 2, method + 2)
        listOf(2 to 1, 2 to 0, 18 to 2, 2 to 10).forEach { (old, new) ->
            assertThrows(IllegalArgumentException::class.java) { checkHostSymbols(method + old, method + new) }
        }
    }

    @Test fun methodDirectionRulesDoNotMatchOtherOwnersNamesOrSignatures() {
        val required = "M|Lkotlin/random/Random;->nextInt()I|1025"
        listOf("M|Lother/Random;->nextInt()I|1",
            "M|Lkotlin/random/Random;->nextLong()I|1",
            "M|Lkotlin/random/Random;->nextInt(I)I|1",
            "M|Lkotlin/random/Random;->nextInt()J|1").forEach { provided ->
            assertThrows(IllegalArgumentException::class.java) { checkHostSymbols(required, provided) }
        }
    }

    @Test fun missingRequiredPluginMethodIsRejected() {
        val candidate = plugin()
        candidate.getJSONObject("compatibility").put("exports", symbols("different()V"))
        assertThrows(IllegalArgumentException::class.java) { PluginCompatibility.check(candidate, catalog()) }
    }

    @Test fun changedResourceIdIsRejected() {
        val host = catalog()
        host.getJSONObject("pluginSystem").put("resources", symbols("string/title=0x7f010002"))
        assertThrows(IllegalArgumentException::class.java) { PluginCompatibility.check(plugin(), host) }
    }

    @Test fun incompatibleHostApiPluginApiAndKeyAreRejected() {
        listOf("hostApi" to 2, "apis" to JSONObject().put("python", 2), "keyId" to "b".repeat(64)).forEach { (key, value) ->
            val host = catalog()
            host.getJSONObject("pluginSystem").put(key, value)
            assertThrows(IllegalArgumentException::class.java) { PluginCompatibility.check(plugin(), host) }
        }
    }

    @Test fun independentlyUpdatedPluginIsCompatibleWithExistingConsumer() {
        val consumer = JSONObject().put("pluginId", "ui").put("compatibility", JSONObject()
            .put("imports", JSONObject().put("python", symbols("eval()V"))))
        val provider = plugin()
        PluginCompatibility.checkPair(consumer, provider)
        provider.put("pluginVersion", "1.0.1").put("builtWithHostVersion", 999)
        PluginCompatibility.checkPair(consumer, provider)
        provider.getJSONObject("compatibility").put("exports", symbols("different()V"))
        assertThrows(IllegalArgumentException::class.java) { PluginCompatibility.checkPair(consumer, provider) }
    }

    @Test fun classCompatibilityHasTheSameDirectionBetweenIndependentPlugins() {
        val required = "C|Lexample/Runtime;|1025|Ljava/lang/Object;|Lexample/First;"
        val consumer = JSONObject().put("pluginId", "ui").put("compatibility", JSONObject()
            .put("imports", JSONObject().put("python", symbols(required))))
        val provider = plugin()
        provider.getJSONObject("compatibility").put("exports", symbols(
            required.replace("|1025|", "|1|") + ",Lexample/Second;"))
        PluginCompatibility.checkPair(consumer, provider)
        provider.getJSONObject("compatibility").put("exports", symbols(required.replace("|1025|", "|17|")))
        assertThrows(IllegalArgumentException::class.java) { PluginCompatibility.checkPair(consumer, provider) }
    }

    @Test fun absentOptionalRuntimeDoesNotBlockUi() {
        val candidate = plugin()
        candidate.getJSONObject("compatibility").getJSONObject("imports").put("node", symbols("nodeStart()V"))
        PluginCompatibility.check(candidate, catalog())
    }

    @Test fun legacyBuildLockedFormatRequiresMigration() {
        assertThrows(IllegalArgumentException::class.java) { PluginCompatibility.check(plugin().put("schema", 1), catalog()) }
    }
}
