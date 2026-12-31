#!/usr/bin/env python3
"""一致性断言：那些「必须四处写法一致」的事实，交给 CI 盯。

背景：这个仓库踩过几次同一类坑——README 写着旧回调域名、版本号在四处各写一份、
市场地址指向已改名的仓库。这类问题单靠人工整改一次，下次照样复发，所以在 CI 里
把「哪几处必须相等」写成断言。

检查项：
1. 版本：app-mobile/build.gradle 的 versionName 必须与 versions.json 的 hostVersion 相同；
   ui 插件版本是插件自身语义版本，与本体各算一套号，允许高于本体也允许低于本体
   （本体升版而 ui 代码没变时不必重发；只改界面时可以只抬 ui，上游实证 APK 1.0.10 配 ui 1.0.12）。
   唯一硬约束是接口契约版本（ui.api）不得落后于 hostApi，以及版本号必须是三段式。
2. Trakt 回调：TraktConfig.REDIRECT_URI、AndroidManifest 的 autoVerify intent-filter、
   OAuthCallbackLinks.PATH，三处的 host+path 必须一致且是 https。
3. 市场地址：publish-market.py 的默认 --base-url、sync-market.py 的默认市场仓，
   必须指向「本仓库名 + -market」的仓库，owner 与 git remote 一致。
4. 包名：applicationId 必须是 com.freeplay.mobile（改名会换掉应用身份，属于不可悄悄发生的事）。
5. 市场同步前置：release.yml 必须把 versions.json 一起发上 Release，否则市场仓拿不到
   本次真正生效的版本表。
"""

from __future__ import annotations

import hashlib
import json
import re
import subprocess
import sys
from pathlib import Path
from urllib.parse import urlparse

ROOT = Path(__file__).resolve().parents[2]
EXPECTED_APP_ID = "com.freeplay.mobile"

BUILD_GRADLE = ROOT / "app-mobile" / "build.gradle"
VERSIONS_JSON = ROOT / "tools" / "plugin-api" / "versions.json"
TRAKT_CONFIG = ROOT / "app-mobile/src/main/java/com/github/tvbox/osc/mobile/ext/zhuiju/trakt/TraktConfig.kt"
OAUTH_LINKS = ROOT / "app-mobile/src/main/java/com/github/tvbox/osc/mobile/security/OAuthCallbackLinks.kt"
MANIFEST = ROOT / "app-mobile" / "src" / "main" / "AndroidManifest.xml"
PUBLISH = ROOT / "tools" / "publish-market.py"
SYNC = ROOT / "tools" / "ci" / "sync-market.py"
RELEASE_WF = ROOT / ".github" / "workflows" / "release.yml"

problems: list[str] = []


def fail(message: str) -> None:
    problems.append(message)


def read(path: Path) -> str:
    if not path.is_file():
        raise SystemExit(f"缺少文件：{path}")
    return path.read_text(encoding="utf-8")


def first(pattern: str, text: str, what: str) -> str:
    match = re.search(pattern, text, re.S)
    if not match:
        fail(f"{what}：找不到（模式 {pattern}）")
        return ""
    return match.group(1)


def check_acceptance_gate() -> None:
    """发布必须带验收单，且验收单必须随 Release 资产发出去。

    市场仓的 sync 只在 Release 里找到 acceptance.json 时才收录，缺了会 skip=true 静默跳过
    ——「market-<版本> 没出来」两边都不报错，是这条链上最容易无声失败的一环。
    以前靠人记得手动 gh release upload，所以把「硬拦 + 随资产发布」写进断言，
    免得哪天被顺手删掉又回到人工记忆。
    """
    release = read(RELEASE_WF)
    if "docs/audit/acceptance-${version}.json" not in release:
        fail("release.yml 没有按版本号检查 docs/audit/acceptance-<version>.json：缺验收单会静默跳过市场收录")
    if 'cp "docs/audit/acceptance-${RELEASE_TAG#v}.json"' not in release:
        fail("release.yml 没有把验收单拷成 acceptance.json 随 Release 发布：市场仓取不到就 skip=true")
    if "有未通过的检查项" not in release:
        fail("release.yml 没有校验验收单里的 pass 字段：带失败项的验收单会被当成通过")


