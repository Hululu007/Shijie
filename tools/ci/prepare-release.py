#!/usr/bin/env python3
"""Validate all four mobile builds before preparing one GitHub Release."""
import hashlib
import json
import os
import re
from pathlib import Path


FLAVORS = {
    "java32": ("Java", "ARM 32 位", "armeabi-v7a"),
    "java64": ("Java", "ARM 64 位", "arm64-v8a"),
    "python32": ("Python", "ARM 32 位", "armeabi-v7a"),
    "python64": ("Python", "ARM 64 位", "arm64-v8a"),
}


def require(condition, message):
    if not condition:
        raise ValueError(message)


def sha256(path):
    digest = hashlib.sha256()
    with path.open("rb") as source:
        for chunk in iter(lambda: source.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def main():
    tag = os.environ.get("RELEASE_TAG", "")
    commit = os.environ.get("GITHUB_SHA", "")
    require(
        re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9._-]{0,79}", tag)
        and ".." not in tag
        and not tag.endswith((".", ".lock")),
        "RELEASE_TAG must be 1-80 letters, digits, dots, underscores or hyphens, "
        "without '..' or a trailing dot/.lock",
    )
    require(re.fullmatch(r"[0-9a-f]{40}", commit), "GITHUB_SHA must be the full 40-character commit SHA")

    dist = Path("dist")
    require(dist.is_dir() and not dist.is_symlink(), "dist must be a regular directory")
    files = sorted(dist.iterdir(), key=lambda path: path.name)
    for path in files:
        require(path.is_file() and not path.is_symlink(), f"Unexpected directory or symlink in dist: {path.name}")
        require(not any(char in path.name for char in "\r\n\\"), f"Unsafe release asset filename: {path.name!r}")

    apk_files = {path.name for path in files if path.suffix.lower() == ".apk"}
    report_files = [path for path in files if path.name.lower().endswith(".apk.json")]
    expected_apks = {f"Koreplay-mobile-{flavor}-{tag}.apk" for flavor in FLAVORS}
    require(apk_files == expected_apks, "dist must contain exactly the four expected mobile APKs; "
            f"missing={sorted(expected_apks - apk_files)}, unexpected={sorted(apk_files - expected_apks)}")
    require(len(report_files) == 4, f"Expected exactly four APK validation reports, found {len(report_files)}")
    for filename in (f"Koreplay-{tag}-source.zip", "LICENSE", "NOTICE"):
        path = dist / filename
        require(path.is_file() and path.stat().st_size > 0, f"Required release asset is missing or empty: {filename}")

    reports = {}
    digests = {}
    common_version = None
    common_certificate = None
    for report_path in report_files:
        try:
            report = json.loads(report_path.read_text(encoding="utf-8"))
        except (UnicodeError, json.JSONDecodeError) as error:
            raise ValueError(f"Invalid JSON report {report_path.name}: {error}") from error
        require(isinstance(report, dict), f"{report_path.name}: report must be a JSON object")
        flavor = report.get("flavor")
        require(isinstance(flavor, str) and flavor in FLAVORS, f"{report_path.name}: unsupported flavor {flavor!r}")
        require(flavor not in reports, f"Duplicate validation report for flavor {flavor}")
        filename = f"Koreplay-mobile-{flavor}-{tag}.apk"
        require(report.get("file") == filename, f"{report_path.name}: APK file must be the basename {filename}")
        require(report_path.name == f"{filename}.json", f"{report_path.name}: report filename does not match its APK")
        require(report.get("application_id") == "com.koreplay.mobile", f"{flavor}: unexpected Android application ID")
        require(report.get("commit") == commit, f"{flavor}: report commit does not match GITHUB_SHA")
        require(report.get("abis") == [FLAVORS[flavor][2]], f"{flavor}: expected only ABI {FLAVORS[flavor][2]}")

        version_name = report.get("version_name")
        version_code = report.get("version_code")
        require(isinstance(version_name, str) and version_name.strip()
                and not any(char in version_name for char in "\r\n`"), f"{flavor}: invalid version_name")
        require(type(version_code) is int and version_code > 0, f"{flavor}: version_code must be a positive integer")
        version = (version_name, version_code)
        require(common_version is None or version == common_version, f"{flavor}: APK version differs from the other builds")
        common_version = version

        certificate = report.get("signing_certificate_sha256")
        require(isinstance(certificate, str) and re.fullmatch(r"[0-9a-f]{64}", certificate),
                f"{flavor}: missing or invalid signing_certificate_sha256")
        require(common_certificate is None or certificate == common_certificate,
                f"{flavor}: signing certificate differs from the other builds")
        common_certificate = certificate

        apk_path = dist / filename
        require(apk_path.stat().st_size > 0, f"{flavor}: APK is empty")
        digest = sha256(apk_path)
        require(report.get("sha256") == digest, f"{flavor}: APK SHA-256 does not match its validation report")
        digests[filename] = digest
        reports[flavor] = report

    require(set(reports) == set(FLAVORS), f"Missing validation reports: {sorted(set(FLAVORS) - set(reports))}")
    checksum_lines = []
    for path in files:
        if path.name != "SHA256SUMS":
            digest = digests[path.name] if path.name in digests else sha256(path)
            checksum_lines.append(f"{digest}  {path.name}\n")

    version_name, version_code = common_version
    notes = [
        f"Android 手机端版本 `{version_name}`（versionCode `{version_code}`）。\n\n",
        "一次构建包含以下四个安装包，请按所需运行环境和设备架构选择。\n\n",
        "| 运行环境 | 设备架构 | 安装包 |\n",
        "| --- | --- | --- |\n",
    ]
    for flavor, (runtime, architecture, _) in FLAVORS.items():
        notes.append(f"| {runtime} | {architecture} | `{reports[flavor]['file']}` |\n")
    notes.extend([
        "\n四个安装包均使用包名 `com.koreplay.mobile` 和同一签名，不能同时安装。\n\n",
        f"源码提交：`{commit}`\n\n",
        f"签名证书 SHA-256：`{common_certificate}`\n\n",
        "每个 APK 附带一份 JSON 校验报告，记录版本、架构、提交、文件摘要和签名证书摘要。",
        "`SHA256SUMS` 包含全部安装包、报告、对应源码归档及许可证文件的 SHA-256 校验值。\n",
    ])
    (dist / "SHA256SUMS").write_text("".join(checksum_lines), encoding="utf-8")
    Path("release-notes.md").write_text("".join(notes), encoding="utf-8")
    print(f"Verified all four mobile APKs for {tag}: version {version_name} ({version_code}), one signing certificate")


if __name__ == "__main__":
    try:
        main()
    except (OSError, ValueError) as error:
        raise SystemExit(f"Release validation failed: {error}") from None
