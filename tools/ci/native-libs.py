#!/usr/bin/env python3
"""原生库打散到 Release 资产：按需下载，不再靠 Git LFS 烧月流量。

为什么：29 个 .so 约 350 MiB 走 Git LFS，每个 CI 构建都要 checkout/pull 一遍，
免费额度 1 GiB/月，几次发版就见底；仓库 .git 也因此很大。改成「打成一个 tar 包
挂到 native-libs 这个 Release 上，构建时按需下载解压」，和混淆工具链是同一套模式。

用法：
  python tools/ci/native-libs.py pack --out dist/native-libs          # 打包 + 写 manifest
  python tools/ci/native-libs.py verify --archive dist/native-libs    # 校验归档与 manifest
  python tools/ci/native-libs.py extract --archive dist/native-libs --root .   # 解回工作区
  python tools/ci/native-libs.py paths                                # 打印受管路径

归档是一份 tar.gz（每个仓库相对路径原样保留），manifest.json 记录每个文件的
sha256/大小，解压后逐个校验：宁可构建失败，也不要拿着半套原生库去出包。
"""
from __future__ import annotations

import argparse
import hashlib
import json
import sys
import tarfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]

# 受管目录：这些路径下的 .so 由本工具负责打包/解压（.gitattributes 里仍挂着 LFS 规则，
# 迁移期两边都能用；彻底删掉 git 索引后 LFS 规则只是不再命中）。
MANAGED_ROOTS = (
    "app-mobile/prebuilt/libnode",
    "app-mobile/src/main/jniLibs",
    "player/src/main/jniLibs",
    "third_party/media3/libraries/decoder_ffmpeg/src/main/jniLibs",
    "third_party/media3/libraries/decoder_ffmpeg/src/main/renderer-sdk",
)
ARCHIVE_NAME = "native-libs.tar.gz"
MANIFEST_NAME = "manifest.json"


def tracked_paths(root: Path) -> set[str] | None:
    """git 索引里的仓库相对路径；拿不到 git 时返回 None（退化为「磁盘上有什么就打包什么」）。"""
    import subprocess

    try:
        done = subprocess.run(
            ["git", "-C", str(root), "ls-files", "-z"],
            capture_output=True,
            check=True,
        )
    except Exception:
        return None
    return {item for item in done.stdout.decode("utf-8", "replace").split("\0") if item}


def disk_files(root: Path) -> list[Path]:
    """受管目录下实际存在的 .so（不管 git 是否跟踪）。"""
    files: list[Path] = []
    for entry in MANAGED_ROOTS:
        base = root / entry
        if not base.exists():
            continue
        for path in sorted(base.rglob("*.so")):
            if path.is_file():
                files.append(path)
    return files


def managed_files(root: Path, *, only_tracked: bool = False) -> list[Path]:
    """受管目录下的 .so，可选只保留 git 索引里的那些。

    为什么默认要按索引过滤：编译产物会落在 jniLibs 里（例如 libmobile_guard.so），
    本机打包时它躺在工作区，CI 干净 checkout 里却没有。不过滤的话，「本机重打一次
    归档」和「CI 打的归档」内容就不一样（本机 31 个、CI 29 个），而两者共用同一个
    标签，消费端只能靠 sha256 撞运气。

    注意：这些 .so 已经从 git 索引里退出（见 .gitignore），所以「索引里一个都不剩」
    是正常状态；此时本机要重新打包必须显式 --allow-untracked。
    """
    files = disk_files(root)
    if not only_tracked:
        return files
    tracked = tracked_paths(root)
    if tracked is None:
        return files
    kept: list[Path] = []
    skipped: list[str] = []
    for path in files:
        relative = path.relative_to(root).as_posix()
        if relative in tracked:
            kept.append(path)
        else:
            skipped.append(relative)
    if skipped:
        print(
            "跳过未被 git 跟踪的 .so（编译产物，不属于归档）：" + "、".join(skipped),
            file=sys.stderr,
        )
    return kept


def digest(path: Path) -> str:
    sha = hashlib.sha256()
    with path.open("rb") as handle:
        for chunk in iter(lambda: handle.read(1 << 20), b""):
            sha.update(chunk)
    return sha.hexdigest()


def is_pointer(path: Path) -> bool:
    """Git LFS 指针文件（没 pull 下来时就是这样）。"""
    if path.stat().st_size > 1024:
        return False
    head = path.read_bytes()[:80]
    return head.startswith(b"version https://git-lfs.github.com/spec/v1")


