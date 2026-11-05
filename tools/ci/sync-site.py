#!/usr/bin/env python3
"""Copy generated public site files to the dedicated public website repository."""
import argparse
import os
import shutil
import subprocess
import tempfile
from pathlib import Path


def run(command, cwd=None, check=True):
    return subprocess.run(command, cwd=cwd, check=check)


def sync(public_repo, site_root, tag, remote_url=None):
    if "/" not in public_repo or public_repo.startswith("/") or public_repo.endswith("/"):
        raise ValueError("Public site repository must be in owner/name form")
    site_root = site_root.resolve()
    files = ("index.html", "styles.css", "app.js", "data/latest.json", "data/SHA256SUMS")
    directories = ("assets", "themes")
    missing = [name for name in files + directories if not (site_root / name).exists()]
    if missing:
        raise ValueError(f"Generated website files are missing: {', '.join(missing)}")
    with tempfile.TemporaryDirectory(prefix="koreplay-public-site-") as temporary:
        checkout = Path(temporary) / "site"
        remote = remote_url or f"git@github.com:{public_repo}.git"
        run(["git", "clone", "--depth", "1", "--branch", "main", remote, str(checkout)])

        for name in files:
            source, target = site_root / name, checkout / name
            target.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(source, target)
        for name in directories:
            source, target = site_root / name, checkout / name
            if target.exists():
                shutil.rmtree(target)
            shutil.copytree(source, target)

        # The public mirror contains only site code and metadata, never install packages.
        downloads = checkout / "downloads"
        if downloads.exists():
            shutil.rmtree(downloads)
        (checkout / ".nojekyll").write_text("", encoding="utf-8")

        run(["git", "add", "--", ".nojekyll", "index.html", "styles.css", "app.js", "assets", "themes", "data"], cwd=checkout)
        changed = run(["git", "diff", "--cached", "--quiet"], cwd=checkout, check=False).returncode != 0
        if not changed:
            print("Public website is already current")
            return

        run(["git", "config", "user.name", "github-actions[bot]"], cwd=checkout)
        run(["git", "config", "user.email", "41898282+github-actions[bot]@users.noreply.github.com"], cwd=checkout)
        run(["git", "commit", "-m", f"Update Koreplay site for {tag}"], cwd=checkout)
        run(["git", "push", "origin", "HEAD:main"], cwd=checkout)
        print(f"Published public website metadata for {tag}")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--public-repo", default=os.environ.get("PUBLIC_SITE_REPOSITORY"), required=not os.environ.get("PUBLIC_SITE_REPOSITORY"))
    parser.add_argument("--site-root", type=Path, default=Path("website"))
    parser.add_argument("--tag", default=os.environ.get("RELEASE_TAG", "unknown"))
    parser.add_argument("--remote-url", help=argparse.SUPPRESS)
    args = parser.parse_args()
    sync(args.public_repo, args.site_root, args.tag, args.remote_url)


if __name__ == "__main__":
    main()
