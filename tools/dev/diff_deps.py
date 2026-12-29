"""对比本仓与上游的依赖声明行差异。"""
import re
import sys
import difflib

DEP_RE = re.compile(
    r"^(implementation|api|compileOnly|runtimeOnly|kapt|ksp|testImplementation|"
    r"androidTestImplementation|debugImplementation|releaseImplementation)\b"
)


def deps(path):
    out = []
    for line in open(path, encoding="utf-8"):
        s = line.strip()
        if DEP_RE.match(s):
            out.append(re.sub(r"\s+", " ", s))
    return out


def main(a_path, b_path):
    a, b = deps(a_path), deps(b_path)
    diff = [l for l in difflib.unified_diff(a, b, "ours", "upstream", lineterm="", n=0)]
    print(f"{len(a)} vs {len(b)} dep lines")
    for line in diff:
        print(line)


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
