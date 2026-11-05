#!/usr/bin/env python3
import importlib.util
import unittest
from pathlib import Path


spec = importlib.util.spec_from_file_location("prepare_site", Path(__file__).with_name("prepare-site.py"))
prepare_site = importlib.util.module_from_spec(spec)
spec.loader.exec_module(prepare_site)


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
            {"tag_name": "v1.0.1", "assets": [{"name": "a.apk"}]},
            {"tag_name": "v1.0.0", "assets": [{"name": "a.apk"}, {"name": "b.zip"}]},
        ]
        self.assertEqual(prepare_site.asset_index(releases), {"a.apk": "v1.0.1", "b.zip": "v1.0.0"})


if __name__ == "__main__":
    unittest.main()
