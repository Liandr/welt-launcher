import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import javax.imageio.ImageIO;

/**
 * Prepares the body pictures of the top card from the stock VehicleCenter.apk, one per paint.
 *
 * Called by scripts/prepare-car-art.py with a local VehicleCenter.apk and output directory.
 *
 * Every stock picture is 1080x707 with the car on a translucent turntable. The same frame is cut from each,
 * the turntable is dropped by its alpha, and the result is reduced to the size the launcher draws it at
 * (DashboardV2.HERO_WIDTH x HERO_HEIGHT), so the head unit shows it pixel for pixel.
 */
public class CarAssets {
    /** Stock names after "carset_mark_01_"; Equipment.paint() returns the same words. */
    static final String[] PAINTS = {"red", "black", "blue", "white", "golden", "bluepro",
            "redmy20", "blackmy20", "whitemy20", "goldmy20", "bluemy20", "graymy20"};
    /** Frame that holds the opaque car of every variant (their bounds span 203..920 x 109..511). */
    static final int LEFT = 198, TOP = 104, RIGHT = 926, BOTTOM = 516;
    static final int WIDTH = 441, HEIGHT = 249;

    public static void main(String[] args) throws Exception {
        File out = new File(args[1]);
        BufferedImage[] results = new BufferedImage[PAINTS.length];
        try (ZipFile apk = new ZipFile(args[0])) {
            for (int i = 0; i < PAINTS.length; i++) {
                String entryName = "res/mipmap-mdpi-v4/carset_mark_01_" + PAINTS[i] + ".png";
                ZipEntry entry = apk.getEntry(entryName);
                if (entry == null) throw new IllegalStateException("Missing " + entryName);
                byte[] bytes;
                try (InputStream input = apk.getInputStream(entry)) { bytes = readAll(input); }
                BufferedImage source = ImageIO.read(new java.io.ByteArrayInputStream(bytes));
                if (source.getWidth() != 1080 || source.getHeight() != 707) throw new IllegalStateException(entryName + " changed size");
                results[i] = reduce(cut(source));
                ImageIO.write(results[i], "png", new File(out, "car_hero_" + PAINTS[i] + ".png"));
                System.out.println("car_hero_" + PAINTS[i] + ".png <- " + entryName + " sha256 " + sha256(bytes));
            }
        }
        if (args.length > 2) sheet(results, new File(args[2]));
    }

    /** Cuts the frame and removes the turntable: it is translucent, the car is opaque. */
    static BufferedImage cut(BufferedImage source) {
        BufferedImage car = new BufferedImage(RIGHT - LEFT, BOTTOM - TOP, BufferedImage.TYPE_INT_ARGB);
        for (int y = TOP; y < BOTTOM; y++) for (int x = LEFT; x < RIGHT; x++) {
            int color = source.getRGB(x, y), alpha = color >>> 24;
            double keep = alpha >= 246 ? 1 : alpha <= 170 ? 0 : (alpha - 170) / 76.0;
            car.setRGB(x - LEFT, y - TOP, ((int) Math.round(alpha * keep) << 24) | (color & 0xffffff));
        }
        return car;
    }

    /** Area average on premultiplied colour, so transparent pixels do not tint the edge. */
    static BufferedImage reduce(BufferedImage source) {
        int w = source.getWidth(), h = source.getHeight();
        double sx = (double) w / WIDTH, sy = (double) h / HEIGHT;
        BufferedImage result = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < HEIGHT; y++) for (int x = 0; x < WIDTH; x++) {
            double x0 = x * sx, x1 = (x + 1) * sx, y0 = y * sy, y1 = (y + 1) * sy;
            double a = 0, r = 0, g = 0, b = 0, area = 0;
            for (int v = (int) Math.floor(y0); v < Math.min(h, (int) Math.ceil(y1)); v++) {
                double wy = Math.min(y1, v + 1) - Math.max(y0, v);
                for (int u = (int) Math.floor(x0); u < Math.min(w, (int) Math.ceil(x1)); u++) {
                    double weight = wy * (Math.min(x1, u + 1) - Math.max(x0, u));
                    int color = source.getRGB(u, v);
                    double alpha = (color >>> 24) / 255.0;
                    a += weight * alpha;
                    r += weight * alpha * ((color >> 16) & 255);
                    g += weight * alpha * ((color >> 8) & 255);
                    b += weight * alpha * (color & 255);
                    area += weight;
                }
            }
            int alpha = (int) Math.round(255 * a / area);
            result.setRGB(x, y, a <= 0 ? 0 : (alpha << 24) | (channel(r / a) << 16) | (channel(g / a) << 8) | channel(b / a));
        }
        return result;
    }

    static int channel(double value) { return (int) Math.max(0, Math.min(255, Math.round(value))); }

    static void sheet(BufferedImage[] cars, File file) throws Exception {
        int columns = 3, rows = (cars.length + columns - 1) / columns, cellW = WIDTH + 20, cellH = HEIGHT + 34;
        BufferedImage sheet = new BufferedImage(columns * cellW * 2, rows * cellH, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = sheet.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setColor(new Color(0x101b2d)); g.fillRect(0, 0, columns * cellW, rows * cellH);
        g.setColor(new Color(0xe9eef5)); g.fillRect(columns * cellW, 0, columns * cellW, rows * cellH);
        g.setFont(new Font("SansSerif", Font.PLAIN, 15));
        for (int i = 0; i < cars.length; i++) for (int theme = 0; theme < 2; theme++) {
            int x = theme * columns * cellW + (i % columns) * cellW + 10, y = (i / columns) * cellH + 26;
            g.drawImage(cars[i], x, y, null);
            g.setColor(theme == 0 ? Color.WHITE : Color.BLACK);
            g.drawString(PAINTS[i], x, y - 8);
        }
        ImageIO.write(sheet, "png", file);
    }

    static byte[] readAll(InputStream input) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] buffer = new byte[65536];
        for (int n; (n = input.read(buffer)) > 0; ) bytes.write(buffer, 0, n);
        return bytes.toByteArray();
    }

    static String sha256(byte[] bytes) throws Exception {
        StringBuilder hex = new StringBuilder();
        for (byte b : MessageDigest.getInstance("SHA-256").digest(bytes)) hex.append(String.format("%02x", b));
        return hex.toString();
    }
}
