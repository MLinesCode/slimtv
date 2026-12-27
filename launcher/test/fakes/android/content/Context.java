package android.content;

import java.io.File;
import java.util.HashMap;
import java.util.Map;

/** Solo lo que usan las clases probadas. Los datos quedan en memoria y los archivos en `files`. */
public class Context {
    public static final int MODE_PRIVATE = 0;
    public final Map<String, MemoryPrefs> prefs = new HashMap<>();
    public File files;

    public Context getApplicationContext() { return this; }
    public String getPackageName() { return "io.github.mlinescode.slimtv"; }
    public String getPackageCodePath() { return "/data/app/slimtv.apk"; }
    public File getFilesDir() { return files; }
    public SharedPreferences getSharedPreferences(String name, int mode) {
        return prefs.computeIfAbsent(name, k -> new MemoryPrefs());
    }
    public final <T> T getSystemService(Class<T> c) {
        return c == android.net.ConnectivityManager.class ? c.cast(new android.net.ConnectivityManager()) : null;
    }
}
