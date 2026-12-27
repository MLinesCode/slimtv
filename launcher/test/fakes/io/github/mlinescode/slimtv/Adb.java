package io.github.mlinescode.slimtv;

import android.content.Context;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;

/** En lugar de la conexión real: anota lo que se le mandaría a la TV. */
final class Adb {
    interface Lines { void onLine(String line); }
    static final List<String> SENT = new CopyOnWriteArrayList<>();
    static volatile boolean available = true;
    private final CountDownLatch closed = new CountDownLatch(1);

    Adb(Context c) { }
    void open(String cmd, int timeout) throws IOException { if (!available) throw new java.net.ConnectException(); }
    void write(String s) throws IOException { SENT.add(s.trim()); }
    void pump(Lines l) throws IOException {
        l.onLine("ready");
        try { closed.await(); } catch (InterruptedException e) { throw new IOException(e); }
    }
    void close() { closed.countDown(); }
}
