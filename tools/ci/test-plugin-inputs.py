import importlib.util
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest


spec = importlib.util.spec_from_file_location("plugin_inputs", Path(__file__).with_name("plugin-inputs.py"))
plugin_inputs = importlib.util.module_from_spec(spec)
spec.loader.exec_module(plugin_inputs)


class PluginInputsTests(unittest.TestCase):
    EXO = "player/src/media3/java/xyz/doikki/videoplayer/exo/Engine.java"
    IJK = "player/src/main/java/tv/danmaku/ijk/media/player/Engine.java"
    SHARED = "core/src/main/java/example/Shared.java"
    CONST = "core/src/main/java/example/Constants.java"

    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory()
        self.addCleanup(self.temporary.cleanup)
        self.root = Path(self.temporary.name)
        self.git("init", "-q")
        self.git("config", "user.name", "Release Test")
        self.git("config", "user.email", "test@example.invalid")
        self.git("config", "core.autocrlf", "false")
        self.write(self.EXO, "package xyz.doikki.videoplayer.exo; import example.Shared; public class Engine { int value = Shared.VALUE; }\n")
        self.write(self.IJK, "package tv.danmaku.ijk.media.player; public class Engine { int value = 1; }\n")
        self.write(self.SHARED, "package example; public class Shared { public static final int VALUE = Constants.VALUE; }\n")
        self.write(self.CONST, "package example; public class Constants { public static final int VALUE = 1; }\n")
        self.write("player/build.gradle", "dependencies { api 'example:player:1.0' }\n")
        self.write("core/build.gradle", "dependencies { api project(':player') }\n")
        self.write("build.gradle", "classpath 'com.android.tools.build:gradle:9.3.0'\n")
        for abi in plugin_inputs.ABIS:
            self.write(f"player/src/main/jniLibs/{abi}/libijkffmpeg.so", b"ijk native " + abi.encode())
            self.write(f"third_party/media3/libraries/decoder_ffmpeg/src/main/jniLibs/{abi}/libavcodec.so", b"ffmpeg " + abi.encode())
        self.commit()

    def git(self, *args):
        return subprocess.run(["git", "-C", str(self.root), *args], check=True, stdout=subprocess.PIPE, stderr=subprocess.PIPE).stdout

    def write(self, path, content):
        file = self.root / path
        file.parent.mkdir(parents=True, exist_ok=True)
        file.write_bytes(content.encode() if isinstance(content, str) else content)

    def commit(self):
        self.git("add", "--all")
        self.git("commit", "-qm", "fixture")

    def fingerprints(self, ref=None):
        return plugin_inputs.fingerprint_plugins(self.root, ref)

    def changed(self, before):
        return {key for key, value in self.fingerprints().items() if value != before[key]}

    def test_git_ref_matches_working_tree_without_checkout(self):
        before = self.git("status", "--porcelain")
        self.assertEqual(self.fingerprints("HEAD"), self.fingerprints())
        self.assertEqual(self.git("status", "--porcelain"), before)

    def test_ui_extension_versions_and_release_metadata_are_unrelated(self):
        before = self.fingerprints()
        for path in (
            "app-mobile/src/main/java/com/github/tvbox/osc/mobile/ui/Screen.kt",
            "app-mobile/src/main/java/com/github/tvbox/osc/mobile/ext/zhuiju/Plugin.kt",
            "app-mobile/build.gradle", "app-mobile/src/main/AndroidManifest.xml",
            "tools/plugin-api/versions.json", "tools/mobile-protection.gradle",
            ".github/workflows/release.yml", "README.md",
            "player/src/test/java/xyz/doikki/videoplayer/exo/EngineTest.java",
            "player/src/debug/java/xyz/doikki/videoplayer/exo/DebugEngine.java",
        ):
            self.write(path, "unrelated change\n")
        self.assertEqual(self.fingerprints(), before)

    def test_own_source_changes_only_its_player(self):
        before = self.fingerprints()
        self.write(self.IJK, "package tv.danmaku.ijk.media.player; public class Engine { int value = 2; }\n")
        self.assertEqual(self.changed(before), {f"ijk/{abi}" for abi in plugin_inputs.ABIS})

    def test_new_untracked_playback_source_is_an_input(self):
        before = self.fingerprints()
        self.write("player/src/media3/java/xyz/doikki/videoplayer/exo/NewEngine.java", "package xyz.doikki.videoplayer.exo; class NewEngine {}\n")
        self.assertEqual(self.changed(before), {f"media3/{abi}" for abi in plugin_inputs.ABIS})

    def test_kotlin_declarations_do_not_need_to_match_the_file_name(self):
        before = self.fingerprints()
        self.write("core/src/main/kotlin/com/github/tvbox/osc/player/Factories.kt",
                   "package com.github.tvbox.osc.player\nclass ExoFactory\n")
        self.assertEqual(self.changed(before), {f"media3/{abi}" for abi in plugin_inputs.ABIS})

    def test_deleted_source_is_an_input_change(self):
        path = "player/src/media3/java/xyz/doikki/videoplayer/exo/Extra.java"
        self.write(path, "package xyz.doikki.videoplayer.exo; class Extra {}\n")
        self.commit()
        before = self.fingerprints()
        (self.root / path).unlink()
        self.assertEqual(self.changed(before), {f"media3/{abi}" for abi in plugin_inputs.ABIS})

    def test_transitive_same_package_shared_constant_is_an_input(self):
        before = self.fingerprints()
        self.write(self.CONST, "package example; public class Constants { public static final int VALUE = 2; }\n")
        self.assertEqual(self.changed(before), {f"media3/{abi}" for abi in plugin_inputs.ABIS})

    def test_static_import_and_fully_qualified_dependencies(self):
        self.write(self.IJK, "package tv.danmaku.ijk.media.player; import static example.Shared.VALUE; class Engine { int a = VALUE; example.Constants b; }\n")
        before = self.fingerprints()
        self.write(self.CONST, "package example; class Constants { public static final int VALUE = 2; }\n")
        self.assertEqual(self.changed(before), set(before))

    def test_wildcard_imports_include_source_dependencies(self):
        self.write(self.IJK, "package tv.danmaku.ijk.media.player; import example.*; class Engine { Shared value; }\n")
        inputs = plugin_inputs.collect_inputs(self.root)
        self.assertIn(self.CONST, inputs["ijk/arm64-v8a"])

    def test_native_binaries_change_only_their_abi_and_owner(self):
        before = self.fingerprints()
        self.write("player/src/main/jniLibs/arm64-v8a/libijkffmpeg.so", b"new native payload")
        self.assertEqual(self.changed(before), {"ijk/arm64-v8a"})
        before = self.fingerprints()
        self.write("third_party/media3/libraries/decoder_ffmpeg/src/main/jniLibs/armeabi-v7a/libavcodec.so", b"new ffmpeg payload")
        self.assertEqual(self.changed(before), {"media3/armeabi-v7a"})

    def test_unrelated_native_library_is_excluded(self):
        before = self.fingerprints()
        self.write("player/src/main/jniLibs/arm64-v8a/libp2p.so", b"p2p change")
        self.write("app-mobile/src/main/jniLibs/arm64-v8a/libmobile_guard.so", b"guard build drift")
        self.assertEqual(self.fingerprints(), before)

    def test_declared_dependency_and_local_library_are_inputs(self):
        before = self.fingerprints()
        self.write("player/build.gradle", "dependencies { api 'example:player:2.0' }\n")
        self.assertEqual(self.changed(before), set(before))
        before = self.fingerprints()
        self.write("player/libs/player.aar", b"aar binary")
        self.assertEqual(self.changed(before), set(before))

    def test_crlf_and_lf_source_checkouts_match(self):
        before = self.fingerprints("HEAD")
        path = self.root / self.EXO
        path.write_bytes(path.read_bytes().replace(b"\n", b"\r\n"))
        self.assertEqual(self.fingerprints(), before)

    def test_historical_source_is_independent_of_current_changes(self):
        before = self.fingerprints("HEAD")
        self.write(self.IJK, "package tv.danmaku.ijk.media.player; class Engine { int changed = 100; }\n")
        self.assertEqual(self.fingerprints("HEAD"), before)
        self.assertNotEqual(self.fingerprints(), before)

    def test_media3_renderer_headers_and_provenance_are_architecture_specific(self):
        module = "third_party/media3/libraries/decoder_ffmpeg"
        self.write(module + "/src/main/java/androidx/media3/decoder/ffmpeg/Decoder.java", "package androidx.media3.decoder.ffmpeg; class Decoder {}\n")
        for abi in plugin_inputs.ABIS:
            self.write(module + f"/src/main/renderer-sdk/{abi}/include/renderer.h", "#define VALUE 1\n")
        provenance = module + "/src/main/resources/META-INF/androidx.media3.decoder.ffmpeg/native-dependencies.properties"
        self.write(provenance, "sha256.arm64-v8a.libavcodec.so=a\nsha256.armeabi-v7a.libavcodec.so=b\n")
        before = self.fingerprints()
        self.write(module + "/src/main/renderer-sdk/arm64-v8a/include/renderer.h", "#define VALUE 2\n")
        self.write(provenance, "sha256.arm64-v8a.libavcodec.so=updated\nsha256.armeabi-v7a.libavcodec.so=b\n")
        self.assertEqual(self.changed(before), {"media3/arm64-v8a"})

    def test_missing_player_sources_fail_instead_of_claiming_equal_inputs(self):
        (self.root / self.IJK).unlink()
        with self.assertRaisesRegex(ValueError, "No ijk sources"):
            self.fingerprints()

    def test_cli_emits_scheme_and_four_fingerprints(self):
        output = subprocess.run([sys.executable, str(Path(__file__).with_name("plugin-inputs.py")), "--root", str(self.root), "--ref", "HEAD"],
                                check=True, stdout=subprocess.PIPE).stdout
        report = json.loads(output)
        self.assertEqual(report["scheme"], plugin_inputs.INPUT_SCHEME)
        self.assertEqual({key: value["fingerprint"] for key, value in report["plugins"].items()}, self.fingerprints("HEAD"))


