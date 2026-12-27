package android.graphics;

import java.io.IOException;
import java.io.OutputStream;

/** Imagen de un solo color. */
public class Bitmap {
    public enum CompressFormat { JPEG, PNG }
    private final int w, h, color;
    public Bitmap(int w, int h, int color) { this.w = w; this.h = h; this.color = color; }
    public int getWidth() { return w; }
    public int getHeight() { return h; }
    public int getPixel(int x, int y) { return color; }
    public int getByteCount() { return w * h * 4; }
    public void recycle() { }
    public static Bitmap createScaledBitmap(Bitmap b, int w, int h, boolean f) { return new Bitmap(w, h, b.color); }
    public boolean compress(CompressFormat f, int q, OutputStream o) {
        try { o.write(color); return true; } catch (IOException e) { return false; }
    }
}
