package android.text;

public class TextUtils {
    public static boolean isEmpty(CharSequence s) { return s == null || s.length() == 0; }
    public static boolean equals(CharSequence a, CharSequence b) { return a == null ? b == null : b != null && a.toString().equals(b.toString()); }
    public static String join(CharSequence sep, Iterable<?> list) {
        StringBuilder s = new StringBuilder();
        for (Object o : list) { if (s.length() > 0) s.append(sep); s.append(o); }
        return s.toString();
    }
}
