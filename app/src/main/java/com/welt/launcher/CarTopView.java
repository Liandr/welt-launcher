package com.welt.launcher;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;

import com.welt.launcher.vehicle.VehicleState;

import java.util.Arrays;
import java.util.List;

/**
 * Top view of the car for the second edition: doors swing on their forward hinges, the sunroof panel
 * slides aft, and lit lamps throw beams. Drawn in a 236 x 400 box with the bonnet at the top.
 * A value that the car has not reported is drawn neutral, never as a closed or switched-off state.
 */
final class CarTopView {
    /** The body is drawn around x = 110; the box is wider so that an open door stays inside it. */
    private static final float WIDTH = 236, HEIGHT = 400, CENTER = 110, SHIFT = (WIDTH - 220) / 2, DOOR_ANGLE = 44;
    /** Units around the box: the high beams reach a little above it. */
    private static final float MARGIN = 8;
    private static final float[] DOOR_TOP = {158, 158, 240, 240}, DOOR_LENGTH = {80, 80, 68, 68};

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path body = new Path(), shape = new Path();
    private final RectF rect = new RectF();
    /** The ready picture and everything it was drawn from. */
    private Bitmap picture;
    private List<Object> shown;
    private Theme shaderTheme;
    private Shader bodyFill, roofFill, glassFill, lowBeam, highBeam, ground;
    private int bodyEdge, detail, wheel, lampOff, lampOn, rearOff, rearOn, opening;

    CarTopView() {
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        body.moveTo(110, 56);
        body.cubicTo(140, 56, 164, 60, 170, 84);
        body.cubicTo(174, 100, 176, 120, 176, 140);
        body.lineTo(176, 300);
        body.cubicTo(176, 322, 172, 340, 164, 348);
        body.cubicTo(152, 356, 130, 357, 110, 357);
        body.cubicTo(90, 357, 68, 356, 56, 348);
        body.cubicTo(48, 340, 44, 322, 44, 300);
        body.lineTo(44, 140);
        body.cubicTo(44, 120, 46, 100, 50, 84);
        body.cubicTo(56, 60, 80, 56, 110, 56);
        body.close();
    }

    private void prepare(Theme t) {
        if (shaderTheme == t) return;
        shaderTheme = t;
        boolean light = t.light;
        bodyFill = new LinearGradient(44, 0, 176, 0,
                new int[]{light ? 0xffdfe6ee : 0xff25364a, light ? 0xffffffff : 0xff3d516a, light ? 0xffdfe6ee : 0xff25364a},
                new float[]{0, .5f, 1}, Shader.TileMode.CLAMP);
        roofFill = new LinearGradient(64, 0, 156, 0,
                new int[]{light ? 0xffeef2f7 : 0xff2b3d53, light ? 0xffffffff : 0xff475d78, light ? 0xffeef2f7 : 0xff2b3d53},
                new float[]{0, .5f, 1}, Shader.TileMode.CLAMP);
        glassFill = new LinearGradient(0, 140, 0, 330, light ? 0xff3b4d63 : 0xff0c1826, light ? 0xff22303f : 0xff142538,
                Shader.TileMode.CLAMP);
        int low = light ? 0xff0a78ea : 0xffbfe6ff, high = light ? 0xff2f5fe0 : 0xff7fb4ff;
        lowBeam = new LinearGradient(0, 62, 0, 10, (low & 0xffffff) | 0x70000000, low & 0xffffff, Shader.TileMode.CLAMP);
        highBeam = new LinearGradient(0, 62, 0, -4, (high & 0xffffff) | 0x80000000, high & 0xffffff, Shader.TileMode.CLAMP);
        int shade = light ? 0x33405468 : 0x8a000000;
        ground = new RadialGradient(0, 0, 100, new int[]{shade, shade, shade & 0xffffff}, new float[]{0, .62f, 1},
                Shader.TileMode.CLAMP);
        bodyEdge = light ? 0xff9aabbd : 0xff6f8aa8;
        detail = light ? 0xffb7c3d0 : 0xff546b85;
        wheel = light ? 0xff1c2430 : 0xff04070b;
        lampOff = light ? 0xffc5d0db : 0xff8195ab;
        lampOn = light ? 0xff0a78ea : 0xffe8f6ff;
        rearOff = light ? 0xffdba9ae : 0xff6d3540;
        rearOn = light ? 0xffe0343f : 0xffff5c68;
        opening = light ? 0xff1a2430 : 0xff05090f;
    }

