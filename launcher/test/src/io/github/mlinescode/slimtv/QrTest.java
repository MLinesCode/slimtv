package io.github.mlinescode.slimtv;

import static io.github.mlinescode.slimtv.Tests.eq;
import static io.github.mlinescode.slimtv.Tests.test;

import java.util.Arrays;

final class QrTest {
    static void run() {
        // Huella del código que hoy leen los celulares: si cambia, hay que volver a escanearlo de verdad.
        test("el QR de vincular no cambió", () -> {
            boolean[][] m = Qr.encode("http://192.168.1.50:8765/#c=482913");
            eq(29, m.length);
            eq(QR_HASH, Arrays.deepHashCode(m));
        });
        test("el tamaño crece con el texto y hay un límite", () -> {
            eq(21, Qr.encode("a").length);
            try { Qr.encode("x".repeat(500)); } catch (IllegalArgumentException e) { return; }
            throw new AssertionError("debía rechazarlo");
        });
    }
    private static final int QR_HASH = -203423791;
}
