import base64
import copy
import datetime
import gzip
import hashlib
import importlib.util
import io
import json
import tempfile
import unittest
import zipfile
from pathlib import Path
from unittest import mock

from cryptography import x509
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import padding, rsa
from cryptography.x509.oid import NameOID


spec = importlib.util.spec_from_file_location("published_extensions", Path(__file__).with_name("verify-published-extensions.py"))
gate = importlib.util.module_from_spec(spec)
spec.loader.exec_module(gate)
ABIS = ("arm64-v8a", "armeabi-v7a")


def symbols(*values):
    return base64.b64encode(gzip.compress("\n".join(values).encode(), mtime=0)).decode()


def archive(entries):
    output = io.BytesIO()
    with zipfile.ZipFile(output, "w") as package:
        for name, content in entries.items():
            package.writestr(name, content)
    return output.getvalue()


class FakeGitHub:
    def __init__(self):
        self.items = []
        self.contents = {}
        self.downloaded = []

    def releases(self):
        return self.items

    def download(self, asset, destination):
        self.downloaded.append(asset["name"])
        destination.write_bytes(self.contents[asset["id"]])


class PublishedExtensionTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.key = rsa.generate_private_key(public_exponent=65537, key_size=2048)
        name = x509.Name([x509.NameAttribute(NameOID.COMMON_NAME, "published extension test")])
        now = datetime.datetime.now(datetime.timezone.utc)
        cert = (x509.CertificateBuilder().subject_name(name).issuer_name(name).public_key(cls.key.public_key())
                .serial_number(1).not_valid_before(now - datetime.timedelta(days=1))
                .not_valid_after(now + datetime.timedelta(days=1)).sign(cls.key, hashes.SHA256()))
        cls.certificate = cert.public_bytes(serialization.Encoding.DER)
        cls.pin = hashlib.sha256(cls.certificate).hexdigest()

    def setUp(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.root = Path(temporary.name)
        self.stage, self.published = self.root / "stage", self.root / "published"
        self.stage.mkdir()
        self.published.mkdir()
        self.plan_path, self.baseline = self.root / "plan.json", self.root / "state.json"
        self.client = FakeGitHub()
        self.guards = {abi: hashlib.sha256(abi.encode()).hexdigest() for abi in ABIS}
        self.catalog = {
            "schema": 1, "applicationId": "com.koreplay.mobile", "signerSha256": self.pin,
            "signingCertificate": base64.b64encode(self.certificate).decode(), "variant": "universalRelease",
            "abis": list(ABIS), "versionCode": 10009, "capabilities": ["host", "node"], "plugins": [],
            "pluginSystem": {"schema": 2, "hostApi": 1, "extensionApi": 1, "apis": {"node": 1},
                             "keyId": "a" * 64, "exports": symbols("host-call"), "imports": {}, "resources": symbols()},
        }
        self.plan = {"apk": "host.apk", "reusedPlugins": [], "plugins": {},
                     "versions": {"plugins": {"node": {"versions": {abi: "1.1.0" for abi in ABIS}}}, "extensions": {}}}
        self.write_host()
        for abi in ABIS:
            key = "node/" + abi
            relative = f"plugins/node/{abi}/node-{abi}.koreplugin"
            self.plan["plugins"][key] = {"path": relative}
            path = self.stage / relative
            path.parent.mkdir(parents=True)
            path.write_bytes(self.plugin("node", abi, "1.1.0", exports=symbols("node-new-call")))
            (self.published / f"node-{abi}-v1.0.0.koreplugin").write_bytes(
                self.plugin("node", abi, "1.0.0", exports=symbols("node-old-call")))
        self.baseline.write_text(json.dumps({"plugins": {key: {} for key in self.plan["plugins"]}}), encoding="utf-8")

    def signed(self, entries, name, signature_name, manifest):
        payload = json.dumps(manifest).encode()
        entries = dict(entries)
        entries[name] = payload
        entries[signature_name] = self.key.sign(payload, padding.PKCS1v15(), hashes.SHA256())
        return archive(entries)

    def write_host(self):
        entries = {"classes.dex": b"host-dex", **{f"lib/{abi}/libmobile_guard.so": abi.encode() for abi in ABIS}}
        self.catalog["files"] = [{"path": name, "size": len(data), "sha256": hashlib.sha256(data).hexdigest(),
                                  "capability": "host"} for name, data in entries.items()]
        content = self.signed(entries, gate.verifier.MANIFEST, gate.verifier.SIGNATURE, self.catalog)
        (self.stage / "host.apk").write_bytes(content)
        self.write_host_report()

    def write_host_report(self, **changes):
        report = {"file": "host.apk", "sha256": gate.sha256(self.stage / "host.apk"),
                  "signing_certificate_sha256": self.pin, "application_id": "com.koreplay.mobile", "flavor": "universal"}
        report.update(changes)
        (self.stage / "host.apk.json").write_text(json.dumps(report), encoding="utf-8")

    def plugin(self, identity="ssh", abi="arm64-v8a", version="0.3.0", exports=None, imports=None, changes=None, payload=b"encrypted"):
        manifest = {
            "schema": 2, "applicationId": "com.koreplay.mobile", "variant": "universal",
            "pluginId": identity, "pluginVersion": version, "signerSha256": self.pin,
            "signingCertificate": base64.b64encode(self.certificate).decode(), "abis": [abi],
            "guardSha256": self.guards[abi],
            "compatibility": {"hostApiMin": 1, "hostApiMax": 1, "pluginApi": 1, "keyId": "a" * 64,
                              "exports": exports or symbols(), "imports": imports or {"host": symbols("host-call")},
                              "resources": symbols()},
            "payload": {"path": "payload.kpg", "size": len(payload), "sha256": hashlib.sha256(payload).hexdigest(),
                        "plainSha256": "d" * 64, "iv": base64.b64encode(b"123456789012").decode()},
            "files": [{"path": "classes.dex", "size": 1, "sha256": "b" * 64}],
        }
        if identity != "node":
            manifest["kind"] = "extension"
        manifest.update(changes or {})
        return self.signed({"payload.kpg": payload}, "plugin.json", "plugin.sig", manifest)

    def add_release(self, content=None, identity="ssh", abi="arm64-v8a", version="0.3.0", tag=None, date="2026-12-08T00:00:00Z",
                    draft=False, prerelease=False, digest=True):
        content = content if content is not None else self.plugin(identity, abi, version)
        asset_id = len(self.client.contents) + 1
        asset = {"id": asset_id, "name": f"{identity}-{abi}-v{version}.koreplugin", "size": len(content)}
        if digest:
            asset["digest"] = "sha256:" + hashlib.sha256(content).hexdigest()
        self.client.contents[asset_id] = content
        self.client.items.append({"tag_name": tag or identity + "-v" + version, "published_at": date, "draft": draft,
                                  "prerelease": prerelease, "assets": [asset]})
        return asset

    def reuse(self, abi="arm64-v8a"):
        self.plan["reusedPlugins"].append("node/" + abi)
        self.plan["versions"]["plugins"]["node"]["versions"][abi] = "1.0.0"

    def run_gate(self):
        self.plan_path.write_text(json.dumps(self.plan), encoding="utf-8")
        return gate.verify_published_extensions(self.client, self.stage, self.plan_path, self.published, self.baseline)

    def test_no_published_external_extensions(self):
        self.assertEqual(self.run_gate()["extensions"], [])

    def test_latest_semantic_version_per_abi_not_latest_release_time(self):
        self.add_release(version="1.9.0")
        self.add_release(version="1.10.0", date="2026-12-01T00:00:00Z", prerelease=True)
        self.add_release(abi=ABIS[1], version="1.8.0")
        self.add_release(version="99.0.0", draft=True)
        self.add_release(version="88.0.0", tag="toolchain-test")
        versions = {item["abi"]: item["version"] for item in self.run_gate()["extensions"]}
        self.assertEqual(versions, {ABIS[0]: "1.10.0", ABIS[1]: "1.8.0"})

    def test_own_stage_and_baseline_identities_are_excluded(self):
        self.add_release(b"not even a plugin", identity="node")
        self.add_release(b"not even a plugin", identity="retired")
        self.baseline.write_text(json.dumps({"plugins": {"retired/arm64-v8a": {}}}), encoding="utf-8")
        self.add_release()
        self.assertEqual([item["id"] for item in self.run_gate()["extensions"]], ["ssh"])
        self.assertEqual(self.client.downloaded, ["ssh-arm64-v8a-v0.3.0.koreplugin"])

    def test_new_extension_not_hardcoded(self):
        self.add_release(identity="futureextension")
        self.assertEqual(self.run_gate()["extensions"][0]["id"], "futureextension")

    def test_host_binary_method_removal_is_rejected(self):
        self.add_release(self.plugin(imports={"host": symbols("removed-method")}))
        with self.assertRaisesRegex(ValueError, "ssh/arm64-v8a.*Missing required binary interface"):
            self.run_gate()

    def test_guard_change_on_one_abi_is_rejected(self):
        self.add_release(abi=ABIS[0])
        self.add_release(self.plugin(abi=ABIS[1], changes={"guardSha256": "0" * 64}), abi=ABIS[1])
        with self.assertRaisesRegex(ValueError, "ssh/armeabi-v7a.*Guard library mismatch"):
            self.run_gate()

    def test_dependency_checks_real_reused_provider_not_rebuilt_provider(self):
        self.reuse()
        self.add_release(self.plugin(imports={"node": symbols("node-old-call")}))
        self.assertEqual(self.run_gate()["reusedPlugins"], ["node/arm64-v8a"])
        self.plan["reusedPlugins"] = []
        self.plan["versions"]["plugins"]["node"]["versions"][ABIS[0]] = "1.1.0"
        with self.assertRaisesRegex(ValueError, "ssh/arm64-v8a -> node/arm64-v8a"):
            self.run_gate()

    def test_rebuilt_provider_cannot_mask_incompatible_reused_provider(self):
        self.reuse()
        self.add_release(self.plugin(imports={"node": symbols("node-new-call")}))
        with self.assertRaisesRegex(ValueError, "ssh/arm64-v8a -> node/arm64-v8a"):
            self.run_gate()

    def test_external_extensions_can_depend_on_each_other(self):
        self.add_release(self.plugin(exports=symbols("ssh-call")))
        self.add_release(self.plugin(identity="webpages", version="1.0.5", imports={"ssh": symbols("ssh-call")}),
                         identity="webpages", version="1.0.5")
        self.assertEqual(len(self.run_gate()["extensions"]), 2)

    def test_signed_requires_is_checked_without_binary_import(self):
        self.add_release(self.plugin(changes={"requires": ["missing"]}))
        with self.assertRaisesRegex(ValueError, "requires missing provider missing/arm64-v8a"):
            self.run_gate()

    def test_binary_import_missing_provider_is_rejected(self):
        self.add_release(self.plugin(imports={"missing": symbols("call")}))
        with self.assertRaisesRegex(ValueError, "requires missing provider missing/arm64-v8a"):
            self.run_gate()

    def test_latest_bad_signature_never_falls_back_to_older_extension(self):
        self.add_release(version="0.2.0")
        with zipfile.ZipFile(io.BytesIO(self.plugin())) as package:
            entries = {name: package.read(name) for name in package.namelist()}
        entries["plugin.sig"] = b"bad-signature"
        self.add_release(archive(entries))
        with self.assertRaisesRegex(ValueError, "InvalidSignature"):
            self.run_gate()

    def test_modified_encrypted_payload_rejected(self):
        with zipfile.ZipFile(io.BytesIO(self.plugin())) as package:
            entries = {name: package.read(name) for name in package.namelist()}
        entries["payload.kpg"] = b"different"
        self.add_release(archive(entries))
        with self.assertRaisesRegex(ValueError, "encrypted plugin payload"):
            self.run_gate()

    def test_signed_filename_identity_and_version_must_agree(self):
        for changes in ({"pluginId": "other"}, {"pluginVersion": "1.0.0"}, {"abis": [ABIS[1]]}):
            with self.subTest(changes=changes):
                self.client = FakeGitHub()
                self.add_release(self.plugin(changes=changes))
                with self.assertRaisesRegex(ValueError, "Signed identity or version"):
                    self.run_gate()

    def test_non_extension_external_package_is_rejected(self):
        self.add_release(self.plugin(changes={"kind": "runtime"}))
        with self.assertRaisesRegex(ValueError, "not an extension"):
            self.run_gate()

    def test_untrusted_plugin_issuer_is_rejected(self):
        self.add_release(self.plugin(changes={"signerSha256": "0" * 64}))
        with self.assertRaisesRegex(ValueError, "Wrong plugin issuer"):
            self.run_gate()

    def test_github_asset_digest_and_size_are_checked(self):
        asset = self.add_release()
        asset["digest"] = "sha256:" + "0" * 64
        with self.assertRaisesRegex(ValueError, "asset digest or size mismatch"):
            self.run_gate()

    def test_duplicate_same_version_must_have_identical_bytes_without_github_digest(self):
        self.add_release(digest=False)
        self.add_release(self.plugin(payload=b"other-encrypted"), tag="mirror", digest=False)
        with self.assertRaisesRegex(ValueError, "conflicting assets"):
            self.run_gate()

    def test_identical_package_on_multiple_releases_is_accepted(self):
        package = self.plugin()
        self.add_release(package)
        self.add_release(package, tag="mirror")
        self.assertEqual(len(self.run_gate()["extensions"]), 1)

    def test_selected_reused_provider_signature_is_verified(self):
        self.reuse()
        (self.published / "node-arm64-v8a-v1.0.0.koreplugin").write_bytes(b"invalid")
        with self.assertRaisesRegex(ValueError, "Incompatible package node/arm64-v8a"):
            self.run_gate()

    def test_selected_staged_provider_identity_is_verified(self):
        path = self.stage / self.plan["plugins"]["node/arm64-v8a"]["path"]
        path.write_bytes(self.plugin("node", version="9.0.0"))
        with self.assertRaisesRegex(ValueError, "Signed identity or version"):
            self.run_gate()

    def test_missing_apksigner_report_is_not_replaced_by_self_declared_pin(self):
        (self.stage / "host.apk.json").unlink()
        with self.assertRaises(FileNotFoundError):
            self.run_gate()

    def test_missing_verified_certificate_pin_is_rejected(self):
        self.write_host_report(signing_certificate_sha256=None)
        with self.assertRaisesRegex(ValueError, "Missing verified APK signing certificate pin"):
            self.run_gate()

    def test_apk_hash_must_match_verified_report(self):
        with (self.stage / "host.apk").open("ab") as output:
            output.write(b"modified")
        with self.assertRaisesRegex(ValueError, "does not match its apksigner verification report"):
            self.run_gate()

    def test_host_manifest_signature_still_verified_after_report_hash_matches(self):
        with zipfile.ZipFile(self.stage / "host.apk") as package:
            entries = {name: package.read(name) for name in package.namelist()}
        entries[gate.verifier.SIGNATURE] = b"bad-signature"
        (self.stage / "host.apk").write_bytes(archive(entries))
        self.write_host_report()
        with self.assertRaises(Exception):
            self.run_gate()

    def test_host_report_certificate_pin_is_enforced(self):
        self.write_host_report(signing_certificate_sha256="0" * 64)
        with self.assertRaisesRegex(ValueError, "Wrong release issuer"):
            self.run_gate()

    def test_staged_plugin_path_cannot_leave_stage(self):
        self.plan["plugins"]["node/arm64-v8a"]["path"] = "../outside.koreplugin"
        with self.assertRaisesRegex(ValueError, "path leaves stage"):
            self.run_gate()

    def test_cli_failure_writes_diagnostics_report(self):
        report = self.root / "reports/extensions.json"
        with mock.patch("sys.argv", ["verify-published-extensions.py", "--published", str(self.published),
                                      "--report", str(report)]), \
                mock.patch.object(gate.release_api, "GitHub", side_effect=ValueError("network check failed")):
            with self.assertRaisesRegex(SystemExit, "network check failed"):
                gate.main()
        result = json.loads(report.read_text(encoding="utf-8"))
        self.assertFalse(result["compatible"])
        self.assertEqual(result["errorType"], "ValueError")
        self.assertEqual(result["error"], "network check failed")


if __name__ == "__main__":
    unittest.main()
