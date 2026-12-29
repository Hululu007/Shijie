"""查询 Maven Central 上各依赖的最新正式版，与本仓声明版本对比。"""
import json
import os
import re
import subprocess
import sys
import urllib.parse
import urllib.request

PROXY = "http://127.0.0.1:7890"
REPO = r"H:\Koreplay"

# 本仓声明的 (group, artifact) 清单，从 build.gradle 抓
SCRIPT_FILES = [
    r"app-mobile\build.gradle",
    r"core\build.gradle",
    r"player\build.gradle",
    r"quickjs\build.gradle",
]

DECL = re.compile(
    r"(implementation|api|compileOnly|runtimeOnly|testImplementation|androidTestImplementation)"
    r"\s+'([^:']+):([^:']+):([^']+)'"
)

# androidx / compose 等走 google() 的仓库，search.maven.org 上也有镜像；标注出来即可
GOOGLE_HINT = ("androidx.", "com.google.android.material")


def declared():
    out = []
    for rel in SCRIPT_FILES:
        path = os.path.join(REPO, rel)
        for line in open(path, encoding="utf-8"):
            m = DECL.search(line)
            if m:
                out.append((rel, m.group(2), m.group(3), m.group(4)))
    return out


def latest(group, artifact):
    q = f'g:"{group}" AND a:"{artifact}"'
    url = ("https://search.maven.org/solrsearch/select?q="
           + urllib.parse.quote(q) + "&rows=1&wt=json")
    opener = urllib.request.build_opener(
        urllib.request.ProxyHandler({"http": PROXY, "https": PROXY}))
    req = urllib.request.Request(url, headers={"User-Agent": "koreplay-dep-audit"})
    with opener.open(req, timeout=25) as r:
        data = json.load(r)
    docs = data.get("response", {}).get("docs", [])
    if not docs:
        return None
    return docs[0].get("latestVersion")


def main():
    rows = []
    for rel, g, a, cur in declared():
        try:
            lv = latest(g, a)
        except Exception as e:  # noqa: BLE001
            lv = f"ERR:{type(e).__name__}"
        same = (lv == cur)
        rows.append((g + ":" + a, cur, lv or "-", "SAME" if same else "OUTDATED", rel))
    outdated = [r for r in rows if r[3] == "OUTDATED"]
    print(f"声明 {len(rows)} 条，最新版不同 {len(outdated)} 条\n")
    for gav, cur, lv, st, rel in rows:
        print(f"{st:9} {gav:55} {cur:12} -> {lv}")
    print()
    for gav, cur, lv, st, rel in outdated:
        print(f"{rel}\t{gav}\t{cur}\t{lv}")


if __name__ == "__main__":
    main()
