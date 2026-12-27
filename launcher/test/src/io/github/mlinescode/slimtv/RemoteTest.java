package io.github.mlinescode.slimtv;

import static io.github.mlinescode.slimtv.Tests.eq;
import static io.github.mlinescode.slimtv.Tests.test;
import static io.github.mlinescode.slimtv.Tests.yes;

import android.content.Context;
import android.os.SystemClock;

import org.json.JSONObject;

import java.io.InputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Habla con el servidor real por un socket, como lo hace el celular. */
final class RemoteTest {
    private static final String HOST = "192.168.1.50:8765";

    private static final class Reply {
        int status;
        String head;
        JSONObject json;
        String error() { return status + " " + json.optString("error"); }
    }

    /** Una TV recién instalada con un celular que puede vincularse. */
    private static final class Tv {
        final Context ctx = new Context();
        final Remote remote = new Remote(ctx);
        String id;
        byte[] key;
        private int counter;

        Reply raw(String request) throws Exception {
            try (ServerSocket ss = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
                 Socket phone = new Socket(ss.getInetAddress(), ss.getLocalPort())) {
                Socket tv = ss.accept();
                Thread t = new Thread(() -> remote.serve(tv));
                t.start();
                phone.setSoTimeout(5000);
                phone.getOutputStream().write(request.getBytes(StandardCharsets.UTF_8));
                phone.shutdownOutput();
                InputStream in = phone.getInputStream();
                String all = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                t.join(5000);
                Reply r = new Reply();
                if (all.isEmpty()) return r; // cerró sin contestar
                int cut = all.indexOf("\r\n\r\n");
                r.head = all.substring(0, cut);
                r.status = Integer.parseInt(all.split(" ")[1]);
                r.json = all.startsWith("{", cut + 4) ? new JSONObject(all.substring(cut + 4)) : new JSONObject();
                return r;
            }
        }

        Reply http(String method, String target, String extra, String body) throws Exception {
            return raw(method + " " + target + " HTTP/1.1\r\nHost: " + HOST + "\r\nConnection: close\r\n" + extra
                    + "Content-Length: " + body.getBytes(StandardCharsets.UTF_8).length + "\r\n\r\n" + body);
        }

        Reply pair(String code) throws Exception { return http("POST", "/api/pair", "", "{\"code\":\"" + code + "\",\"name\":\"Mi <b>iPhone\"}"); }

        Tv paired() throws Exception {
            Reply r = pair(remote.startPairing());
            eq(200, r.status);
            id = r.json.optString("id");
            key = Base64.getDecoder().decode(r.json.optString("key"));
            return this;
        }

        String nonce() { return String.format("%016x", ++counter); }

        String sign(String method, String target, String body, long time, String nonce) throws Exception {
            Mac m = Mac.getInstance("HmacSHA256");
            m.init(new SecretKeySpec(key, "HmacSHA256"));
            StringBuilder hex = new StringBuilder();
            for (byte b : m.doFinal((method + "\n" + target + "\n" + time + "\n" + nonce + "\n" + body).getBytes(StandardCharsets.UTF_8))) {
                hex.append(String.format("%02x", b));
            }
            return "X-Slim-Auth: " + id + "." + time + "." + nonce + "." + hex + "\r\n";
        }

        Reply call(String method, String target, String body) throws Exception {
            return http(method, target, sign(method, target, body, System.currentTimeMillis(), nonce()), body);
        }
    }

    private static String wrong(String code) { return code.equals("000000") ? "111111" : "000000"; }

