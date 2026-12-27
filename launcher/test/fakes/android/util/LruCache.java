package android.util;

public class LruCache<K, V> {
    private final java.util.Map<K, V> map = new java.util.HashMap<>();
    public LruCache(int max) { }
    protected int sizeOf(K k, V v) { return 1; }
    public final V get(K k) { return map.get(k); }
    public final V put(K k, V v) { return map.put(k, v); }
}
