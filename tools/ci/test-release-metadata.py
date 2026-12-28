import importlib.util
import unittest
from pathlib import Path


spec = importlib.util.spec_from_file_location("release_metadata", Path(__file__).with_name("release-metadata.py"))
release_metadata = importlib.util.module_from_spec(spec)
spec.loader.exec_module(release_metadata)


class ReleaseSerialTests(unittest.TestCase):
    def test_empty_release_history_starts_at_one(self):
        self.assertEqual(release_metadata.next_build_number("1.1.3", []), 1)

    def test_next_serial_uses_highest_matching_tag(self):
        refs = [
            "refs/tags/v1.1.3-build.4",
            "refs/tags/v1.1.3-build.18",
            "refs/tags/v1.1.3-build.9",
            "refs/tags/v1.1.4-build.50",
            "refs/tags/v1.1.3-build.preview",
        ]
        self.assertEqual(release_metadata.next_build_number("1.1.3", refs), 19)


class DefaultTagTests(unittest.TestCase):
    """市场仓只认 vX.Y.Z，留空标签必须优先取裸版本号。"""

    def test_bare_tag_when_free(self):
        self.assertEqual(release_metadata.default_tag("1.0.15", lambda tag: False, lambda: 1), "v1.0.15")

    def test_serial_suffix_only_when_bare_tag_taken(self):
        self.assertEqual(
            release_metadata.default_tag("1.0.15", lambda tag: tag == "v1.0.15", lambda: 3),
            "v1.0.15-build.3",
        )

    def test_explicit_request_keeps_serial_preference(self):
        # 已有 v1.0.15 时，下一次重复发同版本才落到 build.N
        taken = {"v1.0.15"}
        self.assertEqual(release_metadata.default_tag("1.0.15", lambda tag: tag in taken, lambda: 2), "v1.0.15-build.2")


if __name__ == "__main__":
    unittest.main()
