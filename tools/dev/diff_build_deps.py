"""逐文件对比本仓与上游 9245fc1 的构建脚本，列出依赖/版本行差异。"""
import subprocess
import pathlib
import re
import difflib

LOC = r"H:\Koreplay"
UP = r"H:\up-fresh"
UPREV = "9245fc1"
PAT = re.compile(r"^\s*[\w-]+\s*[:=]?\s*['\"]?[\w.\-]+:[\w.\-]+:")


def blob(repo, rev, path):
    return subprocess.run(["git", "-C", repo, "cat-file", "blob", f"{rev}:{path}"],
                          capture_output=True).stdout


def files(repo, rev, pats):
    out = subprocess.run(["git", "-C", repo, "ls-tree", "-r", "--name-only", rev, "--"]
                         + pats, capture_output=True, text=True).stdout
    return [l for l in out.splitlines() if l.strip()]


def main():
    pats = ["build.gradle", "gradle.properties", "gradle", "app-mobile/build.gradle", "core/build.gradle"]
    up_files = files(UP, UPREV, pats)
    local_files = files(LOC, "HEAD", pats)
    allf = sorted(set(up_files) | set(local_files))
    report = []
    for f in allf:
        if f.endswith("/") or not (f.endswith(".gradle") or f.endswith(".toml") or f.endswith(".properties")):
            continue
        a = blob(LOC, "HEAD", f) if f in local_files else b""
        b = blob(UP, UPREV, f) if f in up_files else b""
        if a == b:
            continue
        at = a.decode("utf-8", "replace").splitlines()
        bt = b.decode("utf-8", "replace").splitlines()
        d = list(difflib.unified_diff(at, bt, "ours/" + f, "up/" + f, lineterm="", n=0))
        interesting = [l for l in d if l.startswith(("+", "-")) and not l.startswith(("+++", "---"))]
        report.append((f, interesting))
    for f, lines in report:
        print(f"### {f}  ({len(lines)} changed lines)")
        for l in lines[:60]:
            print("   " + l.strip())


main()
