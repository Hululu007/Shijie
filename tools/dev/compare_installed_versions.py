"""对比设备已装插件版本与市场 catalog 声明版本，定位「N 项有新版本」来源。"""
import json
import zipfile
import pathlib

PKG_DIR = pathlib.Path(r"H:\tmp-acc\pkg")
CATALOG = r"H:\tmp-acc\catalog-device.json"
DIST = r"H:\dl\r1035\versions.json"

catalog = json.load(open(CATALOG, encoding="utf-8"))
dist = json.load(open(DIST, encoding="utf-8"))


def installed_version(p):
    with zipfile.ZipFile(p) as z:
        data = json.loads(z.read("plugin.json").decode("utf-8"))
    return data.get("pluginId"), data.get("pluginVersion")


print("== 设备已装 ==")
dev = {}
for p in sorted(PKG_DIR.glob("*.kp")):
    name, ver = installed_version(p)
    dev[name] = ver
    print(f"  {name:12} {ver}")

print("\n== dist(1.0.35) 声明 ==")
published = {}
for ident, node in dist["plugins"].items():
    published[ident] = node["versions"].get("arm64-v8a")
for ident, node in dist.get("extensions", {}).items():
    published[ident] = node["versions"].get("arm64-v8a")
for k, v in sorted(published.items()):
    print(f"  {k:12} {v}")

print("\n== catalog 条目 ==")
entries = catalog.get("entries") or catalog.get("plugins") or catalog
if isinstance(entries, dict):
    entries = list(entries.items())
for e in entries[:25]:
    print(" ", json.dumps(e, ensure_ascii=False)[:200])
