#!/usr/bin/env python3
"""Source/dependency identities for every independently released plugin.

These identities decide whether an already released, compatible plugin can be
reused. They are deliberately independent of whole-application R8 output,
version numbers, generated changelogs and release scripts.
They do not replace signature, runtime compatibility or native-content checks.

Own sources are included in full. Across a host/plugin boundary only constants
and inline implementations can be embedded in the consumer; ordinary calls are
checked against the actual released binary contract by plugin-reuse.py.
External dependency declarations and checked-in libraries are included. Mutable
Maven artifacts under an unchanged coordinate cannot be identified by Git; the
publisher must also compare packaged non-DEX files before reusing an old plugin.
"""
import argparse
import hashlib
import json
from pathlib import Path
import re
import subprocess


INPUT_SCHEME = "runtime-plugin-inputs-v2"
ABIS = ("arm64-v8a", "armeabi-v7a")
PLAYERS = ("media3", "ijk")
BUILTINS = ("ui", "java", "python", "node", "quickjs", *PLAYERS)
SOURCE = re.compile(r"(?:^|/)src/(?:main|media3|universal|release|python)/(?:java|kotlin)/.*\.(?:java|kt)$")
PACKAGE = re.compile(r"\bpackage\s+([\w.]+)")
IMPORT = re.compile(r"\bimport\s+(?:static\s+)?([\w$]+(?:\.[\w$]+)*(?:\.\*)?)")
QUALIFIED = re.compile(r"\b(?:[a-z_$][\w$]*\.)+[A-Z_$][\w$]*(?:\.[\w$]+)*")
COMMENTS = re.compile(r'//[^\n]*|/\*.*?\*/|""".*?"""|"(?:\\.|[^"\\])*"|\'(?:\\.|[^\'\\])*\'', re.S)
ARCHITECTURE = re.compile(r"(?:^|[/.-])(arm64-v8a|armeabi-v7a)(?=[/.-]|$)")
TEXT_SUFFIXES = {".java", ".kt", ".gradle", ".kts", ".properties", ".xml", ".pro", ".txt", ".h", ".hpp", ".c", ".cc", ".cpp", ".mk", ".cmake", ".sha256", ".py", ".js", ".cjs", ".mjs", ".json", ".css", ".html", ".svg", ".sh", ".toml", ".yaml", ".yml", ".lock", ".lockfile"}
GENERATED_SOURCES = {"app-mobile/src/main/java/com/github/tvbox/osc/mobile/ui/settings/ChangelogData.kt"}


def git(root, *arguments, input=None):
    result = subprocess.run(["git", "-C", str(root), *arguments], input=input,
                            stdout=subprocess.PIPE, stderr=subprocess.PIPE, check=False)
    if result.returncode:
        raise ValueError(f"git {arguments[0]} failed: {result.stderr.decode('utf-8', 'replace').strip()}")
    return result.stdout


