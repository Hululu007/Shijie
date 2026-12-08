#!/usr/bin/env python3
"""Verify that the planned release preserves the frozen public SDK surface.

The SDK snapshot is checked in to this host repository. No SDK checkout or
network request is needed; providers follow mobile-release-plan.reusedPlugins.
"""
import argparse
import base64
import gzip
import importlib.util
import json
import re
from pathlib import Path


HERE = Path(__file__).resolve().parent


def load_tool(name):
    spec = importlib.util.spec_from_file_location(name.replace("-", "_"), HERE / (name + ".py"))
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


packages = load_tool("verify-published-extensions")
verifier = packages.verifier


def require(condition, message):
    if not condition:
        raise ValueError(message)


def encode_symbols(symbols):
    return base64.b64encode(gzip.compress("\n".join(sorted(symbols)).encode(), mtime=0)).decode()


def parse_symbol(symbol):
    parts = symbol.split("|")
    require(parts[0] in ("C", "M", "F") and len(parts) == (5 if parts[0] == "C" else 3),
            "Invalid frozen SDK symbol: " + symbol)
    owner = parts[1].split("->", 1)[0]
    require(re.fullmatch(r"L[^;|]+;", owner), "Invalid frozen SDK symbol owner: " + symbol)
    try:
        flags = int(parts[2])
    except ValueError:
        raise ValueError("Invalid frozen SDK access flags: " + symbol) from None
    require(flags >= 0, "Invalid frozen SDK access flags: " + symbol)
    require(parts[0] == "C" or "->" in parts[1], "Invalid frozen SDK member: " + symbol)
    return parts, owner, flags


def public_surface(providers):
    """Public/protected API plus the supertypes which expose inherited API.

    Private and package members are implementation details, even when their
    owning class is public. A package-private superclass can expose inherited
    public/protected members through a public subclass, so retain that closure.
    """
    require(isinstance(providers, dict) and providers, "Frozen SDK has no provider inventory")
    decoded, classes = {}, {}
    accessible = set()
    for provider, encoded in providers.items():
        require(isinstance(provider, str) and packages.IDENTITY.fullmatch(provider), "Invalid frozen SDK provider")
        decoded[provider] = verifier.interface_symbols(encoded)
        for symbol in decoded[provider]:
            parts, owner, flags = parse_symbol(symbol)
            if parts[0] == "C":
                require(owner not in classes, "Duplicate frozen SDK class: " + owner)
                classes[owner] = (provider, symbol, parts)
                if flags & 0x5:  # ACC_PUBLIC or ACC_PROTECTED
                    accessible.add(owner)
    pending = list(accessible)
    while pending:
        owner = pending.pop()
        parts = classes[owner][2]
        parents = [parts[3], *parts[4].split(",")]
        for parent in parents:
            if parent in classes and parent not in accessible:
                accessible.add(parent)
                pending.append(parent)
    selected = {provider: set() for provider in providers}
    for provider, symbols in decoded.items():
        for symbol in symbols:
            parts, owner, flags = parse_symbol(symbol)
            if owner in accessible and (parts[0] == "C" or flags & 0x5):
                selected[provider].add(symbol)
    return selected


def selected_snapshot_surface(snapshot):
    selection = snapshot["provenance"].get("selection")
    require(selection in (None, "jvm-public-surface-v1"), "Unsupported frozen SDK selection scheme")
    if selection is None:
        return public_surface(snapshot.get("providers"))
    # This snapshot was already selected against the public SDK JARs. It also
    # contains nonpublic descriptor/supertype classes which must not be dropped
    # by a second visibility filter. Keep every frozen selected contract.
    providers = snapshot.get("providers")
    require(isinstance(providers, dict) and providers, "Frozen SDK has no provider inventory")
    selected, owners = {}, set()
    for provider, encoded in providers.items():
        require(isinstance(provider, str) and packages.IDENTITY.fullmatch(provider), "Invalid frozen SDK provider")
        selected[provider] = verifier.interface_symbols(encoded)
        for symbol in selected[provider]:
            parts, owner, _ = parse_symbol(symbol)
            if parts[0] == "C":
                require(owner not in owners, "Duplicate frozen SDK class: " + owner)
                owners.add(owner)
    return selected


def symbol_identity(symbol):
    parts = symbol.split("|")
    return parts[0], parts[1]


