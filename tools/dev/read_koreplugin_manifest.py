"""读取 .koreplugin 包内 manifest 的组件名与版本。"""
import json
import sys
import zipfile
import pathlib


def read(path):
    try:
        with zipfile.ZipFile(path) as z:
            names = z.namelist()
            cand = [n for n in names if n.lower().endswith(("manifest.json", "plugin.json"))]
            if not cand:
                return {"pkg": pathlib.Path(path).name, "names": names[:6], "manifest": None}
            raw = z.read(cand[0]).decode("utf-8", "replace")
            try:
                data = json.loads(raw)
            except json.JSONDecodeError:
                return {"pkg": pathlib.Path(path).name, "manifest_text": raw[:400]}
            keep = {k: data.get(k) for k in
                    ("id", "pluginId", "version", "versionName", "pluginVersion", "api", "apiVersion",
                     "abi", "abis", "identity", "guardSha256", "type")}
            return {"pkg": pathlib.Path(path).name, "file": cand[0], "kv": keep}
    except Exception as e:  # noqa: BLE001
        return {"pkg": pathlib.Path(path).name, "error": f"{type(e).__name__}: {e}"}


for p in sys.argv[1:]:
    print(json.dumps(read(p), ensure_ascii=False))
