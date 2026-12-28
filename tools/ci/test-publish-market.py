#!/usr/bin/env python3
"""publish-market.py 的回归测试：重点守「Release 资产模式」。

为什么要有这个测试：
市场仓曾经因为「每个版本都把 APK 和插件包提交进 git」涨到 500 MB。改成 --release-assets
以后，二进制只进 Release、仓库里只留 catalog.json。这条约定靠眼睛看不住——一旦哪天有人
把 copyfile 改回 repo 目录，体积就会重新开始涨，而且发出去的市场地址会指向不存在的资产。

覆盖：
1. release 模式：仓库里不落二进制，包进 stage 目录；
2. release 模式：版本没变的组件地址保持不动（指向旧标签的资产）；
3. release 模式：重复跑同一版本不会产生变更；
4. 传统模式：不传 --release-assets 时仍然复制进仓库（保底能力没被破坏）。
"""

from __future__ import annotations

import hashlib
import json
import subprocess
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
PUBLISH = ROOT / "tools" / "publish-market.py"
BASE = "https://example.test/Shijie-market/releases/download"
OLD = "https://example.test/Shijie-market/releases/download/market-1.0.8"

failures: list[str] = []


def check(condition: bool, message: str) -> None:
    if not condition:
        failures.append(message)


def sha(path: Path) -> str:
    return hashlib.sha256(path.read_bytes()).hexdigest()


def write_json(path: Path, data) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


def plugin_node(pid: str, abi: str, version: str) -> dict:
    name = f"{pid}-{abi}.koreplugin"
    return {
        "version": version,
        "abi": abi,
        "url": f"{OLD}/{name}",
        "size": 1,
        "sha256": "0" * 64,
        "minSdk": 26,
        "publishedAt": "2026-12-01",
    }


def build_fixture(base: Path) -> dict:
    market = base / "market"
    catalog = {
        "schemaVersion": 1,
        "name": "测试市场",
        "updatedAt": "2026-12-01T00:00:00+08:00",
        "entries": [
            {
                "id": "host",
                "name": "本体",
                "kind": "host",
                "versions": [
                    {
                        "version": "1.0.8",
                        "abi": "universal",
                        "url": f"{OLD}/Shijie_Mobile_1.0.8-universal.apk",
                        "size": 1,
                        "sha256": "0" * 64,
                        "minSdk": 26,
                        "publishedAt": "2026-12-01",
                    }
                ],
            },
            {
                "id": "ui",
                "kind": "plugin",
                "versions": [plugin_node("ui", "armeabi-v7a", "1.0.8"), plugin_node("ui", "arm64-v8a", "1.0.8")],
            },
            {
                "id": "java",
                "kind": "plugin",
                "versions": [plugin_node("java", "armeabi-v7a", "1.0.1"), plugin_node("java", "arm64-v8a", "1.0.1")],
            },
        ],
    }
    write_json(market / "catalog.json", catalog)

    versions = {
        "hostApi": 1,
        "hostVersion": "1.0.9",
        "plugins": {
            "ui": {"api": 1, "versions": {"arm64-v8a": "1.0.9", "armeabi-v7a": "1.0.9"}},
            "java": {"api": 1, "versions": {"arm64-v8a": "1.0.1", "armeabi-v7a": "1.0.1"}},
        },
        "extensionApi": 1,
        "extensions": {},
    }
    write_json(base / "versions.json", versions)

    apk = base / "Shijie_Mobile_1.0.9-universal.apk"
    apk.write_bytes(b"apk-bytes-" + b"x" * 64)
    plugins = base / "plugins"
    for abi in ("arm64-v8a", "armeabi-v7a"):
        target = plugins / "ui" / abi / f"ui-{abi}.koreplugin"
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_bytes(f"ui-{abi}-1.0.9".encode())

    return {"market": market, "apk": apk, "plugins": plugins, "versions": base / "versions.json"}


