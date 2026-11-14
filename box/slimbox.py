#!/usr/bin/env python3
"""
SlimBox: SlimTV para cualquier televisión, en una caja externa (Raspberry Pi u otra placa Linux).

Un solo proceso, sin dependencias fuera de Python 3.9+:
  * Sirve el inicio de la TV (box/tv/index.html), que muestra Chromium en modo kiosko.
  * Sirve el MISMO control remoto del celular que el launcher de Android
    (launcher/res/raw/remote.html, sin cambios) y su API, con la misma vinculación y las mismas
    firmas HMAC: el panel no sabe si habla con una Android TV o con esta caja.
  * Manda teclas por /dev/uinput (teclado virtual: sirve en cualquier app) o, si no hay, por el
    protocolo de depuración de Chromium (solo dentro del navegador).
  * Abre "apps", que aquí son páginas web (YouTube TV, Pluto TV, Netflix…) o programas (Kodi).
  * Apaga y enciende la TV por HDMI-CEC cuando la TV lo soporta (cec-ctl).

Uso:  python3 slimbox.py [--port 8765] [--state ~/.config/slimbox] [--apps apps.json]
"""
import argparse
import base64
import fcntl
import gzip
import hashlib
import hmac
import ipaddress
import json
import os
import re
import secrets
import shutil
import socket
import struct
import subprocess
import sys
import threading
import time
import urllib.parse
import urllib.request
import zlib
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

import qr

HERE = os.path.dirname(os.path.abspath(__file__))
REMOTE_HTML = os.path.join(HERE, "..", "launcher", "res", "raw", "remote.html")
TV_HTML = os.path.join(HERE, "tv", "index.html")

PAIR_S, SKEW_MS, MAX_BODY = 180, 90_000, 16 * 1024
PKG_RE = re.compile(r"[A-Za-z0-9_.]{1,200}")
HOST_RE = re.compile(r"(\d{1,3}\.){3}\d{1,3}(:\d+)?|localhost(:\d+)?|\[[0-9a-fA-F:.%]+\](:\d+)?")
CSP = ("default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src 'self' blob: data:; "
       "connect-src 'self'; manifest-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'")


def log(*a):
    print(time.strftime("%H:%M:%S"), *a, file=sys.stderr, flush=True)


def now_ms():
    return int(time.time() * 1000)


# --------------------------------------------------------------------------------------------
# Estado guardado (equivale a las SharedPreferences del launcher)
# --------------------------------------------------------------------------------------------

class Store:
    def __init__(self, path, default):
        self.path, self.lock = path, threading.Lock()
        try:
            with open(path, encoding="utf-8") as f:
                self.data = json.load(f)
        except (OSError, ValueError):
            self.data = default

    def save(self):
        tmp = self.path + ".tmp"
        with open(tmp, "w", encoding="utf-8") as f:
            json.dump(self.data, f, ensure_ascii=False, indent=1)
        os.chmod(tmp, 0o600)
        os.replace(tmp, self.path)


# --------------------------------------------------------------------------------------------
# Teclado virtual por /dev/uinput (sirve en Chromium, Kodi o lo que esté en pantalla)
# --------------------------------------------------------------------------------------------

LINUX_KEYS = {
    "up": 103, "down": 108, "left": 105, "right": 106, "ok": 28, "enter": 28, "back": 1, "menu": 127,
    "playpause": 164, "next": 163, "prev": 165, "rewind": 168, "forward": 208, "del": 14, "info": 358,
    "guide": 365, "chup": 104, "chdown": 109, "search": 217, "home": 172,
}
# Teclado US: carácter -> (tecla, shift). Lo que no esté aquí (ñ, acentos) va por Chromium.
_US = {}
for _i, _c in enumerate("1234567890"):
    _US[_c] = (2 + _i, False)
for _i, _c in enumerate("!@#$%^&*()"):
    _US[_c] = (2 + _i, True)
for _row, _start in (("qwertyuiop", 16), ("asdfghjkl", 30), ("zxcvbnm", 44)):
    for _i, _c in enumerate(_row):
        _US[_c] = (_start + _i, False)
        _US[_c.upper()] = (_start + _i, True)
_US.update({" ": (57, False), "-": (12, False), "_": (12, True), "=": (13, False), "+": (13, True),
            "[": (26, False), "{": (26, True), "]": (27, False), "}": (27, True), ";": (39, False), ":": (39, True),
            "'": (40, False), '"': (40, True), ",": (51, False), "<": (51, True), ".": (52, False), ">": (52, True),
            "/": (53, False), "?": (53, True), "\\": (43, False), "|": (43, True), "`": (41, False), "~": (41, True),
            "\n": (28, False)})


