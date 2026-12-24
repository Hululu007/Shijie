"""sync-market.py 里需要单测的纯函数（不碰网络、不碰 git）。

单独成模块是为了让 test-sync-market.py 能直接导入：sync-market.py 的文件名带连字符，
不能当模块 import。
"""

from __future__ import annotations

import json
from pathlib import Path


def effective_versions(root: Path) -> tuple[Path, str]:
    """CI 里以 mobile-release.py 规划出的版本文件为准，本地退回仓库里的 versions.json。"""
    planned = root / "build" / "mobile-release-versions.json"
    fallback = root / "tools" / "plugin-api" / "versions.json"
    path = planned if planned.exists() else fallback
    if not path.exists():
        raise SystemExit(f"找不到版本文件：{planned} 或 {fallback}")
    version = str(json.loads(path.read_text(encoding="utf-8")).get("hostVersion", "")).strip()
    if not version:
        raise SystemExit(f"{path} 里没有 hostVersion")
    return path, version


def pick_tag(version: str, existing: set[str], run_number: str | None) -> tuple[str, bool]:
    """同名标签已存在（同版本补发）就换一个后缀，绝不挪动已发布的标签。"""
    base = f"market-{version}"
    if base not in existing:
        return base, False
    return f"{base}.{run_number or 'resend'}", True
