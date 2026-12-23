package android.graphics;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Iterator;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.MemoryCacheImageInputStream;

public class BitmapFactory {
    public static class Options {
        public boolean inJustDecodeBounds;
        public int outWidth = -1, outHeight = -1;
    }
    public static Bitmap decodeByteArray(byte[] data, int offset, int length) {
        return decodeByteArray(data, offset, length, null);
    }
    public static Bitmap decodeByteArray(byte[] data, int offset, int length, Options options) {
        try (MemoryCacheImageInputStream input = new MemoryCacheImageInputStream(
                new ByteArrayInputStream(data, offset, length))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) return null;
            ImageReader reader = readers.next();
            try {
                reader.setInput(input);
                if (options != null && options.inJustDecodeBounds) {
                    options.outWidth = reader.getWidth(0);
                    options.outHeight = reader.getHeight(0);
                    return null;
                }
                return new Bitmap(reader.read(0));
            } finally { reader.dispose(); }
        } catch (IOException error) { return null; }
    }
    private static final java.util.HashMap<Integer, Bitmap> RESOURCES = new java.util.HashMap<Integer, Bitmap>();

    /** Loads the real drawable-nodpi PNG whose generated R.drawable id matches. */
    public static Bitmap decodeResource(android.content.res.Resources r, int id) {
        Bitmap cached = RESOURCES.get(id);
        if (cached != null) return cached;
        try {
            String name = null;
            for (java.lang.reflect.Field field : Class.forName("com.welt.launcher.R$drawable").getFields()) {
                if (field.getInt(null) == id) name = field.getName();
            }
            if (name == null) throw new IllegalStateException("Unknown drawable id " + id);
            java.io.File file = new java.io.File(System.getProperty("preview.res"), "drawable-nodpi/" + name + ".png");
            Bitmap bitmap = new Bitmap(javax.imageio.ImageIO.read(file));
            bitmap.resource = name;
            RESOURCES.put(id, bitmap);
            return bitmap;
        } catch (Exception e) { throw new IllegalStateException(e); }
    }
}
