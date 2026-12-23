package android.graphics;

import java.awt.geom.Point2D;

public class RadialGradient extends Shader {
    public RadialGradient(float x, float y, float radius, int[] colors, float[] positions, TileMode mode) {
        paint = new java.awt.RadialGradientPaint(new Point2D.Float(x, y), radius,
                stops(positions, colors.length), colors(colors));
    }

    public RadialGradient(float x, float y, float radius, int color0, int color1, TileMode mode) {
        this(x, y, radius, new int[]{color0, color1}, null, mode);
    }
}
