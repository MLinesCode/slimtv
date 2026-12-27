package io.github.mlinescode.slimtv;

import static io.github.mlinescode.slimtv.Tests.eq;
import static io.github.mlinescode.slimtv.Tests.test;
import static io.github.mlinescode.slimtv.Tests.yes;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.util.Arrays;
import java.util.Random;

final class MdnsTest {
    private static final int A = 1, AAAA = 28, TXT = 16, IN = 1;

    private static void u16(ByteArrayOutputStream o, int... vs) { for (int v : vs) { o.write(v >> 8); o.write(v); } }

    private static byte[] query(int id, int cls, String name, int... types) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        u16(o, id, 0, types.length, 0, 0, 0);
        for (int i = 0; i < types.length; i++) {
            if (i > 0) u16(o, 0xC00C); // como los celulares: el nombre repetido va como puntero
            else {
                for (String p : name.split("\\.")) { o.write(p.length()); o.writeBytes(p.getBytes()); }
                o.write(0);
            }
            u16(o, types[i], cls);
        }
        return o.toByteArray();
    }

    private static Mdns.Question find(byte[] b, String host) { return Mdns.Question.find(b, b.length, host); }

    static void run() throws Exception {
        Inet4Address ip = (Inet4Address) InetAddress.getByName("192.168.1.50");

        test("el nombre se elige una vez y se conserva", () -> {
            Context c = new Context();
            String h = new Mdns(c).host;
            yes(h.matches("slimtv-[0-9a-f]{4}\\.local"), h);
            eq(h, new Mdns(c).host);
        });

        test("entiende las preguntas por su nombre y ninguna otra", () -> {
            String h = "slimtv-3f9a.local";
            eq(A, find(query(7, IN, h, A), h).type);
            eq(7, find(query(7, IN, h, A), h).id);
            eq(A, find(query(0, IN, "SlimTV-3F9A.local", A), h).type);
            eq(AAAA, find(query(0, IN, h, AAAA), h).type);
            eq(A, find(query(0, IN, h, AAAA, A), h).type);
            eq(true, find(query(0, 0x8001, h, A), h).unicast);
            eq(null, find(query(0, IN, h, TXT), h));
            eq(null, find(query(0, IN, "slimtv-0000.local", A), h));
            byte[] answer = query(0, IN, h, A);
            answer[2] = (byte) 0x84;
            eq(null, find(answer, h));
        });

        test("aguanta paquetes rotos y punteros en círculo", () -> {
            String h = "slimtv-3f9a.local";
            byte[] ok = query(0, IN, h, A), loop = Arrays.copyOf(ok, 18);
            for (int n = 0; n < ok.length; n++) eq(null, Mdns.Question.find(ok, n, h));
            loop[12] = (byte) 0xC0; loop[13] = 12;
            eq(null, find(loop, h));
            Random r = new Random(1);
            for (int i = 0; i < 50_000; i++) {
                byte[] b = new byte[r.nextInt(80)];
                r.nextBytes(b);
                if (b.length > 5) { b[2] = 0; b[4] = 0; b[5] &= 7; }
                find(b, h);
            }
        });

        test("contesta su IP y avisa que no tiene IPv6", () -> {
            Mdns m = new Mdns(new Context());
            byte[] r = m.response(0, null, ip, true, false);
            eq(2, (int) r[7]);
            int a = 12 + m.host.length() + 2; // tras la cabecera y el nombre
            eq(A, (int) r[a + 1]);
            eq(120, (int) r[a + 7]);
            yes(Arrays.equals(ip.getAddress(), Arrays.copyOfRange(r, a + 10, a + 14)), "IP");
            eq(47, (int) r[a + 17]);
            Mdns.Question q = find(query(0x1234, IN, m.host, A), m.host);
            byte[] legacy = m.response(q.id, q, ip, true, true);
            eq(0x12, (int) legacy[0]);
            eq(1, (int) legacy[5]);
        });
    }
}