def check_versions() -> None:
    gradle = read(BUILD_GRADLE)
    version_name = first(r"versionName\s+'([^']+)'", gradle, "build.gradle 的 versionName")
    app_id = first(r"applicationId\s+'([^']+)'", gradle, "build.gradle 的 applicationId")

    if app_id and app_id != EXPECTED_APP_ID:
        fail(
            f"applicationId 变成了 {app_id}，应为 {EXPECTED_APP_ID}。"
            "换包名等于换应用身份：已装用户收不到更新、签名与市场条目都要重做。"
        )

    versions = json.loads(read(VERSIONS_JSON))
    host = str(versions.get("hostVersion", ""))
    if not version_name:
        return
    if host != version_name:
        fail(
            f"版本不一致：build.gradle versionName={version_name}，versions.json hostVersion={host}。"
            "两者必须同时改，否则发布规划与市场校验会互相打架。"
        )

    # 版本号里不许出现数字 4：mobile-release.py 的 bump() 会跳过含 4 的号
    # （1.0.33 的下一号算出来是 1.0.35，不是 1.0.34）。手写一个含 4 的号，
    # CI 的「Host version must remain X, but the release plan produced Y」就会拦发布。
    for label, value in [("hostVersion", host)] + [
        (f"ui/{abi}", v) for abi, v in sorted((versions.get("plugins", {}).get("ui", {}).get("versions") or {}).items())
    ] + [
        (f"{ident}/{abi}", v)
        for ident, spec in sorted((versions.get("extensions") or {}).items())
        for abi, v in sorted((spec.get("versions") or {}).items())
    ]:
        if "4" in str(value):
            fail(
                f"{label} 的版本号是 {value}，含数字 4。"
                "发布规划会自动跳过含 4 的号，手写的含 4 版本会让 CI 在版本校验处直接失败。"
                "改成 bump() 会算出的号（例如 1.0.33 之后是 1.0.35）。"
            )

    ui = (versions.get("plugins") or {}).get("ui") or {}
    host_api = int(versions.get("hostApi") or 1)
    for abi, value in sorted((ui.get("versions") or {}).items()):
        # ui 版本是插件自己的语义版本，与本体各算一套号：上游实证 APK 1.0.22 配 ui 1.0.25，
        # ui 高于本体是常态（只改界面时就该只抬 ui）。本体升版而 ui 代码没变时也允许不抬，
        # 「旧 ui 能否装进新本体」由 mobile-release.py 的 check_installed_ui 在出包前实测把关
        # （hostApi 范围 + 符号面 + guard 摘要），不靠版本号硬对齐。
        if not str(value).strip():
            fail(f"ui 插件 {abi} 没有版本号，市场与复用判定都无法工作。")
        elif not re.fullmatch(r"\d+\.\d+\.\d+", str(value)):
            fail(
                f"ui 插件 {abi} 的版本号 {value!r} 不是 major.minor.patch 三段式。"
                "市场收录、复用判定、bump() 都按三段式版本比较，格式不对会在下游炸开。"
            )
        if int(ui.get("api") or host_api) < host_api:
            fail(
                f"ui 插件的接口版本是 {ui.get('api')}，本体接口是 {host_api}。"
                "接口契约升版必须同时迁移 ui 并抬其版本，否则旧界面装不进新本体。"
            )


