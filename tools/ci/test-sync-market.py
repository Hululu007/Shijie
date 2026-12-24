#!/usr/bin/env python3
"""sync-market.py 的单元测试：标签选择、版本来源、目录校验的通过与拦截。

不联网、不推仓库：全部在临时目录里造一个最小市场仓 + 假 APK。
"""

from __future__ import annotations

import json
import shutil
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))

import sync_market_helpers as helpers  # noqa: E402


def write_catalog(root: Path, host_version: str, sha: str) -> None:
    catalog = {
        "schemaVersion": 1,
        "name": "测试市场",
        "entries": [
            {
                "id": "host",
                "kind": "host",
                "name": "本体",
                "versions": [
                    {
                        "version": host_version,
                        "abi": "universal",
                        "url": f"https://raw.githubusercontent.com/x/y/market-{host_version}/a.apk",
                        "size": 4,
                        "sha256": sha,
                        "minSdk": 26,
                    }
                ],
            }
        ],
    }
    (root / "catalog.json").write_text(json.dumps(catalog, ensure_ascii=False, indent=2), encoding="utf-8")


class TagTests(unittest.TestCase):
    def test_fresh_version_uses_plain_tag(self):
        self.assertEqual(helpers.pick_tag("1.0.9", set(), "17"), ("market-1.0.9", False))

    def test_existing_tag_falls_back_to_run_suffix(self):
        tag, reused = helpers.pick_tag("1.0.9", {"market-1.0.9"}, "17")
        self.assertEqual(tag, "market-1.0.9.17")
        self.assertTrue(reused)

    def test_existing_tag_without_run_number_still_unique(self):
        tag, _ = helpers.pick_tag("1.0.9", {"market-1.0.9"}, "")
        self.assertEqual(tag, "market-1.0.9.resend")


class VersionSourceTests(unittest.TestCase):
    def setUp(self):
        self.tmp = Path(tempfile.mkdtemp())
        self.root = self.tmp / "repo"
        (self.root / "build").mkdir(parents=True)
        (self.root / "tools" / "plugin-api").mkdir(parents=True)

    def tearDown(self):
        shutil.rmtree(self.tmp, ignore_errors=True)

    def test_planned_version_wins(self):
        (self.root / "build" / "mobile-release-versions.json").write_text('{"hostVersion": "1.1.0"}', "utf-8")
        (self.root / "tools" / "plugin-api" / "versions.json").write_text('{"hostVersion": "1.0.8"}', "utf-8")
        path, version = helpers.effective_versions(self.root)
        self.assertEqual(version, "1.1.0")
        self.assertIn("mobile-release-versions", path.name)

    def test_fallback_to_repo_versions(self):
        (self.root / "tools" / "plugin-api" / "versions.json").write_text('{"hostVersion": "1.0.8"}', "utf-8")
        _, version = helpers.effective_versions(self.root)
        self.assertEqual(version, "1.0.8")


class CatalogCheckTests(unittest.TestCase):
    def setUp(self):
        self.tmp = Path(tempfile.mkdtemp())
        self.market = self.tmp / "market"
        self.market.mkdir()
        self.apk = self.tmp / "Shijie_Mobile_1.0.9-universal.apk"
        self.apk.write_bytes(b"apk!")
        self.plugins = self.tmp / "plugins"
        self.plugins.mkdir()
        self.versions = self.tmp / "versions.json"

    def tearDown(self):
        shutil.rmtree(self.tmp, ignore_errors=True)

    def run_sync(self, host_version: str, sha: str):
        write_catalog(self.market, host_version, sha)
        self.versions.write_text('{"hostVersion": "1.0.9"}', encoding="utf-8")
        return subprocess.run(
            [
                sys.executable,
                str(HERE / "sync-market.py"),
                "--market-dir", str(self.market),
                "--market-repo", "x/y",
                "--apk", str(self.apk),
                "--plugins-dir", str(self.plugins),
                "--versions-file", str(self.versions),
                "--version", "1.0.9",
                "--dry-run",
            ],
            text=True,
            capture_output=True,
        )

    def test_new_version_passes(self):
        result = self.run_sync("1.0.8", "0" * 64)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn("本体 1.0.8 -> 1.0.9", result.stdout)

    def test_same_version_different_bytes_is_rejected(self):
        # 版本没升但字节变了：先升 versionName，别把不同内容塞进同一版本号
        result = self.run_sync("1.0.9", "f" * 64)
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("字节已变", result.stderr)


if __name__ == "__main__":
    unittest.main(verbosity=2)