    /**
     * The car is drawn into a picture in the pixels of the screen, and again only when something shown on it
     * changes: Android 6 blurs a path that is drawn into a scaled window, see {@link Icon}.
     *
     * @param pixels pixels of the screen in one unit of the canvas
     */
    void draw(Canvas canvas, RectF bounds, VehicleState car, Theme t, float pixels) {
        if (bounds.width() <= 0 || bounds.height() <= 0 || pixels <= 0) return;
        float scale = Math.min(bounds.width() / WIDTH, bounds.height() / HEIGHT) * pixels;
        List<Object> look = Arrays.<Object>asList(t, scale, car.lowBeamOn, car.highBeamOn, car.positionLightsOn,
                car.doorsOpen[0], car.doorsOpen[1], car.doorsOpen[2], car.doorsOpen[3], car.sunroofRaw,
                car.equipment != null && car.equipment.hasSunroof);
        if (!look.equals(shown)) {
            picture = Bitmap.createBitmap((int) Math.ceil((WIDTH + 2 * MARGIN) * scale),
                    (int) Math.ceil((HEIGHT + 2 * MARGIN) * scale), Bitmap.Config.ARGB_8888);
            picture.setDensity(Bitmap.DENSITY_NONE);
            Canvas inside = new Canvas(picture);
            inside.scale(scale, scale);
            inside.translate(MARGIN + SHIFT, MARGIN);
            paint(inside, car, t);
            shown = look;
        }
        canvas.save();
        canvas.scale(1 / pixels, 1 / pixels);
        canvas.drawBitmap(picture, Math.round(bounds.centerX() * pixels - picture.getWidth() / 2f),
                Math.round(bounds.centerY() * pixels - picture.getHeight() / 2f), null);
        canvas.restore();
    }

    private void paint(Canvas canvas, VehicleState car, Theme t) {
        prepare(t);
        paint.setShader(null);

        // Soft shadow on the ground keeps the body readable on both themes.
        canvas.save();
        canvas.translate(CENTER, 208);
        canvas.scale(.86f, 1.72f);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xff000000);
        paint.setShader(ground);
        canvas.drawCircle(0, 0, 100, paint);
        paint.setShader(null);
        canvas.restore();

        boolean low = Boolean.TRUE.equals(car.lowBeamOn), high = Boolean.TRUE.equals(car.highBeamOn);
        boolean position = Boolean.TRUE.equals(car.positionLightsOn);
        for (int side = -1; side <= 1; side += 2) {
            if (low) beam(canvas, side, 20, 12, 30, lowBeam);
            if (high) beam(canvas, side, 14, -4, 18, highBeam);
        }

