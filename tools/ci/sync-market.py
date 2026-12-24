#!/usr/bin/env python3
"""本地/应急把构建产物补进插件市场仓：校验 → 改 catalog → 提交 → 打标签 → 发本仓 Release。

注意：日常同步**不再走这里**。release.yml 只负责发主仓 Release，市场仓的
`.github/workflows/sync-from-main.yml` 自己每小时拉一次（用市场仓自身的 GITHUB_TOKEN）。
本脚本留给两种场景：本地离线校验（--dry-run / --market-dir），以及流水线没跑成时人工补发。

行为：
  1. 取本次生效版本：优先 build/mobile-release-versions.json 的 hostVersion（CI 里内容指纹
     变化会由 mobile-release.py 自动 bump），否则退回 tools/plugin-api/versions.json。
  2. 拿到市场仓（--market-dir 指定本地目录；否则用 --token 克隆到临时目录）。
  3. 用 publish-market.py 的 dry-run 做一次目录校验；有错直接失败，不写任何东西。
  4. 真发布：改写 catalog.json、把包放进 stage 目录并作为市场仓 Release 资产上传（仓库里
     只提交 catalog.json）、提交、打 market-<版本> 标签、推 main 与标签。
     同名标签已存在时（同版本补发）改用 market-<版本>.<run>，避免挪动已发布的标签。

没有 --token 时仍然执行第 3 步：只校验不发布。
"""

from __future__ import annotations

import argparse
import json
import os
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(Path(__file__).resolve().parent))

from sync_market_helpers import effective_versions, pick_tag  # noqa: E402

PUBLISH = ROOT / "tools" / "publish-market.py"
DEFAULT_MARKET_REPO = "fandouniuniune-prog/Shijie-market"
DEFAULT_BASE_URL = f"https://raw.githubusercontent.com/{DEFAULT_MARKET_REPO}"


def run(cmd, cwd=None, env=None, check=True, timeout=300):
    result = subprocess.run(cmd, cwd=cwd, env=env, text=True, capture_output=True, timeout=timeout)
    if check and result.returncode != 0:
        print(result.stdout, file=sys.stderr)
        print(result.stderr, file=sys.stderr)
        raise SystemExit(f"命令失败（{result.returncode}）：{' '.join(map(str, cmd))}")
    return result


