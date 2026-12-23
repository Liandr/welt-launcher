package com.welt.launcher;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;

/** A line icon from {@link Icon}, optionally on a soft disc, for native views such as the settings tiles. */
final class IconDrawable extends Drawable {
    private final Icon icon;
    private final int color, disc, size;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int alpha = 255;

    /** Pass a disc colour of 0 for a bare icon that fills the bounds. */
    IconDrawable(Icon icon, int color, int disc, int sizePx) {
        this.icon = icon;
        this.color = color;
        this.disc = disc;
        size = sizePx;
    }

    @Override public void draw(Canvas canvas) {
        Rect bounds = getBounds();
        float x = bounds.exactCenterX(), y = bounds.exactCenterY();
        float side = Math.min(bounds.width(), bounds.height());
        if (side <= 0) return;
        if (disc != 0) {
            paint.setShader(null);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(disc);
            paint.setAlpha((disc >>> 24) * alpha / 255);
            canvas.drawCircle(x, y, side / 2, paint);
        }
        int ink = (color & 0x00ffffff) | (((color >>> 24) * alpha / 255) << 24);
        icon.draw(canvas, paint, x, y, disc != 0 ? side * .58f : side, ink);
    }

    @Override public int getIntrinsicWidth() { return size; }
    @Override public int getIntrinsicHeight() { return size; }
    @Override public void setAlpha(int value) { alpha = value; invalidateSelf(); }
    @Override public void setColorFilter(ColorFilter filter) { }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
