#!/usr/bin/env python3
"""Freeze the consumable surface of an unchanged, exported plugin SDK.

Only this host repository's output is written. SDK JARs and runtime contracts
are read-only inputs, and every selected symbol retains its original runtime
flags, provider, superclass and interfaces.
"""
import argparse
import base64
import gzip
import hashlib
import json
import re
import struct
import zipfile
from pathlib import Path


VISIBLE = 0x0001 | 0x0004
SELECTION = "jvm-public-surface-v1"


def modified_utf8(data):
    value = data.replace(b"\xc0\x80", b"\x00").decode("utf-8", errors="surrogatepass")
    return value.encode("utf-16", errors="surrogatepass").decode("utf-16", errors="surrogatepass")


class Reader:
    def __init__(self, data):
        self.data, self.position = data, 0

    def read(self, size):
        value = self.data[self.position:self.position + size]
        if len(value) != size:
            raise ValueError("Truncated JVM class file")
        self.position += size
        return value

    def u1(self):
        return self.read(1)[0]

    def u2(self):
        return struct.unpack(">H", self.read(2))[0]

    def u4(self):
        return struct.unpack(">I", self.read(4))[0]


def class_header(data):
    reader = Reader(data)
    if reader.u4() != 0xCAFEBABE:
        raise ValueError("Invalid JVM class file")
    reader.read(4)
    pool = [None] * reader.u2()
    index = 1
    while index < len(pool):
        tag = reader.u1()
        if tag == 1:
            pool[index] = modified_utf8(reader.read(reader.u2()))
        elif tag in (7, 8, 16, 19, 20):
            pool[index] = reader.u2()
        elif tag in (3, 4, 9, 10, 11, 12, 17, 18):
            reader.read(4)
        elif tag in (5, 6):
            reader.read(8)
            index += 1
        elif tag == 15:
            reader.read(3)
        else:
            raise ValueError(f"Unsupported JVM constant pool tag {tag}")
        index += 1

    def type_name(index):
        return "L" + pool[pool[index]] + ";" if index else None

    flags, owner, parent = reader.u2(), type_name(reader.u2()), type_name(reader.u2())
    parents = ([parent] if parent else []) + [type_name(reader.u2()) for _ in range(reader.u2())]
    members = {}
    for kind in ("F", "M"):
        for _ in range(reader.u2()):
            access, name, descriptor = reader.u2(), pool[reader.u2()], pool[reader.u2()]
            key = kind + "|" + owner + "->" + name + (":" if kind == "F" else "") + descriptor
            members[key] = access
            for _ in range(reader.u2()):
                reader.read(2)
                reader.read(reader.u4())
    outer, inner_flags = None, None
    for _ in range(reader.u2()):
        name, attribute = pool[reader.u2()], reader.read(reader.u4())
        if name == "InnerClasses":
            nested = Reader(attribute)
            for _ in range(nested.u2()):
                inner, enclosing = type_name(nested.u2()), type_name(nested.u2())
                nested.u2()
                access = nested.u2()
                if inner == owner:
                    outer, inner_flags = enclosing, access
    if reader.position != len(data):
        raise ValueError("Trailing JVM class data")
    return {"name": owner, "flags": flags, "parents": parents, "members": members,
            "outer": outer, "innerFlags": inner_flags}


def read_jars(directory):
    headers, inventory = {}, []
    paths = sorted(directory.glob("*.jar"))
    if not paths:
        raise ValueError("SDK contains no compile-only JARs")
    for path in paths:
        inventory.append({"file": path.name, "sha256": hashlib.sha256(path.read_bytes()).hexdigest()})
        with zipfile.ZipFile(path) as archive:
            for name in sorted(archive.namelist()):
                if not name.endswith(".class") or name.startswith("META-INF/versions/") or name == "module-info.class":
                    continue
                header = class_header(archive.read(name))
                # SDK compileOnly uses fileTree. Identical duplicates are fine;
                # disagreeing declarations make classpath precedence ambiguous.
                previous = headers.get(header["name"])
                if previous is not None and previous != header:
                    raise ValueError("Conflicting SDK JAR class: " + header["name"])
                headers[header["name"]] = header
    return headers, inventory


def unpack(encoded):
    return set(gzip.decompress(base64.b64decode(encoded)).decode().splitlines())


def pack(symbols):
    return base64.b64encode(gzip.compress("\n".join(sorted(symbols)).encode(), mtime=0)).decode()


