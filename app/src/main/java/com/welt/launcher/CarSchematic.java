package com.welt.launcher;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import com.welt.launcher.vehicle.VehicleState;

/**
 * Opaque, resource-free top view. Every door turns around its own forward hinge.
 * The charging sockets are independent diagram insets: saved telemetry proves
 * their states, but does not prove a left/right physical position on this car.
 * Logical drawing bounds with charging are 240 x 240; inset order is DC above AC.
 * The car-only variant is centered in 200 x 240 without a reserved socket column.
 */
public final class CarSchematic {
    private static final int BODY = 0xff597486;
    private static final int EDGE = 0xff94acba;
    private static final int DARK = 0xff0b1721;
    private static final int GLASS = 0xff1e3948;
    private static final int MUTED = 0xff536b7c;
    private static final int AMBER = 0xffffc17b;
    private static final int OPEN_FILL = 0xff88613d;
    private static final int MINT = 0xff71e2c3;
    private static final int HIGH_BEAM = 0xff85beff;

    private CarSchematic() { }

    public static void draw(Canvas canvas, RectF bounds, VehicleState state) {
        draw(canvas, bounds, state, true);
    }

    public static void draw(Canvas canvas, RectF bounds, VehicleState state, boolean showCharging) {
        if (canvas == null || bounds == null || bounds.width() <= 0 || bounds.height() <= 0) return;
        float logicalWidth = showCharging ? 240f : 200f;
        float scale = Math.min(bounds.width() / logicalWidth, bounds.height() / 240f);
        canvas.save();
        canvas.translate(bounds.left + (bounds.width() - logicalWidth * scale) / 2f,
                bounds.top + (bounds.height() - 240f * scale) / 2f);
        canvas.scale(scale, scale);
        Painter drawing = new Painter(canvas);
        canvas.save();
        // Reserve the front margin for beams and keep the solid car centered.
        canvas.translate(0, 12);
        drawing.car(state);
        canvas.restore();
        if (showCharging) {
            if (state != null) {
                drawing.socket(218, 59, state.chargePortsOpen[0], state.connectorsPresent[0], true);
                drawing.socket(218, 143, state.chargePortsOpen[1], state.connectorsPresent[1], false);
            } else {
                drawing.socket(218, 59, null, null, true);
                drawing.socket(218, 143, null, null, false);
            }
            drawing.fill(MUTED);
            drawing.paint.setTextSize(12);
            canvas.drawText("DC", 209, 34, drawing.paint);
            canvas.drawText("AC", 209, 118, drawing.paint);
        }
        canvas.restore();
    }

    private static final class Painter {
        final Canvas canvas;
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Path path = new Path();

        Painter(Canvas canvas) {
            this.canvas = canvas;
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
        }

        void fill(int color) { paint.setColor(color); paint.setStyle(Paint.Style.FILL); }
        void stroke(int color, float width) {
            paint.setColor(color); paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(width);
        }
        void round(float left, float top, float right, float bottom, float radius, int color) {
            fill(color); canvas.drawRoundRect(new RectF(left, top, right, bottom), radius, radius, paint);
        }
        void outline(float left, float top, float right, float bottom, float radius, int color, float width) {
            stroke(color, width); canvas.drawRoundRect(new RectF(left, top, right, bottom), radius, radius, paint);
        }
        void line(float x, float y, float right, float bottom, int color, float width) {
            stroke(color, width); canvas.drawLine(x, y, right, bottom, paint);
        }
        void circle(float x, float y, float radius, int color) {
            fill(color); canvas.drawCircle(x, y, radius, paint);
        }

