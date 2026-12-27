package android.os;

/** Reloj que las pruebas adelantan a mano. */
public class SystemClock {
    public static volatile long now = 1_000_000;
    public static long elapsedRealtime() { return now; }
    public static void sleep(long ms) { now += ms; }
}
