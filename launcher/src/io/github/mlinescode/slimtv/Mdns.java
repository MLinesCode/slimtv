package io.github.mlinescode.slimtv;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.wifi.WifiManager;
import android.os.SystemClock;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.MulticastSocket;
import java.net.NetworkInterface;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Locale;

/**
 * Nombre fijo de la TV en la red local, p. ej. {@code slimtv-3f9a.local}: el router puede cambiarle la
 * IP sin que cambie la dirección. Si el Wi-Fi pierde multicast no siempre se resuelve, por eso el QR
 * sigue usando la IP. Es un mDNS (RFC 6762) mínimo que solo contesta por ese nombre;
 * el de Android no sirve porque anuncia "Android.local" en todas las TVs.
 * El hilo duerme hasta que llega una pregunta o cambia la red.
 */
final class Mdns {
    private static final int PORT = 5353, TYPE_A = 1, TYPE_AAAA = 28, TYPE_NSEC = 47, ANY = 255;
    private static final int TTL_S = 120, LEGACY_TTL_S = 10;

    /** Se elige una vez por TV y no cambia: es la dirección que el celular guarda. */
    final String host;
    private final Context ctx;
    private Inet4Address address;
    private String iface;
    private MulticastSocket socket;
    /** Hay que conservarlo: si el recolector se lo lleva, Android lo suelta. */
    private WifiManager.MulticastLock lock;

    Mdns(Context ctx) {
        this.ctx = ctx;
        SharedPreferences sp = ctx.getSharedPreferences("network", Context.MODE_PRIVATE);
        String h = sp.getString("host", null);
        if (h == null) {
            h = String.format(Locale.US, "slimtv-%04x.local", new SecureRandom().nextInt(0x10000));
            sp.edit().putString("host", h).apply();
        }
        host = h;
    }

    void start() {
        ctx.getSystemService(ConnectivityManager.class).registerDefaultNetworkCallback(new ConnectivityManager.NetworkCallback() {
            @Override public void onLinkPropertiesChanged(Network n, LinkProperties lp) {
                Inet4Address a = null;
                for (LinkAddress la : lp.getLinkAddresses()) {
                    if (la.getAddress() instanceof Inet4Address) { a = (Inet4Address) la.getAddress(); break; }
                }
                update(a, lp.getInterfaceName());
            }
            @Override public void onLost(Network n) { update(null, null); }
        });
        Thread t = new Thread(this::run, "slimtv-mdns");
        t.setDaemon(true);
        t.start();
    }

    /** Otra IP u otra red: se cierra el socket y el hilo vuelve a anunciarse con los datos nuevos. */
    private synchronized void update(Inet4Address a, String name) {
        if (a == null ? address == null : a.equals(address) && name != null && name.equals(iface)) return;
        address = a;
        iface = name;
        if (socket != null) socket.close();
        notifyAll();
    }

    private void run() {
        // Sin este permiso temporal muchos Wi-Fi descartan lo que va dirigido a toda la red.
        WifiManager wm = ctx.getSystemService(WifiManager.class);
        if (wm != null) {
            lock = wm.createMulticastLock("slimtv-mdns");
            lock.acquire();
        }
        while (true) {
            long started = SystemClock.elapsedRealtime();
            try {
                serve();
            } catch (IOException | RuntimeException e) {
                // La red cambió (se reintenta ya) o falló al abrir (sin insistir cada instante).
                if (SystemClock.elapsedRealtime() - started < 1000) SystemClock.sleep(5000);
            }
        }
    }

    private void serve() throws IOException {
        InetAddress group = InetAddress.getByAddress(new byte[]{(byte) 224, 0, 0, (byte) 251});
        try (MulticastSocket s = new MulticastSocket(null)) {
            Inet4Address me;
            synchronized (this) {
                while (address == null || iface == null) {
                    try { wait(); } catch (InterruptedException e) { return; }
                }
                me = address;
                NetworkInterface ni = NetworkInterface.getByName(iface);
                if (ni == null) throw new IOException("sin interfaz");
                s.setReuseAddress(true); // el puerto se comparte con los demás mDNS de la TV
                s.bind(new InetSocketAddress(PORT));
                s.setNetworkInterface(ni);
                s.setTimeToLive(255);
                s.joinGroup(new InetSocketAddress(group, 0), ni);
                socket = s;
            }
            // Se anuncia dos veces: los celulares reemplazan al momento la IP que tenían guardada.
            byte[] hello = response(0, null, me, true, false);
            s.send(new DatagramPacket(hello, hello.length, group, PORT));
            s.setSoTimeout(1000);
            byte[] buf = new byte[1500];
            while (true) {
                DatagramPacket p = new DatagramPacket(buf, buf.length);
                try {
                    s.receive(p);
                } catch (SocketTimeoutException e) {
                    s.setSoTimeout(0);
                    s.send(new DatagramPacket(hello, hello.length, group, PORT));
                    continue;
                }
                if (!Remote.isLocal(p.getAddress())) continue;
                Question q = Question.find(buf, p.getLength(), host);
                if (q == null) continue;
                boolean legacy = p.getPort() != PORT;
                byte[] r = response(legacy ? q.id : 0, legacy ? q : null, me, q.type != TYPE_AAAA, legacy);
                boolean direct = legacy || q.unicast;
                s.send(new DatagramPacket(r, r.length, direct ? p.getAddress() : group, direct ? p.getPort() : PORT));
            }
        }
    }