        void car(VehicleState state) {
            Boolean position = state == null ? null : state.positionLightsOn;
            Boolean lowBeam = state == null ? null : state.lowBeamOn;
            Boolean highBeam = state == null ? null : state.highBeamOn;
            beams(Boolean.TRUE.equals(lowBeam), Boolean.TRUE.equals(highBeam));
            // Four wheels are separate from the solid painted shell.
            round(51, 54, 63, 88, 5, DARK);
            round(137, 54, 149, 88, 5, DARK);
            round(51, 145, 63, 181, 5, DARK);
            round(137, 145, 149, 181, 5, DARK);

            path.reset(); path.moveTo(90, 20);
            path.cubicTo(70, 20, 61, 28, 60, 48);
            path.lineTo(57, 167);
            path.cubicTo(57, 190, 69, 202, 90, 202);
            path.lineTo(110, 202);
            path.cubicTo(131, 202, 143, 190, 143, 167);
            path.lineTo(140, 48);
            path.cubicTo(139, 28, 130, 20, 110, 20);
            path.close();
            fill(BODY); canvas.drawPath(path, paint);
            stroke(EDGE, 2); canvas.drawPath(path, paint);

            // Bonnet and bumpers give the body direction without an x-ray texture.
            line(75, 34, 125, 34, 0xff718d9e, 2);
            line(70, 58, 130, 58, 0xff496576, 1.5f);
            int headColor = Boolean.TRUE.equals(highBeam) ? HIGH_BEAM
                    : Boolean.TRUE.equals(lowBeam) ? MINT : 0xff718997;
            round(65, 34, 76, 39, 2, headColor);
            round(124, 34, 135, 39, 2, headColor);
            int rearColor = Boolean.TRUE.equals(position) ? 0xffff9290 : 0xff754f5b;
            round(67, 190, 80, 194, 2, rearColor);
            round(120, 190, 133, 194, 2, rearColor);
            if (Boolean.TRUE.equals(position)) {
                // Small corner signatures are distinct from headlight beams.
                line(63, 38, 63, 46, MINT, 3);
                line(137, 38, 137, 46, MINT, 3);
                line(65, 186, 65, 191, 0xffff9290, 2.5f);
                line(135, 186, 135, 191, 0xffff9290, 2.5f);
            }

            // Windscreen, roof and rear glass are opaque panels.
            path.reset(); path.moveTo(73, 65); path.lineTo(127, 65);
            path.lineTo(133, 90); path.lineTo(67, 90); path.close();
            fill(GLASS); canvas.drawPath(path, paint);
            line(78, 70, 122, 70, 0xff365767, 2);
            round(71, 94, 129, 149, 11, 0xff698696);
            if (state != null && state.equipment != null && state.equipment.hasSunroof) {
                sunroof(state.sunroofRaw);
            }
            path.reset(); path.moveTo(70, 154); path.lineTo(130, 154);
            path.lineTo(127, 176); path.lineTo(73, 176); path.close();
            fill(GLASS); canvas.drawPath(path, paint);

            // The door recess becomes visible when its exterior panel swings out.
            round(58, 84, 69, 126, 3, DARK);
            round(131, 84, 142, 126, 3, DARK);
            round(58, 129, 69, 171, 3, DARK);
            round(131, 129, 142, 171, 3, DARK);
            door(60, 84, true, doorState(state, 0));
            door(140, 84, false, doorState(state, 1));
            door(60, 129, true, doorState(state, 2));
            door(140, 129, false, doorState(state, 3));

            // Folded mirror silhouettes remain distinct from opening door panels.
            round(50, 78, 59, 84, 3, MUTED);
            round(141, 78, 150, 84, 3, MUTED);
            line(72, 181, 128, 181, MUTED, 1.2f);
        }

        Boolean doorState(VehicleState state, int index) {
            return state == null ? null : state.doorsOpen[index];
        }

