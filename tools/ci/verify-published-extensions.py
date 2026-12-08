#!/usr/bin/env python3
"""Reject a release which would break the latest published external extensions.

Run after the final mobile-release plan and before publication. The APK issuer
pin comes from package-apk.py's apksigner verification report, never plugin.json.
"""
import argparse
import hashlib
import importlib.util
import json
import os
import re
import tempfile
import zipfile
from pathlib import Path


HERE = Path(__file__).resolve().parent
PACKAGE = re.compile(r"([a-z][a-z0-9]{0,39})-(arm64-v8a|armeabi-v7a)-v([0-9]+\.[0-9]+\.[0-9]+)\.koreplugin")
IDENTITY = re.compile(r"[a-z][a-z0-9]{0,39}")
SHA256 = re.compile(r"[0-9a-f]{64}")


def load_tool(name):
    spec = importlib.util.spec_from_file_location(name.replace("-", "_"), HERE / (name + ".py"))
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


release_api = load_tool("restore-release-baseline")
verifier = load_tool("verify-protection")


def require(condition, message):
    if not condition:
        raise ValueError(message)


def read_json(path):
    return json.loads(path.read_text(encoding="utf-8"))


def write_report(path, report):
    if path:
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


def sha256(path):
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def inventory_identities(inventory):
    require(isinstance(inventory, dict), "Invalid own plugin inventory")
    identities = set()
    for key in inventory:
        require(isinstance(key, str) and key.count("/") == 1, "Invalid own plugin identity")
        identity, abi = key.split("/")
        require(IDENTITY.fullmatch(identity) and abi in release_api.ABIS, "Invalid own plugin identity: " + key)
        identities.add(identity)
    return identities


def discover_extensions(releases, own_ids):
    """Select the highest semantic version per external identity/ABI.

    Publication time only breaks ties; prereleases may contain the currently
    distributed extension too. Repeated assets of the same version must agree.
    """
    selected = {}
    for release in sorted(releases, key=release_api.release_time, reverse=True):
        release_api.validate_release(release)
        if release["draft"] or release_api.is_toolchain(release):
            continue
        for asset in release["assets"]:
            if not asset["name"].endswith(".koreplugin"):
                continue
            match = PACKAGE.fullmatch(asset["name"])
            require(match is not None, "Unrecognized published plugin asset: " + asset["name"])
            identity, abi, version = match.groups()
            if identity in own_ids:
                continue
            key = identity + "/" + abi
            rank = tuple(map(int, version.split(".")))
            previous = selected.get(key)
            if previous is None or rank > previous["rank"]:
                selected[key] = {"identity": identity, "abi": abi, "version": version, "rank": rank, "assets": []}
            elif rank < previous["rank"]:
                continue
            entry = selected[key]
            require(entry["version"] == version, "Ambiguous published plugin version: " + key)
            if not any(item["asset"]["id"] == asset["id"] for item in entry["assets"]):
                entry["assets"].append({"asset": asset, "tag": release["tag_name"]})
    return selected


def trusted_host(stage, plan):
    name = plan.get("apk")
    require(isinstance(name, str) and Path(name).name == name and "/" not in name and "\\" not in name
            and name.endswith(".apk"), "Invalid planned APK path")
    apk = stage / name
    require(sorted(stage.glob("*.apk")) == [apk], "Planned APK must be the only staged APK")
    # package-apk.py writes <verified-apk-name>.apk.json after apksigner succeeds.
    # Binding the report to the actual bytes prevents using an old report with a new APK.
    report = read_json(stage / (name + ".json"))
    pin = report.get("signing_certificate_sha256")
    require(isinstance(pin, str) and SHA256.fullmatch(pin), "Missing verified APK signing certificate pin")
    require(report.get("file") == name and report.get("sha256") == sha256(apk),
            "Staged APK does not match its apksigner verification report")
    catalog = verifier.verify_protection(apk, pin)
    require(report.get("application_id") == catalog["applicationId"]
            and report.get("flavor") + "Release" == catalog["variant"],
            "Staged APK identity does not match its verification report")
    guards = {}
    with zipfile.ZipFile(apk) as archive:
        for abi in catalog["abis"]:
            path = f"lib/{abi}/libmobile_guard.so"
            guards[abi] = hashlib.sha256(archive.read(path)).hexdigest()
    return catalog, guards


def verify_package(path, identity, abi, version, catalog, guards, external=False):
    try:
        manifest = verifier.verify_plugin_package(path, catalog["signerSha256"])
        require(manifest["pluginId"] == identity and manifest["abis"] == [abi]
                and manifest.get("pluginVersion") == version, "Signed identity or version differs from the selected package")
        require(not external or manifest.get("kind") == "extension", "Published external package is not an extension")
        verifier.check_plugin_compatibility(manifest, catalog)
        require(manifest.get("guardSha256") == guards.get(abi), "Guard library mismatch")
    except Exception as error:
        raise ValueError(f"Incompatible package {identity}/{abi} v{version} ({path.name}): {str(error) or type(error).__name__}") from error
    return manifest


