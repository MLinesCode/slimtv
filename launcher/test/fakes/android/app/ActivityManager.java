package android.app;

public class ActivityManager {
    public static class MemoryInfo { public long availMem, totalMem; }
    public void getMemoryInfo(MemoryInfo i) { i.availMem = 200L << 20; i.totalMem = 903L << 20; }
}
