"""用 maven-metadata.xml 查各依赖的可用版本（比 solr 索引可靠）。"""
import json
import re
import sys
import urllib.request
import xml.etree.ElementTree as ET

PROXY = "http://127.0.0.1:7890"
CENTRAL = "https://repo1.maven.org/maven2/{g}/{a}/maven-metadata.xml"
GOOGLE = "https://dl.google.com/dl/android/maven2/{g}/{a}/maven-metadata.xml"

TARGETS = [
    ("org.jsoup", "jsoup", False),
    ("commons-io", "commons-io", False),
    ("com.google.code.gson", "gson", False),
    ("com.google.zxing", "core", False),
    ("io.ktor", "ktor-client-android", False),
    ("com.squareup.okio", "okio", False),
    ("org.json", "json", False),
    ("androidx.appcompat", "appcompat", True),
    ("androidx.media", "media", True),
    ("androidx.room", "room-runtime", True),
    ("androidx.activity", "activity-compose", True),
    ("androidx.navigation", "navigation-compose", True),
    ("androidx.lifecycle", "lifecycle-runtime-compose", True),
    ("androidx.test", "runner", True),
    ("io.coil-kt.coil3", "coil-compose", False),
]

OPENER = urllib.request.build_opener(
    urllib.request.ProxyHandler({"http": PROXY, "https": PROXY}))


def versions(g, a, google):
    url = (GOOGLE if google else CENTRAL).format(g=g.replace(".", "/"), a=a)
    req = urllib.request.Request(url, headers={"User-Agent": "audit"})
    with OPENER.open(req, timeout=30) as r:
        xml = r.read()
    root = ET.fromstring(xml)
    vs = [v.text for v in root.iter("version")]
    rel = root.findtext("versioning/release") or root.findtext("versioning/latest")
    return vs, rel


def stable(vs):
    out = [v for v in vs if not re.search(r"(alpha|beta|rc|RC|SNAPSHOT|eap|dev|-M\d)", v)]
    return out[-5:] if out else []


def main():
    for g, a, google in TARGETS:
        try:
            vs, rel = versions(g, a, google)
            print(f"{g}:{a:26} release={rel:22} last5={stable(vs)}")
        except Exception as e:  # noqa: BLE001
            print(f"{g}:{a:26} ERR {type(e).__name__} {e}")


main()
