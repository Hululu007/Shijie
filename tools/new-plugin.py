#!/usr/bin/env python3
"""新建扩展插件脚手架：一条命令生成合规骨架，顺带把 versions.json 的登记做掉。

为什么要有它：`tools/plugin-api/维护说明.txt` 第 14～22 条把扩展插件的规矩写得很细
（目录位置、`PluginEntry` 类名、`plugin.properties` 必填项、首次发布前必须在
versions.json 里登记、首个版本 1.0.0）。这些靠人记，总会漏一两项——漏了 versions.json
就是「打包时没有这个插件」，漏了 plugin.properties 就是签名清单缺项。脚手架把能自动做
的部分做掉，剩下的用 TODO 标出来。

用法：
    python tools/new-plugin.py --id myext --title "我的插件" --description "一句话说明"
    python tools/new-plugin.py --id myext --title ... --description ... --dry-run
    python tools/new-plugin.py --self-test

生成物（规则 14/15/21）：
    app-mobile/src/main/java/com/github/tvbox/osc/mobile/ext/<id>/PluginEntry.kt
    app-mobile/src/main/java/com/github/tvbox/osc/mobile/ext/<id>/plugin.properties
    tools/plugin-api/versions.json 里 extensions.<id> = 1.0.0（两个 ABI）

不会自动做的事（需要你按规矩写）：
    - 具体登记入口（settingsEntry / page / navTab / detailTab / tmdbAction /
      playbackListener / playSource），见 PluginEntry.kt 里的注释与 ext/demo；
    - 扩展之间不得互相引用（规则 17）；
    - 发布仍走 tools/package-mobile.ps1，签名与加密用官方发行证书（规则 22）。
"""

from __future__ import annotations

import argparse
import contextlib
import io
import json
import re
import shutil
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
EXT_REL = Path("app-mobile/src/main/java/com/github/tvbox/osc/mobile/ext")
VERSIONS_REL = Path("tools/plugin-api/versions.json")
ABIS = ("arm64-v8a", "armeabi-v7a")

PLUGIN_ENTRY = '''package com.github.tvbox.osc.mobile.ext.{id}

import com.github.tvbox.osc.mobile.extension.ExtensionRegistry
import com.github.tvbox.osc.mobile.extension.MobileExtension

/**
 * 扩展插件入口（规则 15）：类名固定 [PluginEntry]，无参构造，实现 [MobileExtension]。
 *
 * 入口只通过 [ExtensionRegistry] 登记，界面侧读登记表，不写死扩展名字。
 * 可用登记方式见 docs 与 ext/demo：
 *   registry.navTab(NavTab(id = "{id}.main", label = "{title}", ...) {{ bottomPadding -> ... }})
 *   registry.settingsEntry(...) / registry.page(...) / registry.detailTab(...) /
 *   registry.tmdbAction(...) / registry.playbackListener(...) / registry.playSource(...)
 *
 * 注意：
 *   - 扩展之间不能互相引用（规则 17），否则打包会报 "must not reference extension"；
 *   - 扩展可以引用本体与界面插件的公开类；
 *   - com.github.tvbox.osc.mobile.extension 只增不改（规则 18）。
 */
class PluginEntry : MobileExtension {{
    override fun register(registry: ExtensionRegistry) {{
        // TODO: 按需登记入口；留空也是一个合法的扩展（装上后没有可见入口）
    }}
}}
'''


def fail(message: str) -> None:
    print(f"错误：{message}", file=sys.stderr)
    raise SystemExit(1)


def validate(id_: str, title: str, description: str) -> None:
    if not re.fullmatch(r"[a-z][a-z0-9]*", id_):
        fail(f"id 只能是小写字母开头的字母数字串（规则 14），收到 {id_!r}")
    for name, value in (("title", title), ("description", description)):
        if not value.strip():
            fail(f"{name} 不能为空（plugin.properties 是插件的签名清单内容）")
        if "\n" in value or "=" in value:
            fail(f"{name} 不能换行、不能含 '='（.properties 会解析错）")


def insert_extension_row(versions_path: Path, id_: str) -> str:
    text = versions_path.read_text(encoding="utf-8")
    data = json.loads(text)
    if id_ in (data.get("extensions") or {}):
        fail(f"versions.json 的 extensions 里已经有 {id_}，拒绝覆盖")

    lines = text.splitlines(keepends=True)
    index = None
    for i, line in enumerate(lines):
        if re.match(r'\s*"extensions"\s*:\s*\{\s*$', line):
            index = i
            break
    if index is None:
        fail("versions.json 里找不到多行的 \"extensions\": { 段，格式可能被改过，请手工添加一行")

    indent = "    "
    row = (
        f'{indent}"{id_}": {{ "versions": {{ "arm64-v8a": "1.0.0", '
        f'"armeabi-v7a": "1.0.0" }} }},\n'
    )
    lines.insert(index + 1, row)
    updated = "".join(lines)

    parsed = json.loads(updated)
    row_data = (parsed.get("extensions") or {}).get(id_) or {}
    if (row_data.get("versions") or {}) != {abi: "1.0.0" for abi in ABIS}:
        fail("插入后的 versions.json 结构不对，已放弃写入")
    versions_path.write_text(updated, encoding="utf-8", newline="\n")
    return updated


