import copy
import importlib.util
import json
import tempfile
import unittest
from pathlib import Path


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

    def test_restore_release_state_restores_versions_and_fingerprints(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            state_file = root / "release-state.json"
            state_file.write_text(json.dumps({"versions": self.current, "baseline": self.baseline}), encoding="utf-8")
            args = type("Args", (), {"root": root, "dist": root / "dist", "state_file": state_file})()
            mobile_release.restore_state(args)
            self.assertEqual(json.loads((root / "dist/versions.json").read_text(encoding="utf-8")), self.current)
            self.assertEqual(json.loads((root / "dist/baseline/state.json").read_text(encoding="utf-8")), self.baseline)


if __name__ == "__main__":
    unittest.main()
