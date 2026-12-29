"""本地最小站源，用于验证「播放页返回 novel:// 自动进阅读器」（B9）。

跑法：python tools\mock-reading-source.py
然后手机访问 http://192.168.0.124:8899/api.json 作为站源配置地址。

现状（2026-12-29）：
- `/cms`（type=1 JSON-CMS）路径可用，能拉到站点配置与选集。
- `/spider.js`（type=3 JS 源）不被 echo 运行时接受，报「源没有导出爬虫对象」
  （module 已 evaluate，但 globalThis.__JS_SPIDER__ 仍为空；`export default spider`
  与纯 `var spider` 两种形状都试过）。这是 echo 的模块加载约定问题，不是站源 bug。
- 结论：下次验证走 type=1 + /cms，别再花时间调 JS 源形状（见 docs/SOP 附六）。
"""
import json
import http.server
import socketserver
from urllib.parse import urlparse, parse_qs

PORT = 8899
BIND = "0.0.0.0"
HOST_IN_URL = "192.168.0.124"

CONFIG = {
    "sites": [
        {
            "key": "mockread",
            "name": "本地阅读测试",
            "type": 1,
            "api": f"http://{HOST_IN_URL}:{PORT}/cms",
            "searchable": 1,
            "quickSearch": 0,
            "filter": 0,
        }
    ]
}

VOD = {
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


def list_item():
    return {k: VOD[k] for k in ("vod_id", "vod_name", "vod_pic", "vod_year",
                                 "vod_area", "vod_remarks", "vod_actor",
                                 "vod_director", "vod_content")}


# 同端口再挂一个最小 JS 站源（type=3），方便老配置直接指向它。
SPIDER_JS = r"""
var rule = {
    title: '本地阅读测试',
    host: 'http://192.168.0.124:8899',
    homeUrl: '/cms?ac=list',
    url: '/cms?ac=detail&ids=fyid',
    searchUrl: '/cms?ac=detail&wd=**',
};
var spider = {
    init: function (cfg) { return true; },
    home: function (filter) {
        return {
            class: [{ type_id: '1', type_name: '图书' }],
            list: [{
                vod_id: '1', vod_name: '本地测试小说', vod_pic: '',
                vod_remarks: '2 章',
            }],
        };
    },
    homeVod: function () { return spider.home(); },
    category: function (tid, pg, filter, extend) { return spider.home(); },
    detail: function (id) {
        return {
            list: [{
                vod_id: '1', vod_name: '本地测试小说', vod_pic: '',
                vod_year: '2026', vod_area: '测试', vod_remarks: '2 章',
                vod_content: 'B9 验收用假书：选集地址本身就是 novel://。',
                vod_play_from: '阅读',
                vod_play_url: '第一章$novel://第一章正文#第二章$novel://第二章正文',
            }],
        };
    },
    search: function (wd, quick, pg) { return spider.home(); },
    play: function (flag, id) { return { url: id, header: {} }; },
};
export default spider;
"""


class Handler(http.server.BaseHTTPRequestHandler):
    def _send(self, payload, code=200):
        body = payload if isinstance(payload, bytes) else json.dumps(
            payload, ensure_ascii=False).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        url = urlparse(self.path)
        q = parse_qs(url.query)
        if url.path in ("/api.json", "/"):
            return self._send(CONFIG)
        if url.path == "/spider.js":
            body = SPIDER_JS.encode("utf-8")
            self.send_response(200)
            self.send_header("Content-Type", "application/javascript; charset=utf-8")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)
            return
        if url.path == "/cms":
            ac = (q.get("ac") or [""])[0]
            if ac == "detail":
                return self._send({"list": [VOD]})
            return self._send({
                "class": [{"type_id": "1", "type_name": "图书"}],
                "list": [list_item()],
            })
        return self._send({"error": "not found"}, 404)

    def log_message(self, fmt, *args):
        print("%s - %s" % (self.address_string(), fmt % args))


if __name__ == "__main__":
    with socketserver.ThreadingTCPServer((BIND, PORT), Handler) as httpd:
        print(f"serving on http://{HOST_IN_URL}:{PORT}/api.json")
        httpd.serve_forever()