class AllPluginInputsTests(unittest.TestCase):
    EXO = PluginInputsTests.EXO
    IJK = PluginInputsTests.IJK
    SHARED = PluginInputsTests.SHARED
    CONST = PluginInputsTests.CONST
    APP_SOURCES = "app-mobile/src/main/java/com/github/tvbox/osc/mobile/"
    SOURCES = {
        "ui": (APP_SOURCES + "ui/Screen.kt", "com.github.tvbox.osc.mobile.ui", "Screen"),
        "java": ("core/src/main/java/com/github/catvod/crawler/JarLoader.java", "com.github.catvod.crawler", "JarLoader"),
        "python": ("pyramid/src/main/java/com/undcover/freedom/pyramid/PythonRuntime.java", "com.undcover.freedom.pyramid", "PythonRuntime"),
        "node": (APP_SOURCES + "node/NodeRuntime.kt", "com.github.tvbox.osc.mobile.node", "NodeRuntime"),
        "quickjs": ("quickjs/src/main/java/com/whl/quickjs/QuickJs.java", "com.whl.quickjs", "QuickJs"),
        "demo": (APP_SOURCES + "ext/demo/PluginEntry.kt", "com.github.tvbox.osc.mobile.ext.demo", "PluginEntry"),
        "nodeprojects": (APP_SOURCES + "ext/nodeprojects/PluginEntry.kt", "com.github.tvbox.osc.mobile.ext.nodeprojects", "PluginEntry"),
        "zhuiju": (APP_SOURCES + "ext/zhuiju/PluginEntry.kt", "com.github.tvbox.osc.mobile.ext.zhuiju", "PluginEntry"),
    }

    git = PluginInputsTests.git
    write = PluginInputsTests.write
    commit = PluginInputsTests.commit
    fingerprints = PluginInputsTests.fingerprints
    changed = PluginInputsTests.changed

    def setUp(self):
        PluginInputsTests.setUp(self)
        # Every implementation is independent until a test adds an actual dependency.
        self.write(self.EXO, "package xyz.doikki.videoplayer.exo; public class Engine {}\n")
        for identity, (path, package, name) in self.SOURCES.items():
            self.write(path, f"package {package}; class {name} {{}}\n")
            if identity in ("demo", "nodeprojects", "zhuiju"):
                self.write(str(Path(path).parent / "plugin.properties"), f"title={identity}\ndescription=Example extension\n")
        self.write("app-mobile/build.gradle", "android { defaultConfig { versionName '1.0.0' } }\ndependencies { implementation 'androidx.compose.ui:ui:1.0.0' }\n")
        versions = {"hostApi": 1, "hostVersion": "1.0.0", "plugins": {}, "extensions": {}}
        for identity in ("ui", "java", "python", "node", "quickjs", "media3", "ijk"):
            versions["plugins"][identity] = {"api": 1, "versions": {abi: "1.0.0" for abi in plugin_inputs.ABIS}}
        for identity in ("demo", "nodeprojects", "zhuiju"):
            versions["extensions"][identity] = {"versions": {abi: "1.0.0" for abi in plugin_inputs.ABIS}}
        self.write("tools/plugin-api/versions.json", json.dumps(versions))
        self.write("quickjs/build.gradle", "dependencies { api 'example:quickjs:1.0.0' }\n")
        self.write("pyramid/build.gradle", "plugins { id 'com.chaquo.python' }\n")
        self.write("pyramid/requirements-lock.txt", "requests==2.32.0\n")
        self.write("pyramid/src/python/main.py", "VALUE = 1\n")
        self.write("app-mobile/src/main/assets/nodejs/worker_entry.cjs", "module.exports = 1;\n")
        self.write("core/src/main/assets/js/fetch.js", "export const value = 1;\n")
        self.write("app-mobile/src/main/assets/home.txt", "Home theme\n")
        self.write("app-mobile/src/main/res/layout/home.xml", "<View />\n")
        self.write("app-mobile/src/main/cpp/node_bridge.cpp", "int node_bridge() { return 1; }\n")
        self.write("app-mobile/src/main/cpp/node_project_runner.cpp", "int main() { return 0; }\n")
        self.write("app-mobile/src/main/cpp/CMakeLists.txt", "add_library(node_bridge SHARED node_bridge.cpp)\n")
        for abi in plugin_inputs.ABIS:
            self.write(f"app-mobile/src/main/jniLibs/{abi}/libnode.so", b"node " + abi.encode())
            self.write(f"quickjs/src/main/jniLibs/{abi}/libquickjs.so", b"quickjs " + abi.encode())
            self.write(f"pyramid/src/main/jniLibs/{abi}/libchaquopy.so", b"python " + abi.encode())
        self.commit()

    @staticmethod
    def keys(*identities):
        return {f"{identity}/{abi}" for identity in identities for abi in plugin_inputs.ABIS}

    def test_every_builtin_and_extension_has_both_abi_fingerprints(self):
        self.assertEqual(set(self.fingerprints()), self.keys("media3", "ijk", *self.SOURCES))

    def test_each_plugin_implementation_changes_only_its_owner(self):
        for identity, (path, package, name) in self.SOURCES.items():
            with self.subTest(plugin=identity):
                before = self.fingerprints()
                self.write(path, f"package {package}; class {name} {{ int value = 2; }}\n")
                self.assertEqual(self.changed(before), self.keys(identity))

    def test_business_ui_edit_does_not_republish_runtime_or_extensions(self):
        before = self.fingerprints()
        path, package, name = self.SOURCES["ui"]
        self.write(path, f"package {package}; class {name} {{ int newUi = 1; }}\n")
        self.assertEqual(self.changed(before), self.keys("ui"))

    def test_host_member_method_names_do_not_create_ui_or_node_ownership(self):
        before = self.fingerprints()
        self.write(self.APP_SOURCES + "MainActivity.kt",
                   "package com.github.tvbox.osc.mobile\nclass MainActivity { fun loadPage() = 1 }\n")
        self.write(self.APP_SOURCES + "node/NodeJsSpiderService.kt",
                   "package com.github.tvbox.osc.mobile.node\nclass NodeJsSpiderService { fun startWorker() = 1 }\n")
        self.assertEqual(self.fingerprints(), before)

    def test_kotlin_declared_type_determines_ownership_with_another_file_name(self):
        path = self.APP_SOURCES + "plugins/Runtime.kt"
        self.write(path, "package com.github.tvbox.osc.mobile.plugins\nclass BuiltinMobileUiPlugin { fun value() = 1 }\n")
        before = self.fingerprints()
        self.write(path, "package com.github.tvbox.osc.mobile.plugins\nclass BuiltinMobileUiPlugin { fun value() = 2 }\n")
        self.assertEqual(self.changed(before), self.keys("ui"))

    def test_kotlin_host_type_with_another_file_name_has_no_phantom_facade(self):
        before = self.fingerprints()
        self.write(self.APP_SOURCES + "node/RuntimeControl.kt",
                   "package com.github.tvbox.osc.mobile.node\nclass NodePlugin { fun start() = 1 }\n")
        self.assertEqual(self.fingerprints(), before)

    def test_host_shared_constants_follow_only_actual_consumers(self):
        for identity in ("node", "nodeprojects"):
            path, package, name = self.SOURCES[identity]
            self.write(path, f"package {package}; import example.Shared; class {name} {{ int value = Shared.VALUE; }}\n")
        before = self.fingerprints()
        self.write(self.CONST, "package example; class Constants { public static final int VALUE = 2; }\n")
        self.assertEqual(self.changed(before), self.keys("node", "nodeprojects"))

    def test_host_constant_follows_transitive_import_on_the_package_line(self):
        host = self.APP_SOURCES + "bootstrap/HostApi.java"
        path, package, name = self.SOURCES["node"]
        self.write(path, f"package {package}; import com.github.tvbox.osc.mobile.bootstrap.HostApi; class {name} {{ int value = HostApi.VALUE; }}\n")
        self.write(host, "package com.github.tvbox.osc.mobile.bootstrap; import example.Constants; public class HostApi { public static final int VALUE = Constants.VALUE; }\n")
        before = self.fingerprints()
        self.write(self.CONST, "package example; public class Constants { public static final int VALUE = 2; }\n")
        self.assertEqual(self.changed(before), self.keys("node"))

    def test_other_plugin_implementation_is_checked_by_contract_not_source_closure(self):
        path, package, name = self.SOURCES["nodeprojects"]
        self.write(path, f"package {package}; import com.github.tvbox.osc.mobile.node.NodeRuntime; class {name} {{ NodeRuntime runtime; }}\n")
        before = self.fingerprints()
        path, package, name = self.SOURCES["node"]
        self.write(path, f"package {package}; class {name} {{ int implementation = 2; }}\n")
        self.assertEqual(self.changed(before), self.keys("node"))

    def test_host_method_body_does_not_republish_its_runtime_consumers(self):
        host = self.APP_SOURCES + "bootstrap/HostApi.java"
        path, package, name = self.SOURCES["node"]
        self.write(path, f"package {package}; import com.github.tvbox.osc.mobile.bootstrap.HostApi; class {name} {{ int value = HostApi.value(); }}\n")
        self.write(host, "package com.github.tvbox.osc.mobile.bootstrap; public class HostApi { public static int value() { return 1; } }\n")
        before = self.fingerprints()
        self.write(host, "package com.github.tvbox.osc.mobile.bootstrap; public class HostApi { public static int value() { return 2; } }\n")
        self.assertEqual(self.fingerprints(), before)

    def test_cross_plugin_inlined_constant_updates_its_actual_consumer(self):
        constants = self.APP_SOURCES + "node/NodeConstants.java"
        path, package, name = self.SOURCES["nodeprojects"]
        self.write(path, f"package {package}; import com.github.tvbox.osc.mobile.node.NodeConstants; class {name} {{ int value = NodeConstants.VALUE; }}\n")
        self.write(constants, "package com.github.tvbox.osc.mobile.node; public class NodeConstants { public static final int VALUE = 1; }\n")
        before = self.fingerprints()
        self.write(constants, "package com.github.tvbox.osc.mobile.node; public class NodeConstants { public static final int VALUE = 2; }\n")
        self.assertEqual(self.changed(before), self.keys("node", "nodeprojects"))

    def test_new_host_constant_is_detected_in_existing_dependency(self):
        host = self.APP_SOURCES + "bootstrap/HostApi.java"
        path, package, name = self.SOURCES["node"]
        self.write(path, f"package {package}; import com.github.tvbox.osc.mobile.bootstrap.HostApi; class {name} {{ HostApi api; }}\n")
        self.write(host, "package com.github.tvbox.osc.mobile.bootstrap; public class HostApi {}\n")
        before = self.fingerprints()
        self.write(host, "package com.github.tvbox.osc.mobile.bootstrap; public class HostApi { public static final int VALUE = 1; }\n")
        self.assertEqual(self.changed(before), self.keys("node"))

    def test_host_kotlin_inline_body_updates_its_actual_consumer(self):
        host = self.APP_SOURCES + "bootstrap/HostApi.kt"
        path, package, name = self.SOURCES["node"]
        self.write(path, f"package {package}; import com.github.tvbox.osc.mobile.bootstrap.HostApi; class {name} {{ HostApi api; }}\n")
        self.write(host, "package com.github.tvbox.osc.mobile.bootstrap\nobject HostApi { inline fun value() = 1 }\n")
        before = self.fingerprints()
        self.write(host, "package com.github.tvbox.osc.mobile.bootstrap\nobject HostApi { inline fun value() = 2 }\n")
        self.assertEqual(self.changed(before), self.keys("node"))

    def test_runtime_assets_are_scoped_to_the_packaged_plugin(self):
        for path, identity in (
            ("app-mobile/src/main/assets/nodejs/worker_entry.cjs", "node"),
            ("core/src/main/assets/js/fetch.js", "quickjs"),
            ("pyramid/src/python/main.py", "python"),
            ("pyramid/requirements-lock.txt", "python"),
            ("app-mobile/src/main/assets/home.txt", "ui"),
            ("app-mobile/src/main/res/layout/home.xml", "ui"),
        ):
            with self.subTest(path=path):
                before = self.fingerprints()
                self.write(path, "changed input\n")
                self.assertEqual(self.changed(before), self.keys(identity))

    def test_every_native_payload_change_is_scoped_to_owner_and_abi(self):
        for path, key in (
            ("app-mobile/src/main/jniLibs/arm64-v8a/libnode.so", "node/arm64-v8a"),
            ("quickjs/src/main/jniLibs/armeabi-v7a/libquickjs.so", "quickjs/armeabi-v7a"),
            ("pyramid/src/main/jniLibs/arm64-v8a/libchaquopy.so", "python/arm64-v8a"),
            ("player/src/main/jniLibs/armeabi-v7a/libijkffmpeg.so", "ijk/armeabi-v7a"),
        ):
            with self.subTest(path=path):
                before = self.fingerprints()
                self.write(path, b"new native payload")
                self.assertEqual(self.changed(before), {key})

    def test_node_native_source_updates_node_for_both_abis(self):
        before = self.fingerprints()
        self.write("app-mobile/src/main/cpp/node_bridge.cpp", "int node_bridge() { return 2; }\n")
        self.assertEqual(self.changed(before), self.keys("node"))

    def test_unassigned_native_payload_belongs_to_java_for_its_abi(self):
        before = self.fingerprints()
        self.write("core/src/main/jniLibs/arm64-v8a/libcustom_runtime.so", b"custom runtime payload")
        self.assertEqual(self.changed(before), {"java/arm64-v8a"})

    def test_host_and_excluded_native_libraries_do_not_republish_plugins(self):
        before = self.fingerprints()
        for name in ("libmobile_guard", "libc++_shared", "libconceal",
                     "libpython3.10", "libp2p", "libxl_thunder_sdk", "libxl_stat"):
            self.write(f"app-mobile/src/main/jniLibs/arm64-v8a/{name}.so", b"host or excluded payload")
        self.assertEqual(self.fingerprints(), before)

    def test_module_dependency_updates_its_own_runtime(self):
        before = self.fingerprints()
        self.write("quickjs/build.gradle", "dependencies { api 'example:quickjs:2.0.0' }\n")
        self.assertEqual(self.changed(before), self.keys("quickjs"))
        before = self.fingerprints()
        self.write("pyramid/libs/python-runtime.jar", b"updated python runtime jar")
        self.assertEqual(self.changed(before), self.keys("python"))

    def test_asset_only_python_module_tracks_its_build_dependencies(self):
        (self.root / self.SOURCES["python"][0]).unlink()
        self.write("pyramid/build.gradle", "plugins { id 'com.chaquo.python' }\npython { pip { install 'requests==2.32.0' } }\n")
        before = self.fingerprints()
        self.write("pyramid/build.gradle", "plugins { id 'com.chaquo.python' }\npython { pip { install 'requests==2.33.0' } }\n")
        self.assertEqual(self.changed(before), self.keys("python"))

    def test_html_and_svg_asset_line_endings_are_stable(self):
        paths = ("app-mobile/src/main/assets/help.html", "app-mobile/src/main/assets/icon.svg")
        for path in paths:
            self.write(path, "<html>\n  <svg />\n</html>\n")
        self.commit()
        before = self.fingerprints("HEAD")
        for path in paths:
            file = self.root / path
            file.write_bytes(file.read_bytes().replace(b"\n", b"\r\n"))
        self.assertEqual(self.fingerprints(), before)

    def test_compose_dependency_update_changes_ui_only(self):
        before = self.fingerprints()
        self.write("app-mobile/build.gradle", "android { defaultConfig { versionName '1.0.0' } }\ndependencies { implementation 'androidx.compose.ui:ui:2.0.0' }\n")
        self.assertEqual(self.changed(before), self.keys("ui"))

    def test_release_versions_changelog_and_keep_rules_do_not_change_inputs(self):
        before = self.fingerprints()
        for path in ("tools/mobile-protection.gradle", "app-mobile/proguard-rules.pro",
                     "tools/ci/mobile-release.py", ".github/workflows/release.yml", "CHANGELOG.md"):
            self.write(path, "metadata drift\n")
        versions = json.loads((self.root / "tools/plugin-api/versions.json").read_text())
        versions["hostVersion"] = "9.9.9"
        for table in ("plugins", "extensions"):
            for component in versions[table].values():
                component["versions"] = {abi: "9.9.9" for abi in plugin_inputs.ABIS}
        self.write("tools/plugin-api/versions.json", json.dumps(versions))
        self.write(self.APP_SOURCES + "ui/settings/ChangelogData.kt",
                   "package com.github.tvbox.osc.mobile.ui.settings\nobject ChangelogData { val text = \"metadata drift\" }\n")
        self.write("app-mobile/build.gradle", "android { defaultConfig { versionName '9.9.9'; versionCode 999 } }\ndependencies { implementation 'androidx.compose.ui:ui:1.0.0' }\n")
        self.assertEqual(self.fingerprints(), before)

    def test_extension_metadata_updates_only_that_extension(self):
        before = self.fingerprints()
        self.write(self.APP_SOURCES + "ext/demo/plugin.properties", "title=Renamed demo\ndescription=Updated\n")
        self.assertEqual(self.changed(before), self.keys("demo"))

    def test_new_extension_is_discovered_without_a_hardcoded_allowlist(self):
        before = self.fingerprints()
        self.write(self.APP_SOURCES + "ext/newplugin/PluginEntry.kt", "package com.github.tvbox.osc.mobile.ext.newplugin; class PluginEntry {}\n")
        self.write(self.APP_SOURCES + "ext/newplugin/plugin.properties", "title=New extension\n")
        after = self.fingerprints()
        self.assertEqual(set(after) - set(before), self.keys("newplugin"))
        self.assertEqual({key: after[key] for key in before}, before)

    def test_all_historical_inputs_ignore_current_changes_and_newline_conversion(self):
        before = self.fingerprints("HEAD")
        self.assertEqual(self.fingerprints(), before)
        for path, _, _ in self.SOURCES.values():
            file = self.root / path
            file.write_bytes(file.read_bytes().replace(b"\n", b"\r\n"))
        self.assertEqual(self.fingerprints(), before)
        path, package, name = self.SOURCES["nodeprojects"]
        self.write(path, f"package {package}; class {name} {{ int value = 3; }}\n")
        self.assertEqual(self.fingerprints("HEAD"), before)
        self.assertEqual(self.changed(before), self.keys("nodeprojects"))


if __name__ == "__main__":
    unittest.main()