def check_trakt() -> None:
    config = read(TRAKT_CONFIG)
    redirect = first(r'REDIRECT_URI\s*=\s*"([^"]+)"', config, "TraktConfig.REDIRECT_URI")
    client_id = first(r'CLIENT_ID\s*=\s*"([^"]*)"', config, "TraktConfig.CLIENT_ID")
    if client_id and (len(client_id) < 32 or "TODO" in client_id.upper() or "待" in client_id):
        fail(f"TraktConfig.CLIENT_ID 看起来还是占位值：{client_id!r}")

    if not redirect:
        return
    parsed = urlparse(redirect)
    if parsed.scheme != "https":
        fail(f"Trakt 回调必须是 https，实际 {redirect}")
    if "ingriddaleusag" in redirect:
        fail("Trakt 回调仍指向上游账号的站点 ingriddaleusag-dotcom.github.io，应改成自有站点")

    manifest = read(MANIFEST)
    verifier = re.search(r'<intent-filter[^>]*android:autoVerify="true".*?</intent-filter>', manifest, re.S)
    if not verifier:
        fail("AndroidManifest.xml 里找不到 android:autoVerify=\"true\" 的 intent-filter（App Links 靠它）")
        host = path = ""
    else:
        block = verifier.group(0)
        host = first(r'android:host="([^"]+)"', block, "manifest 的 android:host")
        path = first(r'android:path="([^"]+)"', block, "manifest 的 android:path")
        scheme = first(r'android:scheme="([^"]+)"', block, "manifest 的 android:scheme")
        scheme = scheme or ""
        if scheme != "https":
            fail(f"manifest 里 Trakt 深链的 scheme 应为 https，实际 {scheme!r}")

    links = read(OAUTH_LINKS)
    links_path = first(r'PATH\s*=\s*"([^"]+)"', links, "OAuthCallbackLinks.PATH")

    pairs = {
        "TraktConfig.REDIRECT_URI": (parsed.hostname or "", parsed.path),
        "AndroidManifest": (host, path),
        "OAuthCallbackLinks.PATH": ("(无 host)", links_path),
    }
    expected_path = parsed.path
    for name, (item_host, item_path) in pairs.items():
        if item_path != expected_path:
            fail(
                f"Trakt 回调路径不一致：TraktConfig 是 {expected_path}，{name} 是 {item_path}。"
                "App Links 校验与浏览器回跳都按字面匹配，差一个字符就跳不回 App。"
            )
    if host and host != (parsed.hostname or ""):
        fail(f"Trakt 回调域名不一致：TraktConfig 是 {parsed.hostname}，manifest 是 {host}")


def git_remote() -> tuple[str, str]:
    for remote in ("mine", "origin"):
        try:
            url = subprocess.run(
                ["git", "-C", str(ROOT), "config", "--get", f"remote.{remote}.url"],
                capture_output=True, text=True, timeout=30,
            ).stdout.strip()
        except (OSError, subprocess.SubprocessError):
            url = ""
        if not url:
            continue
        match = re.search(r"[:/]([^/:]+)/([^/]+?)(?:\.git)?$", url)
        if match:
            return match.group(1), match.group(2)
    return "", ""


def check_market() -> None:
    owner, repo = git_remote()
    publish = read(PUBLISH)
    sync = read(SYNC)

    base = first(r'"--base-url",\s*\n?\s*default="([^"]+)"', publish, "publish-market.py 的 --base-url 默认值")
    market_repo = first(r'DEFAULT_MARKET_REPO\s*=\s*"([^"]+)"', sync, "sync-market.py 的 DEFAULT_MARKET_REPO")
    sync_base = first(r'DEFAULT_BASE_URL\s*=\s*f?"([^"]+)"', sync, "sync-market.py 的 DEFAULT_BASE_URL")

    if market_repo and repo and market_repo != f"{owner}/{repo}-market":
        fail(
            f"市场仓写成 {market_repo}，但本仓库是 {owner}/{repo}，约定市场仓为 {owner}/{repo}-market"
        )
    if base and repo and f"/{repo}-market" not in base:
        fail(f"publish-market.py 的默认 base url 没指向 {repo}-market：{base}")
    if sync_base and repo and f"/{repo}-market" not in sync_base:
        # sync-market.py 用的是 f-string，把占位符先展开再判断
        expanded = sync_base.replace("{DEFAULT_MARKET_REPO}", market_repo or "")
        if f"/{repo}-market" not in expanded:
            fail(f"sync-market.py 的默认 base url 没指向 {repo}-market：{expanded}")

    manifest_host = urlparse(base).hostname or ""
    if manifest_host and manifest_host not in {"raw.githubusercontent.com", "github.com"}:
        fail(f"市场 base url 的域名不认识：{manifest_host}")

    release = read(RELEASE_WF)
    if "dist/versions.json" not in release or "versions.json" not in release:
        fail(
            "release.yml 没有把 dist/versions.json 发上 Release。"
            "市场同步靠它拿「本次真正生效的版本表」（内容指纹变化时版本是构建期定的）。"
        )


