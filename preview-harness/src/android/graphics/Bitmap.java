package android.graphics;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.OutputStream;
import javax.imageio.ImageIO;

public class Bitmap {
    public enum Config { ARGB_8888, ALPHA_8 }
    public enum CompressFormat { PNG }
    public static final int DENSITY_NONE = 0;
    public final BufferedImage image;
    /** Only a mask: the colour comes from the paint. */
    final boolean mask;
    /** On the unit a picture with a density of its own may be scaled for the screen. */
    public int density = 160;
    /** Name of the drawable the picture was decoded from; test harness only. */
    public String resource;

    Bitmap(BufferedImage image) { this(image, false); }
    private Bitmap(BufferedImage image, boolean mask) {
        this.image = image;
        this.mask = mask;
    }
    public void setDensity(int value) { density = value; }
    public static Bitmap createBitmap(int width, int height, Config config) {
        return new Bitmap(new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB), config == Config.ALPHA_8);
    }
    public boolean compress(CompressFormat format, int quality, OutputStream stream) {
        try { return ImageIO.write(image, "png", stream); }
        catch (IOException error) { return false; }
    }
    public void recycle() { image.flush(); }
    public int getWidth() { return image.getWidth(); }
    public int getHeight() { return image.getHeight(); }
}