def run_publish(fx: dict, stage: Path, tag: str, extra: list[str]) -> subprocess.CompletedProcess:
    cmd = [
        sys.executable,
        str(PUBLISH),
        "--version", "1.0.9",
        "--market-repo", str(fx["market"]),
        "--apk", str(fx["apk"]),
        "--plugins-dir", str(fx["plugins"]),
        "--versions-file", str(fx["versions"]),
        "--base-url", BASE,
        "--tag", tag,
        *extra,
    ]
    return subprocess.run(cmd, text=True, capture_output=True, timeout=120)


def binaries_in(path: Path) -> list[str]:
    return sorted(
        str(p.relative_to(path)) for p in path.rglob("*") if p.suffix in {".apk", ".koreplugin"}
    )


def test_release_assets() -> None:
    with tempfile.TemporaryDirectory() as tmp:
        fx = build_fixture(Path(tmp))
        stage = Path(tmp) / "stage"
        result = run_publish(fx, stage, "market-1.0.9", ["--release-assets", "--stage-dir", str(stage)])
        check(result.returncode == 0, f"release 模式应成功，实际 {result.returncode}：{result.stderr}")

        check(
            binaries_in(fx["market"]) == [],
            f"release 模式不许把二进制提交进市场仓，实际落了：{binaries_in(fx['market'])}",
        )
        staged = sorted(p.name for p in stage.glob("*"))
        check(
            staged == [
                "Shijie_Mobile_1.0.9-universal.apk",
                "ui-arm64-v8a.koreplugin",
                "ui-armeabi-v7a.koreplugin",
            ],
            f"stage 目录内容不对：{staged}",
        )

        catalog = json.loads((fx["market"] / "catalog.json").read_text(encoding="utf-8"))
        entries = {e["id"]: e for e in catalog["entries"]}

        host = entries["host"]["versions"][0]
        check(host["version"] == "1.0.9", f"host 版本应为 1.0.9，实际 {host['version']}")
        check(
            host["url"] == f"{BASE}/market-1.0.9/Shijie_Mobile_1.0.9-universal.apk",
            f"host 地址应为新标签下的资产，实际 {host['url']}",
        )
        check(host["sha256"] == sha(fx["apk"]), "host sha256 与 APK 不一致")

        ui = {n["abi"]: n for n in entries["ui"]["versions"]}
        for abi in ("arm64-v8a", "armeabi-v7a"):
            node = ui[abi]
            check(node["version"] == "1.0.9", f"ui({abi}) 版本没升上去：{node['version']}")
            check(
                node["url"] == f"{BASE}/market-1.0.9/ui-{abi}.koreplugin",
                f"ui({abi}) 地址不对：{node['url']}",
            )

        for node in entries["java"]["versions"]:
            check(
                node["url"] == f"{OLD}/java-{node['abi']}.koreplugin",
                f"java({node['abi']}) 版本未变，地址不该被改写，实际 {node['url']}",
            )
            check(node["version"] == "1.0.1", "java 版本不该变")

        # 重复跑：同一版本、同一批字节，应当没有新资产也没有新变更
        again = Path(tmp) / "stage2"
        second = run_publish(fx, again, "market-1.0.9", ["--release-assets", "--stage-dir", str(again)])
        check(second.returncode == 0, f"重复跑应成功，实际 {second.returncode}：{second.stderr}")
        check(sorted(p.name for p in again.glob("*")) == [], "重复跑不该再产出待上传资产")


def test_legacy_copy() -> None:
    with tempfile.TemporaryDirectory() as tmp:
        fx = build_fixture(Path(tmp))
        # 传统模式要求「版本没变的包」在仓里已经存在，先按真实市场仓的样子放进去
        for abi in ("arm64-v8a", "armeabi-v7a"):
            (fx["market"] / f"java-{abi}.koreplugin").write_bytes(f"java-{abi}".encode())
        result = run_publish(fx, Path(tmp) / "stage", "market-1.0.9", ["--dry-run"])
        check(result.returncode == 0, f"传统模式干跑应成功，实际 {result.returncode}：{result.stderr}")

        result = run_publish(fx, Path(tmp) / "stage", "market-1.0.9", [])
        check(result.returncode == 0, f"传统模式应成功，实际 {result.returncode}：{result.stderr}")
        copied = binaries_in(fx["market"])
        check(
            "Shijie_Mobile_1.0.9-universal.apk" in copied,
            f"传统模式应把 APK 复制进市场仓，实际 {copied}",
        )


