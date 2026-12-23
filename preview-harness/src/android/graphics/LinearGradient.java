package android.graphics;

import java.awt.geom.Point2D;

public class LinearGradient extends Shader {
    public LinearGradient(float x0, float y0, float x1, float y1, int[] colors, float[] positions, TileMode mode) {
        paint = new java.awt.LinearGradientPaint(new Point2D.Float(x0, y0), new Point2D.Float(x1, y1),
                stops(positions, colors.length), colors(colors));
    }

    public LinearGradient(float x0, float y0, float x1, float y1, int color0, int color1, TileMode mode) {
        this(x0, y0, x1, y1, new int[]{color0, color1}, null, mode);
    }
}
