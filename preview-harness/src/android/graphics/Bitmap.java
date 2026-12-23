package android.graphics;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.OutputStream;
import javax.imageio.ImageIO;

public class Bitmap {
    public enum Config { ARGB_8888 }
    public enum CompressFormat { PNG }
    final BufferedImage image;
    /** Name of the drawable the picture was decoded from; test harness only. */
    public String resource;

    Bitmap(BufferedImage image) { this.image = image; }
    public static Bitmap createBitmap(int width, int height, Config config) {
        return new Bitmap(new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB));
    }
    public boolean compress(CompressFormat format, int quality, OutputStream stream) {
        try { return ImageIO.write(image, "png", stream); }
        catch (IOException error) { return false; }
    }
    public void recycle() { image.flush(); }
    public int getWidth() { return image.getWidth(); }
    public int getHeight() { return image.getHeight(); }
}
