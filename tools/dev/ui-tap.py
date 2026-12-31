#!/usr/bin/env python3
"""按文本定位并点击真机控件，替掉验收时人肉记的硬编码坐标。

背景：这台 OPPO R11（Android 13，ROM 报 sdk 36）上 `adb shell uiautomator dump` 一向失败，
过去的验收记录只能靠「截图 + 记坐标」，换机型或版式一动就得重记一遍。
实测 `adb exec-out uiautomator dump /dev/tty` 在本机可用（直接把层级 XML 打到 stdout），
于是「控件在哪」交回系统回答，脚本只负责匹配与点击。

用法：
  python tools/dev/ui-tap.py --list                    列出当前页所有带文字的控件
  python tools/dev/ui-tap.py --text 设置 --dry-run      只打印命中位置，不点
  python tools/dev/ui-tap.py --text 设置                点命中的第一个
  python tools/dev/ui-tap.py --text 更新 --contains     子串匹配
  python tools/dev/ui-tap.py --desc 前往插件市场       按 content-desc 匹配
  python tools/dev/ui-tap.py --text 详情 --index 2      多个同名控件时取第 3 个（从 0 数）

退出码：0 命中并（按需）点击；1 没命中；2 环境问题。
"""

from __future__ import annotations

import argparse
import os
import re
import shutil
import subprocess
import sys
import xml.etree.ElementTree as ET

DEFAULT_ADB_CANDIDATES = (
    os.environ.get("ADB"),
    r"D:\Android\Sdk\platform-tools\adb.exe",
    r"C:\Android\Sdk\platform-tools\adb.exe",
)
BOUNDS = re.compile(r"\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]")


def adb_path() -> str:
    for candidate in DEFAULT_ADB_CANDIDATES:
        if candidate and os.path.isfile(candidate):
            return candidate
    found = shutil.which("adb")
    if found:
        return found
    raise SystemExit("找不到 adb：设置环境变量 ADB 或把 platform-tools 放进 PATH")


def pick_device(adb: str, wanted: str) -> str:
    done = subprocess.run([adb, "devices"], capture_output=True, text=True, timeout=30)
    online = [line.split("\t")[0].strip() for line in done.stdout.splitlines()[1:] if "\tdevice" in line]
    if wanted:
        if wanted not in online:
            raise SystemExit(f"设备 {wanted} 不在线，当前在线：{online or '无'}")
        return wanted
    if not online:
        raise SystemExit("没有在线设备")
    if len(online) > 1:
        raise SystemExit(f"有多台设备在线，用 --device 指定：{online}")
    return online[0]


def dump(adb: str, device: str) -> ET.Element:
    """把层级 XML 直接取到 stdout。退化路径是写到设备临时文件再 cat。"""
    done = subprocess.run([adb, "-s", device, "exec-out", "uiautomator", "dump", "/dev/tty"],
                          capture_output=True, timeout=90)
    text = done.stdout.decode("utf-8", "replace")
    if "<hierarchy" not in text:
        remote = "/sdcard/ui-tap-dump.xml"
        subprocess.run([adb, "-s", device, "shell", "uiautomator", "dump", remote],
                       capture_output=True, timeout=90)
        done = subprocess.run([adb, "-s", device, "exec-out", "cat", remote],
                              capture_output=True, timeout=60)
        text = done.stdout.decode("utf-8", "replace")
    start = text.find("<?xml")
    if start < 0:
        start = text.find("<hierarchy")
    if start < 0:
        raise SystemExit("拿不到界面层级：uiautomator dump 两条路径都失败")
    # /dev/tty 这条路径会在 XML 之后追加一行「UI hierchary dumped to: /dev/tty」（原文拼写如此），
    # 不截掉就是 junk after document element。
    end = text.rfind("</hierarchy>")
    if end < 0:
        raise SystemExit("层级 XML 不完整：找不到 </hierarchy>")
    return ET.fromstring(text[start:end + len("</hierarchy>")])


def nodes(root: ET.Element):
    for node in root.iter("node"):
        text = (node.get("text") or "").strip()
        desc = (node.get("content-desc") or "").strip()
        bounds = BOUNDS.match(node.get("bounds") or "")
        if not bounds or not (text or desc):
            continue
        x1, y1, x2, y2 = (int(v) for v in bounds.groups())
        yield {
            "text": text,
            "desc": desc,
            "class": node.get("class") or "",
            "clickable": node.get("clickable") == "true",
            "center": ((x1 + x2) // 2, (y1 + y2) // 2),
            "bounds": (x1, y1, x2, y2),
        }


def main() -> int:
    parser = argparse.ArgumentParser(description="按文本点击真机控件")
    parser.add_argument("--device", default=os.environ.get("ANDROID_SERIAL", ""))
    parser.add_argument("--text", default="", help="匹配 android:text")
    parser.add_argument("--desc", default="", help="匹配 content-desc")
    parser.add_argument("--contains", action="store_true", help="子串匹配而不是全等")
    parser.add_argument("--index", type=int, default=0, help="多个命中时取第几个（从 0 数）")
    parser.add_argument("--list", action="store_true", help="只列出当前页带文字的控件")
    parser.add_argument("--dry-run", action="store_true", help="打印命中位置但不点")
    args = parser.parse_args()

    adb = adb_path()
    device = pick_device(adb, args.device)
    root = dump(adb, device)

    if args.list:
        for item in nodes(root):
            flag = "可点" if item["clickable"] else "   "
            label = item["text"] or f"[{item['desc']}]"
            print(f"{item['center'][0]:>4},{item['center'][1]:<5}{flag} {label}")
        return 0

    if not args.text and not args.desc:
        parser.error("要么 --list，要么给 --text / --desc")

    wanted = args.text or args.desc
    key = "text" if args.text else "desc"
    hits = [item for item in nodes(root)
            if (wanted in item[key] if args.contains else item[key] == wanted)]
    if not hits:
        print(f"没找到 {key}={wanted!r}；用 --list 看当前页有什么", file=sys.stderr)
        return 1

    target = hits[min(args.index, len(hits) - 1)]
    x, y = target["center"]
    print(f"命中 {len(hits)} 个，取 #{args.index}：{key}={wanted!r} bounds={target['bounds']} -> ({x},{y})")
    if len(hits) > 1:
        for i, item in enumerate(hits):
            print(f"  [{i}] {item['text'] or '[' + item['desc'] + ']'} @ {item['center']}")
    if args.dry_run:
        return 0

    subprocess.run([adb, "-s", device, "shell", "input", "tap", str(x), str(y)],
                   capture_output=True, timeout=30)
    print("已点击")
    return 0


if __name__ == "__main__":
    sys.exit(main())