def require_sdk_access(surface, overrides):
    """Require the JAR's visibility even if the old host narrowed it.

    Provider contracts remain verbatim in the snapshot; these extra requirements
    are checked against the actual sealed exports after DEX access restoration.
    """
    require(isinstance(overrides, dict), "Invalid SDK runtime access overrides")
    remaining = dict(overrides)
    result = {}
    for provider, symbols in surface.items():
        result[provider] = set()
        for symbol in symbols:
            parts = symbol.split("|")
            key = parts[0] + "|" + parts[1]
            if key in remaining:
                visibility = remaining.pop(key)
                require(parts[0] == "C" and type(visibility) is int and visibility in (1, 4),
                        "Invalid SDK runtime access override: " + key)
                previous = int(parts[2])
                require(not previous & 1 and not (previous & 4 and visibility == 4),
                        "SDK runtime access override must widen visibility: " + key)
                parts[2] = str((previous & ~7) | visibility)
                symbol = "|".join(parts)
            result[provider].add(symbol)
    require(not remaining, "SDK runtime access override references an unknown symbol: " + ", ".join(sorted(remaining)))
    return result


def missing_symbols(expected, provided):
    """Report precise failures using the runtime verifier's direction rules.

    Only changed contracts need individual comparison. Comparing each small
    pair avoids repeatedly decoding an entire host interface for diagnostics.
    """
    actual = verifier.interface_symbols(provided)
    require(isinstance(expected, set), "Expected SDK symbols must be a set")
    different = expected - actual
    if not different:
        return []
    candidates = {}
    for symbol in actual:
        candidates.setdefault(symbol_identity(symbol), []).append(symbol)
    missing = []
    for symbol in sorted(different):
        alternatives = candidates.get(symbol_identity(symbol))
        if alternatives:
            try:
                verifier.require_symbols(encode_symbols({symbol}), encode_symbols(alternatives))
                continue
            except ValueError:
                pass
        missing.append(symbol)
    return missing


def check_sdk_surface(snapshot, catalog, selected):
    require(isinstance(snapshot, dict) and snapshot.get("schema") == 1
            and isinstance(snapshot.get("provenance"), dict), "Invalid frozen SDK snapshot")
    surface = require_sdk_access(selected_snapshot_surface(snapshot), snapshot.get("runtimeAccessOverrides", {}))
    results = []
    for provider, expected in sorted(surface.items()):
        targets = [("all", catalog["pluginSystem"]["exports"])] if provider == "host" else [
            (abi, selected.get(provider + "/" + abi, {}).get("compatibility", {}).get("exports"))
            for abi in catalog["abis"]]
        for abi, provided in targets:
            if provided is None:
                missing = sorted(expected)
            else:
                # This is the same consumer -> provider check used at runtime.
                try:
                    verifier.require_symbols(encode_symbols(expected), provided)
                    missing = []
                except ValueError:
                    missing = missing_symbols(expected, provided)
            results.append({"provider": provider, "abi": abi, "requiredSymbolCount": len(expected),
                            "missingSymbolCount": len(missing), "missing": missing,
                            "providerPresent": provided is not None})
    return {"compatible": all(item["providerPresent"] and not item["missing"] for item in results),
            "provenance": snapshot["provenance"], "runtimeAccessOverrides": snapshot.get("runtimeAccessOverrides", {}),
            "providers": results}


def verify_sdk_compatibility(snapshot_path, stage, plan_path, published):
    snapshot = packages.read_json(snapshot_path)
    plan = packages.read_json(plan_path)
    stage = stage.resolve()
    catalog, guards = packages.trusted_host(stage, plan)
    selected = packages.selected_plugins(stage, plan, published.resolve(), catalog, guards)
    report = check_sdk_surface(snapshot, catalog, selected)
    report.update({"apk": plan["apk"], "signerSha256": catalog["signerSha256"],
                   "reusedPlugins": sorted(plan.get("reusedPlugins", []))})
    return report


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--snapshot", type=Path, default=HERE.parent / "plugin-api/sdk-runtime-contracts.json")
    parser.add_argument("--stage", type=Path, default=Path("build/mobile-release-stage"))
    parser.add_argument("--plan", type=Path, default=Path("build/mobile-release-plan.json"))
    parser.add_argument("--published", type=Path, required=True)
    parser.add_argument("--report", type=Path)
    args = parser.parse_args()
    try:
        report = verify_sdk_compatibility(args.snapshot, args.stage, args.plan, args.published)
    except Exception as error:
        packages.write_report(args.report, {"compatible": False, "error": str(error) or type(error).__name__,
                                            "errorType": type(error).__name__})
        raise SystemExit("Frozen public SDK verification failed: " + (str(error) or type(error).__name__)) from None
    packages.write_report(args.report, report)
    for provider in report["providers"]:
        key = provider["provider"] + "/" + provider["abi"]
        if provider["missing"] or not provider["providerPresent"]:
            print(f"SDK_INCOMPATIBLE {key}: {provider['missingSymbolCount']} of {provider['requiredSymbolCount']} public symbols missing")
            for symbol in provider["missing"][:20]:
                print("  " + symbol)
        else:
            print(f"SDK_COMPATIBLE {key}: {provider['requiredSymbolCount']} public symbols")
    if not report["compatible"]:
        raise SystemExit("Frozen public SDK is incompatible with the planned release; stopping before publication")


if __name__ == "__main__":
    main()
