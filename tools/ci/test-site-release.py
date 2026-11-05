#!/usr/bin/env python3
import importlib.util
import subprocess
import tempfile
import unittest
from pathlib import Path


spec = importlib.util.spec_from_file_location("prepare_site", Path(__file__).with_name("prepare-site.py"))
prepare_site = importlib.util.module_from_spec(spec)
spec.loader.exec_module(prepare_site)
sync_spec = importlib.util.spec_from_file_location("sync_site", Path(__file__).with_name("sync-site.py"))
sync_site = importlib.util.module_from_spec(sync_spec)
sync_spec.loader.exec_module(sync_site)


class PublicDownloadCatalogTests(unittest.TestCase):
    def test_catalog_includes_one_host_and_every_plugin_architecture(self):
        versions = {
            "hostVersion": "1.0.0",
            "plugins": {"python": {"versions": {"arm64-v8a": "1.2.0", "armeabi-v7a": "1.1.0"}}},
        }
        packages = prepare_site.required_packages(versions)
        self.assertEqual(packages, [
            ("host", "all", "1.0.0", "Koreplay-mobile-universal-v1.0.0.apk"),
            ("python", "arm64-v8a", "1.2.0", "python-arm64-v8a-v1.2.0.koreplugin"),
            ("python", "armeabi-v7a", "1.1.0", "python-armeabi-v7a-v1.1.0.koreplugin"),
        ])

    def test_asset_index_prefers_newest_release_order(self):
        releases = [
            {"tag_name": "v1.0.1", "assets": [{"name": "a.apk", "browser_download_url": "private-a"}]},
            {"tag_name": "v1.0.0", "assets": [{"name": "a.apk"}, {"name": "b.zip"}]},
        ]
        index = prepare_site.asset_index(releases)
        self.assertEqual(index["a.apk"]["tag"], "v1.0.1")
        self.assertEqual(index["a.apk"]["browser_download_url"], "private-a")
        self.assertEqual(index["b.zip"]["tag"], "v1.0.0")

    def test_sync_publishes_site_metadata_without_install_packages(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            bare = root / "site.git"
            seed = root / "seed"
            subprocess.run(["git", "init", "--bare", "--initial-branch=main", str(bare)], check=True, capture_output=True)
            subprocess.run(["git", "init", "--initial-branch=main", str(seed)], check=True, capture_output=True)
            (seed / "index.html").write_text("old", encoding="utf-8")
            subprocess.run(["git", "-C", str(seed), "add", "index.html"], check=True)
            subprocess.run(["git", "-C", str(seed), "-c", "user.name=test", "-c", "user.email=test@example.com", "commit", "-m", "seed"], check=True, capture_output=True)
            subprocess.run(["git", "-C", str(seed), "remote", "add", "origin", str(bare)], check=True)
            subprocess.run(["git", "-C", str(seed), "push", "origin", "main"], check=True, capture_output=True)

            site = root / "website"
            (site / "assets").mkdir(parents=True)
            (site / "data").mkdir()
            (site / "downloads").mkdir()
            for name in ("index.html", "styles.css", "app.js"):
                (site / name).write_text(name, encoding="utf-8")
            (site / "assets" / "icon.png").write_bytes(b"icon")
            (site / "themes" / "studio").mkdir(parents=True)
            (site / "themes" / "studio" / "index.js").write_text("export default {}", encoding="utf-8")
            (site / "data" / "latest.json").write_text("{}", encoding="utf-8")
            (site / "data" / "SHA256SUMS").write_text("hash  private.apk\n", encoding="utf-8")
            (site / "downloads" / "private.apk").write_bytes(b"must stay private")

            sync_site.sync("owner/site", site, "v1", str(bare))
            files = subprocess.check_output(["git", f"--git-dir={bare}", "ls-tree", "-r", "--name-only", "main"], text=True).splitlines()
            self.assertIn("data/latest.json", files)
            self.assertIn("assets/icon.png", files)
            self.assertIn("themes/studio/index.js", files)
            self.assertNotIn("downloads/private.apk", files)

    def test_stamp_build_versions_every_entry_asset(self):
        with tempfile.TemporaryDirectory() as temporary:
            site = Path(temporary)
            (site / "themes").mkdir()
            (site / "themes" / "kit.js").write_text("export const a = 1;", encoding="utf-8")
            (site / "index.html").write_text(
                '<link rel="modulepreload" href="./themes/kit.js">\n'
                '<link rel="stylesheet" href="./styles.css">\n'
                '<script type="module" src="./app.js"></script>\n',
                encoding="utf-8",
            )
            version = sync_site.stamp_build(site, "v1.0.0")
            html = (site / "index.html").read_text(encoding="utf-8")
            self.assertIn(f'href="./themes/kit.js?v={version}"', html)
            self.assertIn(f'href="./styles.css?v={version}"', html)
            self.assertIn(f'src="./app.js?v={version}"', html)
            self.assertLess(html.index('type="importmap"'), html.index('rel="modulepreload"'))
            self.assertTrue(version.startswith("v1.0.0-"))


if __name__ == "__main__":
    unittest.main()