class Uinput:
    UI_SET_EVBIT, UI_SET_KEYBIT, UI_DEV_CREATE = 0x40045564, 0x40045565, 0x5501
    EV_SYN, EV_KEY = 0, 1

    def __init__(self):
        self.fd, self.detail, self.lock = None, "", threading.Lock()
        try:
            fd = os.open("/dev/uinput", os.O_WRONLY | os.O_NONBLOCK)
        except OSError as e:
            self.detail = "Sin /dev/uinput (%s): corre box/setup.sh." % e.strerror
            return
        fcntl.ioctl(fd, self.UI_SET_EVBIT, self.EV_KEY)
        fcntl.ioctl(fd, self.UI_SET_EVBIT, self.EV_SYN)
        for code in range(1, 368):
            fcntl.ioctl(fd, self.UI_SET_KEYBIT, code)
        # struct uinput_user_dev: nombre[80], id (bus, vendor, product, version), ff_effects_max, 4×abs[64]
        dev = struct.pack("80sHHHHi", b"SlimBox remote", 0x06, 0x534C, 0x4258, 1, 0) + b"\0" * (4 * 64 * 4)
        os.write(fd, dev)
        fcntl.ioctl(fd, self.UI_DEV_CREATE)
        self.fd = fd
        time.sleep(0.2)  # el compositor tarda un momento en ver el teclado nuevo

    def _emit(self, typ, code, value):
        os.write(self.fd, struct.pack("@llHHi", 0, 0, typ, code, value))

    def tap(self, code, shift=False, hold=0.0):
        if self.fd is None:
            return False
        with self.lock:
            if shift:
                self._emit(self.EV_KEY, 42, 1)
            self._emit(self.EV_KEY, code, 1)
            self._emit(self.EV_SYN, 0, 0)
            if hold:
                time.sleep(hold)
            self._emit(self.EV_KEY, code, 0)
            if shift:
                self._emit(self.EV_KEY, 42, 0)
            self._emit(self.EV_SYN, 0, 0)
        return True


# --------------------------------------------------------------------------------------------
# Chromium por su protocolo de depuración (solo escucha en 127.0.0.1): abrir páginas, saber qué
# se ve y escribir texto con acentos. Cliente WebSocket mínimo para no depender de nada.
# --------------------------------------------------------------------------------------------

CDP_KEYS = {  # nombre -> (key, code, windowsVirtualKeyCode)
    "up": ("ArrowUp", "ArrowUp", 38), "down": ("ArrowDown", "ArrowDown", 40), "left": ("ArrowLeft", "ArrowLeft", 37),
    "right": ("ArrowRight", "ArrowRight", 39), "ok": ("Enter", "Enter", 13), "enter": ("Enter", "Enter", 13),
    "back": ("Escape", "Escape", 27), "del": ("Backspace", "Backspace", 8), "playpause": ("MediaPlayPause", "MediaPlayPause", 179),
    "next": ("MediaTrackNext", "MediaTrackNext", 176), "prev": ("MediaTrackPrevious", "MediaTrackPrevious", 177),
    "chup": ("PageUp", "PageUp", 33), "chdown": ("PageDown", "PageDown", 34), "menu": ("ContextMenu", "ContextMenu", 93),
}