def test_new_components() -> None:
    """新增组件（catalog 里没有的 id）必须被补进市场目录。

    历史缺陷：脚本只遍历 catalog 里已有的条目，新增的插件/扩展永远进不了市场——
    novel/comic 就是这样被挡在外面的（本体和 ui 都同步了，市场里却没有它们）。
    """
    with tempfile.TemporaryDirectory() as tmp:
        fx = build_fixture(Path(tmp))
        versions = json.loads(Path(fx["versions"]).read_text(encoding="utf-8"))
        versions["extensions"] = {
            "novel": {"api": 1, "versions": {"arm64-v8a": "1.0.0", "armeabi-v7a": "1.0.0"}}
        }
        write_json(Path(fx["versions"]), versions)

        for abi in ("arm64-v8a", "armeabi-v7a"):
            target = fx["plugins"] / "novel" / abi / f"novel-{abi}.koreplugin"
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_bytes(f"novel-{abi}-1.0.0".encode())

        # 展示信息走缺省路径：versions.json 同目录的 components.json
        write_json(
            Path(tmp) / "components.json",
            {"novel": {"name": "小说", "description": "书城", "icon": ""}},
        )

        stage = Path(tmp) / "stage"
        result = run_publish(fx, stage, "market-1.0.9", ["--release-assets", "--stage-dir", str(stage)])
        check(result.returncode == 0, f"含新组件时应成功，实际 {result.returncode}：{result.stderr}")

        catalog = json.loads((fx["market"] / "catalog.json").read_text(encoding="utf-8"))
        entries = {e["id"]: e for e in catalog["entries"]}
        check("novel" in entries, f"novel 没被补进 catalog，现有 {sorted(entries)}")
        if "novel" in entries:
            entry = entries["novel"]
            check(entry.get("kind") == "plugin", f"novel 类型应为 plugin，实际 {entry.get('kind')}")
            check(entry.get("name") == "小说", f"novel 展示名应取 components.json，实际 {entry.get('name')}")
            nodes = {n["abi"]: n for n in entry["versions"]}
            for abi in ("arm64-v8a", "armeabi-v7a"):
                node = nodes.get(abi)
                check(node is not None, f"novel 缺 {abi} 节点")
                if node is None:
                    continue
                check(node["version"] == "1.0.0", f"novel({abi}) 版本应为 1.0.0，实际 {node['version']}")
                check(
                    node["url"] == f"{BASE}/market-1.0.9/novel-{abi}.koreplugin",
                    f"novel({abi}) 地址不对：{node['url']}",
                )
                source = fx["plugins"] / "novel" / abi / f"novel-{abi}.koreplugin"
                check(node["sha256"] == sha(source), f"novel({abi}) sha256 与包不一致")

        staged = sorted(p.name for p in stage.glob("*"))
        check("novel-arm64-v8a.koreplugin" in staged, f"新组件包没进 stage：{staged}")

        # 重复跑不该再补一条重复条目
        again = Path(tmp) / "stage2"
        second = run_publish(fx, again, "market-1.0.9", ["--release-assets", "--stage-dir", str(again)])
        check(second.returncode == 0, f"重复跑应成功，实际 {second.returncode}：{second.stderr}")
        catalog = json.loads((fx["market"] / "catalog.json").read_text(encoding="utf-8"))
        check(
            len([e for e in catalog["entries"] if e["id"] == "novel"]) == 1,
            "重复跑出现了重复的 novel 条目",
        )


def main() -> int:
    test_release_assets()
    test_legacy_copy()
    test_new_components()
    if failures:
        for item in failures:
            print(f"FAIL: {item}", file=sys.stderr)
        return 1
    print("publish-market 测试通过（release 资产模式 + 传统复制模式 + 新增组件）")
    return 0


if __name__ == "__main__":
    sys.exit(main())