    static void run() {
        test("saluda sin vincular y dice su nombre fijo", () -> {
            Reply r = new Tv().http("GET", "/api/hello", "", "");
            eq(200, r.status);
            eq("SlimTV", r.json.optString("name"));
            yes(r.json.optString("host").matches("slimtv-[0-9a-f]{4}\\.local:8765"), r.json.toString());
        });

        test("rechaza otros nombres de host y otros orígenes", () -> {
            Tv tv = new Tv();
            String own = tv.http("GET", "/api/hello", "", "").json.optString("host");
            for (String h : new String[]{HOST, "localhost:8765", own, own.toUpperCase()}) {
                eq(200, tv.raw("GET /api/hello HTTP/1.1\r\nHost: " + h + "\r\nConnection: close\r\n\r\n").status);
            }
            for (String h : new String[]{"evil.com", own.replace(":8765", ".evil.com:8765"), "192.168.1.50.evil.com", "slimtv.local:8765"}) {
                eq("421 host", tv.raw("GET /api/hello HTTP/1.1\r\nHost: " + h + "\r\nConnection: close\r\n\r\n").error());
            }
            eq("421 host", tv.raw("GET /api/hello HTTP/1.1\r\nConnection: close\r\n\r\n").error());
            eq("403 origin", tv.http("GET", "/api/hello", "Origin: http://evil.com\r\n", "").error());
            eq(200, tv.http("GET", "/api/hello", "Origin: http://" + HOST + "\r\n", "").status);
        });

        test("vincula con el código y limpia el nombre", () -> {
            Tv tv = new Tv().paired();
            eq(32, tv.key.length);
            Reply r = tv.call("GET", "/api/devices", "");
            eq(200, r.status);
            JSONObject d = r.json.getJSONArray("devices").getJSONObject(0);
            eq("Mi biPhone", d.optString("name"));
            eq(true, d.optBoolean("me"));
        });

        test("el código sirve una sola vez, vence a los 3 minutos y se puede cancelar", () -> {
            Tv tv = new Tv();
            eq("410 expired", tv.pair("123456").error());
            String code = tv.remote.startPairing();
            eq(200, tv.pair(code).status);
            eq("410 expired", tv.pair(code).error());
            code = tv.remote.startPairing();
            SystemClock.now += 3 * 60_000 + 1;
            eq("410 expired", tv.pair(code).error());
            code = tv.remote.startPairing();
            tv.remote.cancelPairing();
            eq("410 expired", tv.pair(code).error());
        });

        test("cinco códigos malos anulan el código", () -> {
            Tv tv = new Tv();
            String code = tv.remote.startPairing();
            for (int i = 0; i < 5; i++) eq("403 code", tv.pair(wrong(code)).error());
            eq("429 too_many", tv.pair(code).error());
            eq("410 expired", tv.pair(code).error());
            eq(0, tv.remote.pairedCount());
        });

        test("sin firma, o con firma de otra llave, no entra", () -> {
            Tv tv = new Tv().paired();
            eq("401 unauthorized", tv.http("GET", "/api/devices", "", "").error());
            eq("401 unauthorized", tv.http("GET", "/api/devices", "X-Slim-Auth: basura\r\n", "").error());
            tv.key[0] ^= 1;
            eq("401 unauthorized", tv.call("GET", "/api/devices", "").error());
        });

        test("una petición capturada no se puede repetir ni modificar", () -> {
            Tv tv = new Tv().paired();
            String body = "{\"greet\":\"Mike\"}", auth = tv.sign("POST", "/api/prefs", body, System.currentTimeMillis(), tv.nonce());
            eq("401 unauthorized", tv.http("POST", "/api/prefs", auth, "{\"greet\":\"Otro\"}").error());
            eq("401 unauthorized", tv.http("POST", "/api/layout", auth, body).error());
            eq(200, tv.http("POST", "/api/prefs", auth, body).status);
            eq("401 replay", tv.http("POST", "/api/prefs", auth, body).error());
        });

        test("una hora muy distinta se rechaza y la TV dice la suya", () -> {
            Tv tv = new Tv().paired();
            for (long off : new long[]{-95_000, 95_000}) {
                Reply r = tv.http("GET", "/api/devices", tv.sign("GET", "/api/devices", "", System.currentTimeMillis() + off, tv.nonce()), "");
                eq("401 clock", r.error());
                yes(Math.abs(r.json.optLong("time", 0) - System.currentTimeMillis()) < 5000, "hora de la TV");
            }
        });

        test("diez fallos bloquean un minuto", () -> {
            Tv tv = new Tv().paired();
            for (int i = 0; i < 10; i++) eq(401, tv.http("GET", "/api/devices", "", "").status);
            eq("429 slow_down", tv.call("GET", "/api/devices", "").error());
            SystemClock.now += 60_001;
            eq(200, tv.call("GET", "/api/devices", "").status);
        });

        test("el estado dice la versión, el volumen y la memoria", () -> {
            Tv tv = new Tv().paired();
            Reply r = tv.call("GET", "/api/state", "");
            eq(200, r.status);
            eq("1.2.3", r.json.optString("version"));
            eq(7, r.json.getJSONObject("volume").optInt("level"));
            eq(903, r.json.getJSONObject("ram").optInt("total"));
            yes(!tv.http("GET", "/api/hello", "", "").json.has("version"), "sin vincular no se dice la versión");
        });

        test("un celular quitado deja de entrar", () -> {
            Tv tv = new Tv().paired();
            eq("400 id", tv.call("POST", "/api/devices/remove", "{\"id\":\"../x\"}").error());
            eq(200, tv.call("POST", "/api/devices/remove", "{\"id\":\"" + tv.id + "\"}").status);
            eq("401 unpaired", tv.call("GET", "/api/devices", "").error());
        });

        test("las teclas salen de la lista fija y el texto va codificado", () -> {
            Tv tv = new Tv().paired();
            for (int i = 0; i < 100 && tv.remote.keys.state() != Keys.State.READY; i++) Thread.sleep(20);
            Adb.SENT.clear();
            eq(200, tv.call("POST", "/api/key", "{\"key\":\"ok\",\"long\":true}").status);
            eq("400 key", tv.call("POST", "/api/key", "{\"key\":\"223\"}").error());
            eq(200, tv.call("POST", "/api/text", "{\"text\":\"a; reboot\\nk 26\",\"del\":2}").status);
            eq("413 too_long", tv.call("POST", "/api/text", "{\"text\":\"" + "x".repeat(201) + "\"}").error());
            String text = Base64.getEncoder().encodeToString("a; reboot\nk 26".getBytes(StandardCharsets.UTF_8));
            eq(java.util.Arrays.asList("l 23", "k 67", "k 67", "t " + text), new java.util.ArrayList<>(Adb.SENT));
        });

        test("la barra se cambia solo con nombres de paquete válidos", () -> {
            Tv tv = new Tv().paired();
            eq(200, tv.call("POST", "/api/layout", "{\"pinned\":[\"com.a\",\"com.b\",\"com.a\",\"x y\",\"a,b\"]}").status);
            eq("com.a,com.b", tv.ctx.getSharedPreferences("layout", 0).getString("pinned", null));
            eq("400 bad_request", tv.call("POST", "/api/layout", "{\"pinned\":7}").error());
            eq("400 bad_request", tv.call("POST", "/api/layout", "{roto").error());
        });

        test("rutas y métodos desconocidos", () -> {
            Tv tv = new Tv().paired();
            eq("404 not_found", tv.http("GET", "/../etc", "", "").error());
            eq("404 not_found", tv.call("POST", "/api/shell", "{}").error());
            eq("405 method", tv.call("GET", "/api/key", "").error());
            eq("405 method", tv.http("GET", "/api/pair", "", "").error());
        });

        test("corta peticiones demasiado grandes o mal hechas", () -> {
            Tv tv = new Tv();
            String h = "POST /api/pair HTTP/1.1\r\nHost: " + HOST + "\r\n";
            for (String bad : new String[]{"hola\r\n\r\n", h + "Content-Length: 99999\r\n\r\n", h + "Content-Length: -1\r\n\r\n",
                    h + "Transfer-Encoding: chunked\r\n\r\n", h + "X: " + "a".repeat(9000) + "\r\n\r\n", h + "Content-Length: 50\r\n\r\ncorto"}) {
                eq(0, tv.raw(bad).status);
            }
        });

        test("solo atiende direcciones de la red local", () -> {
            for (String ip : new String[]{"127.0.0.1", "10.1.2.3", "172.16.0.9", "192.168.1.7", "169.254.1.1", "::1", "fe80::1", "fd00::1"}) {
                yes(Remote.isLocal(InetAddress.getByName(ip)), ip);
            }
            for (String ip : new String[]{"8.8.8.8", "172.32.0.1", "100.64.0.1", "2001:4860:4860::8888"}) {
                yes(!Remote.isLocal(InetAddress.getByName(ip)), ip);
            }
        });
    }
}
