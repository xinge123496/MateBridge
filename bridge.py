"""Encrypted mobile access to the paired Mac's local chats."""
import chats
from contextlib import contextmanager
import base64
import collections
import concurrent.futures
import fcntl
import hashlib
import json
import os
import re
import secrets
import subprocess
import threading
import time
import uuid
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

from cryptography.hazmat.primitives.ciphers.aead import AESGCM
import qrcode

from paths import ROOT, DATA, desktop

CACHE = ROOT / "toolchain"
gate = threading.Lock()
seen = {}
class Reader:
    def __init__(self):
        self.process = subprocess.Popen([desktop()[1], "app-server", "--stdio"], stdin=subprocess.PIPE,
                                        stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, cwd=ROOT)
        self.pending = {}
        threading.Thread(target=self.drain, daemon=True).start()
        self.call("initialize", {"clientInfo": {"name": "matebridge", "version": "1"},
                                 "capabilities": {"experimentalApi": True}})
        self.write({"method": "initialized"})

    @classmethod
    @contextmanager
    def temporary_session(cls):
        session = cls()
        try:
            yield session
        finally:
            # The desktop can acquire the writer only after the preparer exits.
            process = session.process
            process.stdin.close()
            try:
                process.wait(timeout=3)
            except subprocess.TimeoutExpired:
                process.kill()
                process.wait()

    def write(self, obj):
        self.process.stdin.write(json.dumps(obj).encode() + b"\n")
        self.process.stdin.flush()

    def drain(self):
        for line in self.process.stdout:
            msg = json.loads(line)
            future = self.pending.get(msg.get("id"))
            if future and not future.done():
                future.set_result(msg)

    def call(self, method, params):
        number = secrets.randbits(30)
        future = self.pending[number] = concurrent.futures.Future()
        try:
            self.write({"id": number, "method": method, "params": params})
            result = future.result(timeout=12)
            if "error" in result:
                raise RuntimeError(result["error"].get("message", "Codex 读取失败"))
            return result["result"]
        finally:
            self.pending.pop(number, None)

class Handler(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def do_GET(self):
        apk = ROOT / "Mac对话.apk"
        if self.path != "/MacChat.apk" or not apk.is_file():
            self.send_error(404)
            return
        body = apk.read_bytes()
        self.send_response(200)
        self.send_header("Content-Type", "application/vnd.android.package-archive")
        self.send_header("Content-Disposition", 'attachment; filename="MacChat.apk"')
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_POST(self):
        # The tunnel only receives encrypted bodies. Bind each answer to its request.
        try:
            size = int(self.headers.get("Content-Length", 0))
            if self.path != "/message" or not 32 <= size <= 1048576:
                raise ValueError()
            packet = base64.b64decode(self.rfile.read(size), validate=True)
            nonce = packet[:12]
            req = json.loads(cipher.decrypt(nonce, packet[12:], b"phone"))
            now = time.time()
            if abs(now - req["time"]) > 120:
                raise ValueError()
        except Exception:
            self.send_error(403)
            return
        with gate:
            for old in [n for n, expiry in seen.items() if expiry < now]:
                del seen[old]
            if nonce in seen:
                self.send_error(403)
                return
            seen[nonce] = now + 245
            try:
                data = chats.handle(req, reader)
            except ValueError as e:
                data = {"error": str(e)}
            except Exception as e:
                print("Mac 端错误", str(e)[:220], flush=True)
                data = {"error": "Mac 暂时无法读取 Codex 对话", "retryable": True}
        reply_nonce = secrets.token_bytes(12)
        body = base64.b64encode(reply_nonce + cipher.encrypt(reply_nonce, json.dumps(data,ensure_ascii=False).encode(), b"mac" + nonce))
        self.send_response(200)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        self.wfile.write(body)


if __name__ == "__main__":
    import signal
    def stop(signum, frame):
        raise SystemExit(0)
    signal.signal(signal.SIGTERM, stop)
    os.umask(0o077)
    private = DATA / ".pairing"
    private.mkdir(mode=0o700, exist_ok=True)
    lock_file = (private / "host.lock").open("w")
    try:
        fcntl.flock(lock_file, fcntl.LOCK_EX | fcntl.LOCK_NB)
    except BlockingIOError:
        subprocess.run(["open", str(private / "配对.html")])
        raise SystemExit(0)
    key_path = private / "device.key"
    if not key_path.exists():
        temp = private / "device.key.tmp"
        temp.write_bytes(secrets.token_bytes(32))
        temp.replace(key_path)
    key = key_path.read_bytes()
    cipher = AESGCM(key)
    reader = Reader()
    server = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
    tunnel = subprocess.Popen([CACHE / "cloudflared", "tunnel", "--no-autoupdate", "--protocol", "http2",
                               "--url", "http://127.0.0.1:" + str(server.server_port)],
                              stderr=subprocess.PIPE, text=True)
    try:
        for line in tunnel.stderr:
            if "ERR" in line or "failed to request" in line.lower():
                print("外网连接：" + line.strip()[:400], flush=True)
            url = re.search(r"https://[a-z0-9-]+\.trycloudflare\.com", line)
            if url:
                pair = url[0] + "#" + base64.urlsafe_b64encode(key).decode()
                private = DATA / ".pairing"
                private.mkdir(mode=0o700, exist_ok=True)
                (private / "pair.txt").write_text(pair)
                qrcode.make(pair).save(private / "pair.png")
                qrcode.make(url[0] + "/MacChat.apk").save(private / "download.png")
                page = private / "配对.html"
                page.write_text(f"""<!doctype html><meta charset=utf-8><title>Mac 对话配对</title>
<meta name=viewport content="width=device-width,initial-scale=1"><style>
body{{font:18px system-ui;max-width:820px;margin:5vh auto;padding:20px;background:#f5f8f6;color:#18332b}}
main{{display:flex;gap:32px;flex-wrap:wrap}}section{{max-width:340px}}img{{width:240px;display:block}}
a{{color:#176344}}details{{margin-top:24px;overflow-wrap:anywhere}}</style>
<h1>Mac 对话</h1><main><section><h2>1　安装或更新</h2>
<p>用手机扫码下载 APK，在卓易通内覆盖安装。</p><img src="download.png"><a href="{url[0]}/MacChat.apk">下载安卓安装包</a></section>
<section><h2>2　连接这台 Mac</h2><p>在 App 内选择「扫码连接」或「更新连接地址」，扫下方二维码。配对后可查看和回复此 Mac 的本地聊天。</p><img src="pair.png">
<details><summary>复制配对码</summary><p>{pair}</p></details></section></main>
<p>重新打开手机 App 会沿用上次连接。Mac 重启后若网址变化，请更新连接地址。配对码仅供你自己的手机使用。</p>""")
                if "--open" in __import__("sys").argv:
                    subprocess.run(["open", str(page)])
                print("配对码已就绪。", flush=True)
                def monitor():
                    collections.deque(tunnel.stderr,maxlen=0)
                    server.shutdown()
                threading.Thread(target=monitor,daemon=True).start()
                server.serve_forever()
                break
        else:
            raise SystemExit("未能建立外网连接")
    finally:
        tunnel.terminate()
        reader.process.terminate()
        server.server_close()
