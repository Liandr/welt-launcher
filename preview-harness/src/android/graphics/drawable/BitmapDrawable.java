package android.graphics.drawable;

import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.RectF;

public class BitmapDrawable extends Drawable {
    private final Bitmap bitmap;
    public BitmapDrawable(Resources resources, Bitmap bitmap) { this.bitmap = bitmap; }
    @Override public void draw(Canvas canvas) {
        canvas.drawBitmap(bitmap, null, new RectF(left, top, right, bottom), null);
    }
}