class Cdp:
    def __init__(self, port):
        self.port, self.sock, self.target, self.seq = port, None, None, 0
        self.lock = threading.Lock()

    def available(self):
        return self._targets() is not None

    def _targets(self):
        try:
            with urllib.request.urlopen("http://127.0.0.1:%d/json/list" % self.port, timeout=1.5) as r:
                return [t for t in json.load(r) if t.get("type") == "page"]
        except (OSError, ValueError):
            return None

    def _connect(self):
        targets = self._targets()
        if not targets:
            raise OSError("chromium no responde")
        self.target = targets[0]
        u = urllib.parse.urlparse(self.target["webSocketDebuggerUrl"])
        s = socket.create_connection((u.hostname, u.port), timeout=3)
        key = base64.b64encode(os.urandom(16)).decode()
        s.sendall(("GET %s HTTP/1.1\r\nHost: %s:%d\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
                   "Sec-WebSocket-Key: %s\r\nSec-WebSocket-Version: 13\r\n\r\n" % (u.path, u.hostname, u.port, key)).encode())
        head = b""
        while b"\r\n\r\n" not in head:
            chunk = s.recv(1024)
            if not chunk:
                raise OSError("handshake")
            head += chunk
        if b" 101 " not in head.split(b"\r\n", 1)[0]:
            raise OSError("handshake rechazado")
        self.sock = s

    def _send(self, text):
        data = text.encode()
        mask = os.urandom(4)
        n = len(data)
        hdr = bytes([0x81]) + (bytes([0x80 | n]) if n < 126 else bytes([0x80 | 126]) + struct.pack(">H", n)
                               if n < 65536 else bytes([0x80 | 127]) + struct.pack(">Q", n))
        self.sock.sendall(hdr + mask + bytes(b ^ mask[i % 4] for i, b in enumerate(data)))

    def _recv_exact(self, n):
        buf = b""
        while len(buf) < n:
            chunk = self.sock.recv(n - len(buf))
            if not chunk:
                raise OSError("cerrado")
            buf += chunk
        return buf

    def _recv(self):
        msg = b""
        while True:
            b0, b1 = self._recv_exact(2)
            n = b1 & 0x7F
            if n == 126:
                n = struct.unpack(">H", self._recv_exact(2))[0]
            elif n == 127:
                n = struct.unpack(">Q", self._recv_exact(8))[0]
            payload = self._recv_exact(n)
            op = b0 & 0x0F
            if op == 8:
                raise OSError("cerrado")
            if op == 9:
                continue
            msg += payload
            if b0 & 0x80:
                return msg.decode("utf-8", "replace")

    def call(self, method, params=None):
        with self.lock:
            for attempt in (0, 1):
                try:
                    if self.sock is None:
                        self._connect()
                    self.seq += 1
                    self._send(json.dumps({"id": self.seq, "method": method, "params": params or {}}))
                    while True:
                        m = json.loads(self._recv())
                        if m.get("id") == self.seq:
                            if "error" in m:
                                raise OSError(m["error"].get("message", "error"))
                            return m.get("result", {})
                except (OSError, ValueError):
                    if self.sock:
                        self.sock.close()
                    self.sock = None
                    if attempt:
                        return None
        return None

    def url(self):
        r = self.call("Runtime.evaluate", {"expression": "location.href", "returnByValue": True})
        return r and r.get("result", {}).get("value")

    def navigate(self, url, ua=None):
        if ua is not None:  # algunas apps (YouTube TV) solo abren con el agente de una TV
            self.call("Emulation.setUserAgentOverride", {"userAgent": ua})
        return self.call("Page.navigate", {"url": url}) is not None

    def close_other_tabs(self):
        targets = self._targets() or []
        for t in targets[1:]:
            try:
                urllib.request.urlopen("http://127.0.0.1:%d/json/close/%s" % (self.port, t["id"]), timeout=1.5).close()
            except OSError:
                pass

    def key(self, name, long=False):
        k = CDP_KEYS.get(name)
        if not k:
            return False
        base = {"key": k[0], "code": k[1], "windowsVirtualKeyCode": k[2], "nativeVirtualKeyCode": k[2]}
        down = dict(base, type="keyDown", **({"text": "\r"} if k[0] == "Enter" else {}))
        if self.call("Input.dispatchKeyEvent", down) is None:
            return False
        if long:
            time.sleep(0.6)
        self.call("Input.dispatchKeyEvent", dict(base, type="keyUp"))
        return True

    def insert_text(self, text):
        return self.call("Input.insertText", {"text": text}) is not None


# --------------------------------------------------------------------------------------------
# HDMI-CEC y volumen
# --------------------------------------------------------------------------------------------

def run(cmd, timeout=4):
    try:
        return subprocess.run(cmd, capture_output=True, text=True, timeout=timeout)
    except (OSError, subprocess.TimeoutExpired):
        return None


class Cec:
    def __init__(self):
        self.ok = shutil.which("cec-ctl") is not None and os.path.exists("/dev/cec0")
        if self.ok:
            run(["cec-ctl", "--playback", "--osd-name", "SlimTV"])

    def standby(self):
        return bool(self.ok and run(["cec-ctl", "--to", "0", "--standby"]))

    def wake(self):
        return bool(self.ok and run(["cec-ctl", "--to", "0", "--image-view-on"]))

    def button(self, cmd):
        if not self.ok:
            return False
        run(["cec-ctl", "--to", "0", "--user-control-pressed", "ui-cmd=" + cmd])
        run(["cec-ctl", "--to", "0", "--user-control-released"])
        return True


class Volume:
    """Volumen de la caja por ALSA (amixer). Si la TV entiende CEC, puede ir a la TV (volume=cec)."""

    def __init__(self, mode, cec):
        self.mode, self.cec, self.control = mode, cec, None
        if mode == "alsa" and shutil.which("amixer"):
            for c in ("Master", "PCM", "HDMI", "Speaker"):
                r = run(["amixer", "-M", "sget", c])
                if r and r.returncode == 0 and "%" in r.stdout:
                    self.control = c
                    break

    def state(self):
        if not self.control:
            return None
        r = run(["amixer", "-M", "sget", self.control])
        m = r and re.search(r"\[(\d+)%\](?:.*?\[(on|off)\])?", r.stdout)
        if not m:
            return None
        return {"level": int(m.group(1)), "max": 100, "muted": m.group(2) == "off"}

    def act(self, action, value=-1):
        if self.mode == "cec":
            cmd = {"up": "volume-up", "down": "volume-down", "mute": "mute"}.get(action)
            return bool(cmd) and self.cec.button(cmd)
        if not self.control:
            return False
        arg = {"up": "5%+", "down": "5%-", "mute": "toggle"}.get(action)
        if action == "set":
            if not 0 <= value <= 100:
                return False
            arg = "%d%%" % value
        r = arg and run(["amixer", "-q", "-M", "sset", self.control, arg])
        return bool(r and r.returncode == 0)


