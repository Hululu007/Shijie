"""从上游 658be0f 精确取 rfw 相关文件（走 blob，不依赖工作区）。"""
import subprocess, sys, pathlib

UP = r"h:/up-fresh"
LOC = pathlib.Path(r"H:/Koreplay")
BASE = "f39b1680f18b0fcb0f04304a6a233d61a7a5b73a"
TARGET = "658be0f"
DIRS = [
    "app-mobile/src/main/java/com/github/tvbox/osc/mobile/ui/home/rfw",
]
EXTRA = [
    "app-mobile/src/main/assets/home_themes/\u767e\u53d8Emby-\u591a\u98ce\u683c\u5206\u533a.rfwtxt",
    "app-mobile/src/test/java/com/github/tvbox/osc/mobile/ui/home/rfw/RfwThemeKitTest.kt",
]


def git(*args, binary=False):
    r = subprocess.run(["git", "-C", UP, *args], capture_output=True)
    if r.returncode != 0:
        raise RuntimeError(f"git {' '.join(args)}: {r.stderr.decode('utf-8', 'replace')}")
    return r.stdout if binary else r.stdout.decode("utf-8", "replace")


def blob(rev, path):
    return git("cat-file", "blob", f"{rev}:{path}", binary=True)


def tree(rev, path):
    out = git("ls-tree", "-r", "--name-only", rev, "--", path)
    return [l for l in out.splitlines() if l.strip()]


def main():
    h_before = set(tree(BASE, DIRS[0]))
    h_after = set(tree(TARGET, DIRS[0]))
    changed = sorted(h_after - h_before)
    for p in tree(TARGET, DIRS[0]):
        if p in h_before and git("rev-parse", f"{BASE}:{p}") != git("rev-parse", f"{TARGET}:{p}"):
            changed.append(p)
    changed = sorted(set(changed))
    print("changed/new files:", len(changed))
    for p in changed + EXTRA:
        data = blob(TARGET, p)
        dst = LOC / p
        dst.parent.mkdir(parents=True, exist_ok=True)
        dst.write_bytes(data)
        print(f"wrote {p} ({len(data)} bytes)")
    # 校验写后的本地文件 blob 是否等于目标
    bad = []
    for p in changed + EXTRA:
        local = subprocess.run(["git", "-C", str(LOC), "hash-object", "--", str(LOC / p)],
                               capture_output=True).stdout.decode().strip()
        want = git("rev-parse", f"{TARGET}:{p}").strip()
        if local != want:
            bad.append((p, local, want))
    print("mismatch:", bad if bad else "none")


main()
