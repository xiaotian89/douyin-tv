#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""抖音 TV 互动中继：短视频评论列表 + 关注作者。

独立于 followrelay 运行（8932），不重启关注采集进程；复用同一份 Cookie 与签名。
"""
import json
import os
import sys
import threading
import time
import urllib.parse
import urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

sys.path.insert(0, "/data")
import followrelay as F  # noqa: E402

PORT = int(os.environ.get("INTERACT_PORT", "8932"))
COMMENT_TTL = 45
_comment_cache = {}
_comment_lock = threading.Lock()


def log(msg):
    print("%s %s" % (time.strftime("%Y-%m-%d %H:%M:%S"), msg), flush=True)


def sign_method(params, method="GET"):
    if method == "GET":
        return F.sign(params)
    qs = urllib.parse.urlencode(params)
    ab = F.ABogus(user_agent=F.UA, fp=F.BrowserFingerprintGenerator.generate_fingerprint("Edge"))
    q2, _, _ = ab.generate_abogus(params=qs, request=method)
    return q2


def fetch_comments(aweme_id, cursor):
    key = (aweme_id, cursor)
    now = time.time()
    with _comment_lock:
        hit = _comment_cache.get(key)
        if hit and now - hit[0] < COMMENT_TTL:
            return hit[1]

    params = dict(F.BASE)
    params.update({
        "aweme_id": aweme_id,
        "cursor": cursor,
        "count": 20,
        "item_type": 0,
        "insert_ids": "",
        "whale_cut_token": "",
        "cut_version": 1,
        "rcNFunc": 1,
    })
    url = "https://www.douyin.com/aweme/v1/web/comment/list/?" + F.sign(params)
    r = F.session().get(url, timeout=20)
    body = r.text if r is not None else ""
    if not body:
        return {"ok": False, "err": "评论接口返回空包（可能被限流）"}
    try:
        j = r.json()
    except Exception:
        return {"ok": False, "err": "评论接口返回非 JSON（HTTP %s）" % getattr(r, "status_code", "?")}
    if j.get("status_code") != 0:
        return {"ok": False, "status_code": j.get("status_code"),
                "err": str(j.get("status_msg") or "评论接口失败")}
    out = []
    for c in (j.get("comments") or []):
        u = c.get("user") or {}
        out.append({
            "cid": str(c.get("cid") or ""),
            "nick": (u.get("nickname") or "").strip(),
            "text": c.get("text") or "",
            "digg": int(c.get("digg_count") or 0),
            "time": int(c.get("create_time") or 0),
            "ip": c.get("ip_label") or "",
            "reply": int(c.get("reply_comment_total") or 0),
        })
    data = {
        "ok": True,
        "aweme_id": aweme_id,
        "total": int(j.get("total") or 0),
        "cursor": int(j.get("cursor") or (cursor + len(out))),
        "has_more": bool(j.get("has_more")),
        "comments": out,
    }
    with _comment_lock:
        _comment_cache[key] = (now, data)
        if len(_comment_cache) > 300:
            for k in sorted(_comment_cache, key=lambda x: _comment_cache[x][0])[:80]:
                _comment_cache.pop(k, None)
    return data


def fetch_replies(aweme_id, comment_id, cursor):
    """二级评论（回复列表）。签名选项必须用 [0,1,8]，否则返回 200 空包。"""
    key = ("reply", aweme_id, comment_id, cursor)
    now = time.time()
    with _comment_lock:
        hit = _comment_cache.get(key)
        if hit and now - hit[0] < COMMENT_TTL:
            return hit[1]

    params = dict(F.BASE)
    params.update({
        "item_id": aweme_id,
        "comment_id": comment_id,
        "cursor": cursor,
        "count": 50,
        "item_type": 0,
    })
    qs = urllib.parse.urlencode(params)
    ab = F.ABogus(user_agent=F.UA, fp=F.BrowserFingerprintGenerator.generate_fingerprint("Edge"),
                  options=[0, 1, 8])
    signed, _, _ = ab.generate_abogus(params=qs, request="GET")
    s = F.session()
    s.headers["Referer"] = "https://www.douyin.com/video/" + aweme_id
    r = s.get("https://www.douyin.com/aweme/v1/web/comment/list/reply/?" + signed, timeout=20)
    body = r.text if r is not None else ""
    if not body:
        return {"ok": False, "err": "回复接口返回空包（可能被限流）"}
    try:
        j = r.json()
    except Exception:
        return {"ok": False, "err": "回复接口返回非 JSON（HTTP %s）" % getattr(r, "status_code", "?")}
    if j.get("status_code") != 0:
        return {"ok": False, "status_code": j.get("status_code"),
                "err": str(j.get("status_msg") or "回复接口失败")}
    out = []
    for c in (j.get("comments") or []):
        u = c.get("user") or {}
        ru = c.get("reply_to_user") or {}
        rt = c.get("reply_to_username") or ""
        if not rt and isinstance(ru, dict):
            rt = ru.get("nickname") or ""
        out.append({
            "cid": str(c.get("cid") or ""),
            "nick": (u.get("nickname") or "").strip(),
            "text": c.get("text") or "",
            "digg": int(c.get("digg_count") or 0),
            "time": int(c.get("create_time") or 0),
            "ip": c.get("ip_label") or "",
            "reply_to": rt,
        })
    data = {
        "ok": True,
        "aweme_id": aweme_id,
        "comment_id": comment_id,
        "total": int(j.get("total") or len(out)),
        "cursor": int(j.get("cursor") or (cursor + len(out))),
        "has_more": bool(j.get("has_more")),
        "replies": out,
    }
    with _comment_lock:
        _comment_cache[key] = (now, data)
        if len(_comment_cache) > 300:
            for k in sorted(_comment_cache, key=lambda x: _comment_cache[x][0])[:80]:
                _comment_cache.pop(k, None)
    return data

def resolve_uid(sec_uid):
    if not sec_uid:
        return ""
    q = {
        "device_platform": "webapp",
        "aid": "6383",
        "channel": "channel_pc_web",
        "sec_user_id": sec_uid,
        "publish_video_strategy_type": "2",
    }
    url = "https://www.douyin.com/aweme/v1/web/user/profile/other/?" + F.sign(q)
    try:
        j = F.session().get(url, timeout=15).json()
        u = j.get("user") or {}
        return str(u.get("uid") or "")
    except Exception:
        return ""


def commit_follow(user_id, sec_uid, typ):
    """由 dyposts 的已登录 Chromium 打开作者主页点一次关注/取消关注。

    裸 POST /commit/follow/user 会被 403（需要浏览器安全 SDK 生成的请求头），
    所以这里走真实浏览器点击；type=1 关注，type=0 取消关注。
    """
    try:
        typ = 1 if int(typ) else 0
    except Exception:
        typ = 1
    if not sec_uid:
        return {"ok": False, "err": "缺少作者 sec_uid"}
    action = "follow" if typ == 1 else "unfollow"
    url = ("http://192.168.2.70:8930/follow?sec=" + urllib.parse.quote(sec_uid)
           + "&action=" + action)
    try:
        r = urllib.request.urlopen(url, timeout=70)
        j = json.loads(r.read())
    except Exception as e:
        return {"ok": False, "err": "关注服务调用失败: %s" % str(e)[:100]}
    ok = bool(j.get("ok"))
    return {
        "ok": ok,
        "follow_status": (1 if ok and typ == 1 else (0 if ok else None)),
        "state": j.get("state") or "",
        "msg": "" if ok else (j.get("err") or "操作失败"),
        "err": "" if ok else (j.get("err") or "操作失败"),
        "hits": j.get("hits") or [],
    }

class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.0"

    def log_message(self, fmt, *args):
        log("HTTP " + (fmt % args))

    def _send(self, code, obj):
        body = json.dumps(obj, ensure_ascii=False).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Connection", "close")
        self.end_headers()
        try:
            self.wfile.write(body)
        except Exception:
            pass

    def do_GET(self):
        u = urllib.parse.urlparse(self.path)
        q = urllib.parse.parse_qs(u.query)
        if u.path == "/health":
            self._send(200, {"ok": True, "port": PORT})
            return
        if u.path == "/replies":
            aid = (q.get("aweme_id") or [""])[0].strip()
            cid = (q.get("comment_id") or [""])[0].strip()
            if not aid.isdigit() or not cid.isdigit():
                self._send(400, {"ok": False, "err": "bad aweme_id/comment_id"})
                return
            try:
                cur = int((q.get("cursor") or ["0"])[0] or 0)
            except Exception:
                cur = 0
            try:
                self._send(200, fetch_replies(aid, cid, cur))
            except Exception as e:
                self._send(200, {"ok": False, "err": str(e)[:160]})
            return
        if u.path == "/comments":
            aid = (q.get("aweme_id") or [""])[0].strip()
            if not aid.isdigit():
                self._send(400, {"ok": False, "err": "bad aweme_id"})
                return
            try:
                cur = int((q.get("cursor") or ["0"])[0] or 0)
            except Exception:
                cur = 0
            try:
                self._send(200, fetch_comments(aid, cur))
            except Exception as e:
                self._send(200, {"ok": False, "err": str(e)[:160]})
            return
        self._send(404, {"ok": False, "err": "not found"})

    def do_POST(self):
        u = urllib.parse.urlparse(self.path)
        if u.path != "/follow":
            self._send(404, {"ok": False, "err": "not found"})
            return
        try:
            n = int(self.headers.get("Content-Length", "0") or 0)
            raw = self.rfile.read(min(n, 65536))
            body = json.loads(raw.decode("utf-8")) if raw else {}
        except Exception:
            self._send(400, {"ok": False, "err": "bad json"})
            return
        try:
            self._send(200, commit_follow(body.get("user_id") or "", body.get("sec_user_id") or "",
                                          body.get("type", 1)))
        except Exception as e:
            self._send(200, {"ok": False, "err": str(e)[:160]})


if __name__ == "__main__":
    log("dyinteract 启动 端口=%d" % PORT)
    ThreadingHTTPServer(("0.0.0.0", PORT), Handler).serve_forever()