# --------------------------------------------------------------------------------------------
# Imágenes: ícono de la app web (PNG hecho a mano) y mosaicos de las apps (SVG)
# --------------------------------------------------------------------------------------------

def png(w, h, pixel):
    rows = b"".join(b"\0" + bytes(c for x in range(w) for c in pixel(x, y)) for y in range(h))
    chunk = lambda t, d: struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d) & 0xFFFFFFFF)
    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 2, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(rows, 9)) + chunk(b"IEND", b""))


def app_icon_png():
    """El mismo dibujo que Remote.appIcon(): un control remoto de vidrio sobre degradado."""
    def mix(a, b, t):
        return tuple(int(a[i] + (b[i] - a[i]) * t) for i in range(3))

    def inside_round(x, y, l, t, r, b, rad):
        cx, cy = min(max(x, l + rad), r - rad), min(max(y, t + rad), b - rad)
        return (x - cx) ** 2 + (y - cy) ** 2 <= rad * rad and l <= x <= r and t <= y <= b

    def pixel(x, y):
        c = mix((0x2B, 0x3A, 0x55), (0x0B, 0x0F, 0x17), (x + y) / 360)
        if inside_round(x, y, 58, 26, 122, 154, 32):
            edge = not inside_round(x, y, 61, 29, 119, 151, 29)
            c = mix(c, (255, 255, 255), 0.4 if edge else 0.15)
        if (x - 90) ** 2 + (y - 64) ** 2 <= 400:
            c = (255, 255, 255)
        if (x - 76) ** 2 + (y - 112) ** 2 <= 36 or (x - 104) ** 2 + (y - 112) ** 2 <= 36 or (80 <= x <= 100 and 130 <= y <= 136):
            c = mix(c, (255, 255, 255), 0.7)
        return c

    return png(180, 180, pixel)


def esc(s):
    return str(s).replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace('"', "&quot;")


def tile_svg(app):
    """Mosaico 320×180 con el color y el nombre de la app (como los banners de Android TV)."""
    color = app.get("color", "#3A4A66")
    fg = app.get("text", "#FFFFFF")
    label = esc(app.get("label", "?"))
    size = 46 if len(app.get("label", "")) <= 9 else 34
    return ('<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 320 180" width="320" height="180">'
            '<rect width="320" height="180" fill="%s"/>'
            '<text x="160" y="90" fill="%s" font-family="Roboto, DejaVu Sans, sans-serif" font-weight="700" '
            'font-size="%d" text-anchor="middle" dominant-baseline="central">%s</text></svg>' % (color, fg, size, label))


# --------------------------------------------------------------------------------------------
# La caja
# --------------------------------------------------------------------------------------------

