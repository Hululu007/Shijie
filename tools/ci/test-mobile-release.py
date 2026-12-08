import copy
import base64
import gzip
import importlib.util
import json
import tempfile
import unittest
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import Mock, call, patch


spec = importlib.util.spec_from_file_location("mobile_release", Path(__file__).with_name("mobile-release.py"))
mobile_release = importlib.util.module_from_spec(spec)
spec.loader.exec_module(mobile_release)


class MobileReleaseVersionTests(unittest.TestCase):
    def test_artifact_file_names_include_semantic_version(self):
        self.assertEqual(mobile_release.host_filename("1.0.0"), "Koreplay-mobile-universal-v1.0.0.apk")
        self.assertEqual(mobile_release.plugin_filename("media3", "armeabi-v7a", "1.0.0"),
                         "media3-armeabi-v7a-v1.0.0.koreplugin")

    def setUp(self):
        self.current = {
            "hostApi": 1,
            "hostVersion": "1.0.0",
            "plugins": {
                identity: {"api": 1, "versions": {abi: "1.0.0" for abi in mobile_release.ABIS}}
                for identity in ("ui", "java", "python", "node", "quickjs", "media3", "ijk")
            },
        }
        self.plugins = {
            f"{identity}/{abi}": {"fingerprint": f"{identity}-{abi}", "path": f"plugins/{identity}/{abi}/{identity}-{abi}.koreplugin"}
            for identity in self.current["plugins"] for abi in mobile_release.ABIS
        }
        self.baseline = {
            "hostFingerprint": "host-a",
            "plugins": {key: {"fingerprint": item["fingerprint"]} for key, item in self.plugins.items()},
        }

    def test_each_architecture_plugin_versions_independently(self):
        candidate = copy.deepcopy(self.plugins)
        candidate["python/arm64-v8a"]["fingerprint"] = "changed"
        result = mobile_release.calculate_plan(self.current, self.baseline, "host-a", candidate, "host.apk")
        self.assertEqual(result["changedPlugins"], ["python/arm64-v8a"])
        self.assertEqual(result["versions"]["plugins"]["python"]["versions"], {
            "arm64-v8a": "1.0.1", "armeabi-v7a": "1.0.0"
        })
        self.assertFalse(result["hostChanged"])

    def test_host_change_does_not_bump_plugins(self):
        result = mobile_release.calculate_plan(self.current, self.baseline, "host-b", self.plugins, "host.apk")
        self.assertEqual(result["versions"]["hostVersion"], "1.0.1")
        self.assertEqual(result["changedPlugins"], [])
        self.assertTrue(result["requiresRebuild"])

    def test_first_baseline_starts_all_components_at_one(self):
        result = mobile_release.calculate_plan(self.current, None, "host-a", self.plugins, "host.apk")
        self.assertEqual(result["versions"], self.current)
        self.assertTrue(result["initialized"])
        self.assertFalse(result["requiresRebuild"])

    def test_identical_build_does_not_change_versions(self):
        result = mobile_release.calculate_plan(self.current, self.baseline, "host-a", self.plugins, "host.apk")
        self.assertEqual(result["versions"], self.current)
        self.assertFalse(result["requiresRebuild"])
        self.assertEqual(result["changedPlugins"], [])

    def test_host_fingerprint_ignores_plugin_owned_files(self):
        base = {
            "files": [
                {"path": "classes.dex", "size": 3, "sha256": "a", "capability": "host"},
                {"path": "assets/ui-only.txt", "size": 3, "sha256": "b", "capability": "ui"},
            ],
            "pluginSystem": {"hostApi": 1, "exports": "exports", "imports": "imports", "resources": "resources"},
        }
        changed = copy.deepcopy(base)
        changed["files"][1]["sha256"] = "changed"
        self.assertEqual(mobile_release.host_fingerprint(base), mobile_release.host_fingerprint(changed))

    def with_extension(self):
        candidate = copy.deepcopy(self.plugins)
        for abi in mobile_release.ABIS:
            candidate[f"zhuiju/{abi}"] = {"fingerprint": f"zhuiju-{abi}", "path": f"plugins/zhuiju/{abi}/zhuiju-{abi}.koreplugin"}
        return candidate

    def test_new_extension_starts_at_one_without_migration(self):
        result = mobile_release.calculate_plan(self.current, self.baseline, "host-a", self.with_extension(), "host.apk")
        self.assertEqual(result["versions"]["extensions"]["zhuiju"]["versions"],
                         {abi: "1.0.0" for abi in mobile_release.ABIS})
        self.assertEqual(sorted(result["changedPlugins"]), [f"zhuiju/{abi}" for abi in sorted(mobile_release.ABIS)])
        self.assertEqual(result["versions"]["plugins"], self.current["plugins"])

    def test_changed_extension_bumps_only_itself(self):
        candidate = self.with_extension()
        baseline = copy.deepcopy(self.baseline)
        baseline["plugins"].update({key: {"fingerprint": item["fingerprint"]} for key, item in candidate.items() if key.startswith("zhuiju/")})
        current = copy.deepcopy(self.current)
        current["extensionApi"] = 1
        current["extensions"] = {"zhuiju": {"versions": {abi: "1.0.0" for abi in mobile_release.ABIS}}}
        candidate["zhuiju/arm64-v8a"]["fingerprint"] = "changed"
        result = mobile_release.calculate_plan(current, baseline, "host-a", candidate, "host.apk")
        self.assertEqual(result["changedPlugins"], ["zhuiju/arm64-v8a"])
        self.assertEqual(result["versions"]["extensions"]["zhuiju"]["versions"]["arm64-v8a"], "1.0.1")
        self.assertEqual(result["versions"]["plugins"], current["plugins"])

    def test_removed_builtin_plugin_still_requires_migration(self):
        candidate = {key: item for key, item in self.plugins.items() if not key.startswith("ijk/")}
        with self.assertRaises(ValueError):
            mobile_release.calculate_plan(self.current, self.baseline, "host-a", candidate, "host.apk")

    def test_restore_release_state_restores_versions_and_fingerprints(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            state_file = root / "release-state.json"
            state_file.write_text(json.dumps({"versions": self.current, "baseline": self.baseline}), encoding="utf-8")
            args = type("Args", (), {"root": root, "dist": root / "dist", "state_file": state_file})()
            mobile_release.restore_state(args)
            self.assertEqual(json.loads((root / "dist/versions.json").read_text(encoding="utf-8")), self.current)
            self.assertEqual(json.loads((root / "dist/baseline/state.json").read_text(encoding="utf-8")), self.baseline)

    def test_fresh_initialization_starts_at_one_without_fingerprint_baseline(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            versions_file = root / "tools/plugin-api/versions.json"
            versions_file.parent.mkdir(parents=True)
            versions_file.write_text(json.dumps(self.current), encoding="utf-8")
            stale_state = root / "dist/baseline/state.json"
            stale_state.parent.mkdir(parents=True)
            stale_state.write_text(json.dumps(self.baseline), encoding="utf-8")
            args = type("Args", (), {"root": root, "dist": root / "dist"})()

            mobile_release.initialize_state(args)

            self.assertEqual(json.loads((root / "dist/versions.json").read_text(encoding="utf-8")), self.current)
            self.assertFalse(stale_state.exists())

    def test_plugin_only_publish_does_not_include_host_apk(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            dist = root / "dist"
            stage = root / "stage"
            stage.mkdir()
            (stage / "host.apk").write_bytes(b"staged apk")
            fixture_spec = importlib.util.spec_from_file_location("protection_tests", Path(__file__).with_name("test-protection.py"))
            fixture_module = importlib.util.module_from_spec(fixture_spec)
            fixture_spec.loader.exec_module(fixture_module)
            fixture_module.ProtectionTests.setUpClass()
            fixture = fixture_module.ProtectionTests()
            plugin_path = "plugins/python/arm64-v8a/python-arm64-v8a.koreplugin"
            plugin_file = stage / plugin_path
            plugin_file.parent.mkdir(parents=True)
            plugin_file.write_bytes(fixture.plugin_fixture().getvalue())
            plugins = {"python/arm64-v8a": {"fingerprint": "changed", "path": plugin_path}}
            (root / "build").mkdir()
            plan = {
                "apk": "host.apk",
                "hostFingerprint": "host-a",
                "hostChanged": False,
                "plugins": plugins,
                "changedPlugins": ["python/arm64-v8a"],
                "versions": self.current,
            }
            mobile_release.write_json(root / "build/mobile-release-plan.json", plan)
            protection = {"releaseVersion": self.current["hostVersion"], "signerSha256": fixture.pin}
            args = type("Args", (), {"root": root, "dist": dist, "stage": stage})()
            with patch.object(mobile_release, "fingerprints", return_value=("host.apk", protection, "host-a", plugins)):
                mobile_release.publish(args)

            release_dirs = list((dist / "releases").iterdir())
            self.assertEqual(len(release_dirs), 1)
            release = release_dirs[0]
            metadata = json.loads((release / "release.json").read_text(encoding="utf-8"))
            self.assertFalse(metadata["changedHostContent"])
            expected_plugin = "plugins/python/arm64-v8a/python-arm64-v8a-v1.0.0.koreplugin"
            self.assertEqual(metadata["files"], [expected_plugin])
            self.assertEqual((release / expected_plugin).read_bytes(), plugin_file.read_bytes())
            self.assertFalse(any(release.rglob("*.apk")))
            self.assertFalse(any((dist / "baseline").glob("*.apk")))
    def test_migrate_fingerprints_keeps_versions_and_uses_content(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            fixture_spec = importlib.util.spec_from_file_location("protection_tests", Path(__file__).with_name("test-protection.py"))
            fixture_module = importlib.util.module_from_spec(fixture_spec)
            fixture_spec.loader.exec_module(fixture_module)
            fixture_module.ProtectionTests.setUpClass()
            fixture = fixture_module.ProtectionTests()
            published = root / "published"
            published.mkdir()
            (published / "python-arm64-v8a-v1.0.0.koreplugin").write_bytes(
                fixture.plugin_fixture(changes={"compatibility": {"hostApiMin": 1, "hostApiMax": 1, "pluginApi": 1}}).getvalue())
            verifier_spec = importlib.util.spec_from_file_location("verify_protection", Path(__file__).with_name("verify-protection.py"))
            verifier = importlib.util.module_from_spec(verifier_spec)
            verifier_spec.loader.exec_module(verifier)
            manifest = verifier.verify_plugin_package(published / "python-arm64-v8a-v1.0.0.koreplugin", fixture.pin)
            state = {"hostFingerprint": "host-a", "hostVersion": "1.0.0",
                     "plugins": {"python/arm64-v8a": {"fingerprint": "file-level", "version": manifest["pluginVersion"]}}}
            mobile_release.write_json(root / "dist/baseline/state.json", state)
            digests = root / "digests.json"
            mobile_release.write_json(digests, {"signerSha256": fixture.pin, "plugins": {"python/arm64-v8a": "c" * 64}})
            args = type("Args", (), {"dist": root / "dist", "digests": digests, "published": published})()

            mobile_release.migrate_fingerprints(args)

            migrated = json.loads((root / "dist/baseline/state.json").read_text(encoding="utf-8"))
            entry = migrated["plugins"]["python/arm64-v8a"]
            self.assertEqual(migrated["fingerprintScheme"], "content-v1")
            self.assertEqual(entry["version"], manifest["pluginVersion"])
            self.assertEqual(entry["fingerprint"], mobile_release.digest({"content": "c" * 64, "compatibility": manifest["compatibility"]}))

    def test_reused_package_keeps_released_fingerprint_and_is_not_copied(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            dist, stage = root / "dist", root / "stage"
            stage.mkdir()
            (stage / "host.apk").write_bytes(b"candidate apk")
            fixture_module = mobile_release.load_tool("test-protection")
            fixture_module.ProtectionTests.setUpClass()
            fixture = fixture_module.ProtectionTests()
            relative = "plugins/python/arm64-v8a/python.koreplugin"
            plugin_file = stage / relative
            plugin_file.parent.mkdir(parents=True)
            plugin_file.write_bytes(fixture.plugin_fixture().getvalue())
            key = "python/arm64-v8a"
            candidates = {key: {"fingerprint": "unpublished-compiler-drift", "path": relative}}
            previous = {"hostFingerprint": "host-a", "plugins": {
                key: {"fingerprint": "actual-published-content", "version": "1.0.0", "sourceFingerprint": "source-a"}}}
            mobile_release.write_json(dist / "baseline/state.json", previous)
            mobile_release.write_json(root / "build/mobile-release-plan.json", {
                "apk": "host.apk", "hostFingerprint": "host-a", "hostChanged": False,
                "plugins": candidates, "changedPlugins": [], "reusedPlugins": [key], "versions": self.current})
            protection = {"releaseVersion": "1.0.0", "signerSha256": fixture.pin}
            args = type("Args", (), {"root": root, "dist": dist, "stage": stage})()
            with patch.object(mobile_release, "fingerprints", return_value=("host.apk", protection, "host-a", candidates)):
                mobile_release.publish(args)
            self.assertEqual(mobile_release.read_json(dist / "baseline/state.json")["plugins"][key], previous["plugins"][key])
            emitted = next((dist / "releases").iterdir())
            self.assertFalse(list(emitted.rglob("*.koreplugin")))
            self.assertEqual(mobile_release.read_json(emitted / "release.json")["files"], [])


class RuntimePluginReuseTests(unittest.TestCase):
    """Exercise planning with synthetic manifests and real compatibility checks."""
    SCHEME = "runtime-plugin-inputs-v2"
    BUILTINS = ("ui", "java", "python", "node", "quickjs", "media3", "ijk")
    EXTENSIONS = ("nodeprojects", "ssh", "zhuiju")

    @staticmethod
    def symbols(*values):
        return base64.b64encode(gzip.compress("\n".join(values).encode(), mtime=0)).decode()

    def setUp(self):
        self.root = Path("release-fixture")
        self.stage, self.published = self.root / "stage", self.root / "published"
        self.current = {
            "hostVersion": "1.0.0", "hostApi": 1, "extensionApi": 1,
            "plugins": {identity: {"api": 1, "versions": {abi: "1.0.0" for abi in mobile_release.ABIS}}
                        for identity in self.BUILTINS},
            "extensions": {identity: {"versions": {abi: "1.0.0" for abi in mobile_release.ABIS}}
                           for identity in self.EXTENSIONS},
        }
        self.protection = {
            "applicationId": "com.koreplay.mobile", "signerSha256": "a" * 64,
            "variant": "universalRelease", "abis": list(mobile_release.ABIS),
            "pluginSystem": {"schema": 2, "hostApi": 1, "extensionApi": 1,
                             "apis": {identity: 1 for identity in self.BUILTINS}, "keyId": "b" * 64,
                             "exports": self.symbols("host-call"), "imports": {}, "resources": self.symbols()},
        }
        self.candidates = {}
        self.plugins = {}
        for identity in self.BUILTINS + self.EXTENSIONS:
            for abi in mobile_release.ABIS:
                key = identity + "/" + abi
                manifest = {
                    "schema": 2, "pluginId": identity, "pluginVersion": "1.0.0",
                    "abis": [abi], "variant": "universal", "guardSha256": "c" * 64,
                    "applicationId": self.protection["applicationId"], "signerSha256": self.protection["signerSha256"],
                    "contentSha256": mobile_release.digest(key),
                    "compatibility": {"hostApiMin": 1, "hostApiMax": 1, "pluginApi": 1, "keyId": "b" * 64,
                                      "exports": self.symbols(identity + "-call"),
                                      "imports": {"host": self.symbols("host-call")}, "resources": self.symbols()},
                }
                if identity in self.EXTENSIONS:
                    manifest["kind"] = "extension"
                    manifest.update(title=identity, description="Example extension", requires=[], capabilities=[])
                if identity == "nodeprojects":
                    manifest["compatibility"]["imports"].update({"node": self.symbols("node-call"), "ui": self.symbols("ui-call")})
                self.candidates[key] = manifest
                self.plugins[key] = {"path": f"plugins/{identity}/{abi}/{identity}-{abi}.koreplugin"}
        self.old = copy.deepcopy(self.candidates)
        self.source_inputs = {key: "source-" + key for key in self.plugins}
        self.historical_inputs = dict(self.source_inputs)
        self.refresh_fingerprints()
        self.baseline = {
            "hostFingerprint": "host-a", "sourceFingerprintScheme": self.SCHEME, "sourceCommit": "published-commit",
            "plugins": {key: {"fingerprint": item["fingerprint"], "version": "1.0.0",
                              "sourceFingerprint": self.source_inputs[key]} for key, item in self.plugins.items()},
        }
        self.input_tool = SimpleNamespace(INPUT_SCHEME=self.SCHEME, fingerprint_plugins=Mock(side_effect=self.inputs_at))
        self.verifier = mobile_release.load_tool("verify-protection")
        self.reuse_tool = mobile_release.load_tool("plugin-reuse")

    def refresh_fingerprints(self):
        for key, manifest in self.candidates.items():
            self.plugins[key]["fingerprint"] = mobile_release.digest({"content": manifest["contentSha256"],
                                                                      "compatibility": manifest["compatibility"]})

    def inputs_at(self, root, ref=None):
        return dict(self.source_inputs if ref is None else self.historical_inputs)

    def manifest_at(self, path, signer):
        self.assertEqual(signer, self.protection["signerSha256"])
        if path.parent == self.published:
            for key, manifest in self.old.items():
                identity, abi = key.split("/")
                if path.name == mobile_release.plugin_filename(identity, abi, manifest["pluginVersion"]):
                    return copy.deepcopy(manifest)
            raise FileNotFoundError("Published plugin not found: " + str(path))
        matches = [key for key, item in self.plugins.items() if self.stage / item["path"] == path]
        self.assertEqual(len(matches), 1)
        return copy.deepcopy(self.candidates[matches[0]])

    def context(self):
        self.refresh_fingerprints()
        tools = {"plugin-inputs": self.input_tool, "verify-protection": self.verifier, "plugin-reuse": self.reuse_tool}
        with patch.object(mobile_release, "load_tool", side_effect=tools.__getitem__), \
             patch.object(self.verifier, "verify_plugin_package", side_effect=self.manifest_at), \
             patch.object(mobile_release.subprocess, "check_output", return_value="current-commit\n"):
            return mobile_release.reuse_context(self.root, self.stage, self.published, self.baseline,
                                                self.current, self.protection, self.plugins)

    def plan(self, context):
        return mobile_release.calculate_plan(self.current, self.baseline, "host-a", self.plugins, "host.apk",
                                             context["reusedPlugins"], context["requiredPluginUpdates"])

    def test_all_runtime_plugins_and_extensions_ignore_compatible_build_drift(self):
        drifted = {key for key in self.plugins if key.startswith(("node/", "nodeprojects/"))}
        for key in drifted:
            self.candidates[key]["contentSha256"] = mobile_release.digest("compiler-drift-" + key)
        context = self.context()
        self.assertEqual(context["reusedPlugins"], sorted(self.plugins))
        self.assertEqual(set(context["ignoredBuildDrift"]), drifted)
        self.assertEqual(set(context["pluginDecisions"]), set(self.plugins))
        self.assertEqual(self.plan(context)["versions"], self.current)
        self.assertEqual(self.plan(context)["changedPlugins"], [])

    def test_player_only_baseline_migrates_using_actual_published_source_without_bumping(self):
        self.baseline["sourceFingerprintScheme"] = "player-inputs-v1"
        for key, item in self.baseline["plugins"].items():
            if key.startswith(("ijk/", "media3/")):
                item["sourceFingerprint"] = "legacy-scheme-fingerprint"
            else:
                item.pop("sourceFingerprint")
            self.candidates[key]["contentSha256"] = mobile_release.digest("compiler-drift-" + key)
        context = self.context()
        self.assertEqual(self.input_tool.fingerprint_plugins.call_args_list,
                         [call(self.root), call(self.root, "published-commit")])
        self.assertEqual(context["sourceFingerprintScheme"], self.SCHEME)
        self.assertEqual(context["reusedPlugins"], sorted(self.plugins))
        self.assertEqual(self.plan(context)["versions"], self.current)

    def test_current_scheme_fills_missing_history_without_overwriting_stored_inputs(self):
        key = "node/arm64-v8a"
        self.baseline["plugins"][key].pop("sourceFingerprint")
        self.candidates[key]["contentSha256"] = mobile_release.digest("compiler-drift")
        # A stored fingerprint wins over a reconstruction when the scheme agrees.
        self.historical_inputs["ijk/arm64-v8a"] = "different-historical-input"
        context = self.context()
        self.assertEqual(context["reusedPlugins"], sorted(self.plugins))
        self.assertEqual(context["pluginDecisions"]["ijk/arm64-v8a"], "unchanged-inputs-compatible-published-package")
        self.assertEqual(self.input_tool.fingerprint_plugins.call_count, 2)

    def test_legacy_migration_does_not_hide_changed_runtime_dependency(self):
        self.baseline["sourceFingerprintScheme"] = "player-inputs-v1"
        key = "node/arm64-v8a"
        self.source_inputs[key] = "updated-node-dependency"
        self.candidates[key]["contentSha256"] = mobile_release.digest("updated-node-code")
        context = self.context()
        self.assertEqual(context["pluginDecisions"][key], "plugin-inputs-changed")
        self.assertEqual(self.plan(context)["changedPlugins"], [key])
        self.assertEqual(self.plan(context)["versions"]["plugins"]["node"]["versions"],
                         {"arm64-v8a": "1.0.1", "armeabi-v7a": "1.0.0"})

    def test_input_edit_with_identical_runnable_content_keeps_version(self):
        key = "nodeprojects/arm64-v8a"
        self.source_inputs[key] = "comment-only-change"
        context = self.context()
        self.assertIn(key, context["reusedPlugins"])
        self.assertEqual(context["pluginDecisions"][key], "unchanged-content-compatible-published-package")
        self.assertEqual(self.plan(context)["changedPlugins"], [])

    def test_extension_metadata_change_updates_even_with_identical_payload_and_contract(self):
        key = "nodeprojects/arm64-v8a"
        original = copy.deepcopy(self.candidates[key])
        for field, value in (("title", "New title"), ("description", "New description"),
                             ("requires", ["ui", "node"]), ("capabilities", ["shell.commands"])):
            for source_changed in (False, True):
                with self.subTest(field=field, source_changed=source_changed):
                    self.candidates[key] = dict(copy.deepcopy(original), **{field: value})
                    self.source_inputs[key] = "changed-metadata-input" if source_changed else self.historical_inputs[key]
                    context = self.context()
                    self.assertEqual(self.plugins[key]["fingerprint"], self.baseline["plugins"][key]["fingerprint"])
                    self.assertNotIn(key, context["reusedPlugins"])
                    self.assertEqual(context["pluginDecisions"][key], "extension-metadata-changed")
                    self.assertEqual(context["requiredPluginUpdates"], [key])
                    plan = self.plan(context)
                    self.assertEqual(plan["changedPlugins"], [key])
                    self.assertEqual(plan["versions"]["extensions"]["nodeprojects"]["versions"],
                                     {"arm64-v8a": "1.0.1", "armeabi-v7a": "1.0.0"})

    def test_new_extension_never_requires_a_nonexistent_old_package(self):
        new_keys = {key for key in self.plugins if key.startswith("ssh/")}
        self.current["extensions"].pop("ssh")
        for key in new_keys:
            self.baseline["plugins"].pop(key)
            self.old.pop(key)
        context = self.context()
        self.assertTrue(new_keys.isdisjoint(context["reusedPlugins"]))
        self.assertEqual({context["pluginDecisions"][key] for key in new_keys}, {"new-plugin"})
        self.assertEqual(set(self.plan(context)["changedPlugins"]), new_keys)
        self.assertEqual(self.plan(context)["versions"]["extensions"]["ssh"]["versions"],
                         {abi: "1.0.0" for abi in mobile_release.ABIS})

    def test_first_release_explains_every_plugin(self):
        self.baseline = None
        self.old.clear()
        context = self.context()
        self.assertEqual(context["reusedPlugins"], [])
        self.assertEqual(set(context["pluginDecisions"]), set(self.plugins))
        self.assertEqual(set(context["pluginDecisions"].values()), {"initial-release"})

    def test_incomplete_source_inventory_fails_instead_of_silently_updating(self):
        self.source_inputs.pop("nodeprojects/arm64-v8a")
        with self.assertRaisesRegex(ValueError, "Missing source inputs.*nodeprojects/arm64-v8a"):
            self.context()

    def test_missing_published_source_commit_cannot_bootstrap_legacy_inputs(self):
        self.baseline["sourceFingerprintScheme"] = "player-inputs-v1"
        self.baseline.pop("sourceCommit")
        with self.assertRaisesRegex(ValueError, "no source commit"):
            self.context()

    def test_unreadable_published_commit_stops_migration(self):
        self.baseline["sourceFingerprintScheme"] = "player-inputs-v1"

        def unavailable_history(root, ref=None):
            if ref is not None:
                raise ValueError("git rev-parse failed: published source unavailable")
            return dict(self.source_inputs)

        self.input_tool.fingerprint_plugins.side_effect = unavailable_history
        with self.assertRaisesRegex(ValueError, "published source unavailable"):
            self.context()

    def test_missing_historical_plugin_inputs_never_authorize_drift_reuse(self):
        key = "nodeprojects/arm64-v8a"
        self.baseline["plugins"][key].pop("sourceFingerprint")
        self.historical_inputs.pop(key)
        self.candidates[key]["contentSha256"] = mobile_release.digest("unknown-source-drift")
        context = self.context()
        self.assertNotIn(key, context["reusedPlugins"])
        self.assertEqual(context["pluginDecisions"][key], "plugin-input-history-unavailable")
        self.assertEqual(self.plan(context)["changedPlugins"], [key])

    def test_missing_published_package_stops_reuse(self):
        self.old.pop("node/arm64-v8a")
        with self.assertRaisesRegex(FileNotFoundError, "node-arm64-v8a-v1.0.0"):
            self.context()

    def test_published_package_signature_failure_stops_reuse(self):
        manifest_at = self.manifest_at

        def reject_published_signature(path, signer):
            if path.parent == self.published:
                raise ValueError("Bad plugin signature")
            return manifest_at(path, signer)

        with patch.object(self, "manifest_at", side_effect=reject_published_signature):
            with self.assertRaisesRegex(ValueError, "Bad plugin signature"):
                self.context()

    def test_published_package_must_match_baseline_identity_and_content(self):
        key = "node/arm64-v8a"
        with self.subTest(mismatch="identity"):
            self.old[key]["pluginId"] = "different"
            with self.assertRaisesRegex(ValueError, "does not match baseline"):
                self.context()
        self.old[key]["pluginId"] = "node"
        with self.subTest(mismatch="content"):
            self.old[key]["contentSha256"] = mobile_release.digest("different-released-content")
            with self.assertRaisesRegex(ValueError, "fingerprint disagrees with baseline"):
                self.context()


class ReleaseVersionSkipTests(unittest.TestCase):
    def test_bump_skips_versions_containing_four(self):
        self.assertEqual(mobile_release.bump("1.0.3"), "1.0.5")
        self.assertEqual(mobile_release.bump("1.0.4"), "1.0.5")
        self.assertEqual(mobile_release.bump("1.0.13"), "1.0.15")
        self.assertEqual(mobile_release.bump("1.0.39"), "1.0.50")
        self.assertEqual(mobile_release.bump("1.3.9"), "1.3.10")
        self.assertEqual(mobile_release.bump("1.4.2"), "1.5.0")
        self.assertEqual(mobile_release.bump("4.0.0"), "5.0.0")
        self.assertEqual(mobile_release.bump("1.0.40"), "1.0.50")

    def test_bumped_versions_never_contain_four(self):
        version = "1.0.0"
        for _ in range(400):
            version = mobile_release.bump(version)
            self.assertNotIn("4", version)


if __name__ == "__main__":
    unittest.main()
