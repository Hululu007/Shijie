#!/usr/bin/env python3
"""Mirror the current version of every package into one public download release."""
import argparse
import hashlib
import importlib.util
import json
import subprocess
import tempfile
import time
from pathlib import Path

HERE = Path(__file__).resolve().parent


def load_prepare_site():
    spec = importlib.util.spec_from_file_location("prepare_site", HERE / "prepare-site.py")
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


prepare_site = load_prepare_site()


def run_gh(*args):
    return subprocess.check_output(["gh", *args], text=True, encoding="utf-8")


def latest_stable_tag(repo):
    releases = json.loads(run_gh(
        "release", "list", "--repo", repo, "--limit", "100",
        "--json", "tagName,isDraft,isPrerelease,publishedAt",
    ))
    stable = [item for item in releases if not item["isDraft"] and not item["isPrerelease"]]
    if not stable:
        raise ValueError(f"No stable release in {repo}")
    return sorted(stable, key=lambda item: item["publishedAt"])[-1]["tagName"]


def download(repo, tag, name, directory, attempts=4):
    for attempt in range(attempts):
        try:
            return prepare_site.download_release_asset(repo, tag, name, directory)
        except subprocess.CalledProcessError:
            (directory / name).unlink(missing_ok=True)
            if attempt == attempts - 1:
                raise
            time.sleep(3 * (attempt + 1))


def collect_packages(repo, tag, directory):
    releases = prepare_site.list_releases(repo)
    assets = prepare_site.asset_index(releases)
    state_file = download(repo, tag, "mobile-release-state.json", directory)
    state = json.loads(state_file.read_text(encoding="utf-8"))

    packages = []
    for identity, abi, version, name, kind in prepare_site.required_packages(state["versions"]):
        asset = assets.get(name)
        if not asset:
            raise ValueError(f"No published release contains current package: {name}")
        expected = (asset.get("digest") or "").removeprefix("sha256:")
        if not expected:
            raise ValueError(f"GitHub did not provide a SHA-256 digest for {name}")
        path = download(repo, asset["tag"], name, directory)
        digest = hashlib.sha256(path.read_bytes()).hexdigest()
        if digest != expected:
            raise ValueError(f"GitHub digest mismatch for {name}")
        packages.append({
            "id": identity, "abi": abi, "version": version, "kind": kind,
            "file": name, "size": path.stat().st_size, "sha256": digest, "path": path,
        })
    return state["versions"], packages


def release_body(tag, versions, packages):
    rows = "\n".join(
        f"| `{item['file']}` | {item['id']} | {item['abi']} | {item['version']} | "
        f"{item['size'] / 1048576:.1f} MB | `{item['sha256'][:16]}…` |"
        for item in packages
    )
    return (
        f"本体 v{versions['hostVersion']}，构建 `{tag}`。这里放当前版本的全部安装文件：一个通用 APK，"
        "加上按架构拆分的插件。旧版本的安装文件不在本仓库保留。\n\n"
        "| 文件 | 组件 | 架构 | 版本 | 大小 | SHA-256 |\n"
        "| --- | --- | --- | --- | --- | --- |\n"
        f"{rows}\n\n"
        "完整校验值见附件 `SHA256SUMS`。\n\n"
        "## 安装\n\n"
        "1. 安装 `Koreplay-mobile-universal-*.apk`，首次启动是文件管理界面。\n"
        "2. 长按顶部“文件管理”进入插件管理，安装 `ui-*` 后重启，进入常规界面。\n"
        "3. 按设备架构装运行时要与播放器；不确定架构时选 `arm64-v8a`。\n"
        "4. 在“设置 → 接口配置”添加自己的接口地址。\n\n"
        "使用问题请到 Issues 反馈，本发布页只提供安装文件。\n"
    )


def release_exists(repo, tag):
    return subprocess.run(
        ["gh", "release", "view", tag, "--repo", repo], capture_output=True
    ).returncode == 0


def publish_release(repo, tag, body, directory):
    notes = directory / "release-notes.md"
    notes.write_text(body, encoding="utf-8")
    if release_exists(repo, tag):
        run_gh("release", "edit", tag, "--repo", repo, "--title", f"Koreplay {tag}", "--notes-file", str(notes))
        return
    run_gh("release", "create", tag, "--repo", repo, "--title", f"Koreplay {tag}",
           "--notes-file", str(notes), "--latest")


def upload(repo, tag, files, attempts=4):
    for start in range(0, len(files), 4):
        batch = [str(path) for path in files[start:start + 4]]
        for attempt in range(attempts):
            try:
                run_gh("release", "upload", tag, *batch, "--repo", repo, "--clobber")
                break
            except subprocess.CalledProcessError:
                if attempt == attempts - 1:
                    raise
                time.sleep(3 * (attempt + 1))


def verify(repo, tag, packages, checksums):
    assets = json.loads(run_gh("release", "view", tag, "--repo", repo, "--json", "assets"))["assets"]
    sizes = {asset["name"]: asset["size"] for asset in assets}
    for item in packages:
        if sizes.get(item["file"]) != item["size"]:
            raise ValueError(f"Public release is missing {item['file']}")
    if sizes.get(checksums.name) != checksums.stat().st_size:
        raise ValueError(f"Public release is missing {checksums.name}")
    return len(packages) + 1


def sync(source_repo, source_tag, public_repo, public_tag, directory):
    versions, packages = collect_packages(source_repo, source_tag, directory)
    checksums = directory / "SHA256SUMS"
    checksums.write_text(
        "".join(f"{item['sha256']}  {item['file']}\n" for item in packages), encoding="utf-8"
    )
    publish_release(public_repo, public_tag, release_body(public_tag, versions, packages), directory)
    upload(public_repo, public_tag, [item["path"] for item in packages] + [checksums])
    print(f"Published {verify(public_repo, public_tag, packages, checksums)} files for {public_tag} to {public_repo}")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--source-repo", default="ingriddaleusag-dotcom/Koreplay")
    parser.add_argument("--source-tag", help="Defaults to the newest stable source release")
    parser.add_argument("--public-repo", default="ingriddaleusag-dotcom/Koreplay-site")
    parser.add_argument("--public-tag", help="Defaults to the source tag")
    args = parser.parse_args()
    source_tag = args.source_tag or latest_stable_tag(args.source_repo)
    with tempfile.TemporaryDirectory(prefix="koreplay-public-release-") as temporary:
        sync(args.source_repo, source_tag, args.public_repo, args.public_tag or source_tag, Path(temporary))


if __name__ == "__main__":
    main()