def selected_plugins(stage, plan, published, catalog, guards):
    inventory = plan["plugins"]
    inventory_identities(inventory)
    reused = plan.get("reusedPlugins", [])
    require(isinstance(reused, list) and all(isinstance(key, str) for key in reused)
            and len(reused) == len(set(reused)) and set(reused) <= set(inventory), "Invalid reused plugin selection")
    selected = {}
    for key, entry in sorted(inventory.items()):
        identity, abi = key.split("/")
        sections = [plan["versions"].get(section, {}).get(identity) for section in ("plugins", "extensions")]
        declarations = [section for section in sections if section is not None]
        require(len(declarations) == 1, "Ambiguous planned plugin version: " + key)
        version = declarations[0]["versions"][abi]
        require(isinstance(version, str) and release_api.VERSION.fullmatch(version), "Invalid planned plugin version: " + key)
        if key in reused:
            path = published / f"{identity}-{abi}-v{version}.koreplugin"
        else:
            require(isinstance(entry, dict) and isinstance(entry.get("path"), str), "Missing staged plugin path: " + key)
            path = (stage / entry["path"]).resolve()
            require(path.is_relative_to(stage.resolve()), "Staged plugin path leaves stage: " + key)
        selected[key] = verify_package(path, identity, abi, version, catalog, guards)
    expected = {identity + "/" + abi for identity in catalog["pluginSystem"]["apis"] for abi in catalog["abis"]}
    require(expected <= set(selected), "Release plan is missing built-in plugin providers")
    return selected


def check_dependencies(plugins):
    for key, consumer in sorted(plugins.items()):
        identity, abi = key.split("/")
        required = consumer.get("requires", [])
        require(isinstance(required, list) and all(isinstance(item, str) and IDENTITY.fullmatch(item) for item in required),
                "Invalid extension dependencies: " + key)
        imports = consumer["compatibility"]["imports"]
        providers = set(required) | {provider for provider, symbols in imports.items() if symbols}
        for provider in sorted(providers - {"host", identity}):
            provider_key = provider + "/" + abi
            require(provider_key in plugins, f"Plugin {key} requires missing provider {provider_key}")
            try:
                verifier.check_plugin_pair(consumer, plugins[provider_key])
            except ValueError as error:
                raise ValueError(f"Incompatible plugin dependency {key} -> {provider_key}: {error}") from error


def verify_published_extensions(client, stage, plan_path, published, baseline_path):
    stage, published = stage.resolve(), published.resolve()
    plan = read_json(plan_path)
    catalog, guards = trusted_host(stage, plan)
    own_ids = inventory_identities(plan["plugins"])
    if baseline_path.is_file():
        own_ids |= inventory_identities(read_json(baseline_path)["plugins"])
    selected = selected_plugins(stage, plan, published, catalog, guards)
    extensions = discover_extensions(client.releases(), own_ids)
    reports = []
    with tempfile.TemporaryDirectory(prefix="koreplay-extension-compatibility-") as temporary:
        folder = Path(temporary)
        for key, package in sorted(extensions.items()):
            digests = set()
            for index, source in enumerate(package["assets"]):
                asset = source["asset"]
                destination = folder / str(index) / asset["name"]
                destination.parent.mkdir(parents=True, exist_ok=True)
                client.download(asset, destination)
                actual = sha256(destination)
                expected = release_api.asset_digest(asset)
                require(destination.stat().st_size == asset["size"] and (expected is None or expected == actual),
                        "Published extension asset digest or size mismatch: " + asset["name"])
                manifest = verify_package(destination, package["identity"], package["abi"], package["version"],
                                          catalog, guards, external=True)
                digests.add(actual)
                require(len(digests) == 1, "Published extension version has conflicting assets: " + asset["name"])
                selected[key] = manifest
            reports.append({"id": package["identity"], "abi": package["abi"], "version": package["version"],
                            "sha256": next(iter(digests)), "tags": [item["tag"] for item in package["assets"]]})
    check_dependencies(selected)
    return {"compatible": True, "apk": plan["apk"], "signerSha256": catalog["signerSha256"],
            "reusedPlugins": sorted(plan.get("reusedPlugins", [])), "extensions": reports}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--repository", default=os.environ.get("GITHUB_REPOSITORY", ""))
    parser.add_argument("--stage", type=Path, default=Path("build/mobile-release-stage"))
    parser.add_argument("--plan", type=Path, default=Path("build/mobile-release-plan.json"))
    parser.add_argument("--published", type=Path, required=True)
    parser.add_argument("--baseline", type=Path, default=Path("dist/baseline/state.json"))
    parser.add_argument("--report", type=Path)
    args = parser.parse_args()
    try:
        client = release_api.GitHub(args.repository, os.environ.get("GH_TOKEN", ""),
                                    api_url=os.environ.get("GITHUB_API_URL", "https://api.github.com"))
        report = verify_published_extensions(client, args.stage, args.plan, args.published, args.baseline)
    except Exception as error:
        write_report(args.report, {"compatible": False, "error": str(error) or type(error).__name__,
                                   "errorType": type(error).__name__})
        raise SystemExit("Published extension verification failed: " + (str(error) or type(error).__name__)) from None
    write_report(args.report, report)
    print(f"Verified {len(report['extensions'])} published extension packages against the planned release")
    for plugin in report["extensions"]:
        print(f"EXTENSION_COMPATIBLE {plugin['id']}/{plugin['abi']} v{plugin['version']}")


if __name__ == "__main__":
    main()
