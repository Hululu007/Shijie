#!/usr/bin/env python3
"""Validate a manual release request before starting expensive builds."""
import os
import re
import urllib.error
import urllib.request
from pathlib import Path


def main():
    version = re.search(r"versionName\s+['\"]([^'\"]+)['\"]", Path("app-mobile/build.gradle").read_text(encoding="utf-8")).group(1)
    tag = os.environ.get("RELEASE_TAG", "").strip() or f"v{version}-build.{os.environ['GITHUB_RUN_NUMBER']}"
    if not re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9._-]{0,79}", tag) or ".." in tag or tag.endswith((".", ".lock")):
        raise SystemExit("Tag must be 1-80 letters, digits, dots, underscores or hyphens, without '..' or a trailing dot/.lock")
    endpoint = f"{os.environ['GITHUB_API_URL']}/repos/{os.environ['GITHUB_REPOSITORY']}/git/ref/tags/{tag}"
    request = urllib.request.Request(endpoint, headers={
        "Authorization": "Bearer " + os.environ["GH_TOKEN"],
        "Accept": "application/vnd.github+json",
        "X-GitHub-Api-Version": "2022-11-28",
    })
    try:
        with urllib.request.urlopen(request, timeout=30):
            raise SystemExit(f"Tag {tag} already exists. Choose a new tag; published versions are never overwritten.")
    except urllib.error.HTTPError as error:
        if error.code != 404:
            raise SystemExit(f"Unable to check existing tags: GitHub HTTP {error.code}") from None
    with open(os.environ["GITHUB_OUTPUT"], "a", encoding="utf-8") as output:
        output.write(f"tag={tag}\n")
    print(f"Building one universal mobile host APK with separately installable runtime plugins for {tag}")


if __name__ == "__main__":
    main()
