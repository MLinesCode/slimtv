package android.content;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public class MemoryPrefs implements SharedPreferences {
    private final Map<String, Object> map = new ConcurrentHashMap<>();
    /** Cuántas veces se guardó: sirve para comprobar que no se escribe de más. */
    public int writes;

    @SuppressWarnings("unchecked") private <T> T get(String k, T def) { Object v = map.get(k); return v == null ? def : (T) v; }
    public Map<String, ?> getAll() { return new HashMap<>(map); }
    public String getString(String k, String d) { return get(k, d); }
    public Set<String> getStringSet(String k, Set<String> d) { return get(k, d); }
    public int getInt(String k, int d) { return get(k, d); }
    public long getLong(String k, long d) { return get(k, d); }
    public float getFloat(String k, float d) { return get(k, d); }
    public boolean getBoolean(String k, boolean d) { return get(k, d); }
    public boolean contains(String k) { return map.containsKey(k); }
    public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) { }
    public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) { }

    public Editor edit() {
        return new Editor() {
            private final Map<String, Object> put = new HashMap<>();
            private final Set<String> remove = new HashSet<>();
            private Editor set(String k, Object v) { if (v == null) remove.add(k); else put.put(k, v); return this; }
            public Editor putString(String k, String v) { return set(k, v); }
            public Editor putStringSet(String k, Set<String> v) { return set(k, v); }
            public Editor putInt(String k, int v) { return set(k, v); }
            public Editor putLong(String k, long v) { return set(k, v); }
            public Editor putFloat(String k, float v) { return set(k, v); }
            public Editor putBoolean(String k, boolean v) { return set(k, v); }
            public Editor remove(String k) { return set(k, null); }
            public Editor clear() { remove.addAll(map.keySet()); return this; }
            public boolean commit() { apply(); return true; }
            public void apply() { map.keySet().removeAll(remove); map.putAll(put); writes++; }
        };
    }
}