class Box:
    def __init__(self, args):
        os.makedirs(args.state, exist_ok=True)
        self.args = args
        self.devices = Store(os.path.join(args.state, "devices.json"), {})
        self.prefs = Store(os.path.join(args.state, "prefs.json"), {"pinned": [], "excluded": [], "greet": "", "tv": ""})
        self.launches = Store(os.path.join(args.state, "launches.json"), {})
        with open(args.apps, encoding="utf-8") as f:
            self.catalog = [a for a in json.load(f)["apps"] if PKG_RE.fullmatch(a.get("id", ""))]
        self.uinput = Uinput()
        self.cdp = Cdp(args.cdp_port)
        self.cec = Cec()
        self.volume = Volume(args.volume, self.cec)
        self.proc = None  # programa abierto (Kodi…)
        self.proc_app = None
        self.lock = threading.Lock()
        self.pair_code, self.pair_until, self.pair_tries, self.paired_events = None, 0, 0, 0
        self.nonces, self.failures = {}, {}
        self._page = self._icon = None
        self.home_url = "http://127.0.0.1:%d/tv/" % args.port

    # ---- Apps ----

    def apps(self):
        """Apps disponibles: las web siempre; los programas solo si están instalados."""
        out = []
        for a in self.catalog:
            if "cmd" in a and not shutil.which(a["cmd"][0]):
                continue
            out.append(a)
        return out

    def app(self, pkg):
        return next((a for a in self.apps() if a["id"] == pkg), None)

    def apps_json(self):
        p = self.prefs.data
        res = []
        for a in self.apps():
            res.append({"pkg": a["id"], "label": a["label"], "color": a.get("color", "#3A4A66"),
                        "pinned": p["pinned"].index(a["id"]) if a["id"] in p["pinned"] else -1,
                        "excluded": a["id"] in p["excluded"], "used": self.launches.data.get(a["id"], 0),
                        "system": False})
        return sorted(res, key=lambda x: x["label"].lower())

    def row(self):
        """La barra del inicio: fijadas, luego por uso reciente, luego el orden de apps.json."""
        p, used = self.prefs.data, self.launches.data
        apps = [a for a in self.apps() if a["id"] not in p["excluded"]]
        order = {a["id"]: i for i, a in enumerate(self.catalog)}
        pinned = [a for pk in p["pinned"] for a in apps if a["id"] == pk]
        rest = sorted((a for a in apps if a["id"] not in p["pinned"]), key=lambda a: (-used.get(a["id"], 0), order[a["id"]]))
        return [{"pkg": a["id"], "label": a["label"], "color": a.get("color", "#3A4A66"),
                 "used": used.get(a["id"], 0)} for a in pinned + rest]

    def launch(self, pkg="", target=""):
        if target == "home":
            return self.go_home()
        if target in ("settings", "wifi"):
            return self.go_home("#ajustes")
        if target == "inputs":  # sin entradas propias: pedirle a la TV que muestre esta caja
            return self.cec.wake()
        a = self.app(pkg) if PKG_RE.fullmatch(pkg or "") else None
        if not a:
            return False
        self.stop_program()
        if "url" in a:
            ok = self.cdp.navigate(a["url"], a.get("ua", ""))
        else:
            try:
                self.proc = subprocess.Popen(a["cmd"], stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL,
                                             stderr=subprocess.DEVNULL, start_new_session=True)
                self.proc_app, ok = a, True
            except OSError:
                ok = False
        if ok:
            with self.launches.lock:
                self.launches.data[a["id"]] = now_ms()
                self.launches.save()
        return ok

    def stop_program(self):
        if self.proc and self.proc.poll() is None:
            self.proc.terminate()
            try:
                self.proc.wait(5)
            except subprocess.TimeoutExpired:
                self.proc.kill()
        self.proc = self.proc_app = None

    def go_home(self, frag=""):
        self.stop_program()
        self.cdp.close_other_tabs()
        return self.cdp.navigate(self.home_url + frag, "")

    def foreground(self):
        if self.proc and self.proc.poll() is None:
            return self.proc_app
        url = self.cdp.url()
        if not url or url.startswith(self.home_url):
            return {"id": "home"} if url else None
        site = lambda u: ".".join((urllib.parse.urlparse(u).hostname or "").split(".")[-2:])
        host = site(url)
        for a in self.apps():
            if "url" in a and site(a["url"]) == host:
                return a
        return {"id": host, "label": urllib.parse.urlparse(url).hostname or url}

    # ---- Teclas ----

    def keys_state(self):
        if self.uinput.fd is not None:
            return {"state": "ready", "detail": ""}
        if self.cdp.available():
            return {"state": "ready", "detail": "Solo dentro del navegador."}
        return {"state": "unavailable", "detail": self.uinput.detail + " Chromium tampoco responde."}

    def key(self, name, long=False):
        if name == "home":
            return self.go_home()
        if name == "power":
            return self.cec.standby()
        if name in ("volup", "voldown", "mute"):
            return self.volume.act({"volup": "up", "voldown": "down", "mute": "mute"}[name])
        if name == "input":
            return self.cec.wake()
        if name == "settings":
            return self.go_home("#ajustes")
        code = LINUX_KEYS.get(name)
        if code is None:
            return False
        if self.uinput.tap(code, hold=0.6 if long else 0):
            return True
        return self.cdp.key(name, long)

    def text(self, text, delete=0, enter=False):
        for _ in range(delete):
            if not self.key("del"):
                return False
        if text:
            if self.cdp.available() and not (self.proc and self.proc.poll() is None):
                if not self.cdp.insert_text(text):
                    return False
            elif self.uinput.fd is not None:
                for ch in text:
                    k = _US.get(ch)
                    if k:
                        self.uinput.tap(k[0], k[1])
            else:
                return False
        return self.key("enter") if enter else True

    # ---- Estado ----

    def address(self):
        try:
            with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as s:
                s.connect(("192.0.2.1", 9))  # no envía nada: solo pregunta la ruta
                ip = s.getsockname()[0]
            return None if ip.startswith("127.") else "http://%s:%d" % (ip, self.args.port)
        except OSError:
            return None

    def tv_name(self):
        return self.prefs.data.get("tv") or "Sala"

    def ram(self):
        info = {}
        try:
            with open("/proc/meminfo") as f:
                for line in f:
                    k, v = line.split(":", 1)
                    info[k] = int(v.split()[0]) // 1024
        except OSError:
            return None
        return {"free": info.get("MemAvailable", 0), "total": info.get("MemTotal", 0)}

    def state(self):
        o = {"tv": self.tv_name(), "time": now_ms(), "keys": self.keys_state()}
        v = self.volume.state()
        if v:
            o["volume"] = v
        fg = self.foreground()
        if fg:
            o["app"] = ({"pkg": "io.github.mlinescode.slimtv", "label": "Inicio", "home": True} if fg["id"] == "home"
                        else {"pkg": fg["id"], "label": fg.get("label", fg["id"]), "color": fg.get("color", "#3A4A66")})
        r = self.ram()
        if r:
            o["ram"] = r
        return o

    # ---- Vinculación ----

    def start_pairing(self):
        with self.lock:
            self.pair_code = "%06d" % secrets.randbelow(1_000_000)
            self.pair_until, self.pair_tries = time.monotonic() + PAIR_S, 0
            return self.pair_code

    def pair(self, body):
        code = re.sub(r"\D", "", str(body.get("code", "")))
        name = clean(body.get("name", ""), 40) or "Celular"
        with self.lock:
            if not self.pair_code or time.monotonic() > self.pair_until:
                return 410, {"error": "expired"}
            self.pair_tries += 1
            if self.pair_tries > 5:
                self.pair_code = None
                return 429, {"error": "too_many"}
            if not hmac.compare_digest(code.encode(), self.pair_code.encode()):
                return 403, {"error": "code"}
            self.pair_code = None
            self.paired_events += 1
        dev_id, key = secrets.token_hex(8), base64.b64encode(secrets.token_bytes(32)).decode()
        with self.devices.lock:
            self.devices.data[dev_id] = {"name": name, "key": key, "seen": now_ms()}
            self.devices.save()
        log("vinculado:", name)
        return 200, {"id": dev_id, "key": key, "tv": self.tv_name()}

    def authenticate(self, h, method, target, body):
        """(None, id) si la firma es válida; si no, (motivo, None). Misma fórmula que Remote.authenticate()."""
        if not h:
            return "unauthorized", None
        p = h.split(".")
        if (len(p) != 4 or not re.fullmatch(r"[0-9a-f]{16}", p[0]) or not re.fullmatch(r"[0-9a-f]{16,64}", p[2])
                or not re.fullmatch(r"[0-9a-f]{64}", p[3]) or not p[1].isdigit()):
            return "unauthorized", None
        dev = self.devices.data.get(p[0])
        if not dev:
            return "unpaired", None
        msg = "\n".join([method, target, p[1], p[2], body]).encode("utf-8")
        expected = hmac.new(base64.b64decode(dev["key"]), msg, hashlib.sha256).hexdigest()
        if not hmac.compare_digest(expected, p[3]):
            return "unauthorized", None
        now = now_ms()
        if abs(now - int(p[1])) > SKEW_MS:
            return "clock", None
        with self.lock:
            for k in [k for k, exp in self.nonces.items() if exp < now]:
                del self.nonces[k]
            if p[2] in self.nonces:
                return "replay", None
            if len(self.nonces) > 4096:
                return "slow_down", None
            self.nonces[p[2]] = now + 2 * SKEW_MS
        if now - dev.get("seen", 0) > 600_000:
            with self.devices.lock:
                dev["seen"] = now
                self.devices.save()
        return None, p[0]

    def blocked(self, ip):
        with self.lock:
            f = self.failures.get(ip)
            return bool(f and f[0] >= 10 and time.monotonic() - f[1] < 60)

    def fail(self, ip):
        with self.lock:
            t = time.monotonic()
            f = self.failures.get(ip)
            if not f or t - f[1] > 60:
                f = self.failures[ip] = [0, t]
            f[0] += 1
            if len(self.failures) > 256:
                self.failures.clear()

    # ---- Página del control ----

    def page(self):
        if self._page is None:
            with open(REMOTE_HTML, "rb") as f:
                raw = f.read()
            self._page = (raw, gzip.compress(raw), '"%s"' % hashlib.sha256(raw).hexdigest()[:16])
        return self._page

    def icon(self):
        if self._icon is None:
            self._icon = app_icon_png()
        return self._icon


