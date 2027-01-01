#!/usr/bin/env python3
"""
只给测试用的假官网 + 假面板（不上线）。模拟器里真点“今日促销/公告”、“我的背包/返佣”和一键升级：

  python3 fatbee-release/mock-server.py 放安装包的文件夹 [端口，默认 8765]

文件夹里放一个比手机上新的调试版安装包（同一把测试签名），名字随意，以 .apk 结尾；
脚本自动算它的 .sha256，版本文件写 versionCode 99 / versionName 9.9.9。
模拟器里打开调试版的演示页，连这个假服务器：
  adb shell am start -n com.fatbeecloud.app.debug/com.v2ray.ang.fatbee.DemoMainActivity \\
      --es mock http://10.0.2.2:8765 --ei tab 2

换场景（在电脑上 curl）：
  /_mode/notices/ok | empty | 404 | 403 | 500     今日促销/公告接口怎么回
  /_mode/notices/edit                              把第 12 条改一下（rev + 1），看“有更新”
  /_mode/gifts/ok | low | wait | renew | extend | none | 404 | 500   流量重置卡怎么回
  /_mode/redeem/ok | changed | no_gain | cycle | error | lost         点“确认使用”怎么回（lost = 用掉了但回 502）
  /_mode/left/2                                    还剩几张（顺便把“没看过”的数字放回来）
  /_mode/show/on | off | auto                      app-config 的 gifts.show
  /_mode/invite/on | off | auto                    app-config 的 invite.show（首页的“邀请返利”按钮也跟着）
  /_mode/backpack/on | off | auto                  “我的背包”总开关；auto = 旧面板，不说
  /_mode/codes/0 | 1 …                             有几个推荐码；满 2 个再生成就说到上限
  /_mode/single/0 | 1                              每人一个推广链接
  /_mode/signup/none | on | off | bad              公开设置里的 app_signup：没有 / 改了字 / 不显示 / 网址写错
  /_mode/buy/none | on                            公开设置里的 app_buy：没有 / 改了字和网址
  /_mode/topup/none | on                          公开设置里的 app_topup：没有 / 改了字和网址
  /_mode/plan/ok | expired | nodata | trial | banned   订阅信息：正常 / 到期 / 流量用完 / 试用 / 被封
  /_mode/sha/ok | bad | missing                    .sha256 正常 / 对不上 / 没有
  /_mode/slow/0 | 1                                下载限速（1 = 每秒约 2 MB，方便截“下载中”）
登录（账号随意，密码填 wrong 就说密码错）、订阅信息、线路也有假的：开过一次演示页（--es mock）再打开登录页就连它（调试版）。
线路是两条指向电脑本机 18081、18082 端口的 SOCKS，要真连得上就在电脑上开这两个端口。
只监听本机 127.0.0.1，模拟器经 10.0.2.2 访问。
"""
import base64
import hashlib
import json
import os
import sys
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs

FOLDER = os.path.abspath(sys.argv[1]) if len(sys.argv) > 1 else os.getcwd()
PORT = int(sys.argv[2]) if len(sys.argv) > 2 else 8765
BASE = f"http://10.0.2.2:{PORT}"
STATE = {"notices": "ok", "sha": "ok", "slow": "0", "rev12": 1,
         "gifts": "ok", "redeem": "ok", "left": "2", "seen": "0", "show": "auto", "invite": "auto", "backpack": "auto", "codes": "0", "single": "0", "signup": "none", "buy": "none", "topup": "none", "plan": "ok"}

SIGNUP = {
    "on": {"show": True, "text_zh": "去官网开通账号（测试）", "text_en": "Get an account (test)", "label": "fatbeecloud.com/test", "url_zh": "https://fatbeecloud.com/zh/", "url_en": "https://fatbeecloud.com/", "note_zh": "后台写的说明（测试）", "note_en": "Note from the panel (test)"},
    "off": {"show": False, "text_zh": "", "text_en": "", "label": "", "url_zh": "", "url_en": ""},
    "bad": {"show": True, "text_zh": "", "text_en": "", "label": "", "url_zh": "https://fatbeecloud.com.example.com/", "url_en": "https://fatbeecloud.com.example.com/"},
}
BUY = {"text_zh": "去官网看看（测试）", "text_en": "See plans (test)", "url_zh": "https://fatbeecloud.com/zh/plans", "url_en": ""}
TOPUP = {"title_zh": "充值（测试）", "title_en": "", "text_zh": "后台写的充值说明（测试）", "text_en": "", "button_zh": "去充值（测试）", "button_en": "", "url_zh": "https://fatbeecloud.com/zh/", "url_en": ""}
LINES = "".join(f"socks://Og==@10.0.2.2:{port}#{name}\n" for port, name in ((18081, "TEST-A"), (18082, "TEST-B")))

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


def gift():
    mode, left = STATE["gifts"], int(STATE["left"])
    if mode == "none" or left < 1:
        return None
    return {
        "id": 7, "name": {"zh": "流量重置卡", "en": "Data reset card"}, "reset": True, "description": {"zh": "", "en": ""},
        "expires_on": "2028-12-23", "used": 41 * 1024 ** 3, "needs_renew": mode == "renew",
        "wait": "还要等 3 天，12 月 30 日可以用（测试）" if mode == "wait" else None,
        "total": 2, "left": left, "low": mode == "low", "extend_days": 10 if mode == "extend" else 0, "home": "both",
    }