class Snapshot:
    """Read a Git tree or the working tree without changing the index/checkout."""
    def __init__(self, root, ref=None):
        self.root = Path(root).resolve()
        self.ref = ref
        self.blobs = {}
        self.cache = {}
        if ref is not None:
            tree = git(self.root, "rev-parse", "--verify", "--end-of-options", f"{ref}^{{tree}}").decode().strip()
            for entry in git(self.root, "ls-tree", "-r", "-z", tree).split(b"\0"):
                if not entry:
                    continue
                header, path = entry.split(b"\t", 1)
                mode, kind, oid = header.split()
                if kind == b"blob":
                    self.blobs[path.decode("utf-8")] = oid.decode()
            self.paths = set(self.blobs)
        else:
            self.paths = {path.decode("utf-8") for path in git(self.root, "ls-files", "-z", "--cached", "--others", "--exclude-standard").split(b"\0") if path}
            self.paths = {path for path in self.paths if (self.root / path).is_file()}

    def preload(self, paths):
        paths = sorted(set(paths) - self.cache.keys())
        if not paths:
            return
        if self.ref is None:
            self.cache.update((path, (self.root / path).read_bytes()) for path in paths)
            return
        output = git(self.root, "cat-file", "--batch", input="".join(self.blobs[path] + "\n" for path in paths).encode())
        offset = 0
        for path in paths:
            end = output.index(b"\n", offset)
            header = output[offset:end].split()
            if len(header) != 3 or header[1] != b"blob":
                raise ValueError(f"Cannot read Git blob for {path}")
            size = int(header[2])
            self.cache[path] = output[end + 1:end + 1 + size]
            offset = end + size + 2

    def text(self, path):
        self.preload([path])
        return self.cache[path].decode("utf-8-sig").replace("\r\n", "\n")

    def digest(self, path, abi):
        if Path(path).suffix.lower() in TEXT_SUFFIXES or Path(path).name == "CMakeLists.txt":
            content = self.text(path)
            # One ABI's native provenance must not invalidate the other ABI.
            if path.endswith("native-dependencies.properties"):
                content = "\n".join(line for line in content.splitlines()
                                    if not (set(ARCHITECTURE.findall(line)) - {abi}))
            return "sha256:" + hashlib.sha256(content.encode()).hexdigest()
        # Git's object ID permits historical binary comparison without fetching
        # every large FFmpeg archive in a partial clone.
        if self.ref is not None:
            return "git-blob:" + self.blobs[path]
        file = self.root / path
        digest = hashlib.sha1(f"blob {file.stat().st_size}\0".encode())
        with file.open("rb") as stream:
            for chunk in iter(lambda: stream.read(1024 * 1024), b""):
                digest.update(chunk)
        return "git-blob:" + digest.hexdigest()


def source_owner(package, name):
    """Mirror SealMobileApk.classCapability; None denotes shared host code."""
    qualified = package + "." + name
    mobile = "com.github.tvbox.osc.mobile."
    if qualified.startswith(mobile + "plugins.BuiltinMobileUiPlugin"):
        return "ui"
    if qualified.startswith(tuple(mobile + suffix for suffix in (
            "plugins.", "ui.theme.", "extension.", "node.projects.api.",
            "security.", "bootstrap.", "MainActivity", "MobileApp", "BuildConfig",
            "node.NodeJsSpiderService", "node.NodePlugin", "node.NodeServiceState", "node.NodePhase"))):
        return None
    if qualified.startswith(tuple(mobile + "node." + suffix for suffix in
                                 ("NodeJsApi", "NodeUiEvents", "NodeSpiderRegistry", "NodeConfigNavigation"))):
        return "ui"
    if qualified.startswith(mobile + "node."):
        return "node"
    extension = re.match(r"com\.github\.tvbox\.osc\.mobile\.ext\.([a-z][a-z0-9]{0,39})\.", qualified)
    if extension:
        return extension[1]
    if qualified.startswith(mobile):
        return "ui"
    if qualified.startswith(("com.chaquo.", "com.undcover.freedom.pyramid.", "com.github.catvod.crawler.pyLoader")):
        return "python"
    if qualified.startswith(("com.whl.quickjs.", "com.github.catvod.crawler.js.", "com.github.catvod.crawler.JsLoader")):
        return "quickjs"
    if qualified.startswith(("com.github.catvod.crawler.JarLoader", "com.github.catvod.crawler.ProtectedInitJar")):
        return "java"
    if qualified.startswith("androidx.media3.ui."):
        return "ui"
    if ((qualified.startswith("androidx.media3.") and not qualified.startswith(("androidx.media3.common.", "androidx.media3.ui.")))
            or qualified.startswith(("xyz.doikki.videoplayer.exo.", "com.github.tvbox.osc.player.Exo"))):
        return "media3"
    if qualified.startswith(("tv.danmaku.ijk.", "xyz.doikki.videoplayer.ijk.", "com.github.tvbox.osc.player.Ijk")):
        return "ijk"
    return None