def check_guard() -> None:
    """固定 guard 必须存在、摘要与登记一致，且发布工作流真的用了它。

    guard 的 sha256 进插件 AAD，换一份已发布插件就解不开（装过旧 ui 的用户升级即崩）。
    它不能靠「重新编译能不能复现」来保证，只能当成仓库里的固定输入。
    """
    pins_path = ROOT / "tools" / "ci" / "guard" / "pins.json"
    if not pins_path.is_file():
        fail("缺少 tools/ci/guard/pins.json：guard 是插件 AAD 的固定输入，不能没有登记")
        return
    pins = json.loads(pins_path.read_text(encoding="utf-8"))
    abis = pins.get("abis") or {}
    if not abis:
        fail("tools/ci/guard/pins.json 没有登记任何 ABI")
    for abi, expect in abis.items():
        path = ROOT / "tools" / "ci" / "guard" / abi / "libmobile_guard.so"
        if not path.is_file():
            fail(f"缺少固定 guard：tools/ci/guard/{abi}/libmobile_guard.so")
            continue
        actual = hashlib.sha256(path.read_bytes()).hexdigest()
        if actual != expect.get("sha256"):
            fail(f"固定 guard 与 pins.json 不一致（{abi}）：文件 {actual}，登记 {expect.get('sha256')}")
        if path.stat().st_size != expect.get("size"):
            fail(f"固定 guard 大小与 pins.json 不一致（{abi}）：{path.stat().st_size} != {expect.get('size')}")
    release = read(RELEASE_WF)
    if "restore-guard.py" not in release:
        fail("release.yml 没有调用 tools/ci/restore-guard.py，构建会用重新编译的 guard，已发布插件会解不开")
    if 'if: inputs.guard_mode == \'portable\'' not in release:
        fail("release.yml 里固定 guard 那一步没有被 guard_mode=portable 约束")


def check_native_libs() -> None:
    """原生库既不在 git 索引里，又要保证发布构建一定拿得到。

    publish-native-libs.yml 决定归档挂到哪个 Release，release.yml 决定构建时去哪儿取；
    两边写死同一个字符串，改一边忘另一边就会在构建中途才发现「下载不到」，所以进 CI 断言。
    另外：.so 已经退出索引，一旦有人在 release.yml 里加回 git lfs pull，那条路只会拿到
    零个原生库；打包工作流也必须从「仍含 .so 的历史提交」取源码，否则打出来是空包。
    """
    publish_wf = ROOT / ".github" / "workflows" / "publish-native-libs.yml"
    if not publish_wf.is_file():
        fail("缺少 .github/workflows/publish-native-libs.yml：原生库归档没有发布入口")
        return
    publish = read(publish_wf)
    release = read(RELEASE_WF)
    published = re.search(r"default:\s*'([^']*native-libs[^']*)'", publish)
    consumed = re.search(r"NATIVE_LIBS_TAG:\s*(\S+)", release)
    if not published or not consumed:
        fail("原生库归档标签没写全：需要 publish-native-libs.yml 的 default 与 release.yml 的 NATIVE_LIBS_TAG")
        return
    if published.group(1) != consumed.group(1):
        fail(f"原生库归档标签不一致：发布端 {published.group(1)}，构建端 {consumed.group(1)}")
    if "native-libs.py extract" not in release:
        fail("release.yml 没有用 tools/ci/native-libs.py extract 落地归档（会拿到半套 .so）")
    if "git lfs pull" in release:
        fail("release.yml 还留着 git lfs pull：.so 已退出索引，那条回退只会拿到零个原生库")
    if "source_ref" not in publish:
        fail("publish-native-libs.yml 没有 source_ref：在当前分支打包会得到空归档")
    ignore = read(ROOT / ".gitignore")
    for entry in (
        "/app-mobile/prebuilt/libnode/**/*.so",
        "/app-mobile/src/main/jniLibs/**/*.so",
        "/player/src/main/jniLibs/**/*.so",
        "/third_party/media3/libraries/decoder_ffmpeg/src/main/jniLibs/**/*.so",
        "/third_party/media3/libraries/decoder_ffmpeg/src/main/renderer-sdk/**/*.so",
    ):
        if entry not in ignore:
            fail(f".gitignore 没兜住原生库目录：{entry}")
    if (ROOT / "tools" / "fetch-native-libs.ps1").is_file() is False:
        fail("缺少 tools/fetch-native-libs.ps1：新克隆的仓库没有取原生库的入口")
    try:
        done = subprocess.run(
            ["git", "-C", str(ROOT), "ls-files", "-z", "*.so"],
            capture_output=True,
            check=True,
        )
    except Exception:
        return
    tracked = [item for item in done.stdout.decode("utf-8", "replace").split("\0") if item]
    stray = [item for item in tracked if not item.startswith("tools/ci/guard/")]
    if stray:
        fail("有原生库又回到了 git 索引（应只走 Release 归档）：" + "、".join(stray[:5]))


