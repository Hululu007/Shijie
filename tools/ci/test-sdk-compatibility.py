import copy
import importlib.util
import json
import unittest
from pathlib import Path
from unittest import mock


def load_tool(name):
    spec = importlib.util.spec_from_file_location(name.replace("-", "_"), Path(__file__).with_name(name + ".py"))
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


sdk = load_tool("verify-sdk-compatibility")
fixtures = load_tool("test-published-extensions")


class SdkSurfaceTests(unittest.TestCase):
    def setUp(self):
        self.public_class = "C|Lexample/Api;|1|Ljava/lang/Object;|"
        self.public_method = "M|Lexample/Api;->run()V|1"
        self.snapshot = {"schema": 1, "provenance": {"commit": "frozen-sdk"},
                         "providers": {"host": sdk.encode_symbols({self.public_class, self.public_method})}}
        self.catalog = {"abis": ["arm64-v8a", "armeabi-v7a"],
                        "pluginSystem": {"exports": self.snapshot["providers"]["host"]}}

    def check(self, symbols):
        self.catalog["pluginSystem"]["exports"] = sdk.encode_symbols(symbols)
        return sdk.check_sdk_surface(self.snapshot, self.catalog, {})

    def test_existing_public_sdk_is_accepted(self):
        self.assertTrue(self.check({self.public_class, self.public_method})["compatible"])

    def test_new_public_api_is_allowed(self):
        self.assertTrue(self.check({self.public_class, self.public_method, "M|Lexample/Api;->added()V|1"})["compatible"])

    def test_jar_public_access_override_requires_actual_public_dex_contract(self):
        old = "C|Lexample/Api;|16|Ljava/lang/Object;|"
        restored = "C|Lexample/Api;|17|Ljava/lang/Object;|"
        self.snapshot["provenance"]["selection"] = "jvm-public-surface-v1"
        self.snapshot["providers"]["host"] = sdk.encode_symbols({old, self.public_method})
        self.snapshot["runtimeAccessOverrides"] = {"C|Lexample/Api;": 1}
        self.assertFalse(self.check({old, self.public_method})["compatible"])
        self.assertTrue(self.check({restored, self.public_method})["compatible"])
        self.assertEqual(sdk.verifier.interface_symbols(self.snapshot["providers"]["host"]), {old, self.public_method})

    def test_unknown_or_invalid_access_override_fails_closed(self):
        for overrides in ({"C|Lexample/Unknown;": 1}, {"M|Lexample/Api;->run()V": 1},
                          {"C|Lexample/Api;": 4}, {"C|Lexample/Api;": True}, []):
            self.snapshot["runtimeAccessOverrides"] = overrides
            with self.subTest(overrides=overrides), self.assertRaises(ValueError):
                self.check({self.public_class, self.public_method})

    def test_missing_method_is_reported_exactly(self):
        report = self.check({self.public_class})
        self.assertFalse(report["compatible"])
        self.assertEqual(report["providers"][0]["missing"], [self.public_method])

    def test_private_and_package_members_are_not_consumer_api(self):
        members = {self.public_class, self.public_method, "M|Lexample/Api;->privateMethod()V|2",
                   "M|Lexample/Api;->packageMethod()V|0", "F|Lexample/Api;->privateField:I|2",
                   "F|Lexample/Api;->packageField:I|0", "M|Lexample/Api;-><clinit>()V|8"}
        self.snapshot["providers"]["host"] = sdk.encode_symbols(members)
        report = self.check({self.public_class, self.public_method})
        self.assertTrue(report["compatible"])
        self.assertEqual(report["providers"][0]["requiredSymbolCount"], 2)

    def test_public_members_of_unreachable_package_class_are_not_api(self):
        members = {self.public_class, self.public_method, "C|Lexample/Internal;|0|Ljava/lang/Object;|",
                   "M|Lexample/Internal;->publicMethod()V|1"}
        self.snapshot["providers"]["host"] = sdk.encode_symbols(members)
        self.assertTrue(self.check({self.public_class, self.public_method})["compatible"])

    def test_protected_class_method_and_field_are_required(self):
        members = {"C|Lexample/Outer$Protected;|4|Ljava/lang/Object;|",
                   "M|Lexample/Outer$Protected;->extend()V|4", "F|Lexample/Outer$Protected;->value:I|4"}
        self.snapshot["providers"]["host"] = sdk.encode_symbols(members)
        report = self.check(set())
        self.assertEqual(set(report["providers"][0]["missing"]), members)

    def test_package_superclass_and_its_inherited_api_are_retained(self):
        child = "C|Lexample/Api;|1|Lexample/InternalBase;|"
        parent = "C|Lexample/InternalBase;|0|Lexample/Grandparent;|"
        grandparent = "C|Lexample/Grandparent;|0|Ljava/lang/Object;|"
        inherited = "M|Lexample/InternalBase;->inherited()V|1"
        protected = "M|Lexample/Grandparent;->protectedMethod()V|4"
        private = "M|Lexample/InternalBase;->privateMethod()V|2"
        members = {child, parent, grandparent, inherited, protected, private}
        self.snapshot["providers"]["host"] = sdk.encode_symbols(members)
        report = self.check({child, parent, grandparent, protected})
        self.assertEqual(report["providers"][0]["missing"], [inherited])
        self.assertEqual(report["providers"][0]["requiredSymbolCount"], 5)

    def test_supertype_closure_crosses_provider_boundaries(self):
        child = "C|Lexample/Api;|1|Lexample/RuntimeBase;|"
        parent = "C|Lexample/RuntimeBase;|0|Ljava/lang/Object;|"
        inherited = "M|Lexample/RuntimeBase;->inherited()V|1"
        surface = sdk.public_surface({"host": sdk.encode_symbols({child}),
                                      "node": sdk.encode_symbols({parent, inherited})})
        self.assertEqual(surface["node"], {parent, inherited})

    def test_directional_class_relaxation_and_added_interfaces_are_allowed(self):
        old = "C|Lexample/Api;|1025|Ljava/lang/Object;|Lexample/First;"
        new = "C|Lexample/Api;|1|Ljava/lang/Object;|Lexample/First;,Lexample/Second;"
        self.snapshot["providers"]["host"] = sdk.encode_symbols({old, self.public_method})
        self.assertTrue(self.check({new, self.public_method})["compatible"])

    def test_access_narrowing_static_change_and_new_final_are_rejected(self):
        for changed in ("C|Lexample/Api;|0|Ljava/lang/Object;|",
                        "C|Lexample/Api;|17|Ljava/lang/Object;|"):
            with self.subTest(changed=changed):
                self.assertFalse(self.check({changed, self.public_method})["compatible"])
        for changed in ("M|Lexample/Api;->run()V|2", "M|Lexample/Api;->run()V|9"):
            with self.subTest(changed=changed):
                self.assertFalse(self.check({self.public_class, changed})["compatible"])

    def test_static_final_method_canonicalization_matches_runtime(self):
        self.snapshot["providers"]["host"] = sdk.encode_symbols({self.public_class, "M|Lexample/Api;->run()V|25"})
        self.assertTrue(self.check({self.public_class, "M|Lexample/Api;->run()V|9"})["compatible"])

    def test_missing_runtime_provider_is_reported_for_each_abi(self):
        self.snapshot["providers"] = {"node": sdk.encode_symbols({self.public_class, self.public_method})}
        report = sdk.check_sdk_surface(self.snapshot, self.catalog, {})
        self.assertFalse(report["compatible"])
        self.assertEqual([item["abi"] for item in report["providers"]], self.catalog["abis"])
        self.assertTrue(all(not item["providerPresent"] for item in report["providers"]))

    def test_malformed_snapshot_fails_closed(self):
        for providers in ({}, {"host": sdk.encode_symbols({"M|bad-symbol|1"})},
                          {"host": sdk.encode_symbols({"C|Lexample/Api;|bad|Ljava/lang/Object;|"})}):
            with self.subTest(providers=providers):
                snapshot = copy.deepcopy(self.snapshot)
                snapshot["providers"] = providers
                with self.assertRaises(ValueError):
                    sdk.check_sdk_surface(snapshot, self.catalog, {})

    def test_precise_jvm_snapshot_keeps_nonpublic_descriptor_types(self):
        descriptor_type = "C|Lexample/InternalResult;|0|Ljava/lang/Object;|"
        method = "M|Lexample/Api;->result()Lexample/InternalResult;|1"
        self.snapshot["provenance"]["selection"] = "jvm-public-surface-v1"
        self.snapshot["providers"]["host"] = sdk.encode_symbols({self.public_class, method, descriptor_type})
        report = self.check({self.public_class, method})
        self.assertFalse(report["compatible"])
        self.assertEqual(report["providers"][0]["missing"], [descriptor_type])

    def test_precise_jvm_snapshot_requires_selected_inherited_member(self):
        parent = "C|Lexample/Base;|0|Ljava/lang/Object;|"
        inherited = "M|Lexample/Base;->inherited()V|1"
        self.snapshot["provenance"]["selection"] = "jvm-public-surface-v1"
        self.snapshot["providers"]["host"] = sdk.encode_symbols({parent, inherited})
        report = self.check({parent})
        self.assertEqual(report["providers"][0]["missing"], [inherited])

    def test_precise_jvm_snapshot_still_rejects_malformed_symbols(self):
        self.snapshot["provenance"]["selection"] = "jvm-public-surface-v1"
        self.snapshot["providers"]["host"] = sdk.encode_symbols({"M|bad-symbol|1"})
        with self.assertRaises(ValueError):
            sdk.check_sdk_surface(self.snapshot, self.catalog, {})

    def test_unknown_selection_scheme_fails_closed(self):
        self.snapshot["provenance"]["selection"] = "unknown-sdk-filter"
        with self.assertRaisesRegex(ValueError, "Unsupported frozen SDK selection scheme"):
            sdk.check_sdk_surface(self.snapshot, self.catalog, {})


class SdkReleaseSelectionTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        fixtures.PublishedExtensionTests.setUpClass()

    def setUp(self):
        self.release = fixtures.PublishedExtensionTests("test_no_published_external_extensions")
        self.release.setUp()
        self.addCleanup(self.release.doCleanups)
        self.snapshot_path = self.release.root / "sdk.json"
        self.api = "C|Lexample/NodeApi;|1|Ljava/lang/Object;|"
        self.old_method = "M|Lexample/NodeApi;->oldCall()V|1"
        self.new_method = "M|Lexample/NodeApi;->newCall()V|1"
        self.snapshot = {"schema": 1, "provenance": {"commit": "frozen-sdk"},
                         "providers": {"node": sdk.encode_symbols({self.api, self.old_method})}}
        for abi in fixtures.ABIS:
            staged = self.release.stage / self.release.plan["plugins"]["node/" + abi]["path"]
            staged.write_bytes(self.release.plugin("node", abi, "1.1.0", exports=sdk.encode_symbols({self.api, self.new_method})))
            published = self.release.published / f"node-{abi}-v1.0.0.koreplugin"
            published.write_bytes(self.release.plugin("node", abi, "1.0.0", exports=sdk.encode_symbols({self.api, self.old_method})))

    def run_gate(self):
        self.release.plan_path.write_text(json.dumps(self.release.plan), encoding="utf-8")
        self.snapshot_path.write_text(json.dumps(self.snapshot), encoding="utf-8")
        return sdk.verify_sdk_compatibility(self.snapshot_path, self.release.stage, self.release.plan_path, self.release.published)

    def test_final_plan_selects_old_provider_for_only_reused_abi(self):
        self.release.reuse(fixtures.ABIS[0])
        report = self.run_gate()
        self.assertFalse(report["compatible"])
        by_abi = {item["abi"]: item for item in report["providers"]}
        self.assertEqual(by_abi[fixtures.ABIS[0]]["missing"], [])
        self.assertEqual(by_abi[fixtures.ABIS[1]]["missing"], [self.old_method])

    def test_fully_reused_compatible_sdk_providers_pass(self):
        for abi in fixtures.ABIS:
            self.release.reuse(abi)
        report = self.run_gate()
        self.assertTrue(report["compatible"])
        self.assertEqual(report["reusedPlugins"], sorted(self.release.plan["reusedPlugins"]))

    def test_missing_report_does_not_trust_self_declared_certificate(self):
        (self.release.stage / "host.apk.json").unlink()
        with self.assertRaises(FileNotFoundError):
            self.run_gate()

    def test_unverified_provider_is_rejected_before_sdk_contract_check(self):
        self.release.reuse()
        (self.release.published / "node-arm64-v8a-v1.0.0.koreplugin").write_bytes(b"forged")
        with self.assertRaisesRegex(ValueError, "Incompatible package node/arm64-v8a"):
            self.run_gate()

    def test_cli_verification_error_writes_diagnostics_report(self):
        report = self.release.root / "reports/sdk.json"
        with mock.patch("sys.argv", ["verify-sdk-compatibility.py", "--published", str(self.release.published),
                                      "--report", str(report)]), \
                mock.patch.object(sdk, "verify_sdk_compatibility", side_effect=ValueError("untrusted provider")):
            with self.assertRaisesRegex(SystemExit, "untrusted provider"):
                sdk.main()
        result = json.loads(report.read_text(encoding="utf-8"))
        self.assertFalse(result["compatible"])
        self.assertEqual(result["error"], "untrusted provider")

    def test_cli_incompatibility_writes_full_diagnostics_before_failure(self):
        report = self.release.root / "sdk-report.json"
        outcome = {"compatible": False, "providers": [{"provider": "node", "abi": "arm64-v8a",
                   "missing": [self.old_method], "missingSymbolCount": 1, "requiredSymbolCount": 2, "providerPresent": True}]}
        with mock.patch("sys.argv", ["verify-sdk-compatibility.py", "--published", str(self.release.published),
                                      "--report", str(report)]), \
                mock.patch.object(sdk, "verify_sdk_compatibility", return_value=outcome), mock.patch("builtins.print"):
            with self.assertRaisesRegex(SystemExit, "incompatible"):
                sdk.main()
        self.assertEqual(json.loads(report.read_text(encoding="utf-8")), outcome)


if __name__ == "__main__":
    unittest.main()