def scaffold(root: Path, id_: str, title: str, description: str, dry_run: bool) -> list[Path]:
    ext_dir = root / EXT_REL / id_
    versions_path = root / VERSIONS_REL
    if not versions_path.is_file():
        fail(f"找不到 {versions_path}")
    if ext_dir.exists():
        fail(f"{ext_dir} 已存在，拒绝覆盖（要重建请先删掉它）")

    validate(id_, title, description)
    if dry_run:
        print(f"[dry-run] 将创建 {EXT_REL / id_}/PluginEntry.kt、plugin.properties")
        print(f"[dry-run] 将向 {VERSIONS_REL} 的 extensions 加一行 {id_} = 1.0.0")
        return []

    ext_dir.mkdir(parents=True)
    created = [ext_dir / "PluginEntry.kt", ext_dir / "plugin.properties"]
    (ext_dir / "PluginEntry.kt").write_text(
        PLUGIN_ENTRY.format(id=id_, title=title), encoding="utf-8", newline="\n"
    )
    (ext_dir / "plugin.properties").write_text(
        "# 扩展插件说明：打包时写进插件签名清单，插件管理页显示这两项\n"
        f"title={title.strip()}\n"
        f"description={description.strip()}\n",
        encoding="utf-8", newline="\n",
    )
    insert_extension_row(versions_path, id_)
    return created


def self_test() -> int:
    """在临时目录里跑一遍脚手架，验证生成物与 versions.json 的登记。"""
    failures = []

    def check(condition: bool, message: str) -> None:
        if not condition:
            failures.append(message)

    with tempfile.TemporaryDirectory() as tmp:
        root = Path(tmp)
        (root / EXT_REL).mkdir(parents=True)
        (root / VERSIONS_REL).parent.mkdir(parents=True)
        shutil.copyfile(ROOT / VERSIONS_REL, root / VERSIONS_REL)

        created = scaffold(root, "sampleplug", "示例插件", "脚手架自测用", dry_run=False)
        check(len(created) == 2, f"应生成 2 个文件，实际 {len(created)}")
        entry = (root / EXT_REL / "sampleplug" / "PluginEntry.kt")
        props = (root / EXT_REL / "sampleplug" / "plugin.properties")
        check(entry.is_file(), "缺 PluginEntry.kt")
        check(props.is_file(), "缺 plugin.properties")
        if entry.is_file():
            body = entry.read_text(encoding="utf-8")
            check("package com.github.tvbox.osc.mobile.ext.sampleplug" in body, "包名不对")
            check("class PluginEntry : MobileExtension" in body, "类声明不对")
        if props.is_file():
            check("title=示例插件" in props.read_text(encoding="utf-8"), "plugin.properties 内容不对")

        data = json.loads((root / VERSIONS_REL).read_text(encoding="utf-8"))
        node = (data.get("extensions") or {}).get("sampleplug") or {}
        check(
            (node.get("versions") or {}) == {abi: "1.0.0" for abi in ABIS},
            f"versions.json 登记不对：{node}",
        )
        # 「插入不破坏既有条目」按前后对比判，不硬编码某个插件的版本号
        # （老写法钉 extensions.webpages.arm64-v8a == 1.0.1，webpages 一路升到 1.0.27 后这条恒红）。
        before_ext = (json.loads((ROOT / VERSIONS_REL).read_text(encoding="utf-8")).get("extensions") or {})
        after_ext = data.get("extensions") or {}
        check(
            set(after_ext) == set(before_ext) | {"sampleplug"},
            f"插入后 extensions 的键集合被改动：{sorted(after_ext)}",
        )
        broken = [k for k, v in before_ext.items() if after_ext.get(k) != v]
        check(not broken, f"插入时破坏了既有条目：{broken}")

        # 重复创建必须拒绝（靠 SystemExit 表达）；负例的 stderr 静音，免得日志像一次真失败
        try:
            with contextlib.redirect_stderr(io.StringIO()):
                scaffold(root, "sampleplug", "示例插件", "重复", dry_run=False)
        except SystemExit:
            pass
        else:
            failures.append("重复创建没有被拒绝")

        # 非法 id 必须拒绝
        try:
            with contextlib.redirect_stderr(io.StringIO()):
                scaffold(root, "Bad-Id", "x", "y", dry_run=False)
        except SystemExit:
            pass
        else:
            failures.append("非法 id 没有被拒绝")

    if failures:
        for item in failures:
            print(f"FAIL: {item}", file=sys.stderr)
        return 1
    print("new-plugin 自测通过")
    return 0


def main() -> int:
    ap = argparse.ArgumentParser(description="生成扩展插件骨架并登记 versions.json")
    ap.add_argument("--id", help="插件 id：小写字母开头，仅字母数字；同时是目录名与包名末段")
    ap.add_argument("--title", default="", help="插件标题（插件管理页显示）")
    ap.add_argument("--description", default="", help="一句话说明（插件管理页显示）")
    ap.add_argument("--root", default=str(ROOT), help="仓库根目录（默认自动探测）")
    ap.add_argument("--dry-run", action="store_true", help="只打印将要做的事")
    ap.add_argument("--self-test", action="store_true", help="跑脚手架自测")
    args = ap.parse_args()

    if args.self_test:
        return self_test()
    if not args.id:
        ap.error("需要 --id（或用 --self-test）")

    created = scaffold(Path(args.root), args.id.strip(), args.title, args.description, args.dry_run)
    if args.dry_run:
        return 0

    print(f"已创建 {len(created)} 个文件：")
    for path in created:
        print(f"  {path.relative_to(Path(args.root))}")
    print(f"已在 {VERSIONS_REL} 登记 extensions.{args.id} = 1.0.0（两个 ABI）")
    print()
    print("接下来：")
    print("  1. 在 PluginEntry.register() 里登记入口（参考 ext/demo）；扩展之间不得互相引用。")
    print("  2. 编译验证：gradle :app-mobile:compileUniversalDebugKotlin")
    print("  3. 一致性检查：python tools/ci/check-consistency.py")
    print("  4. 发版走 tools/package-mobile.ps1（官方证书签名并加密，扩展才能被安装）。")
    return 0


if __name__ == "__main__":
    sys.exit(main())
