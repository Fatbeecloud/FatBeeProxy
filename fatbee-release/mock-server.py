#!/usr/bin/env python3
"""
只给测试用的假官网 + 假面板（不上线）。模拟器里真点“今日促销/公告”和一键升级：

  python3 fatbee-release/mock-server.py 放安装包的文件夹 [端口，默认 8765]

文件夹里放一个比手机上新的调试版安装包（同一把测试签名），名字随意，以 .apk 结尾；
脚本自动算它的 .sha256，版本文件写 versionCode 99 / versionName 9.9.9。
模拟器里打开调试版的演示页，连这个假服务器：
  adb shell am start -n com.fatbeecloud.app.debug/com.v2ray.ang.fatbee.DemoMainActivity \\
      --es mock http://10.0.2.2:8765 --ei tab 2

换场景（在电脑上 curl）：
  /_mode/notices/ok | empty | 404 | 403 | 500     今日促销/公告接口怎么回
  /_mode/notices/edit                              把第 12 条改一下（rev + 1），看“有更新”
  /_mode/sha/ok | bad | missing                    .sha256 正常 / 对不上 / 没有
  /_mode/slow/0 | 1                                下载限速（1 = 每秒约 2 MB，方便截“下载中”）
只监听本机 127.0.0.1，模拟器经 10.0.2.2 访问。
"""
import hashlib
import json
import os
import sys
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

FOLDER = os.path.abspath(sys.argv[1]) if len(sys.argv) > 1 else os.getcwd()
PORT = int(sys.argv[2]) if len(sys.argv) > 2 else 8765
BASE = f"http://10.0.2.2:{PORT}"
STATE = {"notices": "ok", "sha": "ok", "slow": "0", "rev12": 1}

NOW = int(time.time())
BODY_12 = """**本周末下单 8 折**，填促销码 `Fatbee20` 就行。

- 高端线路、标准线路都能用
- 周日 23:59 截止
  - 续费也算

> 名额有限，先到先得。

看活动详情：[官网活动页](https://fatbeecloud.com/zh/)
这个不能点：[http 链接](http://fatbeecloud.com) 和 [脚本链接](javascript:alert(1))
原样写的网页代码当文字显示：<b>不会变粗</b>
![活动海报](https://fatbeecloud.com/a.png)"""


def notices():
    rev = STATE["rev12"]
    return {
        "data": [
            {"id": 12, "title": "周末限时 8 折" + ("（已延长）" if rev > 1 else ""), "body": BODY_12, "html": "<p>不用</p>",
             "rev": rev, "published_at": NOW - 3 * 3600, "updated_at": NOW - (600 if rev > 1 else 3 * 3600)},
            {"id": 11, "title": "安卓新版 1.3.0", "body": "## 一键升级\n\n1. 点“立即升级”\n2. 下好后点“安装”\n\n登录不会丢。",
             "html": "", "rev": 1, "published_at": NOW - 2 * 86400, "updated_at": NOW - 2 * 86400},
            {"id": 10, "title": "", "body": "没有标题的一条：~~旧价格~~ *新价格*，详见 https://fatbeecloud.com/zh/download 。",
             "html": "", "rev": 1, "published_at": NOW - 40 * 86400, "updated_at": NOW - 40 * 86400},
        ],
        "platform": "android",
        "now": int(time.time()),
    }


def apk_name():
    names = sorted(n for n in os.listdir(FOLDER) if n.endswith(".apk"))
    return names[0] if names else None


class Handler(BaseHTTPRequestHandler):
    def send(self, code, body=b"", ctype="application/json", headers=None):
        self.send_response(code)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(body)))
        for k, v in (headers or {}).items():
            self.send_header(k, v)
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        path = self.path.split("?")[0]
        if path.startswith("/_mode/"):
            _, _, key, value = path.split("/", 3)
            if key == "notices" and value == "edit":
                STATE["rev12"] += 1
            else:
                STATE[key] = value
            return self.send(200, json.dumps(STATE).encode())
        if path == "/api/v1/fatbee/app-notices":
            mode = STATE["notices"]
            if mode in ("404", "403", "500"):
                return self.send(int(mode), b'{"status":"fail","message":"test"}')
            data = notices() if mode == "ok" else {"data": [], "platform": "android", "now": int(time.time())}
            return self.send(200, json.dumps(data, ensure_ascii=False).encode())
        name = apk_name()
        if path == "/downloads/android-version.json":
            if not name:
                return self.send(404)
            v = {"versionCode": 99, "versionName": "9.9.9", "url": f"{BASE}/download/android",
                 "apk": f"{BASE}/downloads/{name}",
                 "notes_zh": "1. 这是测试用的版本文件。\n2. 点“立即升级”试试。", "notes_en": "Test version file.", "force": False}
            return self.send(200, json.dumps(v, ensure_ascii=False).encode())
        if path == "/download/android":
            return self.send(302, headers={"Location": f"/downloads/{name}"})
        if name and path == f"/downloads/{name}.sha256":
            if STATE["sha"] == "missing":
                return self.send(404)
            data = open(os.path.join(FOLDER, name), "rb").read()
            digest = hashlib.sha256(data if STATE["sha"] == "ok" else data + b"x").hexdigest()
            return self.send(200, f"{digest}  {name}\n".encode(), "text/plain")
        if name and path == f"/downloads/{name}":
            data = open(os.path.join(FOLDER, name), "rb").read()
            self.send_response(200)
            self.send_header("Content-Type", "application/vnd.android.package-archive")
            self.send_header("Content-Length", str(len(data)))
            self.end_headers()
            step = 256 * 1024
            for i in range(0, len(data), step):
                self.wfile.write(data[i:i + step])
                if STATE["slow"] == "1":
                    time.sleep(0.12)
            return
        self.send(404, b"not found", "text/plain")

    def log_message(self, fmt, *args):
        sys.stderr.write("%s %s\n" % (time.strftime("%H:%M:%S"), fmt % args))


if __name__ == "__main__":
    print(f"假官网 / 假面板：http://127.0.0.1:{PORT}（模拟器里是 {BASE}），安装包文件夹 {FOLDER}")
    ThreadingHTTPServer(("127.0.0.1", PORT), Handler).serve_forever()