def remote_tags(url: str) -> set[str]:
    result = run(["git", "ls-remote", "--tags", "--refs", url], check=False)
    if result.returncode != 0:
        print("[warn] 取远端标签失败，按「标签不存在」处理", file=sys.stderr)
        return set()
    tags = set()
    for line in result.stdout.splitlines():
        ref = line.split("\t")[-1].strip()
        if ref.startswith("refs/tags/"):
            tags.add(ref[len("refs/tags/"):])
    return tags


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--token", default=os.environ.get("MARKET_TOKEN", ""), help="能推市场仓的 PAT；为空则只校验")
    ap.add_argument("--market-repo", default=DEFAULT_MARKET_REPO, help="owner/repo")
    ap.add_argument("--market-dir", default="", help="本地市场仓目录（优先于克隆）")
    ap.add_argument("--run-number", default=os.environ.get("GITHUB_RUN_NUMBER", ""), help="同名标签重发时用作后缀")
    ap.add_argument("--version", default="", help="覆盖生效版本（默认读规划结果）")
    ap.add_argument("--apk", default=str(ROOT / "build" / "Shijie_Mobile_release-universal.apk"))
    ap.add_argument(
        "--plugins-dir",
        default=str(ROOT / "app-mobile" / "build" / "outputs" / "mobile-plugins" / "universalRelease"),
    )
    ap.add_argument("--versions-file", default="")
    ap.add_argument("--base-url", default=DEFAULT_BASE_URL)
    ap.add_argument("--dry-run", action="store_true", help="只校验，不写、不提交（--token 也照此处理）")
    args = ap.parse_args()

    versions_file, version = effective_versions(ROOT)
    if args.version:
        version = args.version.strip()
    if args.versions_file:
        versions_file = Path(args.versions_file)

    apk = Path(args.apk)
    plugins_dir = Path(args.plugins_dir)
    if not apk.exists():
        # CI 里 package-apk.py 的产物名带版本号，按生效版本挑，挑不到再取最新的一个。
        candidates = sorted((ROOT / "build").glob("Shijie_Mobile_*-universal.apk"))
        exact = [p for p in candidates if f"_{version}-" in p.name]
        if exact:
            apk = exact[-1]
        elif candidates:
            apk = candidates[-1]
    if not apk.exists():
        raise SystemExit(f"找不到本体 APK：{args.apk}（先跑 assembleUniversalRelease / package-apk.py）")
    if not plugins_dir.exists():
        raise SystemExit(f"找不到插件产物目录：{plugins_dir}")

    temp_dir = None
    if args.market_dir:
        market = Path(args.market_dir)
    else:
        temp_dir = tempfile.mkdtemp(prefix="shijie-market-")
        url = (
            f"https://x-access-token:{args.token}@github.com/{args.market_repo}.git"
            if args.token
            else f"https://github.com/{args.market_repo}.git"
        )
        print(f"克隆市场仓 {args.market_repo} …")
        run(["git", "clone", "--depth", "1", "--no-tags", url, temp_dir])
        market = Path(temp_dir)

    try:
        if not (market / "catalog.json").exists():
            raise SystemExit(f"{market} 不是市场仓（缺 catalog.json）")

        if args.market_dir:
            # 本地目录模式（含单测）不碰网络：标签以本地为准。
            existing = {
                line.strip()
                for line in run(["git", "tag", "-l"], cwd=market, check=False).stdout.splitlines()
                if line.strip()
            }
        else:
            existing = remote_tags(f"https://github.com/{args.market_repo}.git")
        tag, reused = pick_tag(version, existing, args.run_number)
        if reused:
            print(f"标签 market-{version} 已存在，本次改用 {tag}")

        stage = (market.parent / "_market-assets") if args.market_dir else Path(temp_dir) / "_market-assets"
        publish_cmd = [
            sys.executable,
            str(PUBLISH),
            "--version", version,
            "--market-repo", str(market),
            "--apk", str(apk),
            "--plugins-dir", str(plugins_dir),
            "--versions-file", str(versions_file),
            "--base-url", args.base_url,
            "--tag", tag,
            "--release-assets",
            "--stage-dir", str(stage),
            "--dry-run",
        ]
        check = run(publish_cmd, check=False)
        sys.stdout.write(check.stdout)
        sys.stderr.write(check.stderr)
        if check.returncode != 0:
            print("目录校验未通过：市场与本次构建不一致，已中止", file=sys.stderr)
            return check.returncode

        if args.dry_run or not args.token:
            reason = "--dry-run" if args.dry_run else "未提供 MARKET_TOKEN"
            print(f"[skip] {reason}：只做了目录校验，未改动市场仓")
            return 0

        publish_cmd.remove("--dry-run")
        real = run(publish_cmd, check=False)
        sys.stdout.write(real.stdout)
        sys.stderr.write(real.stderr)
        if real.returncode != 0:
            return real.returncode

        status = run(["git", "status", "--porcelain"], cwd=market).stdout.strip()
        if not status:
            print("市场仓没有变化，跳过提交")
            return 0

        run(["git", "config", "user.name", "github-actions[bot]"], cwd=market)
        run(["git", "config", "user.email", "41898282+github-actions[bot]@users.noreply.github.com"], cwd=market)
        run(["git", "add", "catalog.json"], cwd=market)
        run(["git", "commit", "-m", f"release: 视界 {version}（{tag}）"], cwd=market)
        run(["git", "tag", "-a", tag, "-m", f"视界 插件市场 {tag}（本体 {version}）"], cwd=market)
        run(["git", "push", "origin", "HEAD:main"], cwd=market)
        run(["git", "push", "origin", tag], cwd=market)
        print(f"已推送市场仓 main 与标签 {tag}")

        assets = sorted(stage.glob("*")) if stage.exists() else []
        if assets:
            # 包走本仓 Release，仓库里只留 catalog.json
            gh = shutil.which("gh")
            if not gh:
                print(
                    "注意：没找到 gh，包还没上传。发布缺资产，手工补：\n"
                    f"  gh release create {tag} {' '.join(str(a) for a in assets)} --repo {args.market_repo}",
                    file=sys.stderr,
                )
                return 4
            notes = stage.parent / "release-notes.md"
            notes.write_text(f"视界插件市场 {tag}（本体 {version}）\n", encoding="utf-8")
            run([gh, "release", "create", tag, *[str(a) for a in assets],
                 "--repo", args.market_repo, "--title", f"视界 插件市场 {tag}",
                 "--notes-file", str(notes)])
            print(f"已上传 {len(assets)} 个资产到市场仓 Release {tag}")
        print(f"钉版目录：{args.base_url}/{tag}/catalog.json")
        return 0
    finally:
        if temp_dir:
            shutil.rmtree(temp_dir, ignore_errors=True)


if __name__ == "__main__":
    sys.exit(main())
