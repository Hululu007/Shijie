import base64
import copy
import gzip
import importlib.util
from pathlib import Path
import unittest


def tool(name):
    spec = importlib.util.spec_from_file_location(name.replace("-", "_"), Path(__file__).with_name(name + ".py"))
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


reuse = tool("plugin-reuse")
verify = tool("verify-protection")
release = tool("mobile-release")


def symbols(*values):
    return base64.b64encode(gzip.compress("\n".join(values).encode(), mtime=0)).decode()


class PluginReuseTests(unittest.TestCase):
    def setUp(self):
        self.catalog = {
            "applicationId": "com.koreplay.mobile", "signerSha256": "a" * 64,
            "variant": "universalRelease", "abis": ["arm64-v8a", "armeabi-v7a"],
            "pluginSystem": {"schema": 2, "hostApi": 1, "apis": {"media3": 1, "ijk": 1, "ui": 1},
                             "keyId": "b" * 64, "exports": symbols("host-call"), "imports": {}, "resources": symbols()},
        }
        self.candidates = {f"{identity}/{abi}": self.plugin(identity, abi)
                           for identity in ("media3", "ijk", "ui") for abi in self.catalog["abis"]}
        self.old = copy.deepcopy(self.candidates)
        self.eligible = {key for key in self.candidates if not key.startswith("ui/")}

    def plugin(self, identity, abi):
        return {"schema": 2, "pluginId": identity, "abis": [abi], "variant": "universal",
                "applicationId": self.catalog["applicationId"], "signerSha256": self.catalog["signerSha256"],
                "compatibility": {"hostApiMin": 1, "hostApiMax": 1, "pluginApi": 1, "keyId": "b" * 64,
                                  "exports": symbols(identity + "-call"), "imports": {"host": symbols("host-call")},
                                  "resources": symbols()}}

    def choose(self):
        return reuse.select_plugins(self.catalog, self.candidates, self.old, self.eligible, verify)

    def add_runtime_plugin(self, identity, extension=False):
        if extension:
            self.catalog["pluginSystem"]["extensionApi"] = 1
        else:
            self.catalog["pluginSystem"]["apis"][identity] = 1
        for abi in self.catalog["abis"]:
            key = identity + "/" + abi
            manifest = self.plugin(identity, abi)
            if extension:
                manifest["kind"] = "extension"
            self.candidates[key] = manifest
            self.old[key] = copy.deepcopy(manifest)
            self.eligible.add(key)

    def test_ui_or_build_drift_keeps_all_unchanged_players(self):
        self.candidates["media3/arm64-v8a"]["contentSha256"] = "new compiler layout"
        self.candidates["ijk/armeabi-v7a"]["contentSha256"] = "new synthetic/debug metadata"
        reused, _ = self.choose()
        self.assertEqual(reused, sorted(self.eligible))

    def test_real_source_or_dependency_change_is_not_reused(self):
        self.eligible.remove("media3/arm64-v8a")
        reused, _ = self.choose()
        self.assertNotIn("media3/arm64-v8a", reused)
        self.assertIn("media3/armeabi-v7a", reused)

    def test_same_git_inputs_with_changed_native_dependency_update_one_abi(self):
        key = "ijk/arm64-v8a"
        self.old[key]["files"] = [{"path": "lib/arm64-v8a/libijkplayer.so", "size": 100, "sha256": "a" * 64}]
        self.candidates[key]["files"] = [{"path": "lib/arm64-v8a/libijkplayer.so", "size": 100, "sha256": "b" * 64}]
        reused, decisions = self.choose()
        self.assertNotIn(key, reused)
        self.assertIn("ijk/armeabi-v7a", reused)
        self.assertEqual(decisions[key], "native-or-asset-content-changed")

    def test_guard_change_reseals_even_when_content_digest_is_identical(self):
        key = "ijk/arm64-v8a"
        self.old[key]["guardSha256"] = "a" * 64
        self.candidates[key]["guardSha256"] = "b" * 64
        reused, decisions = self.choose()
        self.assertNotIn(key, reused)
        self.assertIn("ijk/armeabi-v7a", reused)
        self.assertEqual(decisions[key], "guard-library-changed")
        current = {"hostVersion": "1.0.0", "plugins": {"ijk": {"versions": {"arm64-v8a": "1.0.0"}}}}
        candidates = {key: {"fingerprint": "same-content"}}
        baseline = {"hostFingerprint": "host", "plugins": copy.deepcopy(candidates)}
        plan = release.calculate_plan(current, baseline, "host", candidates, "host.apk", required_plugins=[key])
        self.assertEqual(plan["changedPlugins"], [key])
        self.assertEqual(plan["versions"]["plugins"]["ijk"]["versions"]["arm64-v8a"], "1.0.1")

    def test_new_host_requirement_updates_provider_without_blocking(self):
        self.catalog["pluginSystem"]["imports"]["media3"] = symbols("new-media3-call")
        for abi in self.catalog["abis"]:
            self.candidates[f"media3/{abi}"]["compatibility"]["exports"] = symbols("media3-call", "new-media3-call")
        reused, decisions = self.choose()
        self.assertEqual(reused, ["ijk/arm64-v8a", "ijk/armeabi-v7a"])
        self.assertTrue(decisions["media3/arm64-v8a"].startswith("host-contract-changed"))

    def test_new_ui_import_updates_only_required_provider_abi(self):
        self.candidates["ui/arm64-v8a"]["compatibility"]["imports"]["media3"] = symbols("new-media3-call")
        self.candidates["media3/arm64-v8a"]["compatibility"]["exports"] = symbols("media3-call", "new-media3-call")
        reused, _ = self.choose()
        self.assertNotIn("media3/arm64-v8a", reused)
        self.assertIn("media3/armeabi-v7a", reused)
        self.assertIn("ijk/arm64-v8a", reused)

    def test_changed_provider_updates_old_consumer_when_needed(self):
        self.eligible.remove("media3/arm64-v8a")
        self.old["ijk/arm64-v8a"]["compatibility"]["imports"]["media3"] = symbols("removed-call")
        self.candidates["ijk/arm64-v8a"]["compatibility"]["imports"]["media3"] = symbols("media3-call")
        reused, _ = self.choose()
        self.assertNotIn("ijk/arm64-v8a", reused)
        self.assertIn("ijk/armeabi-v7a", reused)

    def test_removed_provider_refreshes_old_consumer_only_for_affected_abi(self):
        key = "ijk/arm64-v8a"
        self.old[key]["compatibility"]["imports"]["removed"] = symbols("old-call")
        reused, decisions = self.choose()
        self.assertEqual(reused, sorted(self.eligible - {key}))
        self.assertEqual(decisions[key], "plugin-contract-changed: ijk/arm64-v8a -> removed/arm64-v8a")

    def test_rebuilt_consumer_with_missing_provider_still_fails(self):
        key = "ijk/arm64-v8a"
        self.old[key]["compatibility"]["imports"]["removed"] = symbols("old-call")
        self.candidates[key]["compatibility"]["imports"]["removed"] = symbols("old-call")
        with self.assertRaisesRegex(ValueError, "Plugin ijk/arm64-v8a requires missing provider removed/arm64-v8a"):
            self.choose()

    def test_new_resources_and_key_use_new_build_normally(self):
        for mutation in ("resources", "keyId"):
            with self.subTest(mutation=mutation):
                self.setUp()
                self.old["ijk/arm64-v8a"]["compatibility"][mutation] = symbols("removed-resource") if mutation == "resources" else "c" * 64
                reused, _ = self.choose()
                self.assertNotIn("ijk/arm64-v8a", reused)

    def test_first_release_uses_new_packages(self):
        self.eligible.clear()
        self.old.clear()
        self.assertEqual(self.choose()[0], [])

    def test_actual_broken_new_package_still_fails(self):
        self.candidates["ui/arm64-v8a"]["compatibility"]["imports"]["media3"] = symbols("nonexistent-call")
        with self.assertRaisesRegex(ValueError, "Incompatible built plugins"):
            self.choose()

    def test_actual_missing_dependency_still_fails(self):
        self.candidates["ui/arm64-v8a"]["compatibility"]["imports"]["missing"] = symbols("missing-call")
        with self.assertRaisesRegex(ValueError, "missing provider"):
            self.choose()

    def test_real_plugin_change_and_host_release_continue_with_drifted_player(self):
        current = {"hostVersion": "1.0.6", "plugins": {
            identity: {"api": 1, "versions": {abi: "1.0.1" for abi in self.catalog["abis"]}}
            for identity in ("media3", "ijk", "ui")}}
        candidates = {key: {"fingerprint": "new-" + key, "path": key} for key in self.candidates}
        baseline = {"hostFingerprint": "old-host", "plugins": {key: {"fingerprint": "old-" + key} for key in candidates}}
        result = release.calculate_plan(current, baseline, "new-host", candidates, "host.apk", self.eligible)
        self.assertTrue(result["hostChanged"])
        self.assertEqual(result["changedPlugins"], ["ui/arm64-v8a", "ui/armeabi-v7a"])
        self.assertEqual(result["versions"]["plugins"]["media3"], current["plugins"]["media3"])
        self.assertEqual(result["versions"]["plugins"]["ijk"], current["plugins"]["ijk"])

    def test_all_builtin_and_extension_plugins_reuse_compatible_published_packages(self):
        for identity in ("java", "python", "node", "quickjs"):
            self.add_runtime_plugin(identity)
        for identity in ("nodeprojects", "ssh", "zhuiju"):
            self.add_runtime_plugin(identity, extension=True)
        self.eligible.update(key for key in self.candidates if key.startswith("ui/"))
        for key in self.candidates:
            self.candidates[key]["contentSha256"] = "unrelated-compiler-drift-" + key
        reused, decisions = self.choose()
        self.assertEqual(reused, sorted(self.candidates))
        self.assertEqual(set(decisions.values()), {"unchanged-inputs-compatible-published-package"})

    def test_changed_node_provider_refreshes_only_incompatible_project_manager_abi(self):
        self.add_runtime_plugin("node")
        self.add_runtime_plugin("nodeprojects", extension=True)
        self.eligible.remove("node/arm64-v8a")
        for abi in self.catalog["abis"]:
            key = "nodeprojects/" + abi
            self.candidates[key]["compatibility"]["imports"]["node"] = symbols("node-call")
            self.old[key]["compatibility"]["imports"]["node"] = symbols("node-call")
        self.old["nodeprojects/arm64-v8a"]["compatibility"]["imports"]["node"] = symbols("removed-node-call")
        reused, decisions = self.choose()
        self.assertNotIn("node/arm64-v8a", reused)
        self.assertNotIn("nodeprojects/arm64-v8a", reused)
        self.assertIn("node/armeabi-v7a", reused)
        self.assertIn("nodeprojects/armeabi-v7a", reused)
        self.assertEqual(decisions["nodeprojects/arm64-v8a"],
                         "plugin-contract-changed: nodeprojects/arm64-v8a -> node/arm64-v8a")

    def test_extension_with_missing_host_method_uses_rebuilt_package(self):
        self.add_runtime_plugin("ssh", extension=True)
        self.old["ssh/arm64-v8a"]["compatibility"]["imports"]["host"] = symbols("removed-host-call")
        reused, decisions = self.choose()
        self.assertNotIn("ssh/arm64-v8a", reused)
        self.assertIn("ssh/armeabi-v7a", reused)
        self.assertTrue(decisions["ssh/arm64-v8a"].startswith("host-contract-changed"))

    def test_changed_runtime_native_asset_cannot_hide_behind_unchanged_source(self):
        self.add_runtime_plugin("node")
        key = "node/arm64-v8a"
        self.old[key]["files"] = [{"path": "assets/nodejs/npm.tgz", "size": 100, "sha256": "a" * 64}]
        self.candidates[key]["files"] = [{"path": "assets/nodejs/npm.tgz", "size": 100, "sha256": "b" * 64}]
        reused, decisions = self.choose()
        self.assertNotIn(key, reused)
        self.assertIn("node/armeabi-v7a", reused)
        self.assertEqual(decisions[key], "native-or-asset-content-changed")

    def test_signed_extension_metadata_change_blocks_reuse_for_one_abi(self):
        self.add_runtime_plugin("nodeprojects", extension=True)
        key = "nodeprojects/arm64-v8a"
        for field, value in (("title", "New title"), ("description", "New description"),
                             ("requires", ["ui"]), ("capabilities", ["shell.commands"])):
            with self.subTest(field=field):
                self.candidates[key] = copy.deepcopy(self.old[key])
                self.candidates[key][field] = value
                reused, decisions = self.choose()
                self.assertNotIn(key, reused)
                self.assertIn("nodeprojects/armeabi-v7a", reused)
                self.assertEqual(decisions[key], "extension-metadata-changed")


if __name__ == "__main__":
    unittest.main()
