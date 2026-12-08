import importlib.util
import json
import struct
import tempfile
import unittest
import zipfile
from pathlib import Path


spec = importlib.util.spec_from_file_location("freeze_sdk", Path(__file__).with_name("freeze-sdk-contracts.py"))
freeze = importlib.util.module_from_spec(spec)
spec.loader.exec_module(freeze)


def header(name, flags=1, parents=None, members=None, outer=None, inner_flags=None):
    return {"name": name, "flags": flags, "parents": parents or ["Ljava/lang/Object;"],
            "members": members or {}, "outer": outer, "innerFlags": inner_flags}


def jvm_class(name="example/Api", flags=1, methods=None, fields=None, inner=None):
    pool, entries = [], {}

    def utf(value):
        key = ("utf", value)
        if key not in entries:
            data = value.encode()
            pool.append(b"\x01" + struct.pack(">H", len(data)) + data)
            entries[key] = len(pool)
        return entries[key]

    def clazz(value):
        key = ("class", value)
        if key not in entries:
            index = utf(value)
            pool.append(b"\x07" + struct.pack(">H", index))
            entries[key] = len(pool)
        return entries[key]

    owner, parent = clazz(name), clazz("java/lang/Object")
    member_bytes = []
    for members in (fields or [], methods or []):
        data = struct.pack(">H", len(members))
        for access, member, descriptor in members:
            data += struct.pack(">HHHH", access, utf(member), utf(descriptor), 0)
        member_bytes.append(data)
    attributes = b"\x00\x00"
    if inner:
        enclosing, access = inner
        attribute_name = utf("InnerClasses")
        attribute = struct.pack(">HHHHH", 1, owner, clazz(enclosing), utf(name.rsplit("$", 1)[-1]), access)
        attributes = struct.pack(">HHI", 1, attribute_name, len(attribute)) + attribute
    return (struct.pack(">IHHH", 0xCAFEBABE, 0, 52, len(pool) + 1) + b"".join(pool)
            + struct.pack(">HHHH", flags, owner, parent, 0) + b"".join(member_bytes) + attributes)


