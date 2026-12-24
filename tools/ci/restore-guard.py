#!/usr/bin/env python3
"""把固定的 libmobile_guard.so 放进 jniLibs，让宿主导出面与已发布插件保持一致。

为什么要有这一步：guard 的 sha256 参与插件包 AAD（plugin-v2 的密钥派生），
换一份 guard，market 上已发布的包在新宿主上就解不开，装过旧 ui 的用户升级即崩。
而 guard 又会随源码、白盒材料、NDK 版本、构建机器变化，靠「重新编译一遍」是保不住
字节一致的（已实测：同一份源码在 Windows CMake 与 Linux CMake 下摘要不同）。

所以 guard 在这里被当作**固定输入**：tools/ci/guard/<abi>/libmobile_guard.so +
pins.json。构建时校验 sha256 后原样拷进 app-mobile/src/main/jniLibs/<abi>/，
再让 Gradle/CMake 跳过这个库的编译。

用法：
  python tools/ci/restore-guard.py --check     # 只校验仓库里的 pin 文件
  python tools/ci/restore-guard.py             # 校验并拷进 jniLibs
  python tools/ci/restore-guard.py --apk dist/Shijie_Mobile_1.0.9-universal.apk
                                              # 顺带校验产出的 APK 用的是同一份 guard
"""
from __future__ import annotations

import argparse
import hashlib
import json
import shutil
import sys
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
PINS = ROOT / "tools/ci/guard/pins.json"
GUARD_DIR = ROOT / "tools/ci/guard"
JNI_LIBS = ROOT / "app-mobile/src/main/jniLibs"


def digest(path: Path) -> str:
    sha = hashlib.sha256()
    with path.open("rb") as handle:
        for chunk in iter(lambda: handle.read(1 << 20), b""):
            sha.update(chunk)
    return sha.hexdigest()


def load_pins() -> dict:
    pins = json.loads(PINS.read_text(encoding="utf-8"))
    abis = pins.get("abis") or {}
    if not abis:
        raise SystemExit(f"{PINS} 没有任何 ABI")
    return pins


def verify_sources(pins: dict) -> dict[str, Path]:
    sources = {}
    for abi, expect in pins["abis"].items():
        path = GUARD_DIR / abi / "libmobile_guard.so"
        if not path.is_file():
            raise SystemExit(f"缺少固定 guard：{path.relative_to(ROOT)}")
        actual = digest(path)
        if actual != expect["sha256"]:
            raise SystemExit(
                f"固定 guard 与 pins.json 不一致：{abi}\n  文件 {actual}\n  登记 {expect['sha256']}")
        size = path.stat().st_size
        if size != expect["size"]:
            raise SystemExit(f"固定 guard 大小不符：{abi} 实测 {size}，登记 {expect['size']}")
        sources[abi] = path
    return sources


def install(sources: dict[str, Path]) -> None:
    for abi, source in sources.items():
        target = JNI_LIBS / abi / "libmobile_guard.so"
        target.parent.mkdir(parents=True, exist_ok=True)
        if target.is_file() and digest(target) == digest(source):
            continue
        shutil.copyfile(source, target)


def verify_apk(apk: Path, pins: dict) -> None:
    with zipfile.ZipFile(apk) as archive:
        for abi, expect in pins["abis"].items():
            name = f"lib/{abi}/libmobile_guard.so"
            try:
                data = archive.read(name)
            except KeyError:
                raise SystemExit(f"{apk.name} 里没有 {name}") from None
            actual = hashlib.sha256(data).hexdigest()
            if actual != expect["sha256"]:
                raise SystemExit(
                    f"{apk.name} 里的 guard 与已发布版本不一致（{abi}）\n"
                    f"  APK  {actual}\n"
                    f"  固定 {expect['sha256']}\n"
                    "这会让已发布插件解不开；不要发布，先查 guard 是不是被重新编译了。")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true", help="只校验固定 guard，不写 jniLibs")
    parser.add_argument("--apk", type=Path, help="顺带校验该 APK 内的 guard")
    parser.add_argument("--summary", action="store_true", help="输出 GitHub job summary 片段")
    parser.add_argument("--github-env", type=Path, help="把 KOREPLAY_OLLVM_PREBUILT / _ABIS 写进 GITHUB_ENV")
    args = parser.parse_args()

    pins = load_pins()
    sources = verify_sources(pins)
    if not args.check:
        install(sources)
    if args.apk:
        verify_apk(args.apk, pins)
    if args.github_env:
        abis = ",".join(sorted(pins["abis"]))
        with args.github_env.open("a", encoding="utf-8") as handle:
            handle.write("KOREPLAY_OLLVM_PREBUILT=1\n")
            handle.write(f"KOREPLAY_OLLVM_ABIS={abis}\n")

    if args.summary:
        lines = [f"固定 guard：来自 {pins.get('release', '?')}"]
        lines += [f"- {abi}: {pins['abis'][abi]['sha256'][:16]}… ({pins['abis'][abi]['size']} B)"
                  for abi in sorted(pins["abis"])]
        print("\n".join(lines))
    else:
        print("guard ok：" + ", ".join(f"{abi} {pins['abis'][abi]['sha256'][:16]}…" for abi in sorted(pins["abis"])))
    return 0


if __name__ == "__main__":
    sys.exit(main())
