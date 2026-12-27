package android.net;

public class Uri {
    private final String s;
    private Uri(String s) { this.s = s; }
    public static Uri fromFile(java.io.File f) { return new Uri("file://" + f.getPath().replace('\\', '/')); }
    @Override public String toString() { return s; }
}
