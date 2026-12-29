#!/usr/bin/env python3
"""把本体 APK 与各插件包同步进插件市场仓，并把目录里所有包地址钉到不可变标签。

用法（一般由 tools/publish-market.ps1 调用）：
    python tools/publish-market.py --version 1.0.4 [--dry-run]

约定（来自实际踩过的坑）：
1. 目录里的包地址一律写成 ``<base-url>/<tag>/<文件>``，tag 默认 ``market-<version>``。
   gh-proxy / jsDelivr 这类代理按路径缓存并忽略查询串（``?t=`` 无效），只有换路径才能
   立刻拿到新字节；钉到标签还能避免同名文件的历史字节被代理串用，否则客户端 sha 校验失败。
2. 只有 versions.json 里版本号升了的组件才重新发布字节；版本没变的组件保留市场里的旧包，
   避免"同名同版本不同字节"——那样已装旧版的设备永远收不到更新。
3. 本体的字节变了就必须升版本；宿主版本升级时 ui 插件也必须同步升，否则新宿主配旧界面会缺入口。
4. ``--release-assets``：包不再提交进市场仓的 git，而是放进 ``--stage-dir`` 由调用方传到
   市场仓的 Release（``<base>/<tag>/<文件>`` 依然是 Release 资产的地址形状）。仓库里只留
   ``catalog.json``，避免每发一版就把几十兆二进制再提交一次——市场仓曾经因此涨到 500 MB。
   该模式下"版本没变的组件"不重写地址：它的包留在旧标签的 Release 上，改指向新标签会 404。
"""

import argparse
import datetime
import hashlib
import json
import shutil
import sys
from pathlib import Path

PLUGIN_ABIS = ("arm64-v8a", "armeabi-v7a")