def clean(s, n):
    s = re.sub(r"[\x00-\x1f\x7f<>]", "", str(s or "")).strip()
    return s[:n]


# --------------------------------------------------------------------------------------------
# HTTP
# --------------------------------------------------------------------------------------------

class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    server_version = "SlimBox"
    sys_version = ""
    box: Box = None

    def log_message(self, *a):
        pass

    # ---- Respuestas ----

    def send(self, status, body=b"", ctype="application/json", headers=None):
        self.send_response(status)
        if ctype:
            self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("X-Content-Type-Options", "nosniff")
        for k, v in (headers or {}).items():
            self.send_header(k, v)
        self.end_headers()
        if self.command != "HEAD":
            self.wfile.write(body)

    def json(self, obj, status=200):
        self.send(status, json.dumps(obj, ensure_ascii=False).encode("utf-8"))

    def ok(self, ok):
        self.json({"ok": True}) if ok else self.json({"error": "failed"}, 422)

    def err(self, status, code):
        self.json({"error": code}, status)

    # ---- Entrada ----

    def do_GET(self):
        self.route("GET")

    def do_POST(self):
        self.route("POST")

    def read_body(self):
        n = int(self.headers.get("Content-Length") or 0)
        if n > MAX_BODY:
            raise ValueError("too_long")
        return self.rfile.read(n).decode("utf-8") if n else ""

    def route(self, method):
        box = self.box
        ip = ipaddress.ip_address(self.client_address[0].split("%")[0])
        if getattr(ip, "ipv4_mapped", None):
            ip = ip.ipv4_mapped
        if not (ip.is_loopback or ip.is_private or ip.is_link_local):
            self.close_connection = True
            return
        host = self.headers.get("Host") or ""
        if not HOST_RE.fullmatch(host):
            return self.err(421, "host")
        origin = self.headers.get("Origin")
        if origin is not None and origin != "http://" + host:
            return self.err(403, "origin")
        try:
            body = self.read_body()
        except ValueError:
            return self.err(413, "too_long")
        target = self.path
        path, _, query = target.partition("?")
        try:
            if path.startswith("/tv/") or path == "/tv":
                if not ip.is_loopback:  # el inicio de la TV solo lo ve el navegador de la propia caja
                    return self.err(403, "local_only")
                return self.tv(method, path, query, body)
            if path in ("/", "/index.html"):
                return self.remote_page()
            if path == "/icon.png":
                return self.send(200, box.icon(), "image/png", {"Cache-Control": "public, max-age=86400"})
            if path == "/api/hello":
                return self.json({"name": "SlimTV", "tv": box.tv_name(), "time": now_ms(), "box": True})
            if path == "/api/pair":
                if method != "POST":
                    return self.err(405, "method")
                if box.blocked(str(ip)):
                    return self.err(429, "slow_down")
                status, res = box.pair(json.loads(body or "{}"))
                if status == 403:
                    box.fail(str(ip))
                return self.json(res, status)
            if not path.startswith("/api/"):
                return self.err(404, "not_found")
            if box.blocked(str(ip)):
                return self.err(429, "slow_down")
            failure, me = box.authenticate(self.headers.get("X-Slim-Auth"), method, target, body)
            if failure:
                box.fail(str(ip))
                if failure == "clock":
                    return self.json({"error": "clock", "time": now_ms()}, 401)
                return self.err(401, failure)
            return self.api(method, path, query, json.loads(body) if body else {}, me)
        except (ValueError, KeyError, TypeError, AttributeError):
            return self.err(400, "bad_request")

    def remote_page(self):
        raw, gz, tag = self.box.page()
        if self.headers.get("If-None-Match") == tag:
            return self.send(304, b"", None, {"ETag": tag})
        use_gz = "gzip" in (self.headers.get("Accept-Encoding") or "")
        h = {"ETag": tag, "Cache-Control": "no-cache", "Content-Security-Policy": CSP}
        if use_gz:
            h["Content-Encoding"] = "gzip"
        self.send(200, gz if use_gz else raw, "text/html; charset=utf-8", h)

    # ---- API del celular (misma forma que Remote.api) ----

    def api(self, method, path, query, b, me):
        box = self.box
        if path == "/api/state":
            return self.json(box.state())
        if path == "/api/apps":
            return self.json({"apps": box.apps_json()})
        if path == "/api/icon":
            a = box.app(urllib.parse.parse_qs(query).get("pkg", [""])[0])
            return self.send(200, tile_svg(a).encode(), "image/svg+xml", {"Cache-Control": "private, max-age=86400"}) \
                if a else self.err(404, "not_found")
        if path == "/api/art":
            return self.err(404, "no_art")
        if path == "/api/devices":
            return self.json({"devices": [{"id": k, "name": d["name"], "seen": d.get("seen", 0), "me": k == me}
                                          for k, d in box.devices.data.items()],
                              "greet": box.prefs.data.get("greet", ""), "tv": box.tv_name()})
        if method != "POST":
            return self.err(405, "method")
        if path == "/api/key":
            name = b.get("key", "")
            known = set(LINUX_KEYS) | {"power", "volup", "voldown", "mute", "input", "settings"}
            if name not in known:
                return self.err(400, "key")
            if box.key(name, bool(b.get("long"))):
                return self.ok(True)
            return self.json({"error": "keys", "keys": box.keys_state()}, 409)
        if path == "/api/text":
            text = str(b.get("text", ""))
            if len(text) > 200:
                return self.err(413, "too_long")
            if box.text(text, min(64, max(0, int(b.get("del", 0)))), bool(b.get("enter"))):
                return self.ok(True)
            return self.json({"error": "keys", "keys": box.keys_state()}, 409)
        if path == "/api/volume":
            return self.ok(box.volume.act(str(b.get("action")), int(b.get("value", -1))))
        if path == "/api/media":
            k = {"toggle": "playpause", "next": "next", "prev": "prev", "back10": "rewind", "fwd30": "forward"}.get(b.get("action"))
            return self.ok(bool(k) and box.key(k))
        if path == "/api/launch":
            return self.ok(box.launch(str(b.get("pkg", "")), str(b.get("target", ""))))
        if path == "/api/layout":
            ids = {a["id"] for a in box.catalog}
            with box.prefs.lock:
                if "pinned" in b:
                    box.prefs.data["pinned"] = [p for p in dict.fromkeys(b["pinned"]) if p in ids][:60]
                if "excluded" in b:
                    box.prefs.data["excluded"] = [p for p in dict.fromkeys(b["excluded"]) if p in ids][:60]
                box.prefs.save()
            return self.ok(True)
        if path == "/api/prefs":
            with box.prefs.lock:
                if "greet" in b:
                    box.prefs.data["greet"] = clean(b["greet"], 24)
                if "tv" in b:
                    box.prefs.data["tv"] = clean(b["tv"], 24)
                box.prefs.save()
            return self.ok(True)
        if path == "/api/devices/remove":
            dev = str(b.get("id", ""))
            if not re.fullmatch(r"[0-9a-f]{16}", dev):
                return self.err(400, "id")
            with box.devices.lock:
                box.devices.data.pop(dev, None)
                box.devices.save()
            return self.ok(True)
        if path == "/api/system":
            action = b.get("action")
            if action == "sleep":
                return self.ok(box.cec.standby())
            if action == "clean":  # cerrar el programa abierto y volver al inicio libera la memoria de la página
                before = (box.ram() or {}).get("free", 0)
                n = 1 if box.proc else 0
                box.go_home()
                time.sleep(0.6)
                after = (box.ram() or {}).get("free", 0)
                return self.json({"ok": True, "apps": n, "freed": max(0, after - before), "free": after})
            return self.err(400, "action")
        return self.err(404, "not_found")

    # ---- Inicio de la TV (solo 127.0.0.1) ----

    def tv(self, method, path, query, body):
        box = self.box
        if path in ("/tv", "/tv/"):
            with open(TV_HTML, "rb") as f:
                return self.send(200, f.read(), "text/html; charset=utf-8", {"Cache-Control": "no-cache"})
        if path == "/tv/state":
            p = box.prefs.data
            return self.json({"tv": box.tv_name(), "greet": p.get("greet", ""), "address": box.address(),
                              "paired": len(box.devices.data), "pairedEvents": box.paired_events,
                              "row": box.row(), "ram": box.ram(), "cec": box.cec.ok, "keys": box.keys_state()})
        if path == "/tv/icon":
            a = box.app(urllib.parse.parse_qs(query).get("id", [""])[0])
            return self.send(200, tile_svg(a).encode(), "image/svg+xml") if a else self.err(404, "not_found")
        if method != "POST":
            return self.err(405, "method")
        b = json.loads(body) if body else {}
        if path == "/tv/pair":
            addr = box.address()
            if not addr:
                return self.json({"error": "offline"}, 503)
            code = box.start_pairing()
            url = addr + "/#c=" + code
            return self.json({"code": code, "address": addr.replace("http://", ""), "qr": qr.svg(url)})
        if path == "/tv/pair/cancel":
            with box.lock:
                box.pair_code = None
            return self.ok(True)
        if path == "/tv/launch":
            return self.ok(box.launch(str(b.get("id", "")), str(b.get("target", ""))))
        if path == "/tv/layout":
            app_id, action = str(b.get("id", "")), b.get("action")
            with box.prefs.lock:
                p = box.prefs.data
                p["pinned"] = [x for x in p["pinned"] if x != app_id]
                if action == "pin":
                    p["pinned"].insert(0, app_id)
                elif action == "hide":
                    p["excluded"] = list(dict.fromkeys(p["excluded"] + [app_id]))
                box.prefs.save()
            return self.ok(True)
        if path == "/tv/system":
            action = b.get("action")
            if action == "tv_off":
                return self.ok(box.cec.standby())
            if action in ("reboot", "poweroff"):
                return self.ok(bool(run(["systemctl", action])))
            return self.err(400, "action")
        return self.err(404, "not_found")


def main():
    ap = argparse.ArgumentParser(description="SlimTV en una caja externa")
    ap.add_argument("--port", type=int, default=8765)
    ap.add_argument("--bind", default="0.0.0.0")
    ap.add_argument("--state", default=os.path.expanduser("~/.config/slimbox"))
    ap.add_argument("--apps", default=None, help="apps.json (por defecto ~/.config/slimbox/apps.json o el de box/)")
    ap.add_argument("--cdp-port", type=int, default=9222)
    ap.add_argument("--volume", choices=["alsa", "cec"], default="alsa")
    args = ap.parse_args()
    if not args.apps:
        mine = os.path.join(args.state, "apps.json")
        args.apps = mine if os.path.exists(mine) else os.path.join(HERE, "apps.json")
    box = Box(args)
    Handler.box = box
    srv = ThreadingHTTPServer((args.bind, args.port), Handler)
    srv.daemon_threads = True
    log("SlimBox en", box.address() or "(sin red)", "| teclas:", box.keys_state()["state"],
        "| CEC:", "sí" if box.cec.ok else "no", "| volumen:", box.volume.control or args.volume)
    try:
        srv.serve_forever()
    except KeyboardInterrupt:
        pass


if __name__ == "__main__":
    main()