def inline_source(text):
    """Only implementation copied across compilation boundaries is an input.

    ABI changes are checked on signed packages, so changing a host method body
    must not rebuild every caller. Keep Java/Kotlin constants and Kotlin inline
    function bodies, including their literal values and transitive references.
    """
    masked = mask_code(text)
    spans = []

    def expression_end(start, java=False):
        depth = 0
        for index in range(start, len(masked)):
            char = masked[index]
            if depth == 0:
                if char in ";}":
                    return index + (char == ";")
                if char == "\n" and not java:
                    previous = masked[start:index].rstrip()
                    following = masked[index + 1:].lstrip()
                    if previous and previous[-1] not in "=+-*/%&|?:,.\\" and not following.startswith((".", "?:", "+", "-")):
                        return index
            depth += (char in "([{") - (char in ")]}")
        return len(masked)

    # Java only embeds primitive/String constants. Kotlin requires `const`.
    primitive = r"(?:java\.lang\.)?(?:String|boolean|byte|short|int|long|char|float|double)"
    patterns = [(r"\bconst\s+val\b[^=;{}]*=", False),
                (rf"\b(?:static\s+final|final\s+static)\s+{primitive}\s+\w+\s*=", True)]
    if re.search(r"\binterface\b", masked):
        patterns.append((rf"\b{primitive}\s+\w+\s*=", True))
    for pattern, java in patterns:
        for match in re.finditer(pattern, masked):
            spans.append((match.start(), expression_end(match.end(), java)))
    for match in re.finditer(r"\binline\s+(?:(?:suspend|operator|infix|tailrec|public|internal|private)\s+)*fun\b", masked):
        # Skip the parameter list first: default argument '=' is not the body.
        opening = masked.find("(", match.end())
        if opening < 0:
            continue
        depth, end = 1, opening + 1
        while end < len(masked) and depth:
            depth += (masked[end] == "(") - (masked[end] == ")")
            end += 1
        body = re.search(r"[={]", masked[end:])
        if not body:
            continue
        opening = end + body.start()
        if masked[opening] == "=":
            end = expression_end(opening + 1)
        else:
            depth, end = 1, opening + 1
            while end < len(masked) and depth:
                depth += (masked[end] == "{") - (masked[end] == "}")
                end += 1
        spans.append((match.start(), end))
    return "\n".join(text[start:end].strip() for start, end in sorted(set(spans)))


def mask_code(text):
    # Preserve offsets AND newlines for declaration/expression boundaries.
    return COMMENTS.sub(lambda match: re.sub(r"[^\n]", " ", match[0]), text)


def declarations(code):
    types, names, depth = set(), set(), 0
    pattern = (r"[{}]|\b(?:class|interface|object|typealias)\s+(\w+)"
               r"|\bfun\s+(?:<[^>\n]+>\s*)?(?:[\w?.<>]+\.)?(\w+)\s*\("
               r"|\b(?:val|var)\s+(?:[\w?.<>]+\.)?(\w+)")
    for match in re.finditer(pattern, code):
        if match[0] == "{":
            depth += 1
        elif match[0] == "}":
            depth -= 1
        elif depth == 0:
            if match[1]:
                types.add(match[1])
            names.add(match[1] or match[2] or match[3])
    return types, names


def source_closures(snapshot):
    paths = sorted(path for path in snapshot.paths if SOURCE.search(path) and path not in GENERATED_SOURCES)
    snapshot.preload(paths)
    sources, type_paths, packages, owners = {}, {}, {}, {}
    for path in paths:
        code = mask_code(snapshot.text(path))
        match = PACKAGE.search(code)
        if not match:
            continue
        package = match[1]
        name = Path(path).stem
        types, names = declarations(code)
        owner_names = types | ({name} if names - types or not types else set())
        names.add(name)
        sources[path] = (package, names, code)
        # Nested functions/types follow their enclosing file. Using method names
        # here would incorrectly move host MainActivity/Node service code to UI/Node.
        owners[path] = {source_owner(package, declared) for declared in owner_names}
        for declared in names:
            type_paths.setdefault(package + "." + declared, set()).add(path)
        packages.setdefault(package, set()).add(path)

    def resolve(name):
        while "." in name:
            if name in type_paths:
                return type_paths[name]
            name = name.rsplit(".", 1)[0]
        return set()

    def dependencies(path, code):
        package = sources[path][0]
        dependencies = set()
        for imported in IMPORT.findall(code):
            dependencies.update(packages.get(imported[:-2], ()) if imported.endswith(".*") else resolve(imported))
        for qualified in QUALIFIED.findall(code):
            dependencies.update(resolve(qualified))
        for token in set(re.findall(r"\b[A-Za-z_$][\w$]*\b", code)):
            dependencies.update(type_paths.get(package + "." + token, ()))
        return dependencies

    graph = {path: dependencies(path, code) for path, (_, _, code) in sources.items()}
    inline = {path: inline_source(snapshot.text(path)) for path in sources}
    inline_graph = {}
    for path, material in inline.items():
        # Imports resolve constants/functions but cannot pull ordinary method
        # implementations into another independently versioned component.
        imports = "\n".join(match[0] for match in IMPORT.finditer(sources[path][2]))
        inline_graph[path] = dependencies(path, imports + "\n" + material) if material else set()
    closures = {}
    for player in sorted(set().union(*owners.values()) - {None}):
        selected = {path for path, (package, names, _) in sources.items()
                    if player in owners[path]}
        pending = list(selected)
        while pending:
            current = pending.pop()
            relevant = graph[current] if player in owners[current] else inline_graph[current]
            for dependency in relevant - selected:
                selected.add(dependency)
                pending.append(dependency)
        closures[player] = {path: None if player in owners[path] else inline[path] for path in selected}
    return closures