        void beams(boolean low, boolean high) {
            // True flags alone light the drawing. Null is not an off-state claim.
            for (int side = 0; side < 2; side++) {
                float lamp = side == 0 ? 70 : 130;
                float outward = side == 0 ? -1 : 1;
                if (low) {
                    path.reset(); path.moveTo(lamp - 4, 35); path.lineTo(lamp + 4, 35);
                    path.lineTo(lamp + outward * 19 + 9, 3);
                    path.lineTo(lamp + outward * 19 - 9, 3); path.close();
                    fill(0x2471e2c3); canvas.drawPath(path, paint);
                    for (int ray = 0; ray < 3; ray++) {
                        float x = lamp + (ray - 1) * 5;
                        line(x, 29, x + outward * 15, 5, MINT, 1.8f);
                    }
                }
                if (high) {
                    path.reset(); path.moveTo(lamp - 5, 35); path.lineTo(lamp + 5, 35);
                    path.lineTo(lamp + 10, -8); path.lineTo(lamp - 10, -8); path.close();
                    fill(0x2485beff); canvas.drawPath(path, paint);
                    for (int ray = 0; ray < 3; ray++) {
                        float x = lamp + (ray - 1) * 6;
                        line(x, 28, x, -7, HIGH_BEAM, 2);
                    }
                }
            }
        }

        void sunroof(Integer raw) {
            // State is the MCU's measured roof position, never its last command.
            boolean known = raw != null && raw >= 0 && raw <= 6;
            boolean closed = known && raw == 3;
            boolean tilt = known && raw <= 2;
            boolean protection = known && (raw == 2 || raw == 4);
            int edge = closed ? EDGE : known ? AMBER : MUTED;

            // Rails surround a dark aperture; the glass slides aft over the roof.
            round(77, 99, 123, 144, 6, 0xff4a6575);
            round(80, 102, 120, 141, 4, DARK);
            line(77, 106, 77, 138, 0xff829aa8, 1.1f);
            line(123, 106, 123, 138, 0xff829aa8, 1.1f);
            if (!known) {
                // Unknown is deliberately not drawn as a closed glass panel.
                for (int i = 0; i < 3; i++) line(87 + i * 10, 121, 91 + i * 10, 121, MUTED, 2);
                return;
            }
            if (protection) circle(124, 100, 2.2f, AMBER);
            if (closed) {
                round(81, 103, 119, 140, 4, GLASS);
                outline(81, 103, 119, 140, 4, edge, 1.4f);
                line(86, 108, 112, 108, 0xff426474, 1.5f);
            } else if (tilt) {
                // Front hinge stays fixed; the lifted rear edge reveals a vent.
                path.reset(); path.moveTo(81, 103); path.lineTo(119, 103);
                path.lineTo(122, 133); path.lineTo(78, 133); path.close();
                fill(GLASS); canvas.drawPath(path, paint);
                stroke(edge, 1.7f); canvas.drawPath(path, paint);
                line(80, 135, 82, 140, edge, 1.5f);
                line(120, 135, 118, 140, edge, 1.5f);
                line(84, 140, 116, 140, 0xff344d5c, 1.3f);
                line(86, 108, 112, 108, 0xff426474, 1.5f);
            } else {
                float front = raw == 6 ? 132 : 117;
                // The front opening grows while the movable panel sits aft.
                outline(81, 103, 119, front - 3, 3, edge, 1.6f);
                round(80, front, 120, 146, 4, GLASS);
                outline(80, front, 120, 146, 4, edge, 1.6f);
                line(85, front + 4, 115, front + 4, 0xff426474, 1.5f);
            }
        }

        void door(float x, float y, boolean left, Boolean open) {
            boolean opened = Boolean.TRUE.equals(open);
            float inside = left ? 1 : -1;
            canvas.save();
            // Forward hinges are fixed; the free rear edge projects away from the shell.
            if (opened) canvas.rotate(left ? 64 : -64, x, y);
            path.reset(); path.moveTo(x, y);
            path.lineTo(x + inside * 9, y + 4);
            path.lineTo(x + inside * 10, y + 34);
            path.lineTo(x + inside * 2, y + 40);
            path.lineTo(x - inside * 3, y + 35);
            path.lineTo(x - inside * 3, y + 7); path.close();
            fill(opened ? OPEN_FILL : open == null ? 0xff425967 : BODY);
            canvas.drawPath(path, paint);
            stroke(opened ? AMBER : open == null ? MUTED : EDGE, opened ? 2.7f : 1.2f);
            canvas.drawPath(path, paint);
            // A glazed strip and a small handle make an opened panel look like a door.
            line(x + inside * 5, y + 9, x + inside * 5, y + 26,
                    opened ? 0xfff2c58f : GLASS, opened ? 3 : 2.5f);
            line(x + inside * 2, y + 31, x + inside * 5, y + 31,
                    opened ? AMBER : EDGE, 1.6f);
            canvas.restore();
            if (opened) circle(x, y, 2.3f, AMBER);
        }

