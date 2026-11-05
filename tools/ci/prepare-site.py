#!/usr/bin/env python3
"""Assemble a public, complete download catalog from incremental GitHub releases."""
import argparse
import hashlib
import json
import os
import subprocess
import tempfile
from pathlib import Path


ABIS = ("arm64-v8a", "armeabi-v7a")
def run_gh(*args):
    return subprocess.check_output(["gh", *args], text=True, encoding="utf-8")


def list_releases(repo):
    pages = json.loads(run_gh("api", "--paginate", "--slurp", f"repos/{repo}/releases?per_page=100"))
    return [release for page in pages for release in page]


def asset_index(releases):
    index = {}
    for release in releases:
        for asset in release.get("assets", []):
            index.setdefault(asset["name"], release["tag_name"])
    return index


def host_filename(version):
    return f"Koreplay-mobile-universal-v{version}.apk"


def plugin_filename(identity, abi, version):
    return f"{identity}-{abi}-v{version}.koreplugin"


def required_packages(versions):
    packages = [("host", "all", versions["hostVersion"], host_filename(versions["hostVersion"]))]
    for identity, plugin in sorted(versions["plugins"].items()):
        for abi in ABIS:
            version = plugin["versions"][abi]
            packages.append((identity, abi, version, plugin_filename(identity, abi, version)))
    return packages


def sha256(path):
    digest = hashlib.sha256()
    with path.open("rb") as source:
        for chunk in iter(lambda: source.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def download_release_asset(repo, tag, name, directory):
    subprocess.run(
        ["gh", "release", "download", tag, "--repo", repo, "--pattern", name, "--dir", str(directory)],
        check=True,
    )
    result = directory / name
    if not result.is_file():
        raise ValueError(f"GitHub did not download expected asset: {name} from {tag}")
    return result


def assemble(repo, tag, site_root):
    releases = list_releases(repo)
    by_tag = {release["tag_name"]: release for release in releases}
    if tag not in by_tag:
        raise ValueError(f"Release not found: {tag}")
    assets = asset_index(releases)
    data_dir = site_root / "data"
    downloads_dir = site_root / "downloads"
    data_dir.mkdir(parents=True, exist_ok=True)
    downloads_dir.mkdir(parents=True, exist_ok=True)
    for old_file in downloads_dir.iterdir():
        if old_file.is_file() and (old_file.suffix in (".apk", ".koreplugin") or old_file.name == "SHA256SUMS"):
            old_file.unlink()

    with tempfile.TemporaryDirectory(prefix="koreplay-site-") as temporary:
        state_file = download_release_asset(repo, tag, "mobile-release-state.json", Path(temporary))
        state = json.loads(state_file.read_text(encoding="utf-8"))
        versions = state["versions"]
        packages = required_packages(versions)
        manifest_packages = []
        checksum_lines = []

        for identity, abi, version, name in packages:
            asset_tag = assets.get(name)
            if not asset_tag:
                raise ValueError(f"No published release contains required current package: {name}")
            downloaded = download_release_asset(repo, asset_tag, name, downloads_dir)
            digest = sha256(downloaded)
            checksum_lines.append(f"{digest}  {name}")
            manifest_packages.append({
                "id": identity,
                "abi": abi,
                "version": version,
                "file": name,
                "url": f"./downloads/{name}",
                "size": downloaded.stat().st_size,
                "sha256": digest,
            })

    release = by_tag[tag]
    manifest = {
        "releaseTag": tag,
        "releaseName": release.get("name") or tag,
        "publishedAt": release.get("published_at"),
        "hostVersion": versions["hostVersion"],
        "hostApi": versions["hostApi"],
        "packages": manifest_packages,
        "checksums": "./downloads/SHA256SUMS",
    }
    (data_dir / "latest.json").write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    (downloads_dir / "SHA256SUMS").write_text("\n".join(checksum_lines) + "\n", encoding="utf-8")
    return manifest


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--repo", default=os.environ.get("GITHUB_REPOSITORY"), required=not os.environ.get("GITHUB_REPOSITORY"))
    parser.add_argument("--tag", default=os.environ.get("RELEASE_TAG"), required=not os.environ.get("RELEASE_TAG"))
    parser.add_argument("--site-root", type=Path, default=Path("website"))
    args = parser.parse_args()
    manifest = assemble(args.repo, args.tag, args.site_root.resolve())
    print(f"Assembled {len(manifest['packages'])} current packages for {manifest['releaseTag']}")


if __name__ == "__main__":
    main()