class FreezeSdkTests(unittest.TestCase):
    def select(self, headers, host, **providers):
        encoded = {"host": freeze.pack(host), **{p: freeze.pack(ss) for p, ss in providers.items()}}
        return freeze.select_surface({h["name"]: h for h in headers}, encoded)[0]

    def test_class_parser_preserves_descriptors_and_access(self):
        parsed = freeze.class_header(jvm_class(methods=[(4, "extend", "(I)Ljava/lang/String;")],
                                              fields=[(9, "COUNT", "I")]))
        self.assertEqual(parsed["name"], "Lexample/Api;")
        self.assertEqual(parsed["members"], {"F|Lexample/Api;->COUNT:I": 9,
                                              "M|Lexample/Api;->extend(I)Ljava/lang/String;": 4})

    def test_parser_uses_nested_member_visibility(self):
        parsed = freeze.class_header(jvm_class("example/Outer$Protected", inner=("example/Outer", 4)))
        self.assertEqual(parsed["innerFlags"], 4)
        self.assertEqual(parsed["outer"], "Lexample/Outer;")

    def test_truncated_class_fails_closed(self):
        for data in (b"", b"invalid", jvm_class()[:-1]):
            with self.subTest(data=data[:8]), self.assertRaises(ValueError):
                freeze.class_header(data)

    def test_modified_utf8_preserves_jvm_unicode_identifiers(self):
        self.assertEqual(freeze.modified_utf8(b"name\xc0\x80\xed\xa0\xbd\xed\xb8\x80"), "name\x00\U0001f600")

    def test_business_namespaces_are_not_filtered(self):
        name = "Lcom/github/tvbox/osc/api/ApiConfig;"
        symbol = "C|" + name + "|1|Ljava/lang/Object;|"
        selected = self.select([header(name)], {symbol})
        self.assertEqual(selected["host"], {symbol})

    def test_only_sdk_declared_public_members_are_selected(self):
        owner = "Lexample/Api;"
        members = {"M|" + owner + "->call()V": 1, "M|" + owner + "->privateCall()V": 2,
                   "F|" + owner + "->value:I": 4}
        public = {"C|" + owner + "|1|Ljava/lang/Object;|",
                  "M|" + owner + "->call()V|1", "F|" + owner + "->value:I|4"}
        runtime = public | {"M|" + owner + "->privateCall()V|1", "M|" + owner + "->notInSdk()V|1"}
        self.assertEqual(self.select([header(owner, members=members)], runtime)["host"], public)

    def test_runtime_missing_member_is_not_invented(self):
        owner = "Lexample/Api;"
        symbol = "C|" + owner + "|1|Ljava/lang/Object;|"
        selected = self.select([header(owner, members={"M|" + owner + "->new()V": 1})], {symbol})
        self.assertEqual(selected["host"], {symbol})

    def test_inaccessible_public_sdk_runtime_member_is_not_silently_filtered(self):
        owner, method = "Lexample/Api;", "M|Lexample/Api;->call()V"
        with self.assertRaisesRegex(ValueError, "inaccessible frozen runtime declaration"):
            self.select([header(owner, members={method: 1})],
                        {"C|" + owner + "|1|Ljava/lang/Object;|", method + "|0"})

    def test_inherited_static_owner_survives_removed_facade(self):
        base, facade = "Lkotlin/Base;", "Lkotlin/Facade;"
        method = "M|" + base + "->read()V"
        runtime = {"C|" + base + "|1025|Ljava/lang/Object;|", method + "|9"}
        selected = self.select([header(facade, parents=[base]), header(base, flags=0, members={method: 9})], runtime)
        self.assertEqual(selected["host"], runtime)

    def test_inheritance_crosses_provider_boundaries(self):
        child, base = "Lexample/Api;", "Lexample/Base;"
        method = "M|" + base + "->inherited()V"
        host = {"C|" + child + "|1|" + base + "|"}
        node = {"C|" + base + "|0|Ljava/lang/Object;|", method + "|4"}
        selected = self.select([header(child, parents=[base]), header(base, flags=0, members={method: 4})], host, node=node)
        self.assertEqual(selected["node"], node)

    def test_public_descriptors_preserve_package_types_and_their_api(self):
        owner, result = "Lexample/Api;", "Lexample/Result;"
        method, value = "M|" + owner + "->create()" + result, "M|" + result + "->value()I"
        symbols = {"C|" + owner + "|1|Ljava/lang/Object;|", "C|" + result + "|0|Ljava/lang/Object;|",
                   method + "|1", value + "|1"}
        selected = self.select([header(owner, members={method: 1}), header(result, flags=0, members={value: 1})], symbols)
        self.assertEqual(selected["host"], symbols)

    def test_private_nested_classes_are_not_roots(self):
        outer, inner = "Lexample/Outer;", "Lexample/Outer$Private;"
        public = "C|" + outer + "|1|Ljava/lang/Object;|"
        private = "C|" + inner + "|1|Ljava/lang/Object;|"
        selected = self.select([header(outer), header(inner, outer=outer, inner_flags=2)], {public, private})
        self.assertEqual(selected["host"], {public})

    def test_runtime_contract_flags_are_copied_verbatim(self):
        owner = "Lexample/Api;"
        runtime = {"C|" + owner + "|1025|Ljava/lang/Object;|"}
        self.assertEqual(self.select([header(owner, flags=17)], runtime)["host"], runtime)

    def test_package_implementation_not_exposed_by_sdk_is_excluded(self):
        owner = "Lexample/Internal;"
        runtime = {"C|" + owner + "|1|Ljava/lang/Object;|"}
        self.assertEqual(self.select([header(owner, flags=0)], runtime)["host"], set())

    def test_conflicting_jars_fail_closed(self):
        with tempfile.TemporaryDirectory() as directory:
            for name, flags in (("a.jar", 1), ("b.jar", 17)):
                with zipfile.ZipFile(Path(directory) / name, "w") as archive:
                    archive.writestr("example/Api.class", jvm_class(flags=flags))
            with self.assertRaisesRegex(ValueError, "Conflicting SDK JAR class"):
                freeze.read_jars(Path(directory))

    def test_duplicate_runtime_declarations_fail_closed(self):
        symbol = "C|Lexample/Api;|1|Ljava/lang/Object;|"
        with self.assertRaisesRegex(ValueError, "Duplicate SDK provider symbol"):
            self.select([header("Lexample/Api;")], {symbol}, node={symbol})

    def test_packing_is_deterministic(self):
        self.assertEqual(freeze.pack({"b", "a"}), freeze.pack(["a", "b"]))
        self.assertEqual(freeze.unpack(freeze.pack({"b", "a"})), {"a", "b"})

    def test_snapshot_has_sdk_jar_provenance(self):
        path = Path(__file__).parents[1] / "plugin-api/sdk-runtime-contracts.json"
        snapshot = json.loads(path.read_text())
        self.assertEqual(snapshot["provenance"]["selection"], freeze.SELECTION)
        self.assertEqual(len(snapshot["provenance"]["jars"]), 179)
        symbols = freeze.unpack(snapshot["providers"]["host"])
        self.assertIn("C|Lcom/github/tvbox/osc/api/ApiConfig;|1|Ljava/lang/Object;|", symbols)
        self.assertIn("M|Lcom/github/tvbox/osc/api/ApiConfig;->get()Lcom/github/tvbox/osc/api/ApiConfig;|9", symbols)
        self.assertEqual(snapshot["runtimeAccessOverrides"], {"C|Lcom/whl/quickjs/android/QuickJSLoader$LogcatConsole;": 1})


if __name__ == "__main__":
    unittest.main()