        // Tyres and door mirrors show a few units outside the body.
        for (int side = -1; side <= 1; side += 2) {
            fill(wheel);
            round(canvas, CENTER + side * 62 - 8, 96, CENTER + side * 62 + 8, 146, 6);
            round(canvas, CENTER + side * 62 - 8, 264, CENTER + side * 62 + 8, 314, 6);
            shape.reset();
            shape.moveTo(CENTER + side * 60, 150);
            shape.lineTo(CENTER + side * 74, 148);
            shape.quadTo(CENTER + side * 79, 151, CENTER + side * 77, 158);
            shape.lineTo(CENTER + side * 60, 164);
            shape.close();
            fill(shaderTheme.light ? 0xffd3dce6 : 0xff2c3e54);
            canvas.drawPath(shape, paint);
            stroke(bodyEdge, 1.2f);
            canvas.drawPath(shape, paint);
        }

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xffffffff);
        paint.setShader(bodyFill);
        canvas.drawPath(body, paint);
        paint.setShader(null);
        stroke(bodyEdge, 1.6f);
        canvas.drawPath(body, paint);

        // Bonnet creases and the tailgate shut line.
        stroke(detail, 1.3f);
        for (int side = -1; side <= 1; side += 2) {
            shape.reset();
            shape.moveTo(CENTER + side * 34, 66);
            shape.cubicTo(CENTER + side * 42, 92, CENTER + side * 48, 120, CENTER + side * 50, 146);
            canvas.drawPath(shape, paint);
        }
        shape.reset();
        shape.moveTo(58, 334);
        shape.quadTo(CENTER, 344, 162, 334);
        canvas.drawPath(shape, paint);

        glass(canvas, car);
        lamps(canvas, low || high, high, position);

        for (int i = 0; i < 4; i++) door(canvas, i, car.doorsOpen[i], t);
    }

    private void glass(Canvas canvas, VehicleState car) {
        // Windscreen, rear window and the side glass form one dark glasshouse around the roof.
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xffffffff);
        paint.setShader(glassFill);
        shape.reset();
        shape.moveTo(56, 154);
        shape.quadTo(CENTER, 134, 164, 154);
        shape.lineTo(166, 300);
        shape.quadTo(164, 318, 158, 324);
        shape.quadTo(CENTER, 334, 62, 324);
        shape.quadTo(56, 318, 54, 300);
        shape.close();
        canvas.drawPath(shape, paint);
        paint.setShader(null);

        // Pillars in body colour split the glass into windscreen, side windows and rear window.
        stroke(bodyEdge, 3.2f);
        for (int side = -1; side <= 1; side += 2) {
            canvas.drawLine(CENTER + side * 54, 154, CENTER + side * 44, 188, paint);
            canvas.drawLine(CENTER + side * 56, 238, CENTER + side * 46, 238, paint);
            canvas.drawLine(CENTER + side * 52, 316, CENTER + side * 44, 290, paint);
        }

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xffffffff);
        paint.setShader(roofFill);
        round(canvas, 64, 186, 156, 292, 16);
        paint.setShader(null);
        stroke(bodyEdge, 1.2f);
        rect.set(64, 186, 156, 292);
        canvas.drawRoundRect(rect, 16, 16, paint);

        // A reflection across the windscreen.
        stroke(shaderTheme.light ? 0x40ffffff : 0x2ebfe6ff, 2.2f);
        shape.reset();
        shape.moveTo(66, 160);
        shape.quadTo(CENTER, 146, 154, 160);
        canvas.drawPath(shape, paint);
        if (car.equipment != null && car.equipment.hasSunroof) sunroof(canvas, car.sunroofRaw);
    }

    private void sunroof(Canvas canvas, Integer raw) {
        // The drawing follows the measured roof position, never the last command.
        boolean known = raw != null && raw >= 0 && raw <= 6;
        boolean closed = known && raw == 3, tilt = known && raw <= 2;
        boolean protection = known && (raw == 2 || raw == 4);
        Theme t = shaderTheme;
        float left = 76, right = 144, top = 196, bottom = 246;
        if (!known) {
            stroke(detail, 1.4f);
            rect.set(left, top, right, bottom);
            canvas.drawRoundRect(rect, 8, 8, paint);
            fill(detail);
            for (int i = -1; i <= 1; i++) canvas.drawCircle(CENTER + i * 10, (top + bottom) / 2, 2, paint);
            return;
        }
        int edge = protection ? t.red : closed ? detail : t.amber;
        if (closed || tilt) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xffffffff);
            paint.setShader(glassFill);
            round(canvas, left, top, right, bottom, 8);
            paint.setShader(null);
            stroke(edge, closed ? 1.4f : 2.2f);
            rect.set(left, top, right, bottom);
            canvas.drawRoundRect(rect, 8, 8, paint);
            if (tilt) {
                // The lifted rear edge leaves a vent gap behind the panel.
                stroke(edge, 2.2f);
                for (int i = -1; i <= 1; i++) canvas.drawLine(CENTER + i * 18 - 5, bottom + 7, CENTER + i * 18 + 5, bottom + 7, paint);
            }
        } else {
            float travel = raw == 6 ? 40 : 20;
            fill(opening);
            round(canvas, left, top, right, top + travel + 6, 8);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xffffffff);
            paint.setShader(glassFill);
            round(canvas, left, top + travel, right, bottom + travel, 8);
            paint.setShader(null);
            stroke(edge, 2.2f);
            rect.set(left, top, right, top + travel);
            canvas.drawRoundRect(rect, 8, 8, paint);
            rect.set(left, top + travel, right, bottom + travel);
            canvas.drawRoundRect(rect, 8, 8, paint);
        }
        if (protection) {
            fill(t.red);
            canvas.drawCircle(right + 6, top - 4, 3.2f, paint);
        }
    }

    private void lamps(Canvas canvas, boolean headOn, boolean high, boolean position) {
        for (int side = -1; side <= 1; side += 2) {
            shape.reset();
            shape.moveTo(CENTER + side * 55, 80);
            shape.cubicTo(CENTER + side * 51, 69, CENTER + side * 40, 63, CENTER + side * 26, 61);
            shape.lineTo(CENTER + side * 28, 67);
            shape.cubicTo(CENTER + side * 38, 69, CENTER + side * 47, 75, CENTER + side * 51, 84);
            shape.close();
            fill(headOn ? (high ? (shaderTheme.light ? 0xff2f5fe0 : 0xffa9ccff) : lampOn) : position ? lampOn : lampOff);
            canvas.drawPath(shape, paint);

            shape.reset();
            shape.moveTo(CENTER + side * 57, 338);
            shape.cubicTo(CENTER + side * 50, 347, CENTER + side * 34, 351, CENTER + side * 18, 352);
            shape.lineTo(CENTER + side * 18, 347);
            shape.cubicTo(CENTER + side * 32, 346, CENTER + side * 46, 343, CENTER + side * 54, 334);
            shape.close();
            fill(position ? rearOn : rearOff);
            canvas.drawPath(shape, paint);
        }
    }

    private void beam(Canvas canvas, int side, float spread, float far, float lean, Shader fill) {
        float lamp = CENTER + side * 40;
        shape.reset();
        shape.moveTo(lamp - 13, 64);
        shape.lineTo(lamp + 13, 64);
        shape.lineTo(lamp + side * lean + spread, far);
        shape.lineTo(lamp + side * lean - spread, far);
        shape.close();
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xffffffff);
        paint.setShader(fill);
        canvas.drawPath(shape, paint);
        paint.setShader(null);
    }

    private void door(Canvas canvas, int index, Boolean open, Theme t) {
        boolean left = index % 2 == 0, opened = Boolean.TRUE.equals(open);
        float side = left ? -1 : 1, hingeX = CENTER + side * 66, hingeY = DOOR_TOP[index], length = DOOR_LENGTH[index];
        if (!opened) {
            // A closed door is a shut line along the sill; an unreported one stays dotted.
            if (open == null) {
                fill(detail);
                for (float y = hingeY + 8; y < hingeY + length - 4; y += 12) canvas.drawCircle(hingeX, y, 1.8f, paint);
            } else {
                stroke(detail, 1.4f);
                canvas.drawLine(hingeX - side * 6, hingeY + 2, hingeX, hingeY + 2, paint);
                canvas.drawLine(hingeX - side * 6, hingeY + length - 2, hingeX, hingeY + length - 2, paint);
                stroke(bodyEdge, 2.2f);
                canvas.drawLine(hingeX - side * 3, hingeY + length * .56f, hingeX - side * 3, hingeY + length * .74f, paint);
            }
            return;
        }
        float angle = DOOR_ANGLE;
        // The swept sector shows how far the door stands out from the body.
        rect.set(hingeX - length, hingeY - length, hingeX + length, hingeY + length);
        fill((t.amber & 0xffffff) | 0x30000000);
        canvas.drawArc(rect, left ? 90 : 90 - angle, angle, true, paint);
        canvas.save();
        canvas.rotate(left ? angle : -angle, hingeX, hingeY);
        fill(t.amber);
        round(canvas, hingeX - 5, hingeY, hingeX + 5, hingeY + length, 5);
        stroke(t.light ? 0xffffffff : 0xff1a1206, 1.6f);
        canvas.drawLine(hingeX, hingeY + length * .3f, hingeX, hingeY + length * .78f, paint);
        canvas.restore();
        fill(t.amber);
        canvas.drawCircle(hingeX, hingeY, 4, paint);
    }

    private void fill(int color) {
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
    }

    private void stroke(int color, float width) {
        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);
        paint.setColor(color);
        paint.setStrokeWidth(width);
    }

    private void round(Canvas canvas, float left, float top, float right, float bottom, float radius) {
        rect.set(left, top, right, bottom);
        canvas.drawRoundRect(rect, radius, radius, paint);
    }
}
