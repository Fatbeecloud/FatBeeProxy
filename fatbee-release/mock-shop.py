#!/usr/bin/env python3
"""
只给测试用的假面板：购买页（不上线、不收钱）。数据是 V2rayNG/app/src/test/resources/pack-shop.json，单元测试也用同一份。

  python3 fatbee-release/mock-shop.py [端口，默认 8766]
  adb shell am start -n com.fatbeecloud.app.debug/com.v2ray.ang.fatbee.DemoMainActivity --es shop http://10.0.2.2:8766 --ei tab 2

换场景（在电脑上 curl /_mode/场景）：
  ok       和线上一样            old      旧面板：没有流量包这几个接口、没有单笔上限
  down     流量包接口出错         slow     流量包接口 8 秒才回
  upgrade  买流量包会换到更高线路   blocked  现在不能买
  ask      要订制的那栏不能直接付款  changed  下单时价格变了
只监听本机 127.0.0.1。每次下单收到的内容打印出来，方便核对。
"""
import json
import os
import sys
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

HERE = os.path.dirname(os.path.abspath(__file__))
SHOP = json.load(open(os.path.join(HERE, "../V2rayNG/app/src/test/resources/pack-shop.json"), encoding="utf-8"))
PORT = int(sys.argv[1]) if len(sys.argv) > 1 else 8766
MODE = {"now": "ok"}
BLOCKED = {"zh": "您的套餐还没到期，到期后才能买这一款。", "en": "You can buy this one after your current plan ends."}


def packs(key):
    rows = json.loads(json.dumps(SHOP[key]))
    for r in rows:
        if MODE["now"] == "upgrade":
            r["mode"] = "upgrade"
        if MODE["now"] == "blocked":
            r["blocked"] = BLOCKED
    return rows


def quote(b):
    """有线上样本就原样给；没有的照同一个单价算"""
    gb = b.get("custom_gb")
    if gb is not None:
        q = SHOP["quotes"].get(f"c{b['plan_id']}-{gb}")
        if not q:
            q = dict(SHOP["quotes"]["c40-200"], custom_gb=gb, price=gb * 125 // 2, discount=gb * 25 // 2, after_discount=gb * 50, payable=gb * 50)
    elif b["period"] == "reset_traffic":
        q = SHOP["quotes"][f"p{b['plan_id']}"]
    else:
        s, i, p = SHOP["summary"], str(b["plan_id"]), b["period"]
        pay, full = s["prices"][i]["CNY"][p], s["list_prices"][i]["CNY"][p]
        q = dict(SHOP["quotes"][f"m{i}-monthly"], period=p, price=full, discount=full - pay, after_discount=pay, payable=pay)
    q = dict(q)
    if MODE["now"] == "upgrade" and q.get("pack_mode"):
        q.update(pack_mode="upgrade", upgrade_credit=820, payable=max(0, q["after_discount"] - 820))
    if b.get("promo_code"):
        q["promo_error"] = {"code": "promo.not_found", "zh": "没有这个折扣码", "en": "This code does not exist"}
    return q


class Handler(BaseHTTPRequestHandler):
    def send(self, code, body):
        raw = json.dumps(body, ensure_ascii=False).encode()
        self.send_response(code)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(raw)))
        self.end_headers()
        self.wfile.write(raw)

    def do_GET(self):
        path, mode = self.path.split("?")[0], MODE["now"]
        if path.startswith("/_mode/"):
            MODE["now"] = path.rsplit("/", 1)[1]
            return self.send(200, MODE)
        name = path.rsplit("/", 1)[1]
        if name in ("data-packs", "custom-packs"):
            if mode == "old":
                return self.send(404, {"message": "Not Found"})
            if mode == "down":
                return self.send(500, {"message": "Server Error"})
            if mode == "slow":
                time.sleep(8)
            return self.send(200, {"data": packs(name.replace("-", "_"))})
        if name == "buy-page":
            page = json.loads(json.dumps(SHOP["buy_page"]))
            page["fresh"]["own_block"] = mode == "ask"
            if mode == "old":
                page = {k: page[k] for k in ("tiers", "popular_plan_id", "banner", "method_notes")}
            return self.send(200, {"data": page})
        if name == "summary":
            s = dict(SHOP["summary"])
            if mode == "old":
                s.pop("list_prices"), s.pop("specials")
            return self.send(200, {"data": s})
        if name == "fetch":
            return self.send(200, {"data": [{k: v for k, v in p.items() if mode != "old" or k != "bonus_gb"} for p in SHOP["plans"]]})
        if name == "getPaymentMethod":
            return self.send(200, {"data": [{k: v for k, v in m.items() if mode != "old" or k != "max_amount"} for m in SHOP["methods"]]})
        self.send(404, {"message": "Not Found"})

    def do_POST(self):
        b = json.loads(self.rfile.read(int(self.headers.get("Content-Length") or 0)) or b"{}")
        name = self.path.split("?")[0].rsplit("/", 1)[1]
        if name not in ("quote", "order"):
            return self.send(404, {"message": "Not Found"})
        q = quote(b)
        if name == "quote":
            return self.send(200, {"data": q})
        print("下单", json.dumps(b, ensure_ascii=False), flush=True)
        # 和真面板一样核对：自选流量要传那一栏自己的编号；看到的金额、送的流量对不上就拒绝
        if b.get("custom_gb") is not None and b["plan_id"] != 40:
            return self.send(422, {"status": "fail", "code": "order.custom_off", "message": "自选流量暂时不能买"})
        if MODE["now"] == "changed" or b["expect_payable"] != q["payable"] or b.get("expect_bonus", 0) != (q.get("bonus_gb") or 0):
            return self.send(409, {"status": "fail", "code": "order.price_changed", "message": "价格刚刚变了，请核对后再付款", "quote": q})
        self.send(200, {"data": {"trade_no": "2026122912345678", "currency": "CNY", "status": 0, "paid": False, "payable": q["payable"], "checkout": True, "stripe": False}})

    def log_message(self, fmt, *args):
        sys.stderr.write("%s %s\n" % (time.strftime("%H:%M:%S"), fmt % args))


if __name__ == "__main__":
    print(f"假面板（购买页）：http://127.0.0.1:{PORT}（模拟器里是 http://10.0.2.2:{PORT}）", flush=True)
    ThreadingHTTPServer(("127.0.0.1", PORT), Handler).serve_forever()
