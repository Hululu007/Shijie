"""本地最小站源，用于验证「详情页选集返回 novel:// / pics:// 时自动进阅读器」（B9）。

跑法：python tools\\mock-reading-source.py
然后手机访问 http://192.168.0.124:8899/api.json 作为站源配置地址。

覆盖两个站源：
- mockread（/cms）：小说，选集地址即 novel://
- mockcomic（/cms2）：漫画，选集地址即 pics:// 图片列表（图片由同端口 /img/*.png 现画）

现状（2026-12-30）：
- `/cms`（type=1 JSON-CMS）路径可用，能拉到站点配置与选集。
- `/spider.js`（type=3 JS 源）不被 echo 运行时接受，报「源没有导出爬虫对象」
  （module 已 evaluate，但 globalThis.__JS_SPIDER__ 仍为空；`export default spider`
  与纯 `var spider` 两种形状都试过）。这是 echo 的模块加载约定问题，不是站源 bug。
- 结论：验证走 type=1 + /cms、/cms2，别再花时间调 JS 源形状（见 docs/SOP 附六）。
"""
import json
import http.server
import socketserver
import struct
import zlib
from urllib.parse import urlparse, parse_qs

PORT = 8899
BIND = "0.0.0.0"
HOST_IN_URL = "192.168.0.124"
BASE = f"http://{HOST_IN_URL}:{PORT}"

CONFIG = {
    "sites": [
        {
            "key": "mockread",
            "name": "本地阅读测试",
            "type": 1,
            "api": f"{BASE}/cms",
            "searchable": 1,
            "quickSearch": 0,
            "filter": 0,
        },
        {
            "key": "mockcomic",
            "name": "本地漫画测试",
            "type": 1,
            "api": f"{BASE}/cms2",
            "searchable": 1,
            "quickSearch": 0,
            "filter": 0,
        },
    ]
}

NOVEL = {
    "vod_id": "1",
    "vod_name": "本地测试小说",
    "vod_pic": "",
    "vod_year": "2026",
    "vod_area": "测试",
    "vod_remarks": "2 章",
    "vod_actor": "",
    "vod_director": "",
    "vod_content": "这是 B9 验收用的假书：选集地址本身就是 novel://。",
    "vod_play_from": "阅读",
    "vod_play_url": "第一章$novel://第一章正文#第二章$novel://第二章正文",
}

COMIC = {
    "vod_id": "c1",
    "vod_name": "本地测试漫画",
    "vod_pic": "",
    "vod_year": "2026",
    "vod_area": "测试",
    "vod_remarks": "2 话",
    "vod_actor": "",
    "vod_director": "",
    "vod_content": "漫画验收用假书：选集地址是 pics:// 图片列表。",
    "vod_play_from": "漫画",
    "vod_play_url": (
        f"第一话$pics://{BASE}/img/c1p1.png&&{BASE}/img/c1p2.png"
        f"#第二话$pics://{BASE}/img/c2p1.png"
    ),
}

COMIC2 = {
    "vod_id": "c3",
    "vod_name": "本地测试漫画三",
    "vod_pic": "",
    "vod_year": "2026",
    "vod_area": "测试",
    "vod_remarks": "1 话",
    "vod_actor": "",
    "vod_director": "",
    "vod_content": "第三本：用来区分「点第 N 本开了第几本」。",
    "vod_play_from": "漫画",
    "vod_play_url": f"唯一话$pics://{BASE}/img/c3p1.png",
}

BOOKS = (NOVEL, COMIC, COMIC2)

LIST_KEYS = ("vod_id", "vod_name", "vod_pic", "vod_year", "vod_area",
             "vod_remarks", "vod_actor", "vod_director", "vod_content")

# 每页一个纯色 PNG，颜色不同以便肉眼区分「第几页/第几话」
PAGE_COLORS = {
    "c1p1": (0x2B, 0x6C, 0xB0),
    "c1p2": (0x5F, 0xB8, 0x6A),
    "c2p1": (0xC2, 0x5B, 0x5B),
    "c3p1": (0x8A, 0x5C, 0xC8),
}


def _png(width, height, rgb):
    raw = b"".join(b"\x00" + bytes(rgb) * width for _ in range(height))

    def chunk(tag, data):
        body = tag + data
        return struct.pack(">I", len(data)) + body + struct.pack(">I", zlib.crc32(body) & 0xFFFFFFFF)

    ihdr = struct.pack(">IIBBBBB", width, height, 8, 2, 0, 0, 0)
    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", ihdr)
            + chunk(b"IDAT", zlib.compress(raw, 6)) + chunk(b"IEND", b""))


class Handler(http.server.BaseHTTPRequestHandler):
    def _send(self, payload, code=200):
        body = payload if isinstance(payload, bytes) else json.dumps(
            payload, ensure_ascii=False).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def _send_png(self, body):
        self.send_response(200)
        self.send_header("Content-Type", "image/png")
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        url = urlparse(self.path)
        q = parse_qs(url.query)
        if url.path in ("/api.json", "/"):
            return self._send(CONFIG)
        if url.path.startswith("/img/"):
            name = url.path[len("/img/"):].rsplit(".", 1)[0]
            if name not in PAGE_COLORS:
                return self._send({"error": "no such page"}, 404)
            return self._send_png(_png(720, 1080, PAGE_COLORS[name]))
        if url.path == "/spider.js":
            return self._send({"error": "retired"}, 404)
        if url.path == "/cms":
            ac = (q.get("ac") or [""])[0]
            if ac == "detail":
                ids = (q.get("ids") or [""])[0]
                books = [b for b in BOOKS if not ids or b["vod_id"] in ids.split(",")]
                return self._send({"list": books})
            return self._send({
                "class": [{"type_id": "1", "type_name": "图书"}],
                "list": [{k: b[k] for k in LIST_KEYS} for b in BOOKS],
            })
        if url.path == "/cms2":
            ac = (q.get("ac") or [""])[0]
            if ac == "detail":
                return self._send({"list": [COMIC]})
            return self._send({
                "class": [{"type_id": "1", "type_name": "漫画"}],
                "list": [{k: b[k] for k in LIST_KEYS} for b in BOOKS],
            })
        return self._send({"error": "not found"}, 404)

    def log_message(self, fmt, *args):
        print("%s - %s" % (self.address_string(), fmt % args))


if __name__ == "__main__":
    with socketserver.ThreadingTCPServer((BIND, PORT), Handler) as httpd:
        print(f"serving on {BASE}/api.json  (novel=/cms, comic=/cms2)")
        httpd.serve_forever()