def select_surface(headers, providers):
    decoded = {provider: unpack(encoded) for provider, encoded in providers.items()}
    runtime_classes, runtime_members = {}, {}
    for provider, symbols in decoded.items():
        for symbol in symbols:
            parts = symbol.split("|")
            if parts[0] not in ("C", "M", "F") or len(parts) != (5 if parts[0] == "C" else 3):
                raise ValueError("Invalid SDK runtime symbol: " + symbol)
            destination = runtime_classes if parts[0] == "C" else runtime_members
            key = parts[1] if parts[0] == "C" else parts[0] + "|" + parts[1]
            if key in destination:
                raise ValueError("Duplicate SDK provider symbol: " + key)
            destination[key] = (provider, symbol)

    visible_cache = {}

    def externally_visible(owner, visiting=None):
        if owner in visible_cache:
            return visible_cache[owner]
        header = headers[owner]
        visiting = set() if visiting is None else visiting
        if owner in visiting:
            raise ValueError("Cyclic SDK enclosing types: " + owner)
        visiting.add(owner)
        flags = header["innerFlags"] if header["innerFlags"] is not None else header["flags"]
        visible = bool(flags & VISIBLE) and not bool(flags & 2)
        if header["outer"] in headers:
            visible = visible and externally_visible(header["outer"], visiting)
        visible_cache[owner] = visible
        return visible

    # Traverse JAR hierarchy even through a facade absent from the runtime. The
    # unchanged SDK normalizes its inherited static calls to exported owners.
    accessible = {owner for owner in headers if externally_visible(owner)}
    pending = list(accessible)
    while pending:
        owner = pending.pop()
        dependencies = set(headers[owner]["parents"])
        for key, flags in headers[owner]["members"].items():
            if flags & VISIBLE and key in runtime_members:
                dependencies.update(re.findall(r"L[^;]+;", key.split("->", 1)[1]))
        for dependency in dependencies:
            if dependency in headers and dependency not in accessible:
                accessible.add(dependency)
                pending.append(dependency)

    selected = {provider: set() for provider in providers}
    selected_members = set()
    for owner in sorted(accessible):
        if owner in runtime_classes:
            provider, symbol = runtime_classes[owner]
            selected[provider].add(symbol)
        for key, flags in headers[owner]["members"].items():
            if not flags & VISIBLE or key not in runtime_members:
                continue
            provider, symbol = runtime_members[key]
            if not int(symbol.rsplit("|", 1)[1]) & VISIBLE:
                raise ValueError("Public SDK member has inaccessible frozen runtime declaration: " + symbol)
            selected[provider].add(symbol)
            selected_members.add(key)

    # Every selected declaration needs its actual runtime owner and supertypes.
    # R8 may omit an intermediate JAR facade, so use the frozen runtime graph.
    required = {name for symbols in selected.values() for symbol in symbols
                for name in re.findall(r"L[^;|]+;", symbol.split("|")[1])}
    pending = list(required)
    while pending:
        owner = pending.pop()
        if owner not in runtime_classes:
            continue
        provider, symbol = runtime_classes[owner]
        selected[provider].add(symbol)
        parts = symbol.split("|")
        for parent in [parts[3], *parts[4].split(",")]:
            if parent in runtime_classes and parent not in required:
                required.add(parent)
                pending.append(parent)
    return selected, {"jarClassCount": len(headers), "accessibleJarClassCount": len(accessible),
                      "selectedClassCount": sum(s.startswith("C|") for ss in selected.values() for s in ss),
                      "selectedMemberCount": len(selected_members),
                      "providerSymbolCounts": {p: len(ss) for p, ss in selected.items()}}


def freeze(sdk, repository, commit):
    contracts = sdk / "sdk/contracts.json"
    raw = contracts.read_bytes()
    original = json.loads(raw)
    headers, jars = read_jars(sdk / "sdk/libs")
    inventory = json.loads((sdk / "sdk/libraries.json").read_text(encoding="utf-8"))
    expected = {item["file"]: item["sha256"] for item in inventory}
    actual = {item["file"]: item["sha256"] for item in jars}
    if expected != actual:
        raise ValueError("SDK compile-only JARs do not match sdk/libraries.json")
    selected, statistics = select_surface(headers, original["providers"])
    overrides = {}
    for symbols in selected.values():
        for symbol in symbols:
            parts = symbol.split("|")
            if parts[0] != "C" or parts[1] not in headers:
                continue
            header = headers[parts[1]]
            jar_flags = header["innerFlags"] if header["innerFlags"] is not None else header["flags"]
            runtime_flags = int(parts[2])
            if jar_flags & 1 and not runtime_flags & 1:
                overrides["C|" + parts[1]] = 1
            elif jar_flags & 4 and not runtime_flags & VISIBLE:
                overrides["C|" + parts[1]] = 4
    return {"schema": 1, "provenance": {"repository": repository, "commit": commit,
            "path": "sdk/contracts.json", "sha256": hashlib.sha256(raw).hexdigest(),
            "selection": SELECTION,
            "description": "Public/protected JVM declarations and inherited runtime owners from all unchanged SDK compile-only JARs. Runtime symbols and providers are copied verbatim.",
            "jars": jars, "statistics": statistics},
            "providers": {p: pack(ss) for p, ss in selected.items()},
            "runtimeAccessOverrides": dict(sorted(overrides.items()))}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--sdk", type=Path, required=True)
    parser.add_argument("--repository", default="ingriddaleusag-dotcom/koreplay-plugin-sdk")
    parser.add_argument("--commit", required=True)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    if not re.fullmatch(r"[0-9a-f]{40}", args.commit):
        parser.error("--commit must be the full immutable SDK commit")
    snapshot = freeze(args.sdk.resolve(), args.repository, args.commit)
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(snapshot, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    print(json.dumps(snapshot["provenance"]["statistics"], indent=2))


if __name__ == "__main__":
    main()
