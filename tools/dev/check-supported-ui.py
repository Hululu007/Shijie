#!/usr/bin/env python3
"""Pre-check a host build against the pinned supported UI release, without CI.

`tools/ci/mobile-release.py:check_installed_ui(pinned=True)` refuses a release
when the new host cannot keep loading the UI packages users already have. That
verdict is only reachable during the release plan, so a dependency bump that
drops exported symbols (B11-B: coil3 3.7.0, 10 missing) costs a full CI run to
discover. This tool reproduces the same comparison locally:

  host surface  <- assets/koreplay/protection.json of a built APK
  pinned UI     <- tools/plugin-api/supported-ui.json (cached in dist/supported-ui)

Read structures and symbol sets from the manifest as-is; pass
--certificate-sha256 to additionally verify the host signature, and expect the
pinned UI packages to be issuer-verified with the same certificate.
"""
import argparse
import importlib.util
import json
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
ABIS = ("arm64-v8a", "armeabi-v7a")
MANIFEST = "assets/koreplay/protection.json"


def load_tool(name):
    """Load a sibling CI tool by path, the way tools/ci/mobile-release.py does."""
    spec = importlib.util.spec_from_file_location(name.replace("-", "_"), ROOT / "tools/ci" / (name + ".py"))
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def host_manifest(apk, certificate=None):
    with zipfile.ZipFile(apk) as archive:
        try:
            payload = archive.read(MANIFEST)
        except KeyError:
            raise SystemExit(f"{apk}: no {MANIFEST}; this is not a sealed host build") from None
    if certificate:
        return load_tool("verify-protection").verify_protection(apk, certificate)
    manifest = json.loads(payload)
    if manifest.get("schema") != 1 or "pluginSystem" not in manifest:
        raise SystemExit(f"{apk}: not a capability manifest")
    return manifest


def guard_sha(host, abi):
    name = f"lib/{abi}/libmobile_guard.so"
    return next((item["sha256"] for item in host["files"] if item["path"] == name), None)


def audit(verifier, host, abi, ui):
    """Mirror check_installed_ui: identity, host API, native guard, symbol surface."""
    system, contract = host["pluginSystem"], ui["compatibility"]
    problems = []
    if ui["applicationId"] != host["applicationId"] or ui["signerSha256"] != host["signerSha256"].lower():
        problems.append(f"identity: ui {ui['pluginId']} is not issued by this host")
    if contract["keyId"] != system["keyId"]:
        problems.append(f"key: ui keyId {contract['keyId']} != host {system['keyId']}")
    if not contract["hostApiMin"] <= system["hostApi"] <= contract["hostApiMax"]:
        problems.append(f"host API: {system['hostApi']} outside {contract['hostApiMin']}..{contract['hostApiMax']}")
    guard = guard_sha(host, abi)
    if not guard or guard != ui.get("guardSha256"):
        problems.append(f"native guard: host {guard} != ui {ui.get('guardSha256')}")
    for label, needed, offered in (
        ("UI -> host", contract["imports"].get("host"), system["exports"]),
        ("host -> UI", system["imports"].get("ui"), contract["exports"]),
        ("UI resources", contract.get("resources"), system.get("resources")),
    ):
        missing = verifier.missing_symbols(needed, offered) if needed and offered else set()
        if missing:
            problems.append(f"{label}: {len(missing)} missing; " + ", ".join(sorted(missing)))
    return problems


def self_test(verifier, host, abi, ui):
    """Drop one symbol the pinned UI needs from a copy of the host and expect a report."""
    import base64
    import copy
    import gzip
    import io

    def decode(encoded):
        with gzip.GzipFile(fileobj=io.BytesIO(base64.b64decode(encoded))) as stream:
            return [line for line in stream.read().decode().splitlines() if line]

    def encode(lines):
        buffer = io.BytesIO()
        with gzip.GzipFile(fileobj=buffer, mode="wb", mtime=0) as stream:
            stream.write(("\n".join(lines) + "\n").encode())
        return base64.b64encode(buffer.getvalue()).decode()

    required = ui["compatibility"]["imports"].get("host")
    exports = decode(host["pluginSystem"]["exports"])
    needed = verifier.interface_symbols(required)
    candidates = [symbol for symbol in exports if symbol in needed]
    if not candidates:
        print("  FAIL self-test found no host export the pinned UI asks for")
        return False
    dropped = candidates[0]
    damaged = copy.deepcopy(host)
    damaged["pluginSystem"]["exports"] = encode([symbol for symbol in exports if symbol != dropped])
    problems = audit(verifier, damaged, abi, ui)
    if not any(dropped in problem for problem in problems):
        print("  FAIL self-test did not report the dropped symbol: " + dropped)
        return False
    print(f"  ok    self-test drops one required export and reports it ({dropped[:60]}…)")
    return True


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("apk", type=Path, help="sealed host APK to pre-check")
    parser.add_argument("--certificate-sha256", help="also verify the host signature with this issuer")
    parser.add_argument("--dist", type=Path, default=ROOT / "dist")
    parser.add_argument("--ui", action="append", type=Path, help="check this UI package instead of the pinned ones")
    parser.add_argument("--self-test", action="store_true", help="also prove that a dropped symbol is reported")
    args = parser.parse_args()

    verifier = load_tool("verify-protection")
    host = host_manifest(args.apk, args.certificate_sha256)
    system = host["pluginSystem"]
    print(f"host  {host['releaseVersion']}  plugin api {system['apis']}  hostApi {system['hostApi']}")

    published = args.dist / "published"
    packages = args.ui or [Path(path) for path in
                           load_tool("restore-release-baseline").supported_ui(ROOT, args.dist, published)]
    failed = False
    for path in packages:
        ui = verifier.verify_plugin_package(path, host["signerSha256"])
        abi = ui["abis"][0]
        print(f"ui    {ui['pluginId']}/{abi} v{ui['pluginVersion']}  plugin api {ui['compatibility']['pluginApi']}")
        problems = audit(verifier, host, abi, ui)
        for problem in problems:
            print("  FAIL " + problem)
        failed = failed or bool(problems)
        if not problems:
            print("  ok    ui -> host, host -> ui, resources, native guard")
        if args.self_test and not problems:
            failed = failed or not self_test(verifier, host, abi, ui)
        if system["apis"].get(ui["pluginId"], 0) > ui["compatibility"]["pluginApi"]:
            print("  note  host raised this plugin API; the release plan would only allow this after "
                  "an explicit UI protocol migration")
    print("verdict: " + ("FAIL (release plan would refuse this host; see check_installed_ui)" if failed else "PASS"))
    return 1 if failed else 0


if __name__ == "__main__":
    raise SystemExit(main())
