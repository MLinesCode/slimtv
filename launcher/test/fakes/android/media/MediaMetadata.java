package android.media;

import android.graphics.Bitmap;

public class MediaMetadata {
    private final java.util.Map<String, Object> map = new java.util.HashMap<>();
    public MediaMetadata with(String k, Object v) { map.put(k, v); return this; }
    public CharSequence getText(String k) { return (CharSequence) map.get(k); }
    public Bitmap getBitmap(String k) { return (Bitmap) map.get(k); }
    public long getLong(String k) { Object v = map.get(k); return v == null ? 0 : (Long) v; }
}
