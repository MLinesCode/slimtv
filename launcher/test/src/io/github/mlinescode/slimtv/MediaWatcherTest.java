package io.github.mlinescode.slimtv;

import static io.github.mlinescode.slimtv.Tests.eq;
import static io.github.mlinescode.slimtv.Tests.test;
import static io.github.mlinescode.slimtv.Tests.yes;

import android.graphics.Bitmap;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.os.Handler;

import java.io.File;
import java.nio.file.Files;
import java.util.List;
import java.util.concurrent.CountDownLatch;

final class MediaWatcherTest {
    private static final int PAUSED = 2, PLAYING = 3;
    private static final String APP = "com.app";

    private static final class Tv {
        final MediaWatcher w = new MediaWatcher();
        final MediaController c = new MediaController(APP);
        Tv() throws Exception {
            w.files = Files.createTempDirectory("slimtv").toFile();
            w.track(List.of(c));
        }
        NowPlaying.Program saved() { return NowPlaying.load(w).get(APP); }
        int writes() { w.getSharedPreferences("now_playing", 0); return w.prefs.get("now_playing").writes; }
        File[] art() { File[] f = new File(w.files, "art").listFiles(); return f == null ? new File[0] : f; }
    }

    private static MediaMetadata meta(String title, String sub, Bitmap art) {
        MediaMetadata m = new MediaMetadata().with("android.media.metadata.TITLE", title)
                .with("android.media.metadata.ARTIST", sub).with("android.media.metadata.DURATION", 100_000L);
        return art == null ? m : m.with("android.media.metadata.ART", art);
    }

    /** Espera a que el hilo de fondo termine y corre lo que dejó para el hilo principal. */
    private static void settle() throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        Util.io(done::countDown);
        done.await();
        Handler.advance(0);
    }

    static void run() {
        test("guarda título, posición y duración", () -> {
            Tv tv = new Tv();
            tv.c.play(meta("Cap. 1", "La serie", null));
            tv.c.state(PLAYING, 5_000);
            Handler.advance(3_000);
            tv.c.state(PAUSED, 8_000);
            NowPlaying.Program p = tv.saved();
            eq("Cap. 1", p.title);
            eq("La serie", p.subtitle);
            eq(8_000L, p.position);
            eq(100_000L, p.duration);
        });

        test("mientras suena escribe como mucho cada 10 s y calcula la posición", () -> {
            Tv tv = new Tv();
            tv.c.play(meta("Canción", "Artista", null));
            tv.c.state(PLAYING, 0);
            int before = tv.writes();
            for (int s = 1; s <= 30; s++) { Handler.advance(1_000); tv.c.state(PLAYING, s * 1_000L); }
            int writes = tv.writes() - before;
            yes(writes >= 2 && writes <= 3, writes + " escrituras en 30 s");
            before = tv.writes();
            tv.c.state(PAUSED, 30_500);
            eq(before + 1, tv.writes());
            eq(30_500L, tv.saved().position);
            Handler.advance(60_000);
            eq(before + 1, tv.writes());
        });

        test("al cerrarse la app se guarda lo último", () -> {
            Tv tv = new Tv();
            tv.c.play(meta("Película", "", null));
            tv.c.state(PLAYING, 1_000);
            Handler.advance(4_000);
            tv.w.track(List.of());
            eq(5_000L, tv.saved().position);
            eq(null, tv.c.callback);
        });

        test("guarda la portada y borra la anterior", () -> {
            Tv tv = new Tv();
            tv.c.play(meta("Uno", "A", new Bitmap(400, 400, 1)));
            settle();
            String first = tv.saved().art;
            yes(first != null && first.startsWith("file:"), "portada: " + first);
            Thread.sleep(5); // el nombre del archivo lleva la hora
            tv.c.play(meta("Dos", "A", new Bitmap(400, 400, 2)));
            settle();
            yes(!first.equals(tv.saved().art), "portada nueva");
            eq("Dos", tv.saved().title);
            eq(1, tv.art().length);
        });

        test("otro episodio con la misma imagen conserva la portada", () -> {
            Tv tv = new Tv();
            tv.c.play(meta("Cap. 1", "Serie", new Bitmap(400, 400, 7)));
            settle();
            String art = tv.saved().art;
            tv.c.play(meta("Cap. 2", "Serie", new Bitmap(400, 400, 7)));
            settle();
            eq("Cap. 2", tv.saved().title);
            eq(art, tv.saved().art);
        });

        test("si la canción cambia mientras se guarda la portada, gana la última", () -> {
            Tv tv = new Tv();
            tv.c.play(meta("Uno", "A", new Bitmap(400, 400, 1)));
            tv.c.play(meta("Dos", "A", new Bitmap(400, 400, 2)));
            settle();
            eq("Dos", tv.saved().title);
            eq(1, tv.art().length);
            yes(tv.saved().art.endsWith(tv.art()[0].getName()), "la portada guardada existe");
        });

        test("una sesión sin título no borra lo guardado, y Olvidar sí", () -> {
            Tv tv = new Tv();
            tv.c.play(meta("Uno", "A", new Bitmap(10, 10, 1)));
            settle();
            tv.c.play(meta("", "", null));
            eq("Uno", tv.saved().title);
            NowPlaying.forget(tv.w, APP);
            eq(null, tv.saved());
            eq(0, tv.art().length);
        });
    }
}
