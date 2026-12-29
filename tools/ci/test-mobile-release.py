import copy
import importlib.util
import json
import os
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch


spec = importlib.util.spec_from_file_location("mobile_release", Path(__file__).with_name("mobile-release.py"))
mobile_release = importlib.util.module_from_spec(spec)
spec.loader.exec_module(mobile_release)


class MobileReleaseVersionTests(unittest.TestCase):
    def test_artifact_file_names_include_semantic_version(self):
        self.assertEqual(mobile_release.host_filename("1.0.0"), "Shijie_Mobile_1.0.0-universal.apk")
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

    def test_version_only_republish_is_refused_without_explicit_override(self):
        overrides = {key: "9.9.9" for key in self.plugins}
        with self.assertRaisesRegex(ValueError, "内容指纹没变"):
            mobile_release.check_version_only_republish(overrides, self.plugins, self.baseline)

    def test_version_only_republish_allowed_with_flag(self):
        overrides = {"python/arm64-v8a": "9.9.9"}
        os.environ["ALLOW_VERSION_ONLY_REPUBLISH"] = "1"
        try:
            mobile_release.check_version_only_republish(overrides, self.plugins, self.baseline)
        finally:
            del os.environ["ALLOW_VERSION_ONLY_REPUBLISH"]

    def test_version_bump_with_real_content_change_is_fine(self):
        candidate = copy.deepcopy(self.plugins)
        candidate["python/arm64-v8a"]["fingerprint"] = "changed"
        mobile_release.check_version_only_republish({"python/arm64-v8a": "9.9.9"}, candidate, self.baseline)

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


class DeclaredVersionTests(unittest.TestCase):
    """versions.json 是操作员声明：抬高的版本必须重发，写低了必须失败。"""

    def versions(self, host, ui, novel):
        return {
            "hostVersion": host,
            "plugins": {"ui": {"api": 1, "versions": {abi: ui for abi in mobile_release.ABIS}}},
            "extensions": {"novel": {"versions": {abi: novel for abi in mobile_release.ABIS}}},
        }

    def test_declaration_above_published_wins(self):
        seed = self.versions("1.0.20", "1.0.20", "1.0.2")
        current = self.versions("1.0.19", "1.0.19", "1.0.1")
        plugins = {"ui/arm64-v8a": {}, "novel/arm64-v8a": {}, "comic/arm64-v8a": {}}
        self.assertEqual(mobile_release.declared_versions(seed, current, plugins),
                         {"ui/arm64-v8a": "1.0.20", "novel/arm64-v8a": "1.0.2"})

    def test_declaration_equal_to_published_is_not_an_override(self):
        seed = self.versions("1.0.19", "1.0.19", "1.0.1")
        current = self.versions("1.0.19", "1.0.19", "1.0.1")
        self.assertEqual(mobile_release.declared_versions(seed, current, {"ui/arm64-v8a": {}}), {})

    def test_declaration_below_published_is_ignored(self):
        # 仓库里的种子值落后于线上（python 1.0.1 vs 已发布 1.0.2）是常态，不是笔误：
        # 已发布版本以 Release 资产的 versions.json 为准，落后的声明既不能重发也不能降级。
        seed = self.versions("1.0.18", "1.0.18", "1.0.1")
        current = self.versions("1.0.19", "1.0.19", "1.0.1")
        self.assertEqual(mobile_release.declared_versions(
            seed, current, {"ui/arm64-v8a": {}, "novel/arm64-v8a": {}}), {})


if __name__ == "__main__":
    unittest.main()