    // ---------- Mensajes DNS ----------

    static final class Question {
        int id, type;
        boolean unicast;

        /** La pregunta por ese nombre (A, AAAA o cualquiera); null si el paquete no la trae o está mal hecho. */
        static Question find(byte[] b, int len, String host) {
            if (len < 12 || (b[2] & 0xF8) != 0) return null; // solo preguntas normales
            int count = u16(b, 4), pos = 12;
            Question found = null;
            for (int i = 0; i < count; i++) {
                StringBuilder name = new StringBuilder();
                pos = name(b, len, pos, name);
                if (pos < 0 || pos + 4 > len) return found;
                int type = u16(b, pos), cls = u16(b, pos + 2);
                pos += 4;
                if (type != TYPE_A && type != TYPE_AAAA && type != ANY) continue;
                if ((cls & 0x7FFF) != 1 && (cls & 0x7FFF) != ANY) continue;
                if (!host.equalsIgnoreCase(name.toString())) continue;
                if (found != null && found.type != TYPE_AAAA) continue; // con la IPv4 ya va todo
                found = new Question();
                found.id = u16(b, 0);
                found.type = type;
                found.unicast = (cls & 0x8000) != 0;
            }
            return found;
        }

        /** Lee un nombre (con punteros) y devuelve dónde sigue el mensaje, o -1 si es inválido. */
        private static int name(byte[] b, int len, int pos, StringBuilder out) {
            int next = -1;
            for (int jumps = 0; pos < len; ) {
                int n = b[pos] & 0xFF;
                if (n == 0) return next >= 0 ? next : pos + 1;
                if ((n & 0xC0) == 0xC0) {
                    if (pos + 1 >= len || ++jumps > 8) return -1;
                    if (next < 0) next = pos + 2;
                    pos = (n & 0x3F) << 8 | b[pos + 1] & 0xFF;
                    continue;
                }
                if (n > 63 || pos + 1 + n > len || out.length() > 255) return -1;
                if (out.length() > 0) out.append('.');
                out.append(new String(b, pos + 1, n, StandardCharsets.UTF_8));
                pos += 1 + n;
            }
            return -1;
        }

        private static int u16(byte[] b, int i) { return (b[i] & 0xFF) << 8 | b[i + 1] & 0xFF; }
    }

    /**
     * Respuesta con la IPv4 (si withA) y un NSEC: "este nombre solo tiene IPv4". Sin él, el iPhone se
     * queda esperando una IPv6 que no existe. A quien pregunta como DNS clásico se le repite la pregunta.
     */
    private byte[] response(int id, Question legacy, Inet4Address ip, boolean withA, boolean isLegacy) {
        ByteArrayOutputStream o = new ByteArrayOutputStream(96);
        int ttl = isLegacy ? LEGACY_TTL_S : TTL_S, cls = isLegacy ? 1 : 0x8001; // 0x8000: reemplaza lo guardado
        u16(o, id); u16(o, 0x8400);
        u16(o, legacy != null ? 1 : 0); u16(o, withA ? 2 : 1); u16(o, 0); u16(o, 0);
        // El nombre completo va una vez, siempre en el byte 12; después se apunta ahí (0xC00C).
        if (legacy != null) { name(o); u16(o, legacy.type); u16(o, 1); }
        if (withA) {
            if (legacy != null) u16(o, 0xC00C); else name(o);
            u16(o, TYPE_A); u16(o, cls); u16(o, 0); u16(o, ttl);
            u16(o, 4); o.write(ip.getAddress(), 0, 4);
        }
        if (withA || legacy != null) u16(o, 0xC00C); else name(o);
        u16(o, TYPE_NSEC); u16(o, cls); u16(o, 0); u16(o, ttl);
        u16(o, 5); u16(o, 0xC00C); o.write(0); o.write(1); o.write(0x40); // mapa de tipos: solo A
        return o.toByteArray();
    }

    private void name(ByteArrayOutputStream o) {
        for (String part : host.split("\\.")) {
            byte[] b = part.getBytes(StandardCharsets.UTF_8);
            o.write(b.length);
            o.write(b, 0, b.length);
        }
        o.write(0);
    }

    private static void u16(ByteArrayOutputStream o, int v) { o.write(v >> 8); o.write(v); }
}
