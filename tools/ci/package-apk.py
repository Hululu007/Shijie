#!/usr/bin/env python3
"""Verify the actual release APK before copying it into the upload directory."""
import hashlib
import json
import os
import re
import shutil
import subprocess
import zipfile
from pathlib import Path


FLAVOR_ABIS = {
    "java32": "armeabi-v7a",
    "java64": "arm64-v8a",
    "python32": "armeabi-v7a",
    "python64": "arm64-v8a",
}


def verify_apk_contents(apk, flavor):
    expected_abi = FLAVOR_ABIS[flavor]
    with zipfile.ZipFile(apk) as archive:
        files = {entry.filename: entry for entry in archive.infolist() if not entry.is_dir()}
        native_files = {name: entry for name, entry in files.items() if name.startswith("lib/")}
        abis = {name.split("/")[1] for name in native_files}
        if abis != {expected_abi} or not any(
            re.fullmatch(r"lib/[^/]+/[^/]+\.so", name) and entry.file_size > 0
            for name, entry in native_files.items()
        ):
            raise SystemExit(f"APK native ABIs {sorted(abis)} do not match {flavor} ({expected_abi})")

        has_python = any(
            name.startswith("assets/chaquopy/")
            or re.fullmatch(r"lib/[^/]+/(?:libchaquopy_java|libpython\d+\.\d+)\.so", name)
            for name in files
        )
        if flavor.startswith("java"):
            if has_python:
                raise SystemExit("Java APK unexpectedly contains the Python runtime")
        else:
            # Chaquopy 17's Common.java and PythonTasks.kt define these runtime paths.
            build_json = "assets/chaquopy/build.json"
            if build_json not in files:
                raise SystemExit("Python APK is missing Chaquopy runtime metadata")
            try:
                python_version = json.loads(archive.read(build_json))["python_version"]
            except (ValueError, KeyError, TypeError):
                raise SystemExit("Python APK has invalid Chaquopy runtime metadata")
            if not isinstance(python_version, str) or not re.fullmatch(r"3\.\d+", python_version):
                raise SystemExit("Python APK has an invalid runtime version")
            required = {
                build_json,
                "assets/chaquopy/bootstrap.imy",
                "assets/chaquopy/stdlib-common.imy",
                f"assets/chaquopy/stdlib-{expected_abi}.imy",
                f"assets/chaquopy/bootstrap-native/{expected_abi}/java/chaquopy.so",
                f"lib/{expected_abi}/libchaquopy_java.so",
                f"lib/{expected_abi}/libpython{python_version}.so",
            }
            missing = sorted(name for name in required if name not in files or files[name].file_size == 0)
            if missing:
                raise SystemExit(f"Python APK is missing runtime files: {', '.join(missing)}")
    return sorted(abis)


def main():
    module = "app-mobile"
    flavor = os.environ["RELEASE_FLAVOR"]
    tag = os.environ["RELEASE_TAG"]
    if flavor not in FLAVOR_ABIS:
        raise SystemExit("Unsupported build flavor")
    if not re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9._-]{0,79}", tag):
        raise SystemExit("Invalid release tag")
    client = "mobile"
    expected_id = f"com.koreplay.{client}"
    apk_dir = Path(module, "build/outputs/apk", flavor, "release").resolve()
    metadata = json.loads((apk_dir / "output-metadata.json").read_text(encoding="utf-8"))
    elements = metadata["elements"]
    if metadata["applicationId"] != expected_id or len(elements) != 1:
        raise SystemExit("Unexpected APK application ID or output count")
    output_file = elements[0]["outputFile"]
    if not isinstance(output_file, str) or not re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9._-]*\.apk", output_file):
        raise SystemExit("APK output filename is not an allowed basename")
    apk = (apk_dir / output_file).resolve()
    if apk.parent != apk_dir or not apk.is_file() or not apk.stat().st_size:
        raise SystemExit("APK is missing, empty, or outside the expected output directory")
    build_tools = Path(os.environ["ANDROID_HOME"], "build-tools", os.environ["ANDROID_BUILD_TOOLS"])
    signature = subprocess.run([str(build_tools / "apksigner"), "verify", "--verbose", "--print-certs", str(apk)], check=True, capture_output=True, text=True).stdout
    print(signature)
    certificates = re.findall(r"^Signer #\d+ certificate SHA-256 digest: ([0-9a-fA-F]{64})\s*$", signature, re.MULTILINE)
    if len(certificates) != 1:
        raise SystemExit("APK must have exactly one verified signing certificate")
    signing_certificate_sha256 = certificates[0].lower()
    badging = subprocess.run([str(build_tools / "aapt"), "dump", "badging", str(apk)], check=True, capture_output=True, text=True).stdout
    package = re.search(r"^package: name='([^']+)' versionCode='([^']+)' versionName='([^']+)'", badging, re.MULTILINE)
    if not package or package.group(1) != expected_id or "application-debuggable" in badging:
        raise SystemExit("APK manifest is not the expected non-debuggable release application")
    if str(elements[0]["versionCode"]) != package.group(2) or elements[0]["versionName"] != package.group(3):
        raise SystemExit("APK version does not match Gradle output metadata")
    abis = verify_apk_contents(apk, flavor)
    dist = Path("dist")
    dist.mkdir(exist_ok=True)
    filename = f"Koreplay-{client}-{flavor}-{tag}.apk"
    destination = dist / filename
    shutil.copyfile(apk, destination)
    digest = hashlib.sha256(destination.read_bytes()).hexdigest()
    report = {"file": filename, "application_id": expected_id, "version_name": package.group(3), "version_code": int(package.group(2)), "flavor": flavor, "commit": os.environ["GITHUB_SHA"], "sha256": digest, "abis": abis, "signing_certificate_sha256": signing_certificate_sha256}
    (dist / f"{filename}.json").write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
    with open(os.environ["GITHUB_STEP_SUMMARY"], "a", encoding="utf-8") as summary:
        summary.write(f"### {client} · {flavor}\n\nSigned APK: `{filename}`\n\nPackage: `{expected_id}` · version {package.group(3)} ({package.group(2)})\n\nABI: `{', '.join(abis)}`\n\nSigning certificate SHA-256: `{signing_certificate_sha256}`\n\nSHA-256: `{digest}`\n\n")
    print(f"Verified {filename} ({destination.stat().st_size:,} bytes)")


if __name__ == "__main__":
    main()
