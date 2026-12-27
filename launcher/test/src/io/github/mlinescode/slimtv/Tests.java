package io.github.mlinescode.slimtv;

import java.util.Objects;

/** Corre todas las pruebas: pwsh scripts/test.ps1 */
public final class Tests {
    interface Body { void run() throws Exception; }
    private static int passed, failed;

    static void test(String name, Body b) {
        try {
            b.run();
            passed++;
            System.out.println("  ok     " + name);
        } catch (Throwable t) {
            failed++;
            System.out.println("  FALLA  " + name);
            t.printStackTrace(System.out);
        }
    }

    static void eq(Object expected, Object actual) {
        if (!Objects.equals(expected, actual)) throw new AssertionError("esperaba <" + expected + "> y salió <" + actual + ">");
    }

    static void yes(boolean b, String why) { if (!b) throw new AssertionError(why); }

    public static void main(String[] a) throws Exception {
        System.out.println("Control remoto");   RemoteTest.run();
        System.out.println("Nombre fijo");      MdnsTest.run();
        System.out.println("Barra de apps");    RowOrderTest.run();
        System.out.println("Seguías viendo");   MediaWatcherTest.run();
        System.out.println("Código QR");        QrTest.run();
        System.out.println(passed + " bien, " + failed + " mal");
        System.exit(failed == 0 && passed > 0 ? 0 : 1);
    }
}
