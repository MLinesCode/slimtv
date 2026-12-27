package io.github.mlinescode.slimtv;

import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
import android.media.MediaMetadata;
import android.media.session.PlaybackState;
import android.os.Process;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.Interpolator;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Lo que comparten el inicio, el protector de pantalla, el control remoto y MediaWatcher. */
final class Util {
    static final Locale ES = new Locale("es", "MX");
    /** Sin estado: una sola instancia sirve para todas las animaciones. */
    static final Interpolator DECELERATE = new DecelerateInterpolator();

    /**
     * Un solo hilo de fondo para todo el proceso: las tareas salen en el orden en que entraron
     * (la última siempre gana) y el hilo se va solo tras 20 s sin trabajo.
     */
    private static final ThreadPoolExecutor IO = new ThreadPoolExecutor(1, 1, 20, TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(), r -> new Thread(() -> {
                Process.setThreadPriority(Process.THREAD_PRIORITY_DEFAULT + Process.THREAD_PRIORITY_LESS_FAVORABLE);
                r.run();
            }, "slimtv-io"));
    static { IO.allowCoreThreadTimeOut(true); }

    private Util() { }

    static void io(Runnable r) { IO.execute(r); }

    /** Copia independiente de un drawable (los de otras apps comparten estado entre vistas). */
    static Drawable copy(Drawable d) {
        if (d == null) return null;
        Drawable.ConstantState cs = d.getConstantState();
        return cs != null ? cs.newDrawable().mutate() : d;
    }

    /** "Domingo 27 de diciembre  ·  Buenas tardes, Mike" (sin nombre si viene vacío). */
    static String dateLine(Date now, String name) {
        int h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        String greet = h < 6 ? "Buenas noches" : h < 12 ? "Buenos días" : h < 19 ? "Buenas tardes" : "Buenas noches";
        if (!name.isEmpty()) greet += ", " + name;
        String d = new SimpleDateFormat("EEEE d 'de' MMMM", ES).format(now);
        return Character.toUpperCase(d.charAt(0)) + d.substring(1) + "  ·  " + greet;
    }

    // ---------- Sesiones de reproducción ----------

    /** Primer texto no vacío entre esas claves; null si no hay. */
    static String metaText(MediaMetadata m, String... keys) {
        for (String k : keys) {
            CharSequence v = m.getText(k);
            if (!TextUtils.isEmpty(v)) return v.toString().trim();
        }
        return null;
    }

    static Bitmap metaBitmap(MediaMetadata m, String... keys) {
        for (String k : keys) {
            Bitmap b = m.getBitmap(k);
            if (b != null) return b;
        }
        return null;
    }

    static boolean isPlaying(PlaybackState s) {
        return s != null && s.getState() == PlaybackState.STATE_PLAYING;
    }

    /** Posición de este instante: la app solo informa cada tanto, lo demás se calcula. */
    static long livePosition(PlaybackState s) {
        long pos = s.getPosition();
        if (pos < 0 || !isPlaying(s)) return pos;
        return pos + (long) ((SystemClock.elapsedRealtime() - s.getLastPositionUpdateTime()) * s.getPlaybackSpeed());
    }
}