def module_root(path):
    return path.split("/src/", 1)[0]


def same_abi(path, abi):
    return not (set(ARCHITECTURE.findall(path)) - {abi})


def payload_owner(path):
    """Source-tree equivalent of the sealer's asset/native partition."""
    match = re.search(r"/src/(?:main|media3|universal|release)/(assets|jniLibs|res)/(.*)", path)
    if not match:
        if path.startswith("pyramid/src/python/"):
            return "python"
        return None
    kind, relative = match.groups()
    if kind == "res":
        return "ijk" if path == "player/src/main/res/layout/ijk_demo_activity.xml" else "ui"
    if kind == "assets":
        if relative.startswith(("dexopt/", "licenses/")) or relative == "koreplay/core.kpg":
            return None
        return next((owner for prefix, owner in (("chaquopy/", "python"), ("nodejs/", "node"), ("js/", "quickjs"))
                     if relative.startswith(prefix)), "ui")
    library = Path(path).name
    if not library.endswith(".so") or library in {
            "libmobile_guard.so", "libc++_shared.so", "libconceal.so", "libpython3.10.so",
            "libp2p.so", "libxl_thunder_sdk.so", "libxl_stat.so"}:
        return None
    if library == "libandroidx.graphics.path.so":
        return "ui"
    if "python" in library or "chaquopy" in library:
        return "python"
    if re.fullmatch(r"libnode(?:|_bridge|_runner|_project_bridge)\.so", library):
        return "node"
    if "quickjs" in library:
        return "quickjs"
    if re.fullmatch(r"(?:libav.*|libsw.*|libffmpegJNI|librtmp-jni)\.so", library):
        return "media3"
    if re.fullmatch(r"(?:libijk.*|libplayer)\.so", library):
        return "ijk"
    return "java"