        void socket(float x, float y, Boolean lidOpen, Boolean connected, boolean fast) {
            boolean cable = Boolean.TRUE.equals(connected);
            boolean open = Boolean.TRUE.equals(lidOpen);
            int color = cable ? MINT : open ? AMBER : MUTED;
            // Neutral standalone outline is a diagram inset, not a physical body location.
            round(x - 15, y - 18, x + 15, y + 18, 7, DARK);
            outline(x - 15, y - 18, x + 15, y + 18, 7, color, 1.6f);
            if (!open && !cable) {
                // Flat lid: unknown stays neutral, never becomes a green closed marker.
                round(x - 11, y - 14, x + 11, y + 14, 4,
                        lidOpen == null ? 0xff263744 : 0xff3c5160);
            }
            // Distinct pictograms stay legible at thumbnail size. These indicate
            // charging category, not a fabricated physical connector standard.
            int symbolColor = !cable && !open && lidOpen != null ? EDGE : color;
            if (fast) fastSymbol(x, y, symbolColor);
            else slowSymbol(x, y, symbolColor);
            if (open) {
                // Hinge state is independent of connector presence. A cable alone
                // never invents an opened-lid indication for a missing/false getter.
                path.reset(); path.moveTo(x - 15, y - 15); path.lineTo(x - 15, y + 15);
                path.lineTo(x - 26, y + 8); path.lineTo(x - 26, y - 19); path.close();
                fill(OPEN_FILL); canvas.drawPath(path, paint);
                stroke(AMBER, 1.8f); canvas.drawPath(path, paint);
                line(x - 15, y - 12, x - 15, y + 12, AMBER, 2.3f);
            }
            if (cable) {
                round(x - 6, y + 1, x + 6, y + 13, 3, MINT);
                path.reset(); path.moveTo(x, y + 13);
                path.cubicTo(x, y + 27, x + 14, y + 21, x + 14, y + 34);
                stroke(MINT, 3); canvas.drawPath(path, paint);
            }
        }

        void fastSymbol(float x, float y, int color) {
            // A filling/charging station body and bold lightning for fast DC.
            outline(x - 8, y - 12, x + 5, y + 11, 2, color, 1.6f);
            line(x - 11, y + 12, x + 8, y + 12, color, 1.8f);
            path.reset(); path.moveTo(x, y - 9); path.lineTo(x - 5, y);
            path.lineTo(x - 1, y); path.lineTo(x - 4, y + 8);
            path.lineTo(x + 2, y - 2); path.lineTo(x - 2, y - 2); path.close();
            fill(color); canvas.drawPath(path, paint);
            path.reset(); path.moveTo(x + 5, y - 7); path.lineTo(x + 10, y - 3);
            path.lineTo(x + 10, y + 6);
            path.cubicTo(x + 10, y + 10, x + 6, y + 10, x + 6, y + 6);
            stroke(color, 1.8f); canvas.drawPath(path, paint);
        }

        void slowSymbol(float x, float y, int color) {
            // Slow AC uses a familiar two-prong plug and alternating-current wave.
            path.reset(); path.moveTo(x - 9, y - 11);
            path.cubicTo(x - 6, y - 17, x - 3, y - 5, x, y - 11);
            path.cubicTo(x + 3, y - 17, x + 6, y - 5, x + 9, y - 11);
            stroke(color, 1.8f); canvas.drawPath(path, paint);
            line(x - 4, y - 4, x - 4, y, color, 2.2f);
            line(x + 4, y - 4, x + 4, y, color, 2.2f);
            round(x - 7, y, x + 7, y + 8, 3, color);
            line(x, y + 8, x, y + 13, color, 2.5f);
        }
    }
}
