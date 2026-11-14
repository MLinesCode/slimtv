"""Pruebas del protocolo del control remoto en SlimBox (sin hardware): python3 -m unittest box/test_slimbox.py"""
import base64
import hashlib
import hmac
import http.client
import json
import os
import secrets
import sys
import tempfile
import threading
import time
import unittest
from argparse import Namespace
from http.server import ThreadingHTTPServer

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import qr  # noqa: E402
import slimbox  # noqa: E402


class SlimBoxTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.tmp = tempfile.TemporaryDirectory()
        args = Namespace(port=0, state=cls.tmp.name, apps=os.path.join(slimbox.HERE, "apps.json"),
                         cdp_port=1, volume="alsa")
        cls.box = slimbox.Box(args)
        slimbox.Handler.box = cls.box
        cls.srv = ThreadingHTTPServer(("127.0.0.1", 0), slimbox.Handler)
        cls.port = cls.srv.server_address[1]
        threading.Thread(target=cls.srv.serve_forever, daemon=True).start()

    @classmethod
    def tearDownClass(cls):
        cls.srv.shutdown()
        cls.tmp.cleanup()

    def req(self, method, path, body=None, headers=None):
        c = http.client.HTTPConnection("127.0.0.1", self.port, timeout=5)
        h = {"Host": "127.0.0.1:%d" % self.port}
        h.update(headers or {})
        data = json.dumps(body) if body is not None else None
        if data:
            h["Content-Type"] = "application/json"
        c.request(method, path, body=data, headers=h)
        r = c.getresponse()
        raw = r.read()
        c.close()
        try:
            return r.status, json.loads(raw)
        except ValueError:
            return r.status, raw

    def pair(self):
        code = self.box.start_pairing()
        status, res = self.req("POST", "/api/pair", {"code": code, "name": "Prueba"})
        self.assertEqual(status, 200)
        return res

    def signed(self, cred, method, path, body=None, ts=None, nonce=None):
        text = json.dumps(body) if body is not None else ""
        ts = str(ts or int(time.time() * 1000))
        nonce = nonce or secrets.token_hex(16)
        msg = "\n".join([method, path, ts, nonce, text]).encode()
        sig = hmac.new(base64.b64decode(cred["key"]), msg, hashlib.sha256).hexdigest()
        auth = "%s.%s.%s.%s" % (cred["id"], ts, nonce, sig)
        return self.req(method, path, body, {"X-Slim-Auth": auth})

    def test_pagina_y_saludo(self):
        status, page = self.req("GET", "/")
        self.assertEqual(status, 200)
        self.assertIn(b"X-Slim-Auth", page)  # es el remote.html del launcher, sin cambios
        self.assertEqual(self.req("GET", "/api/hello")[1]["name"], "SlimTV")

    def test_host_y_origen(self):
        self.assertEqual(self.req("GET", "/api/hello", headers={"Host": "evil.example"})[0], 421)
        self.assertEqual(self.req("GET", "/api/hello", headers={"Origin": "http://evil.example"})[0], 403)

    def test_codigo_incorrecto_y_vencido(self):
        self.box.start_pairing()
        self.assertEqual(self.req("POST", "/api/pair", {"code": "x"})[0], 403)
        with self.box.lock:
            self.box.pair_code = None
        self.assertEqual(self.req("POST", "/api/pair", {"code": "123456"})[1]["error"], "expired")

    def test_firma_repeticion_y_reloj(self):
        cred = self.pair()
        self.assertEqual(self.req("GET", "/api/state")[1]["error"], "unauthorized")
        status, st = self.signed(cred, "GET", "/api/state")
        self.assertEqual(status, 200)
        self.assertEqual(st["tv"], "Sala")
        n = secrets.token_hex(16)
        self.assertEqual(self.signed(cred, "GET", "/api/apps", nonce=n)[0], 200)
        self.assertEqual(self.signed(cred, "GET", "/api/apps", nonce=n)[1]["error"], "replay")
        status, res = self.signed(cred, "GET", "/api/apps", ts=int(time.time() * 1000) - 600_000)
        self.assertEqual((status, res["error"]), (401, "clock"))
        bad = dict(cred, key=base64.b64encode(b"0" * 32).decode())
        self.assertEqual(self.signed(bad, "GET", "/api/state")[1]["error"], "unauthorized")

    def test_apps_prefs_y_quitar_celular(self):
        cred = self.pair()
        apps = self.signed(cred, "GET", "/api/apps")[1]["apps"]
        self.assertIn("youtube", [a["pkg"] for a in apps])
        self.assertEqual(self.signed(cred, "POST", "/api/layout", {"pinned": ["twitch", "nada"]})[0], 200)
        self.assertEqual(self.box.row()[0]["pkg"], "twitch")
        self.assertEqual(self.signed(cred, "POST", "/api/key", {"key": "rm -rf"})[0], 400)
        self.assertEqual(self.signed(cred, "POST", "/api/devices/remove", {"id": cred["id"]})[0], 200)
        self.assertEqual(self.signed(cred, "GET", "/api/state")[1]["error"], "unpaired")

    def test_inicio_de_la_tv(self):
        status, page = self.req("GET", "/tv/")
        self.assertEqual(status, 200)
        status, res = self.req("POST", "/tv/pair", {})
        if status == 200:  # sin red no hay dirección que mostrar
            self.assertRegex(res["code"], r"^\d{6}$")
            self.assertTrue(res["qr"].startswith("<svg"))

    def test_qr(self):
        m = qr.encode("http://192.168.1.50:8765/#c=123456")
        self.assertEqual(len(m), 29)  # versión 3
        self.assertTrue(all(m[r][c] for r, c in ((0, 0), (0, 6), (6, 0), (6, 6))))  # patrón de esquina


if __name__ == "__main__":
    unittest.main()