def dependency_projection(text, plugin, code, application=False):
    """App/transitive dependency inputs, without versions or unrelated UI deps.

    Library modules containing implementation are tracked in full separately.
    For shared modules, a dependency matters when its namespace is consumed.
    Keep complete declaration lines, including exclusions/variable references.
    """
    aliases = {
        "com.squareup.okhttp3": "okhttp3", "com.squareup.okio": "okio",
        "com.squareup.picasso": "com.squareup.picasso",
        "com.google.code.gson": "com.google.gson",
        "org.jetbrains.kotlin": "kotlin", "org.jetbrains.kotlinx": "kotlinx",
        "io.coil-kt.coil3": "coil3", "dev.chrisbanes.haze": "dev.chrisbanes.haze",
        "wang.harlon.quickjs": "com.whl.quickjs",
        "xyz.doikki.android.dkplayer": "xyz.doikki",
        "com.github.bumptech.glide": "com.bumptech.glide",
        "com.lzy.net": "com.lzy", "commons-io": "org.apache.commons.io",
    }
    selected = []
    # Match Gradle dependency calls anywhere on a line (also small fixture builds).
    pattern = r"\b((?:[a-zA-Z]*[Ii]mplementation|api|[a-zA-Z]*Api|compileOnly|runtimeOnly|annotationProcessor|kapt|ksp))\s*\(?\s*(?:platform\s*\(\s*)?['\"]([^'\"]+)['\"]"
    for match in re.finditer(pattern, text):
        configuration, coordinate = match.groups()
        if configuration.lower().startswith(("test", "androidtest", "debug")) or ":" not in coordinate:
            continue
        group = coordinate.split(":", 1)[0]
        namespace = aliases.get(group, group.replace("-", "."))
        if application and plugin == "ui" or re.search(r"(?<![\w])" + re.escape(namespace) + r"(?:\.|\b)", code):
            selected.append(match[0].strip())
    # These affect generated plugin bytecode, while host/product versions do not.
    for line in text.splitlines() if application else ():
        if re.search(r"\b(?:compileSdk|sourceCompatibility|targetCompatibility|jvmTarget|freeCompilerArgs|languageVersion|apiVersion)\b", line):
            selected.append(line.strip())
        if plugin == "node" and re.search(r"\b(?:cppFlags|cFlags|ndkVersion)\b", line):
            selected.append(line.strip())
    # Resolve Gradle variables used by relevant dependency declarations.
    pending = "\n".join(selected)
    definitions = dict(re.findall(r"(?m)^\s*(?:def\s+|ext\.)?(\w+)\s*=\s*([^\n]+)", text))
    seen = set()
    while True:
        referenced = set(re.findall(r"\b\w+\b", pending)) & definitions.keys() - seen
        if not referenced:
            break
        pending = "\n".join(f"{name}={definitions[name]}" for name in sorted(referenced))
        selected.append(pending)
        seen.update(referenced)
    return "\n".join(selected)


def node_cmake_inputs(text):
    # Node and the guard share CMakeLists.txt. Guard-only edits are verified by
    # guardSha256, and must not change the Node implementation identity.
    commands = []
    for match in re.finditer(r"(?m)^\s*([a-zA-Z_]+)\s*\(", text):
        depth, end = 1, match.end()
        while end < len(text) and depth:
            depth += (text[end] == "(") - (text[end] == ")")
            end += 1
        command = text[match.start():end].strip()
        if re.search(r"mobile_guard|guard_cipher|KOREPLAY_OLLVM|MOBILE_GUARD_MATERIAL", command):
            continue
        if match[1].lower() not in {"if", "else", "elseif", "endif", "message"}:
            commands.append(command)
    return "\n".join(commands)