def sha256_of(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as fp:
        for chunk in iter(lambda: fp.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def load_json(path: Path):
    return json.loads(path.read_text(encoding="utf-8"))


def dump_json(path: Path, data) -> None:
    path.write_text(
        json.dumps(data, ensure_ascii=False, indent=2) + "\n",
        encoding="utf-8",
        newline="\n",
    )


def plugin_version(versions: dict, pid: str, abi: str):
    for group in ("plugins", "extensions"):
        node = versions.get(group, {}).get(pid)
        if node:
            return node.get("versions", {}).get(abi)
    return None


def vtuple(text):
    parts = []
    for piece in str(text).split("."):
        try:
            parts.append(int(piece))
        except ValueError:
            parts.append(0)
    return tuple(parts)


def ensure_entries(entries, by_id, versions, components, notes):
    """把 versions.json 里有、catalog 里没有的组件补成空条目。

    历史缺陷：下面的插件循环只遍历 ``catalog["entries"]``，所以新增的插件/扩展永远
    进不了市场——``novel``/``comic`` 两个扩展就是这么被挡在外面的（本体与 ui 都同步了，
    市场里却搜不到它们，只能在客户端用直链安装）。
    """
    created = []
    for group in ("plugins", "extensions"):
        for pid, node in (versions.get(group) or {}).items():
            if pid in by_id:
                continue
            abis = [abi for abi in PLUGIN_ABIS if (node.get("versions") or {}).get(abi)]
            if not abis:
                continue
            meta = components.get(pid) or {}
            entry = {
                "id": pid,
                "name": meta.get("name") or pid,
                "kind": "plugin",
                "description": meta.get("description") or "",
                "icon": meta.get("icon") or "",
                "versions": [
                    {
                        "version": "0",
                        "abi": abi,
                        "url": "",
                        "size": 0,
                        "sha256": "",
                        "minSdk": 26,
                    }
                    for abi in abis
                ],
            }
            if not meta:
                notes.append(f"{pid}：catalog 里没有该组件，也没有展示信息，先用组件标识占位")
            entries.append(entry)
            by_id[pid] = entry
            created.append(pid)
    return created


def pin_prefix(base: str, tag: str, url: str) -> str:
    prefix = base + "/"
    if not url.startswith(prefix):
        return url
    seg, _, tail = url[len(prefix):].partition("/")
    if not tail or seg == tag:
        return url
    return f"{prefix}{tag}/{tail}"


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--version", required=True, help="本次本体版本号，如 1.0.4")
    ap.add_argument("--market-repo", default=r"H:\Koreplay-market")
    ap.add_argument(
        "--apk",
        default=r"H:\Koreplay\app-mobile\build\outputs\apk\universal\release\Shijie_Mobile_release-universal.apk",
    )
    ap.add_argument(
        "--plugins-dir",
        default=r"H:\Koreplay\app-mobile\build\outputs\mobile-plugins\universalRelease",
    )
    ap.add_argument("--versions-file", default=r"H:\Koreplay\tools\plugin-api\versions.json")
    ap.add_argument(
        "--components-file",
        default="",
        help="新组件的展示信息（id -> name/description/icon）；缺省读 tools/plugin-api/components.json",
    )
    ap.add_argument(
        "--base-url",
        default="https://raw.githubusercontent.com/fandouniuniune-prog/Shijie-market",
    )
    ap.add_argument("--tag", default=None, help="默认 market-<version>")
    ap.add_argument(
        "--release-assets",
        action="store_true",
        help="包放进 --stage-dir 由调用方发成 Release 资产，不提交进市场仓 git",
    )
    ap.add_argument("--stage-dir", default="", help="配合 --release-assets，放待上传的包")
    ap.add_argument("--dry-run", action="store_true")
    args = ap.parse_args()

    version = args.version.strip()
    tag = (args.tag or f"market-{version}").strip()
    base = args.base_url.rstrip("/")
    repo = Path(args.market_repo)
    apk = Path(args.apk)
    plugins_dir = Path(args.plugins_dir)
    versions_file = Path(args.versions_file)

    release_assets = bool(args.release_assets)
    if release_assets and not args.stage_dir:
        print("错误：--release-assets 需要同时给 --stage-dir", file=sys.stderr)
        return 2
    stage = Path(args.stage_dir).resolve() if release_assets else repo
    if release_assets and not args.dry_run:
        stage.mkdir(parents=True, exist_ok=True)

    def emit(src: Path, name: str) -> None:
        """把待发布的包放到「提交进仓」或「等上传」的位置。"""
        if args.dry_run:
            return
        shutil.copyfile(src, stage / name)
        staged.append(name)

    for path, what in ((repo, "市场仓"), (apk, "本体 APK"), (versions_file, "versions.json")):
        if not path.exists():
            print(f"错误：找不到{what}：{path}", file=sys.stderr)
            return 2

    versions = load_json(versions_file)
    host_version = str(versions.get("hostVersion", ""))
    if host_version != version:
        print(
            f"错误：versions.json 的 hostVersion 是 {host_version}，与 --version {version} 不一致。",
            file=sys.stderr,
        )
        return 2

    catalog_path = repo / "catalog.json"
    catalog = load_json(catalog_path)
    entries = catalog.get("entries", [])
    by_id = {e.get("id"): e for e in entries}

    changes, notes, errors = [], [], []
    copied = []
    staged = []

    components = {}
    components_path = (
        Path(args.components_file)
        if args.components_file
        else versions_file.parent / "components.json"
    )
    if components_path.exists():
        components = load_json(components_path)
    new_ids = ensure_entries(entries, by_id, versions, components, notes)
    if new_ids:
        notes.append("本次新增组件：" + "、".join(new_ids))

    # ---- 本体 ----
    apk_name = f"Shijie_Mobile_{version}-universal.apk"
    apk_sha, apk_size = sha256_of(apk), apk.stat().st_size
    host = by_id.get("host")
    if not host:
        print("错误：catalog.json 里没有 host 条目", file=sys.stderr)
        return 2
    old_host = (host.get("versions") or [{}])[0]
    old_host_ver = str(old_host.get("version", "0"))
    host_bump = vtuple(version) > vtuple(old_host_ver)
    if version == old_host_ver and apk_sha != old_host.get("sha256"):
        errors.append(
            f"本体字节已变但版本仍是 {version}：先把 app-mobile/build.gradle 的 versionName "
            "与 versions.json 的 hostVersion 一起升版本"
        )
    if host_bump:
        changes.append(f"本体 {old_host_ver} -> {version}（{apk_size} B，{apk_sha[:12]}…）")
        if apk_sha == old_host.get("sha256"):
            notes.append(
                f"本体 APK 字节与 {old_host_ver} 完全相同：确认是否忘了重新出包"
                "（assembleUniversalRelease 会重写 versionName，正常应产生新字节）"
            )
        if not args.dry_run:
            emit(apk, apk_name)
            copied.append(apk_name)
    elif version == old_host_ver:
        print(f"本体 {version}：版本未变，保留市场里已有 APK")

    host["versions"] = [
        {
            "version": version,
            "abi": "universal",
            "url": f"{base}/{tag}/{apk_name}",
            "size": apk_size,
            "sha256": apk_sha,
            "minSdk": old_host.get("minSdk", 26),
            "publishedAt": datetime.date.today().isoformat(),
            "notes": old_host.get("notes", "覆盖安装需与已安装本体同签名"),
        }
    ]

    # ---- 插件 ----
    ui_old_ver = None
    for node in (by_id.get("ui") or {}).get("versions", []):
        if node.get("abi") == "arm64-v8a":
            ui_old_ver = str(node.get("version", "0"))
    for entry in entries:
        pid = entry.get("id")
        if entry.get("kind") != "plugin":
            continue
        for node in entry.get("versions", []):
            abi = node.get("abi")
            if abi not in PLUGIN_ABIS:
                continue
            old_ver = str(node.get("version", "0"))
            want_ver = plugin_version(versions, pid, abi)
            if want_ver is None:
                errors.append(f"{pid}({abi})：versions.json 里查不到版本号")
                continue
            name = f"{pid}-{abi}.koreplugin"
            src = plugins_dir / pid / abi / name

            if vtuple(want_ver) < vtuple(old_ver):
                errors.append(f"{pid}({abi})：版本回退 {old_ver} -> {want_ver}")
                continue

            if vtuple(want_ver) == vtuple(old_ver):
                if release_assets:
                    # 包留在旧标签的 Release 上，改指向新标签会 404
                    if not node.get("url"):
                        errors.append(f"{pid}({abi})：版本未变但 catalog 里没有地址")
                else:
                    node["url"] = f"{base}/{tag}/{name}"
                    if not src.exists() and not (repo / name).exists():
                        errors.append(f"{pid}({abi})：市场仓里没有 {name}，也不在构建产物里")
                continue

            if not src.exists():
                errors.append(f"{pid}({abi})：版本升到 {want_ver} 但找不到构建产物 {src}")
                continue

            new_sha, new_size = sha256_of(src), src.stat().st_size
            changes.append(f"{pid}({abi}) {old_ver} -> {want_ver}（{new_size} B，{new_sha[:12]}…）")
            node["version"] = want_ver
            node["size"] = new_size
            node["sha256"] = new_sha
            node["url"] = f"{base}/{tag}/{name}"
            if not args.dry_run:
                emit(src, name)
                copied.append(name)

    # 宿主升版而 ui 未升：这是允许的（ui 是插件自身版本）。能否沿用已装旧界面由发布链的
    # check_installed_ui 实测把关；这里只在「本次存在 ui 新包」时校验它确实升了版本。
    if host_bump:
        ui_ver = plugin_version(versions, "ui", "arm64-v8a")
        if ui_ver and ui_old_ver and vtuple(ui_ver) <= vtuple(ui_old_ver):
            if any(name.startswith("ui-") for name in copied):
                notes.append(
                    f"宿主升到 {version}，ui 插件仍是 {ui_ver} 但本次又发布了 ui 包："
                    "同版本不同内容会让设备无法判断要不要更新，请抬 versions.json 里的 ui 版本"
                )

    # ---- 兜底：所有仍指向本仓其它路径（main 或旧标签）的地址一律改到当前 tag ----
    # Release 资产模式下不做这件事：旧标签的资产仍指向旧标签才有效。
    stale = 0
    if not release_assets:
        for entry in entries:
            for node in entry.get("versions", []):
                url = node.get("url", "")
                pinned = pin_prefix(base, tag, url)
                if pinned != url:
                    node["url"] = pinned
                    stale += 1

    catalog["updatedAt"] = datetime.datetime.now().astimezone().isoformat(timespec="seconds")

    if errors:
        print("发布中止：", file=sys.stderr)
        for item in errors:
            print(f"  - {item}", file=sys.stderr)
        return 3

    for item in notes:
        print(f"注意：{item}", file=sys.stderr)

    if args.dry_run:
        print(f"[dry-run] 目标标签 {tag}，待发布 {len(changes)} 项")
        for item in changes:
            print(f"  * {item}")
        if stale:
            print(f"  * 另有 {stale} 条地址重写为 /{tag}/")
        return 0

    if not changes and not stale and not copied:
        print(f"无变更，catalog 保持原样（标签 {tag}）")
        return 0

    dump_json(catalog_path, catalog)
    print(f"已写入 catalog.json（updatedAt={catalog['updatedAt']}，标签 {tag}），复制 {len(copied)} 个文件")
    for item in changes:
        print(f"  * {item}")
    if release_assets:
        for name in staged:
            print(f"asset: {name}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