def pack(root: Path, out: Path, *, allow_untracked: bool = False) -> dict:
    files = managed_files(root, only_tracked=not allow_untracked)
    if not files and not allow_untracked:
        raise SystemExit(
            "受管目录里没有一个 .so 在 git 索引里（原生库已退出索引，这是正常状态）。\n"
            "要重新打包归档，二选一：\n"
            "  - 本机：加 --allow-untracked（会把你工作区里的全部 .so 打进去）\n"
            "  - CI：跑 publish-native-libs 工作流，source_ref 指向仍含 .so 的历史提交"
        )
    if not files:
        raise SystemExit(f"{root} 下没有可打包的原生库")
    pointers = [path for path in files if is_pointer(path)]
    if pointers:
        raise SystemExit("还有 LFS 指针没落地，先 git lfs pull：" +
                         ", ".join(str(path.relative_to(root)) for path in pointers[:3]))
    out.mkdir(parents=True, exist_ok=True)
    entries = []
    archive = out / ARCHIVE_NAME
    with tarfile.open(archive, "w:gz") as tar:
        for path in files:
            relative = path.relative_to(root).as_posix()
            tar.add(path, arcname=relative)
            entries.append({"path": relative, "size": path.stat().st_size, "sha256": digest(path)})
    manifest = {
        "schemaVersion": 1,
        "archive": ARCHIVE_NAME,
        "archiveSha256": digest(archive),
        "archiveSize": archive.stat().st_size,
        "roots": list(MANAGED_ROOTS),
        "files": entries,
    }
    (out / MANIFEST_NAME).write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
    total = sum(entry["size"] for entry in entries)
    print(f"{len(entries)} 个文件，原始 {total / 1024 / 1024:.1f} MiB → "
          f"{archive.name} {manifest['archiveSize'] / 1024 / 1024:.1f} MiB")
    return manifest


def load_manifest(directory: Path) -> dict:
    path = directory / MANIFEST_NAME
    if not path.is_file():
        raise SystemExit(f"缺少 {path}")
    return json.loads(path.read_text(encoding="utf-8"))


def verify(directory: Path) -> dict:
    manifest = load_manifest(directory)
    archive = directory / manifest["archive"]
    if not archive.is_file():
        raise SystemExit(f"缺少归档 {archive}")
    actual = digest(archive)
    if actual != manifest["archiveSha256"]:
        raise SystemExit(f"归档摘要不符：{actual} != {manifest['archiveSha256']}")
    with tarfile.open(archive, "r:gz") as tar:
        members = {m.name for m in tar.getmembers() if m.isfile()}
    missing = sorted({entry["path"] for entry in manifest["files"]} - members)
    if missing:
        raise SystemExit("归档里缺少清单里的文件：" + ", ".join(missing[:3]))
    print(f"归档校验通过：{len(manifest['files'])} 个文件，{manifest['archiveSize'] / 1024 / 1024:.1f} MiB")
    return manifest


def extract(directory: Path, root: Path) -> dict:
    manifest = verify(directory)
    with tarfile.open(directory / manifest["archive"], "r:gz") as tar:
        tar.extractall(root)  # noqa: S202 - 归档来自本仓库自己的 Release
    for entry in manifest["files"]:
        path = root / entry["path"]
        if not path.is_file():
            raise SystemExit(f"解压后缺少 {entry['path']}")
        actual = digest(path)
        if actual != entry["sha256"]:
            raise SystemExit(f"解压后摘要不符：{entry['path']} {actual} != {entry['sha256']}")
    print(f"已解压并校验 {len(manifest['files'])} 个原生库")
    return manifest


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("command", choices=("pack", "verify", "extract", "paths"))
    parser.add_argument("--root", type=Path, default=ROOT)
    parser.add_argument("--out", type=Path, help="pack 的输出目录")
    parser.add_argument("--archive", type=Path, help="verify/extract 的归档目录")
    parser.add_argument("--allow-untracked", action="store_true",
                        help="pack 时把工作区里未被 git 跟踪的 .so 也打进去（本机重打包用）")
    args = parser.parse_args()

    if args.command == "paths":
        for path in disk_files(args.root):
            print(path.relative_to(args.root).as_posix())
        return 0
    if args.command == "pack":
        pack(args.root, args.out or (args.root / "dist/native-libs"),
             allow_untracked=args.allow_untracked)
        return 0
    if args.command == "verify":
        verify(args.archive or (args.root / "dist/native-libs"))
        return 0
    extract(args.archive or (args.root / "dist/native-libs"), args.root)
    return 0


if __name__ == "__main__":
    sys.exit(main())