def collect_inputs(root, ref=None):
    """Return {plugin/abi: {repository-relative input: stable digest}}.

    Every source/asset owner is discovered, including new extension IDs. Shared
    source contributes only compile-time embedded implementations; packaged binary
    compatibility is checked independently before the publisher may reuse a file.
    """
    snapshot = Snapshot(root, ref)
    closures = source_closures(snapshot)
    for player in PLAYERS:
        if not closures.get(player):
            raise ValueError(f"No {player} sources found in {ref or 'working tree'}")
    payloads, metadata = {}, {}
    for path in sorted(snapshot.paths):
        owner = payload_owner(path)
        if owner:
            payloads.setdefault(owner, set()).add(path)
        extension = re.search(r"/mobile/ext/([a-z][a-z0-9]{0,39})/plugin\.properties$", path)
        if extension:
            metadata.setdefault(extension[1], set()).add(path)
    plugins = set(closures) | set(payloads) | set(metadata)
    source_modules = {module_root(source) for closure in closures.values() for source in closure}
    builds = sorted(path for path in snapshot.paths if path.endswith(("/build.gradle", "/build.gradle.kts"))
                    and path.split("/build.gradle", 1)[0] in source_modules)
    snapshot.preload(builds)
    result = {}
    for plugin in sorted(plugins):
        sources = closures.get(plugin, {})
        modules = {module_root(path) for path, projection in sources.items() if projection is None or projection}
        # Python can have only .py/assets and no owned JVM source in its module.
        # Its Python version, pip install list and build configuration still matter.
        modules.update(module_root(path) for path in payloads.get(plugin, ()))
        common = set(sources) | metadata.get(plugin, set())
        projected = {path: projection for path, projection in sources.items() if projection is not None}
        common.update(path for path in ("build.gradle", "settings.gradle", "gradle.properties", "gradle/wrapper/gradle-wrapper.properties") if path in snapshot.paths)
        for module in modules:
            common.update(path for path in (module + "/build.gradle", module + "/build.gradle.kts", module + "/consumer-rules.pro") if path in snapshot.paths and module != "app-mobile")
            common.update(path for path in snapshot.paths if path.startswith(module + "/libs/") and Path(path).suffix in (".jar", ".aar"))
            common.update(path for path in snapshot.paths if path.startswith(module + "/")
                          and (path.endswith(".lockfile") or "/dependency-locks/" in path))
        code = "\n".join(snapshot.text(path) if projection is None else projection for path, projection in sources.items())
        for build in builds:
            if build in common:
                continue
            projection = dependency_projection(snapshot.text(build), plugin, code, application=build.startswith("app-mobile/"))
            if projection:
                common.add(build)
                projected[build] = projection
        if any(module.startswith("third_party/media3/") for module in modules):
            common.update(path for path in ("third_party/media3/module.gradle",) if path in snapshot.paths)
        if plugin == "python":
            common.update(path for path in ("pyramid/requirements-lock.txt",) if path in snapshot.paths)
        if plugin == "node":
            common.update(path for path in snapshot.paths if path.startswith("app-mobile/src/main/cpp/")
                          and (Path(path).name.startswith("node_") or Path(path).suffix in (".h", ".hpp") and not Path(path).name.startswith("guard_")))
            cmake = "app-mobile/src/main/cpp/CMakeLists.txt"
            if cmake in snapshot.paths:
                common.add(cmake)
                projected[cmake] = node_cmake_inputs(snapshot.text(cmake))
        for abi in ABIS:
            selected = {path for path in common | payloads.get(plugin, set()) if same_abi(path, abi)}
            for path in snapshot.paths:
                if not same_abi(path, abi):
                    continue
                # Media3 native builds consume C/C++, headers, renderer SDK and
                # provenance as well as the shared objects copied to the plugin.
                if plugin == "media3" and path.startswith("third_party/media3/libraries/"):
                    module = module_root(path)
                    if module in modules and "/src/main/" in path and not SOURCE.search(path):
                        selected.add(path)
            snapshot.preload(path for path in selected
                             if Path(path).suffix.lower() in TEXT_SUFFIXES or Path(path).name == "CMakeLists.txt")
            result[f"{plugin}/{abi}"] = {path: ("sha256:" + hashlib.sha256(projected[path].encode()).hexdigest()
                                                if path in projected else snapshot.digest(path, abi)) for path in sorted(selected)}
    return result


def fingerprint_plugins(root, ref=None):
    """Return stable source/dependency fingerprints for every plugin and ABI."""
    return {key: hashlib.sha256(json.dumps({"scheme": INPUT_SCHEME, "inputs": inputs},
                                         sort_keys=True, separators=(",", ":")).encode()).hexdigest()
            for key, inputs in collect_inputs(root, ref).items()}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, default=Path.cwd())
    parser.add_argument("--ref", help="Read an existing Git revision without checking it out")
    parser.add_argument("--output", type=Path)
    parser.add_argument("--include-inputs", action="store_true")
    args = parser.parse_args()
    inputs = collect_inputs(args.root, args.ref)
    plugins = {}
    for key, files in inputs.items():
        fingerprint = hashlib.sha256(json.dumps({"scheme": INPUT_SCHEME, "inputs": files}, sort_keys=True, separators=(",", ":")).encode()).hexdigest()
        plugins[key] = {"fingerprint": fingerprint, "inputCount": len(files)}
        if args.include_inputs:
            plugins[key]["inputs"] = files
    encoded = json.dumps({"scheme": INPUT_SCHEME, "plugins": plugins}, ensure_ascii=False, indent=2) + "\n"
    if args.output:
        args.output.parent.mkdir(parents=True, exist_ok=True)
        args.output.write_text(encoded, encoding="utf-8")
    else:
        print(encoded, end="")


if __name__ == "__main__":
    main()