def check_release_inputs() -> None:
    """发布工作流的一次性开关必须是「能读出来」的手填值。

    bootstrap_baseline 曾经是 choice/勾选，界面上看不出当前是开还是关，结果白跑一次
    Run（以为勾了其实没勾）。现在固定为 string 手填，且脚本要能拒绝认不出的值——
    否则把 'yes' 写成静默当 false，又会变成一次「看起来跑了其实没生效」。
    """
    release = read(RELEASE_WF)
    match = re.search(r"\n(\s+)bootstrap_baseline:\n((?:\1\s+\S.*\n)+)", release)
    if not match:
        fail("release.yml 找不到 bootstrap_baseline 输入：基线重建开关被删掉了")
        return
    body = match.group(2)
    if "type: string" not in body:
        fail("bootstrap_baseline 不是 string 手填输入：下拉/勾选读不出当前状态，容易以为开了其实没开")
    if "default: 'false'" not in body:
        fail("bootstrap_baseline 的默认值必须是 'false'：默认重建基线会把已发布组件全部重刷版本")
    if "bootstrap_value" not in release or "bootstrap_baseline 只接受 true / false" not in release:
        fail("release.yml 没有做 bootstrap_baseline 取值归一与拒绝：认不出的值会被当成 false 静默放过")


def check_pyramid_pins() -> None:
    """pyramid/build.gradle 里写死的 pip 版本必须和锁文件一致。

    2026-12-25 的 Run 18 就是死在这上面：dependabot 把 requirements-lock.txt 的
    pyquery 升到 2.1.0，而 build.gradle 还写着 install "pyquery==2.0.2"，pip 报
    「The user requested pyquery==2.0.2 / The user requested (constraint) pyquery==2.1.0」
    直接 ResolutionImpossible。两边任意一边单独改都会被这条断言挡住。
    """
    gradle = read(ROOT / "pyramid" / "build.gradle")
    lock = read(ROOT / "pyramid" / "requirements-lock.txt")
    locked = {
        line.split("==")[0].strip().lower(): line.split("==")[1].strip()
        for line in lock.splitlines()
        if "==" in line and not line.strip().startswith("#")
    }
    for name, version in re.findall(r"install\s+['\"]([A-Za-z0-9_.\-]+)==([^'\"]+)['\"]", gradle):
        have = locked.get(name.lower())
        if have is None:
            fail(f"pyramid/build.gradle 钉了 {name}=={version}，但 requirements-lock.txt 没有这个包")
        elif have != version:
            fail(f"pyramid 版本两处不一致：build.gradle 是 {name}=={version}，锁文件是 {name}=={have}")


def main() -> int:
    check_versions()
    check_trakt()
    check_market()
    check_guard()
    check_native_libs()
    check_release_inputs()
    check_pyramid_pins()
    check_acceptance_gate()
    if problems:
        print("一致性检查未通过：", file=sys.stderr)
        for item in problems:
            print(f"  - {item}", file=sys.stderr)
        return 1
    print("一致性检查通过（版本 / Trakt 回调 / 市场地址 / 包名 / 固定 guard / 原生库归档 / 发布开关 / 发布前置 / pyramid 版本 / 验收单门禁）")
    return 0


if __name__ == "__main__":
    sys.exit(main())