def redeem(body):
    mode = STATE["redeem"]
    if mode in ("ok", "lost") and body.get("left") == STATE["left"] and gift():
        STATE["left"] = str(int(STATE["left"]) - 1)
        return (200, {"data": True}) if mode == "ok" else (502, None)
    code = mode if mode not in ("ok", "lost") else "changed"
    return (409 if code in ("changed", "cycle") else 400), {"status": "fail", "code": "gift." + code, "message": "test"}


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

    def send_json(self, code, data):
        self.send(code, json.dumps(data, ensure_ascii=False).encode())

    def do_POST(self):
        text = self.rfile.read(int(self.headers.get("Content-Length") or 0)).decode()
        body = {k: v[0] for k, v in parse_qs(text).items()}
        if self.path == "/api/v1/passport/auth/login":
            if body.get("password") == "wrong":
                return self.send_json(400, {"status": "fail", "message": "邮箱或密码错误（测试）"})
            return self.send_json(200, {"status": "success", "data": {"auth_data": "Bearer demo", "is_admin": False}})
        if self.path == "/api/v1/fatbee/gift-offer/seen":
            ok = body.get("left") == STATE["left"]
            if ok:
                STATE["seen"] = "1"
            return self.send_json(200, {"data": ok})
        if self.path == "/api/v1/fatbee/gift-offer/redeem":
            return self.send_json(*redeem(body))
        self.send(404)

    def do_GET(self):
        path = self.path.split("?")[0]
        if path.startswith("/_mode/"):
            _, _, key, value = path.split("/", 3)
            if key == "notices" and value == "edit":
                STATE["rev12"] += 1
            else:
                STATE[key] = value
                if key == "left":
                    STATE["seen"] = "0"
            return self.send(200, json.dumps(STATE).encode())
        if path == "/api/v1/fatbee/app-notices":
            mode = STATE["notices"]
            if mode in ("404", "403", "500"):
                return self.send(int(mode), b'{"status":"fail","message":"test"}')
            data = notices() if mode == "ok" else {"data": [], "platform": "android", "now": int(time.time())}
            return self.send(200, json.dumps(data, ensure_ascii=False).encode())
        if path == "/api/v1/fatbee/gift-offer":
            if STATE["gifts"] in ("404", "500"):
                return self.send(int(STATE["gifts"]), b'{"message":"test"}')
            extra = {} if STATE["backpack"] == "auto" else {"backpack": STATE["backpack"] == "on"}
            return self.send_json(200, {"data": gift(), **extra})
        if path == "/api/v1/guest/comm/config":
            extra = {"app_signup": SIGNUP[STATE["signup"]]} if STATE["signup"] in SIGNUP else {}
            if STATE["buy"] == "on":
                extra["app_buy"] = BUY
            if STATE["topup"] == "on":
                extra["app_topup"] = TOPUP
            return self.send_json(200, {"status": "success", "data": {"tos_url": None, **extra}})
        if path == "/api/v1/user/getSubscribe":
            gb, plan = 1024 ** 3, STATE["plan"]
            return self.send_json(200, {"status": "success", "data": {
                "subscribe_url": f"{BASE}/sub", "email": "demo@example.com", "token": "demo", "plan_id": 1, "plan": {"name": "测试套餐", "group_id": 1},
                "u": 4 * gb, "d": (96 if plan == "nodata" else 34) * gb, "transfer_enable": 100 * gb,
                "expired_at": NOW - 86400 if plan == "expired" else NOW + 19 * 86400, "reset_day": 12,
                "subscription_status": {"expired": "expired", "nodata": "exhausted", "banned": "banned"}.get(plan, "active"), "banned": plan == "banned", "packs": {"addon": None, "trial": plan == "trial"}}})
        if path == "/api/v1/user/server/locked":
            return self.send_json(200, {"data": [{"name": "LOCKED-C", "type": "vless"}]})
        if path == "/sub":
            return self.send(200, base64.b64encode(LINES.encode()), "text/plain")
        if path == "/api/v1/user/info":
            info = {"email": "demo@example.com"}
            if gift() and STATE["gifts"] in ("ok", "low", "extend") and STATE["seen"] == "0":
                info["backpack_new"] = int(STATE["left"])
            return self.send_json(200, {"status": "success", "data": info})
        if path == "/api/v1/user/invite/save":
            if int(STATE["codes"]) >= 2 or STATE["single"] == "1":
                return self.send_json(400, {"status": "fail", "message": "已达到创建数量上限（测试）"})
            STATE["codes"] = str(int(STATE["codes"]) + 1)
            return self.send_json(200, {"status": "success", "data": True})
        if path == "/api/v1/user/invite/fetch":
            count = 1 if STATE["single"] == "1" else int(STATE["codes"])
            codes = [{"code": f"TestCd{i:02d}", "pv": i, "status": 0, "created_at": NOW} for i in range(1, count + 1)]
            return self.send_json(200, {"status": "success", "data": {"codes": codes, "stat": [3, 12050, 990, 15, 9900]}})
        if path == "/api/v1/user/comm/config":
            return self.send_json(200, {"status": "success", "data": {
                "invite_single_link": int(STATE["single"]), "commission_confirm_days": 3, "commission_distribution_enable": 0,
                "commission_rules": {"zh": "测试规则第一行\n第二行", "en": "Test rules"}}})
        if path == "/api/v1/fatbee/app-config":
            rule = {}
            for code, field, key in (("gifts", "show", "show"), ("gifts", "backpack", "backpack"), ("invite", "show", "invite")):
                if STATE[key] != "auto":
                    rule.setdefault(code, {})[field] = STATE[key] == "on"
            return self.send_json(200, {"data": {"features": rule, "texts": {}}, "platform": "android"})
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
