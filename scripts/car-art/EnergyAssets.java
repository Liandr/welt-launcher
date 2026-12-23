import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/**
 * Prepares the side view with the battery pack for the «Батарея» tab from the stock VehicleCenter picture
 * (res/mipmap-mdpi-v4/energy_car.png). The preparation script supplies the extracted image and output directory.
 *
 * The frame is 894x490 from (96, 30); DashboardV2.PACK_FAR / PACK_NEAR are measured in this frame. The faint
 * body shell is strengthened for the dark theme and tinted for the light one. The frame cuts the glow under
 * the car, so its left and right ends are faded out instead of ending in a straight line.
 */
public class EnergyAssets {
    static final int LEFT = 96, TOP = 30, RIGHT = 990, BOTTOM = 520, FADE = 64;

    static int clamp(double value) { return (int) Math.max(0, Math.min(255, Math.round(value))); }

    public static void main(String[] args) throws Exception {
        BufferedImage source = ImageIO.read(new File(args[0]));
        boolean fade = args.length < 3 || !args[2].equals("--no-fade");
        for (int variant = 0; variant < 2; variant++) {
            BufferedImage result = new BufferedImage(RIGHT - LEFT, BOTTOM - TOP, BufferedImage.TYPE_INT_ARGB);
            for (int y = TOP; y < BOTTOM; y++) for (int x = LEFT; x < RIGHT; x++) {
                int color = source.getRGB(x, y), alpha = color >>> 24;
                int red = (color >> 16) & 255, green = (color >> 8) & 255, blue = color & 255;
                boolean solid = alpha >= 200;
                if (!solid) {
                    if ((red + green + blue) / 3.0 > 150) { // The translucent white shell and the glow.
                        if (variant == 0) { alpha = clamp(alpha * 2.6); red = clamp(red * .80); green = clamp(green * .90); blue = 255; }
                        else { alpha = clamp(alpha * 3.2); red = 70; green = 100; blue = 140; }
                    } else if (variant == 0) alpha = clamp(alpha * .35); // The ground shadow is hardly seen on dark.
                }
                if (fade && !solid) {
                    double edge = Math.min(x - LEFT, RIGHT - 1 - x) / (double) FADE;
                    if (edge < 1) alpha = clamp(alpha * edge * edge * (3 - 2 * edge));
                }
                result.setRGB(x - LEFT, y - TOP, (alpha << 24) | (red << 16) | (green << 8) | blue);
            }
            ImageIO.write(result, "png", new File(args[1], "car_energy_" + (variant == 0 ? "dark" : "light") + ".png"));
        }
    }
}
