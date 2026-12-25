package com.welt.launcher;

import android.content.Context;
import android.content.ComponentName;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.MotionEvent;
import android.widget.FrameLayout;
import com.welt.launcher.media.MediaState;
import com.welt.launcher.vehicle.ComfortPreferences;
import com.welt.launcher.vehicle.Equipment;
import com.welt.launcher.vehicle.SpeedHistory;
import com.welt.launcher.vehicle.TripStatistics;
import com.welt.launcher.vehicle.VehicleState;
import java.awt.Rectangle;
import java.awt.geom.Line2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Locale;
import java.util.TimeZone;
import javax.imageio.ImageIO;

import static com.welt.launcher.PreviewMain.*;

/** Renders V2 with the same Java2D adapters and vehicle fixtures used for V1. */
public final class PreviewV2 {
    private static final String DIESEL_HEATING = "Подогрев АКБ дизелем";
    private static final String DIESEL_PERMISSION = "Дизельный подогреватель";
    private static final String REAR_HEATING = "Обогрев заднего стекла";
    private static final String REAR_AND_MIRROR_HEATING = REAR_HEATING + " и зеркал";
    private static final String DRIVER_SEAT = "Обогрев сиденья водителя";
    private static final String PASSENGER_SEAT = "Обогрев сиденья пассажира";
    private static final String ROOF_OPEN = "status:roof-open";
    private static final String ROOF_CLOSE = "status:roof-close";
    private static final String ROOF_IDLE = "status:roof-idle";
    private static final String DEFOG_ON = "status:defog-on";
    private static final String DEFOG_OFF = "status:defog-off";
    private static final String DEFOG_IDLE = "status:defog-idle";
    private static final String DIESEL_ON = "status:diesel-on";
    private static final String DIESEL_OFF = "status:diesel-off";
    private static final String DIESEL_IDLE = "status:diesel-idle";
    private static int assertions;
    /**
     * A run in English or Chinese: the checks below name Russian words, so there they only drive the dashboard
     * through its states, and what is judged is how the texts fit (see LanguageFit).
     */
    private static boolean otherLanguage;
    private static int tolerated, stopped;

    private static void check(boolean value, String message) {
        assertions++;
        if (value) return;
        if (otherLanguage) {
            tolerated++;
            return;
        }
        throw new AssertionError(message);
    }

    /** Stands for a Russian text that another language words differently, so that a stage can go on. */
    private static Canvas.TextRecord absent(String text) {
        tolerated++;
        return new Canvas.TextRecord(text, new Rectangle2D.Double(), 0);
    }

    private interface Stage { void run() throws Exception; }

    /** One group of checks of a run in another language: when it loses its way, the next group still runs. */
    private static void stage(String name, Stage body) {
        try {
            body.run();
        } catch (Exception | AssertionError lost) {
            stopped++;
            System.out.println("FIT-STAGE " + name + " cut short: " + lost);
        }
    }

    private static boolean contains(Canvas canvas, String term) {
        term = Lang.t(term);
        String lower = term.toLowerCase(Locale.ROOT);
        for (Canvas.TextRecord text : canvas.texts) {
            if (text.text.toLowerCase(Locale.ROOT).contains(lower)) return true;
        }
        // A state with its reason may be drawn as two lines: "state" above "reason".
        String[] parts = term.split(" · ");
        if (parts.length < 2) return false;
        for (String part : parts) {
            if (canvas.texts.stream().noneMatch(text -> text.text.equals(part))) return false;
        }
        return true;
    }

    private static boolean tabLabel(Canvas canvas, String term, View tab) {
        term = Lang.t(term);
        for (Canvas.TextRecord text : canvas.texts) {
            if (text.text.equalsIgnoreCase(term) && text.left >= tab.getLeft() - .5 && text.right <= tab.getRight() + .5
                    && text.top >= tab.getTop() - .5 && text.bottom <= tab.getBottom() + .5) return true;
        }
        return false;
    }

    /** Bottom edge of the tab content: the app dock, or the screen edge while the map hides the dock. */
    private static int contentBottom(DashboardView view) throws Exception {
        View dock = findTarget(view, "app:0");
        return dock != null ? dock.getTop() : view.getHeight();
    }

    /** Every icon keeps to its square with the whole width of the line, fills it well and sits in the middle. */
    private static void checkIcons() {
        for (Icon icon : Icon.values()) for (int size : new int[]{24, 42, 96}) {
            BufferedImage image = new BufferedImage(size * 2, size * 2, BufferedImage.TYPE_INT_RGB);
            icon.draw(new Canvas(image), new Paint(Paint.ANTI_ALIAS_FLAG), size, size, size, 0xffffffff);
            int left = size * 2, top = size * 2, right = 0, bottom = 0, full = 0;
            for (int y = 0; y < size * 2; y++) for (int x = 0; x < size * 2; x++) {
                int ink = image.getRGB(x, y) & 0xff;
                if (ink > 0x60) full++; // brighter than the tone
                if (ink < 0x20) continue;
                left = Math.min(left, x);
                right = Math.max(right, x + 1);
                top = Math.min(top, y);
                bottom = Math.max(bottom, y + 1);
            }
            String name = icon + " at " + size + " px";
            double half = size / 2.0;
            check(left >= half - 1 && top >= half - 1 && right <= half * 3 + 1 && bottom <= half * 3 + 1,
                    name + " stays in its square: " + left + ".." + right + ", " + top + ".." + bottom);
            check(Math.max(right - left, bottom - top) >= size * .6, name + " fills its square");
            check(Math.abs((left + right) / 2.0 - size) <= size * .09 && Math.abs((top + bottom) / 2.0 - size) <= size * .09,
                    name + " sits in the middle: " + (left + right) / 2.0 + ", " + (top + bottom) / 2.0);
            check(full > size, name + " is more than its tone");
        }
    }

    /** True when an icon of the given colour is drawn around the centre of the area. */
    private static boolean iconAt(Canvas canvas, double centerX, double centerY, double minimum, int color) {
        for (Canvas.BitmapRecord icon : canvas.bitmaps) {
            if (icon.color != color) continue;
            if (Math.abs((icon.left + icon.right) / 2 - centerX) > 2 || Math.abs((icon.top + icon.bottom) / 2 - centerY) > 2) continue;
            if (icon.right - icon.left >= minimum && icon.bottom - icon.top >= minimum) return true;
        }
        return false;
    }

    /** Android 6 blurs an enlarged path; the icons and the car from above are pictures that lie pixel on pixel. */
    private static Canvas sharp(Canvas canvas) {
        for (Canvas.PathRecord path : canvas.paths) {
            check(path.scale < 1.001, "No shape is drawn small and enlarged: " + path.left + ", " + path.top + " x" + path.scale);
        }
        int icons = 0;
        for (Canvas.BitmapRecord picture : canvas.bitmaps) {
            if (picture.color != 0) icons++;
            else if (picture.bitmap.density != 0) continue;
            check(Math.abs(picture.left - Math.rint(picture.left)) < .01 && Math.abs(picture.top - Math.rint(picture.top)) < .01
                            && Math.abs(picture.right - picture.left - picture.bitmap.getWidth()) < .01
                            && Math.abs(picture.bottom - picture.top - picture.bitmap.getHeight()) < .01 && picture.bitmap.density == 0,
                    "A drawn icon lies pixel on pixel: " + picture.left + ", " + picture.top + " to " + picture.right + ", " + picture.bottom);
        }
        check(icons > 0, "The screen has icons");
        return canvas;
    }

    private static Canvas draw(DashboardView view) throws Exception {
        return uncut(view, drawSurface(view, new BufferedImage(view.getWidth(), view.getHeight(), BufferedImage.TYPE_INT_RGB)));
    }

    private static Canvas uncut(DashboardView view, Canvas canvas) throws Exception {
        clockAgrees(view, canvas);
        return uncut(canvas);
    }

    /** What the launcher tells the system bar about its clock is what it has drawn: see ClockOnScreen. */
    private static void clockAgrees(DashboardView view, Canvas canvas) throws Exception {
        java.lang.reflect.Field format = DashboardView.class.getDeclaredField("timeFormat");
        java.lang.reflect.Field time = DashboardView.class.getDeclaredField("displayTimeMillis");
        format.setAccessible(true);
        time.setAccessible(true);
        String clock = ((java.text.DateFormat) format.get(view)).format(new java.util.Date(time.getLong(view)));
        boolean drawn = canvas.texts.stream().anyMatch(record -> record.text.equals(clock));
        check(drawn == view.drawsClock(), "The launcher " + (drawn ? "draws its clock but does not tell so: "
                : "tells of a clock it has not drawn: ") + clock);
    }

    /** Only the two "in progress" captions may end with an ellipsis; anything else is a label that did not fit. */
    private static Canvas uncut(Canvas canvas) {
        sharp(canvas);
        // The fit run finds cut texts itself, in every drawing, and knows the texts written with an ellipsis.
        if (LanguageFit.ON) return canvas;
        for (Canvas.TextRecord text : canvas.texts) {
            check(!text.text.endsWith("…") || text.text.endsWith(Lang.t("Отправка…")) || text.text.endsWith(Lang.t("Ожидание…")),
                    "Text is shown whole, not cut with an ellipsis: " + text.text);
        }
        return canvas;
    }

    private static void checkClockLabels() throws Exception {
        TimeZone previous = TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("GMT+03:00"));
            PreviewMain.Preferences prefs = new PreviewMain.Preferences();
            DashboardView view = new DashboardView(new Context(), id -> { }, prefs, true);
            view.layout(0, 0, 1080, 1580);
            long beforeMidnight = Instant.parse("2026-12-31T20:50:00Z").toEpochMilli();
            long afterMidnight = Instant.parse("2026-12-31T21:10:00Z").toEpochMilli();
            view.setClockSample(beforeMidnight, false);
            checkClockText(view, "23:50", "Четверг, 31 декабря");
            prefs.putInt("clock_offset_minutes", 60).apply();
            view.setClockSample(beforeMidnight, false);
            checkClockText(view, "00:50", "Пятница, 1 января");
            prefs.putInt("clock_offset_minutes", -60).apply();
            view.setClockSample(afterMidnight, false);
            checkClockText(view, "23:10", "Четверг, 31 декабря");
            view.setClockSample(afterMidnight, true);
            checkClockText(view, "00:10", "Пятница, 1 января");
            check(prefs.getInt("clock_offset_minutes", 0) == -60, "Network time preserves the saved manual offset");
        } finally {
            TimeZone.setDefault(previous);
        }
    }

    private static void checkClockText(DashboardView view, String time, String date) throws Exception {
        Canvas canvas = draw(view);
        check(canvas.texts.stream().anyMatch(record -> record.text.equals(time)), "Dashboard shows " + time);
        check(canvas.texts.stream().anyMatch(record -> record.text.equals(date)), "Dashboard shows " + date);
    }

    private static void tab(DashboardView view, int index) throws Exception {
        target(view, "detail:" + index).performClick();
        view.layout(0, 0, view.getWidth(), view.getHeight());
        check(target(view, "detail:" + index).isSelected(), "Active tab exposes selection " + index);
    }

    private static void action(DashboardView view, ArrayList<String> actions, String id, String expected, boolean hold)
            throws Exception {
        int before = actions.size();
        View button = target(view, id);
        boolean handled = hold ? button.performLongClick() : button.performClick();
        check(handled && actions.size() == before + 1 && expected.equals(actions.get(before)),
                id + " sends " + expected + " once");
    }

    private static void inBounds(DashboardView view, View target, String id) {
        check(target.getLeft() >= 0 && target.getTop() >= 0
                        && target.getRight() <= view.getWidth() && target.getBottom() <= view.getHeight()
                        && target.getWidth() > 0 && target.getHeight() > 0,
                "Touch target inside content rectangle: " + id);
    }

    private static boolean hasCenteredPlus(View slot, Canvas canvas, double scale) {
        double centerX = (slot.getLeft() + slot.getRight()) / 2.0;
        double centerY = (slot.getTop() + slot.getBottom()) / 2.0;
        return iconAt(canvas, centerX, centerY, 12 * scale, Theme.get().faint);
    }

    /** Player, header and alert strip span the screen; the tab column and the cards share the rows below. */
    private static Rectangle2D.Double checkWorkspaceGaps(DashboardView view, Canvas canvas) throws Exception {
        View firstTab = target(view, "detail:0"), state = target(view, "state");
        View dock = target(view, "app:0"), lastDock = target(view, "app:" + (DashboardV2.SHORTCUTS - 1)), play = target(view, "play");
        double scale = view.getWidth() / 1080.0, gap = 12 * scale;
        check(play.getBottom() < target(view, "settings").getTop() && target(view, "speed").getBottom() < state.getTop()
                        && state.getBottom() < firstTab.getTop() && firstTab.getTop() < dock.getTop(),
                "Player, header, alert strip, tab column and app dock follow each other from top to bottom");
        check(firstTab.getLeft() == state.getLeft() && firstTab.getWidth() < view.getWidth() / 8.0
                        && firstTab.getWidth() >= 48,
                "The tab column is narrow and starts at the left edge of the alert strip");
        double top = state.getBottom() + gap, bottom = dock.getTop() - gap;
        double left = firstTab.getRight() + gap, right = state.getRight();
        int cards = 0;
        for (Canvas.RoundRectRecord rect : canvas.roundRects) {
            if (!rect.filled || rect.top <= state.getBottom() || rect.top >= dock.getTop() - 1
                    || rect.left < firstTab.getRight()) continue;
            cards++;
            check(rect.top >= top - 1.5 && rect.bottom <= bottom + 1.5 && rect.left >= left - 1.5 && rect.right <= right + 1.5,
                    "Every tab card keeps a gutter to the alert strip, the tab column, the dock and the screen edge");
        }
        check(cards > 0, "The selected tab draws its content as cards");
        check(dock.getLeft() >= state.getLeft() && lastDock.getRight() <= state.getRight(),
                "The dock stays inside the outside edges of the alert strip");
        check(play.getBottom() < dock.getTop() - view.getHeight() / 2.0,
                "Media controls are at the top of the screen, far from the app shortcuts");
        return new Rectangle2D.Double(left, top, right - left, bottom - top);
    }

    /** The body picture follows the paint and the model year from the configuration, as the stock app does. */
    private static void checkHeroPaint(DashboardView view, VehicleState original, Canvas canvas) throws Exception {
        String[][] expected = {{"1", "redmy20", "red"}, {"2", "whitemy20", "white"}, {"3", "whitemy20", "blue"},
                {"4", "blackmy20", "black"}, {"5", "goldmy20", "golden"}, {"6", "bluemy20", "bluepro"},
                {"9", "graymy20", "white"}, {"0", "whitemy20", "white"}, {"-1", "whitemy20", "white"}};
        java.io.File pictures = new java.io.File(System.getProperty("preview.res"), "drawable-nodpi");
        for (String[] row : expected) for (int year = 0; year < 2; year++) {
            Equipment car = equipmentFixture(equipmentFixture(equipmentFixture(original.equipment, "car_colour",
                    Integer.parseInt(row[0])), "car_vtype", 0), "car_decorate_light", year == 0 ? 1 : 0);
            check(row[1 + year].equals(car.paint()), "Colour " + row[0] + (year == 0 ? " of the 2020 car" : " of the earlier car")
                    + " selects the stock picture " + row[1 + year]);
            String name = null;
            for (java.lang.reflect.Field field : R.drawable.class.getFields()) {
                if (field.getInt(null) == DashboardV2.heroResource(car.paint())) name = field.getName();
            }
            check(("car_hero_" + car.paint()).equals(name), "Every paint has its own picture: " + car.paint());
            java.awt.image.BufferedImage picture = javax.imageio.ImageIO.read(new java.io.File(pictures, name + ".png"));
            check(picture.getWidth() == DashboardV2.HERO_WIDTH && picture.getHeight() == DashboardV2.HERO_HEIGHT,
                    "The picture is prepared at the size it is drawn at: " + name);
        }
        check("whitemy20".equals(equipmentFixture(equipmentFixture(original.equipment, "car_colour", 9), "car_vtype", 1).paint()) == false
                        && "white".equals(equipmentFixture(equipmentFixture(original.equipment, "car_colour", 9), "car_vtype", 1).paint()),
                "Another vehicle type is not a 2020 car even with the decorative light");
        Canvas.BitmapRecord shown = heroPicture(canvas);
        check(("car_hero_" + original.equipment.paint()).equals(shown.bitmap.resource),
                "The top card shows the picture for the configured paint");
        check(shown.right - shown.left == DashboardV2.HERO_WIDTH && shown.bottom - shown.top == DashboardV2.HERO_HEIGHT
                        && shown.left == Math.rint(shown.left) && shown.top == Math.rint(shown.top),
                "At full size the picture is shown pixel for pixel");
        View settings = target(view, "settings"), speed = target(view, "speed");
        check(shown.top >= 0 && shown.bottom <= target(view, "state").getTop() && shown.left > speed.getLeft()
                        && shown.right < settings.getRight(), "The body picture stays inside the top card");
        VehicleState red = new VehicleState(original);
        red.equipment = equipmentFixture(equipmentFixture(original.equipment, "car_colour", 1), "car_decorate_light", 0);
        check("car_hero_red".equals(heroPicture(updateVehicle(view, red)).bitmap.resource),
                "A new configuration replaces the picture at once");
        check(("car_hero_" + original.equipment.paint()).equals(heroPicture(updateVehicle(view, new VehicleState(original))).bitmap.resource),
                "The original paint comes back with the original configuration");
    }

    private static Canvas.BitmapRecord heroPicture(Canvas canvas) {
        return canvas.bitmaps.stream().filter(b -> b.bitmap.resource != null && b.bitmap.resource.startsWith("car_hero_"))
                .findFirst().orElseThrow(() -> new AssertionError("The top card shows the car"));
    }

    /** Ten sections of the pack on the battery picture: every started tenth of the charge lights one. */
    private static void checkPackSections(DashboardView view, VehicleState original, Canvas canvas) throws Exception {
        Object[][] cases = {{33.0, 4}, {30.0, 3}, {30.4, 3}, {30.6, 4}, {0.0, 0}, {0.4, 0}, {1.0, 1}, {7.0, 1}, {10.0, 1},
                {11.0, 2}, {72.0, 8}, {99.6, 10}, {100.0, 10}, {140.0, 10}, {-5.0, 0}, {null, 0}};
        for (Object[] row : cases) {
            check(DashboardV2.packSections((Double) row[0]) == (Integer) row[1], "Charge " + row[0] + " % lights " + row[1] + " sections");
        }
        check(litSections(canvas, original.socPercent) == DashboardV2.packSections(original.socPercent)
                        && DashboardV2.packSections(original.socPercent) > 0,
                "The battery picture lights the sections for the current charge");
        Canvas.BitmapRecord car = canvas.bitmaps.stream().filter(b -> b.bitmap.resource != null
                && b.bitmap.resource.startsWith("car_energy_")).findFirst().orElseThrow(() -> new AssertionError("Battery picture"));
        int lit = DashboardV2.packColor(Theme.get(), original.socPercent);
        double packLeft = car.left + (car.right - car.left) * 320 / 894, packRight = car.left + (car.right - car.left) * 570 / 894;
        double packTop = car.top + (car.bottom - car.top) * 262 / 490, packBottom = car.top + (car.bottom - car.top) * 287 / 490;
        double previous = Double.NEGATIVE_INFINITY;
        for (Canvas.PathRecord path : canvas.paths) {
            if (path.color != lit || !path.filled) continue;
            check(path.left >= packLeft && path.right <= packRight && path.top >= packTop && path.bottom <= packBottom,
                    "A lit section lies on the top face of the pack");
            check(path.left > previous, "Sections are lit one after another from the front of the car");
            previous = path.left;
        }
        double[][] levels = {{33, 4}, {12, 2}, {5, 1}, {100, 10}};
        for (double[] level : levels) {
            VehicleState changed = new VehicleState(original);
            changed.socPercent = level[0];
            check(litSections(updateVehicle(view, changed), level[0]) == (int) level[1],
                    "At " + (int) level[0] + " % the picture lights " + (int) level[1] + " of the ten sections");
        }
        check(DashboardV2.packColor(Theme.get(), 12) != DashboardV2.packColor(Theme.get(), 33)
                        && DashboardV2.packColor(Theme.get(), 5) != DashboardV2.packColor(Theme.get(), 12),
                "A low and a very low charge light the sections in the warning colours");
        VehicleState unknown = new VehicleState(original);
        unknown.socPercent = null;
        Canvas dark = updateVehicle(view, unknown);
        check(dark.paths.stream().noneMatch(path -> path.filled && (path.color == lit)), "An unknown charge lights nothing");
        updateVehicle(view, new VehicleState(original));
    }

    private static int litSections(Canvas canvas, Double percent) {
        int color = DashboardV2.packColor(Theme.get(), percent);
        return (int) canvas.paths.stream().filter(path -> path.filled && path.color == color).count();
    }

    /** The consumption line is smoothed for display and drawn as a curve that does not overshoot. */
    private static void checkChartSmoothing(DashboardView view, Canvas canvas) {
        int[] flat = new int[40];
        java.util.Arrays.fill(flat, 18);
        for (float value : DashboardV2.smoothHistory(flat, 0, flat.length - 1)) check(Math.abs(value - 18) < 1e-3, "A steady history stays steady");
        int[] spiky = new int[48];
        for (int i = 0; i < spiky.length; i++) spiky[i] = i % 2 == 0 ? 0 : 60;
        spiky[20] = 60;
        float[] smooth = DashboardV2.smoothHistory(spiky, 0, spiky.length - 1);
        double raw = 0, kept = 0, low = Double.MAX_VALUE, high = -Double.MAX_VALUE;
        for (int i = 0; i < spiky.length; i++) {
            raw += spiky[i];
            kept += smooth[i];
            check(smooth[i] >= -1e-3 && smooth[i] <= 60 + 1e-3, "Smoothing never leaves the range of the samples");
            if (i > 6 && i < spiky.length - 6) { low = Math.min(low, smooth[i]); high = Math.max(high, smooth[i]); }
        }
        check(Math.abs(raw - kept) < raw * 1e-4, "Smoothing keeps the mean of the history");
        check(high - low < 60 * .35, "Sample-to-sample jumps of the full scale become a gentle wave: " + (high - low));
        check(DashboardV2.smoothHistory(spiky, 3, 4)[1] == spiky[4] && DashboardV2.smoothHistory(spiky, 5, 5)[0] == spiky[5],
                "One or two samples are shown as they are");
        check(DashboardV2.smoothHistory(spiky, 10, 30).length == 21, "A run between two gaps is smoothed on its own");
        java.util.Random random = new java.util.Random(7);
        float[] values = new float[30];
        for (int i = 0; i < values.length; i++) values[i] = random.nextInt(4) == 0 ? 0 : random.nextFloat() * 55;
        float[] slope = DashboardV2.monotoneSlopes(values, 0, values.length - 1);
        for (int i = 0; i < values.length - 1; i++) {
            float a = values[i], b = values[i + 1];
            for (int step = 0; step <= 20; step++) {
                float u = step / 20f, v = 1 - u;
                // The same cubic Bezier the chart draws between two neighbours.
                float y = v * v * v * a + 3 * v * v * u * (a + slope[i] / 3) + 3 * v * u * u * (b - slope[i + 1] / 3) + u * u * u * b;
                check(y >= Math.min(a, b) - 1e-3 && y <= Math.max(a, b) + 1e-3, "The curve never swings past the two samples it joins");
            }
        }
        check(canvas.paths.stream().anyMatch(path -> !path.filled && path.color == Theme.get().accent
                        && path.right - path.left > view.getWidth() * .5 && path.bottom - path.top > view.getHeight() * .02),
                "The consumption history is drawn as one line across the chart");
    }

    /** The dashed line of the average: on the chart's scale, across the chart, and named below it. */
    private static void checkAverageLine(DashboardView view, Canvas canvas, double average, String name) {
        RectF scale = new RectF(0, 100, 10, 400);
        check(Math.abs(DashboardV2.averageY(scale, 15, 30) - 250) < 1e-3 && Math.abs(DashboardV2.averageY(scale, 0, 30) - 400) < 1e-3
                && Math.abs(DashboardV2.averageY(scale, 30, 30) - 100) < 1e-3, "The average sits on the scale of the chart");
        int dashes = (Theme.get().text & 0x00ffffff) | 0xb8000000;
        java.util.Map<Long, double[]> rows = new java.util.HashMap<Long, double[]>();
        for (Canvas.Segment segment : canvas.segments) {
            if (segment.color != dashes || Math.abs(segment.y - segment.bottom) > .01) continue;
            double[] row = rows.get(Math.round(segment.y * 10));
            if (row == null) rows.put(Math.round(segment.y * 10), row = new double[]{0, Double.MAX_VALUE, -Double.MAX_VALUE, segment.y});
            row[0]++;
            row[1] = Math.min(row[1], segment.x);
            row[2] = Math.max(row[2], segment.right);
            check(segment.right - segment.x <= DashboardV2.AVERAGE_DASH * view.getWidth() / 1080.0 + 4, "The average is drawn in short dashes");
        }
        double[] line = null, legend = null;
        for (double[] row : rows.values()) {
            if (row[0] >= 12) { check(line == null, "One dashed line on the chart"); line = row; }
            else { check(legend == null && row[0] == 3, "One short dashed sample in the legend"); legend = row; }
        }
        check(line != null && line[2] - line[1] > view.getWidth() * .5, "The dashed average runs across the whole chart");
        check(legend != null && legend[3] > line[3], "The legend sample is below the chart");
        Canvas.TextRecord label = null, top = null;
        for (Canvas.TextRecord text : canvas.texts) if (text.text.equals(name)) label = text;
        check(label != null && label.left > legend[2] && label.left - legend[2] < 40
                && Math.abs((label.top + label.bottom) / 2 - legend[3]) < 20, "The dashes are named next to their sample");
        // The grid lines of the chart give its scale: zero at the lowest, the maximum at the highest.
        double bottomY = -Double.MAX_VALUE, topY = Double.MAX_VALUE;
        for (Canvas.Segment segment : canvas.segments) {
            if (segment.color != Theme.get().divider || Math.abs(segment.y - segment.bottom) > .01
                    || Math.abs(segment.x - line[1]) > 2 || segment.right - segment.x < view.getWidth() * .5) continue;
            bottomY = Math.max(bottomY, segment.y);
            topY = Math.min(topY, segment.y);
        }
        check(bottomY - topY > view.getHeight() * .05, "The chart has its grid");
        for (Canvas.TextRecord text : canvas.texts) if (text.text.matches("[1-9]\\d*0") && text.right < line[1]
                && Math.abs((text.top + text.bottom) / 2 - topY) < 20) top = text;
        check(top != null, "The chart names the top of its scale");
        check(line[3] < bottomY && line[3] > topY, "The average lies between zero and the top of the scale");
        double expected = bottomY - (bottomY - topY) * average / Double.parseDouble(top.text);
        check(Math.abs(line[3] - expected) < 1.5, "The dashed line is at the average shown above the chart: " + line[3] + " vs " + expected);
    }

    private static void checkTireLeaders(Canvas canvas, Rectangle2D.Double panel) {
        double center = panel.getCenterX();
        int pressures = 0;
        for (Canvas.TextRecord text : canvas.texts) {
            if (text.left < panel.getMinX() || text.top < panel.getMinY() || text.bottom > panel.getMaxY()) continue;
            check(canvas.segments.stream().noneMatch(s -> new Line2D.Double(s.x, s.y, s.right, s.bottom)
                            .intersects(text.left, text.top, text.right - text.left, text.bottom - text.top)),
                    "Tyre diagram has clear space around " + text.text);
            if (!text.text.equals("бар")) continue;
            boolean left = text.left < center;
            Canvas.RoundRectRecord tile = canvas.roundRects.stream().filter(rect -> rect.filled
                            && rect.left <= text.left && rect.right >= text.right && rect.top <= text.top && rect.bottom >= text.bottom)
                    .findFirst().orElseThrow(() -> new AssertionError("Pressure value has no tile"));
            check(canvas.texts.stream().anyMatch(value -> value.text.matches("\\d,\\d\\d") && value.right <= text.left
                            && value.left >= tile.left && value.bottom >= text.top && value.top <= text.bottom),
                    "Each pressure is a number followed by its unit");
            check(canvas.segments.stream().anyMatch(s -> Math.abs(s.y - s.bottom) < .01
                            && s.y > tile.top && s.y < tile.bottom
                            && (left ? Math.abs(Math.min(s.x, s.right) - tile.right) <= 1 && Math.max(s.x, s.right) < center
                                     : Math.abs(Math.max(s.x, s.right) - tile.left) <= 1 && Math.min(s.x, s.right) > center)),
                    "A leader connects each tyre tile to its wheel");
            pressures++;
        }
        check(pressures == 4, "Checked all four pressure values");
    }

    private static void shortcutSlots(DashboardView view, Canvas canvas) throws Exception {
        double scale = view.getWidth() / 1080.0;
        check(DashboardV2.SHORTCUTS == 8 && findTarget(view, "app:" + DashboardV2.SHORTCUTS) == null,
                "The dock has eight shortcuts");
        for (int i = 0; i < DashboardV2.SHORTCUTS; i++) {
            View slot = target(view, "app:" + i);
            inBounds(view, slot, "app:" + i);
            if (i > 0) {
                View before = target(view, "app:" + (i - 1));
                check(slot.getLeft() >= before.getRight() && slot.getWidth() == before.getWidth()
                                || Math.abs(slot.getWidth() - before.getWidth()) <= 1 && slot.getLeft() >= before.getRight() - 1,
                        "Shortcuts are equal cells side by side");
            }
            check(hasCenteredPlus(slot, canvas, scale) == (i >= 4), "Only empty shortcuts show the centered plus");
            if (i < 4) continue;
            check(slot.getContentDescription() != null && slot.getContentDescription().toString().contains("Добавить"),
                    "Empty shortcut has accessible add action");
        }
    }

    private static final class LatePackageManager extends PackageManager {
        static final int BLUE = 0xff2358e5, GREEN = 0xff4eb135, RED = 0xffeb4053;
        boolean available;
        boolean installed = true;
        boolean hasIcon = true;
        boolean declaredResource;
        Drawable resource;
        int color = BLUE;
        String label = "Карты";
        int reads;

        @Override public ApplicationInfo getApplicationInfo(String pkg, int flags) throws NameNotFoundException {
            if (!installed) throw new NameNotFoundException();
            return super.getApplicationInfo(pkg, flags);
        }

        @Override public ActivityInfo getActivityInfo(ComponentName component, int flags) throws NameNotFoundException {
            reads++;
            if (!available) throw new NameNotFoundException();
            final int iconColor = color;
            Drawable icon = new Drawable() {
                @Override public void draw(Canvas canvas) {
                    Paint paint = new Paint();
                    paint.setColor(iconColor);
                    canvas.drawRect(left, top, right, bottom, paint);
                }
            };
            resource = hasIcon ? icon : null;
            ActivityInfo activity = new ActivityInfo(component.getPackageName(), label,
                    declaredResource && !hasIcon ? getDefaultActivityIcon() : resource);
            if (declaredResource) activity.applicationInfo.icon = 123;
            return activity;
        }

        @Override public Drawable getDrawable(String packageName, int id, ApplicationInfo appInfo) {
            if (id != 123 || !packageName.equals(appInfo.packageName)) throw new AssertionError("Wrong resource");
            return resource;
        }
    }

    private static DashboardView shortcutDashboard(LatePackageManager pm, PreviewMain.Preferences prefs,
                                                  ArrayList<String> actions) {
        Context context = new Context() {
            @Override public PackageManager getPackageManager() { return pm; }
        };
        DashboardView view = new DashboardView(context, actions::add, prefs, true);
        view.layout(0, 0, 1080, 1580);
        return view;
    }

    private static int shortcutPixel(DashboardView view, int index) throws Exception {
        BufferedImage image = new BufferedImage(view.getWidth(), view.getHeight(), BufferedImage.TYPE_INT_ARGB);
        drawSurface(view, image);
        View slot = target(view, "app:" + index);
        return image.getRGB((slot.getLeft() + slot.getRight()) / 2, slot.getTop() + slot.getHeight() * 35 / 100);
    }

    /** All eight shortcuts taken, one with a name too long for its cell. */
    private static void checkFullDock() throws Exception {
        PreviewMain.Preferences prefs = new PreviewMain.Preferences();
        String[] packages = {"maps", "music", "camera", "settings", "radio", "navigation", "extra.maps", "extra.radio"};
        for (int index = 0; index < packages.length; index++) {
            prefs.putString("app_" + index, "qa." + packages[index] + "/.Main");
        }
        ArrayList<String> actions = new ArrayList<>();
        DashboardView view = new DashboardView(new Context(), actions::add, prefs, true);
        view.layout(0, 0, 1080, 1580);
        BufferedImage image = new BufferedImage(view.getWidth(), view.getHeight(), BufferedImage.TYPE_INT_RGB);
        Canvas canvas = drawSurface(view, image);
        double height = -1;
        int labels = 0;
        for (int i = 0; i < DashboardV2.SHORTCUTS; i++) {
            View slot = target(view, "app:" + i);
            check(!hasCenteredPlus(slot, canvas, 1), "A taken shortcut shows its icon, not the plus");
            Canvas.TextRecord label = null;
            for (Canvas.TextRecord text : canvas.texts) {
                if (text.top > slot.getTop() + slot.getHeight() / 2.0 && text.bottom <= slot.getBottom()
                        && (text.left + text.right) / 2 > slot.getLeft() && (text.left + text.right) / 2 < slot.getRight()) {
                    label = text;
                }
            }
            check(label != null, "Shortcut " + i + " has its name under the icon");
            check(label.left >= slot.getLeft() - .5 && label.right <= slot.getRight() + .5,
                    "The name stays inside its cell: " + label.text);
            check(i == 5 ? label.text.endsWith("…") && label.text.startsWith("Навигация")
                            : !label.text.endsWith("…"), "Only the name that cannot fit is cut: " + label.text);
            labels++;
        }
        for (Canvas.TextRecord text : canvas.texts) {
            if (text.text.equals("Карты") || text.text.equals("Настройки")) {
                if (height < 0) height = text.bottom - text.top;
                check(Math.abs(height - (text.bottom - text.top)) < .01, "All names are drawn in one size");
            }
        }
        check(labels == 8 && height > 0, "Eight names drawn");
        action(view, actions, "app:7", "app:7", false);
        int top = Math.max(0, target(view, "app:0").getTop() - 20);
        javax.imageio.ImageIO.write(image.getSubimage(0, top, image.getWidth(), image.getHeight() - top), "png",
                new java.io.File(System.getProperty("preview.fullDock", "build/preview-full-dock.png")));
    }

    /** The driver shows six, seven or eight shortcuts; a hidden cell keeps its application. */
    private static void checkShortcutCount() throws Exception {
        PreviewMain.Preferences prefs = new PreviewMain.Preferences();
        String[] packages = {"maps", "music", "camera", "settings", "radio", "navigation", "extra.maps", "extra.radio"};
        for (int index = 0; index < packages.length; index++) {
            prefs.putString("app_" + index, "qa." + packages[index] + "/.Main");
        }
        ArrayList<String> actions = new ArrayList<>();
        int left = -1, right = -1;
        for (int[] setting : new int[][]{{8, 8}, {7, 7}, {6, 6}, {3, 6}, {12, 8}}) {
            int count = setting[1];
            prefs.putInt(DashboardV2.SHORTCUT_COUNT_KEY, setting[0]).apply();
            DashboardView view = new DashboardView(new Context(), actions::add, prefs, true);
            view.layout(0, 0, 1080, 1580);
            check(findTarget(view, "app:" + (count - 1)) != null && findTarget(view, "app:" + count) == null,
                    "The saved number " + setting[0] + " shows " + count + " shortcuts");
            View first = target(view, "app:0"), last = target(view, "app:" + (count - 1));
            if (left < 0) {
                left = first.getLeft();
                right = last.getRight();
            }
            check(first.getLeft() == left && Math.abs(last.getRight() - right) <= 1,
                    "The row fills the dock with " + count + " cells");
            for (int i = 1; i < count; i++) {
                View cell = target(view, "app:" + i), before = target(view, "app:" + (i - 1));
                check(Math.abs(cell.getWidth() - before.getWidth()) <= 1 && cell.getLeft() >= before.getRight() - 1,
                        "The " + count + " cells are equal and side by side");
            }
            check(count == 8 || first.getWidth() > (right - left) / 8, "Fewer cells are wider cells");
            BufferedImage image = new BufferedImage(view.getWidth(), view.getHeight(), BufferedImage.TYPE_INT_RGB);
            Canvas canvas = drawSurface(view, image);
            int names = 0;
            for (Canvas.TextRecord text : canvas.texts) {
                if (text.top > first.getTop() + first.getHeight() / 2.0 && text.bottom <= first.getBottom()) names++;
            }
            check(names == count, "Only the " + count + " shown shortcuts are drawn, not " + names);
            if (setting[0] == 6) {
                int top = Math.max(0, first.getTop() - 20);
                javax.imageio.ImageIO.write(image.getSubimage(0, top, image.getWidth(), image.getHeight() - top), "png",
                        new java.io.File(System.getProperty("preview.sixDock", "build/preview-dock-6.png")));
            }
        }
        DashboardView fresh = new DashboardView(new Context(), actions::add, new PreviewMain.Preferences(), true);
        fresh.layout(0, 0, 1080, 1580);
        check(findTarget(fresh, "app:7") != null, "Without a saved number the dock shows all eight");

        prefs.putInt(DashboardV2.SHORTCUT_COUNT_KEY, 6).apply();
        DashboardView view = new DashboardView(new Context(), actions::add, prefs, true);
        view.layout(0, 0, 1080, 1580);
        view.reloadShortcuts();
        check(findTarget(view, "app:6") == null && "qa.extra.radio/.Main".equals(prefs.getString("app_7", "")),
                "A hidden cell keeps its application");
        prefs.putInt(DashboardV2.SHORTCUT_COUNT_KEY, 8).apply();
        view.applyShortcutCount();
        view.layout(0, 0, 1080, 1580);
        View returned = target(view, "app:7");
        check(returned.getContentDescription() != null
                        && !returned.getContentDescription().toString().contains("Добавить"),
                "A returned cell comes back with its application");
        action(view, actions, "app:7", "app:7", false);
        prefs.putInt(DashboardV2.SHORTCUT_COUNT_KEY, 7).apply();
        view.applyShortcutCount();
        view.layout(0, 0, 1080, 1580);
        check(findTarget(view, "app:6") != null && findTarget(view, "app:7") == null,
                "A new number is applied to the open dashboard");
    }

    /** The video tab: the last one, a browser over the panel, its picture covered in motion. */
    private static void checkVideo(VehicleState state) throws Exception {
        DashboardV2.Tab[] all = DashboardV2.Tab.visible(true, true, true, true);
        check(all[all.length - 1] == DashboardV2.Tab.VIDEO && all[all.length - 2] == DashboardV2.Tab.COMFORT
                        && DashboardV2.Tab.visible(true, true, true).length == all.length - 1,
                "Video is an optional tab right under Comfort");
        PreviewMain.Preferences prefs = new PreviewMain.Preferences();
        ArrayList<String> actions = new ArrayList<>();
        DashboardView view = new DashboardView(new Context(), actions::add, prefs, true);
        VehicleState parked = new VehicleState(state);
        parked.speedKmh = 0.0;
        view.setVehicle(parked);
        int w = 1080, h = 1580;
        view.layout(0, 0, w, h);
        int last = 0;
        while (findTarget(view, "detail:" + last) != null) last++;
        check(!contains(draw(view), "Видео"), "No video tab until it is switched on");
        java.lang.reflect.Field field = DashboardView.class.getDeclaredField("video");
        field.setAccessible(true);

        view.setVideoOptions(true, "YouTube", "https://m.youtube.com/", true);
        view.layout(0, 0, w, h);
        Canvas tabs = draw(view);
        View above = target(view, "detail:" + (last - 1)), tab = target(view, "detail:" + last);
        check(findTarget(view, "detail:" + (last + 1)) == null && tabLabel(tabs, "Видео", tab)
                        && tab.getTop() >= above.getBottom() && tab.getLeft() == above.getLeft()
                        && tab.getHeight() >= 48 && tab.getBottom() < target(view, "app:0").getTop(),
                "The video tab is added at the bottom of the tab column");
        check("Видео".equals(String.valueOf(tab.getContentDescription())), "The video tab has its name for TalkBack");
        check(field.get(view) == null && target(view, "detail:1").isSelected(),
                "Switching the tab on neither opens it nor starts the browser");

        view.setMusicAppAvailable(true);
        view.layout(0, 0, w, h);
        view.setNavigationStarted(true);
        view.setNavigationResumed(true);
        int railWithPlayer = target(view, "detail:0").getTop(), dockTop = target(view, "app:0").getTop();
        tab(view, last);
        VideoPanel panel = (VideoPanel) field.get(view);
        check(view.isVideoSelected() && !view.isNavigationSelected() && panel != null && panel.hostVisible
                        && panel.hostActive && !panel.moving && "https://m.youtube.com/".equals(panel.url)
                        && "YouTube".equals(panel.title),
                "Opening the tab starts the browser with the chosen site");
        BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Canvas video = uncut(view, drawSurface(view, image));
        javax.imageio.ImageIO.write(image, "png",
                new java.io.File(System.getProperty("preview.videoTab", "build/preview-video-tab.png")));
        check(contains(video, "Скорость") && contains(video, "Заряд") && contains(video, "Запас хода")
                        && !contains(video, "Рекуперация"),
                "The video tab keeps one line of instruments in place of the header");
        for (String id : new String[]{"previous", "play", "next", "bluetooth", "music-app"}) {
            check(findTarget(view, id) == null, "The browser has no invisible media control over it: " + id);
        }
        for (String id : new String[]{"speed", "battery", "range-settings", "state", "telemetry", "settings"}) {
            inBounds(view, target(view, id), id);
        }
        check(railWithPlayer - target(view, "detail:0").getTop() > w * .09f && target(view, "app:0").getTop() == dockTop,
                "The browser gains the height of the header and the player; the shortcuts stay");
        check(panel.getLeft() > tab.getRight() && panel.getTop() > target(view, "state").getBottom()
                        && panel.getWidth() > w * 3 / 4 && panel.getBottom() < dockTop && panel.getRight() <= w,
                "The browser is bounded by the instruments, the tab column and the shortcuts");
        int top = panel.getTop(), height = panel.getHeight();

        // The arrangement chosen for the map does not apply to the browser.
        prefs.putInt(DashboardV2.NAV_STYLE_KEY, DashboardV2.NAV_MAP_ONLY).apply();
        view.setNavigationOptions(true);
        measure(view, w, h);
        check(view.isVideoSelected() && field.get(view) == panel && target(view, "app:0").getTop() == dockTop
                        && panel.getTop() == top && panel.getHeight() == height,
                "The map-only arrangement of navigation leaves the shortcuts under the browser");
        prefs.putInt(DashboardV2.NAV_STYLE_KEY, DashboardV2.NAV_LINE).apply();
        view.setNavigationOptions(true);
        measure(view, w, h);

        // The browser has the same three arrangements, chosen in the video settings.
        prefs.putInt(DashboardV2.VIDEO_STYLE_KEY, DashboardV2.NAV_MAP_ONLY).apply();
        view.setVideoOptions(true, "YouTube", "https://m.youtube.com/", true);
        measure(view, w, h);
        Canvas videoOnly = picture(view, "build/preview-video-only.png");
        check(field.get(view) == panel && panel.hostActive && panel.hostVisible, "Changing the arrangement keeps the open page");
        check(findTarget(view, "app:0") == null && findTarget(view, "app:5") == null && !contains(videoOnly, "Карты"),
                "The video-only arrangement removes the shortcuts and their touch targets");
        check(panel.getTop() == top && panel.getHeight() > height + h * .07f && panel.getBottom() <= h,
                "The video-only arrangement extends the browser over the dock");
        check(contains(videoOnly, "Скорость") && target(view, "detail:" + last).isSelected(),
                "The video-only arrangement keeps the instrument line and the tab column");
        prefs.putInt(DashboardV2.VIDEO_STYLE_KEY, DashboardV2.NAV_FULL).apply();
        view.setVideoOptions(true, "YouTube", "https://m.youtube.com/", true);
        measure(view, w, h);
        Canvas videoFull = picture(view, "build/preview-video-all-instruments.png");
        check(videoFull.texts.stream().anyMatch(text -> text.text.matches("\\d{2}:\\d{2}")) && contains(videoFull, "Рекуперация")
                        && contains(videoFull, "Запас хода"),
                "The full arrangement keeps the clock and every drive instrument above the browser");
        check(target(view, "state").getWidth() > w * .9f && target(view, "state").getTop() > target(view, "speed").getBottom(),
                "The full arrangement keeps the alert strip under the instruments");
        check(target(view, "app:0").getTop() == dockTop && panel.getTop() > top && panel.getHeight() < height,
                "The full arrangement keeps the dock and a shorter browser");
        view.showNavigation();
        measure(view, w, h);
        check(view.isNavigationSelected() && !contains(draw(view), "Рекуперация") && target(view, "app:0").getTop() == dockTop,
                "The arrangement of the video tab does not apply to the map");
        tab(view, last);
        prefs.putInt(DashboardV2.VIDEO_STYLE_KEY, DashboardV2.NAV_LINE).apply();
        view.setVideoOptions(true, "YouTube", "https://m.youtube.com/", true);
        measure(view, w, h);
        check(panel.getTop() == top && panel.getHeight() == height && target(view, "app:0").getTop() == dockTop,
                "Returning to the default arrangement restores the browser");
        prefs.putInt(DashboardV2.VIDEO_STYLE_KEY, 7).apply();
        check(DashboardV2.videoStyle(prefs) == DashboardV2.NAV_LINE, "An unknown saved arrangement means the default one");
        prefs.putInt(DashboardV2.VIDEO_STYLE_KEY, DashboardV2.NAV_LINE).apply();

        int sentBefore = actions.size();
        panel.host.rotateScreen();
        check(actions.size() == sentBefore + 1 && "rotate-screen".equals(actions.get(sentBefore)),
                "The turn button above the page asks the activity to turn the screen");
        checkLandscape(view, panel, parked, last, actions, prefs, w, h);

        FrameLayout scroll = new FrameLayout(view.getContext());
        view.setParentForPreview(scroll);
        float x = panel.getLeft() + 20, y = panel.getTop() + 30;
        check(!view.onInterceptTouchEvent(MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, x, y, 0))
                && scroll.isInterceptDisallowedForPreview(), "A touch on the page stays with the browser");
        check(!view.onInterceptTouchEvent(MotionEvent.obtain(0, 20, MotionEvent.ACTION_MOVE, x + w / 3, y, 0)),
                "A horizontal swipe over the page does not change the tab");
        view.onInterceptTouchEvent(MotionEvent.obtain(0, 50, MotionEvent.ACTION_UP, x + w / 3, y, 0));
        view.setParentForPreview(null);
        check(view.isVideoSelected(), "The video tab is still open after the swipe");

        VehicleState driving = new VehicleState(state);
        driving.speedKmh = 30.0;
        view.setVehicle(driving);
        check(panel.moving && panel.hostVisible && panel.hostActive, "In motion the picture is covered and the page keeps running");
        view.setVehicle(parked);
        check(!panel.moving, "After the stop the picture returns");
        VehicleState unknown = new VehicleState(state);
        unknown.speedKmh = null;
        view.setVehicle(unknown);
        check(!panel.moving, "Without a speed reading the picture is shown");
        view.setVehicle(driving);
        view.setVideoOptions(true, "YouTube", "https://m.youtube.com/", false);
        check(!panel.moving, "With the option off the picture stays in motion");
        view.setVideoOptions(true, "RUTUBE", "https://rutube.ru/", true);
        check(field.get(view) == panel && panel.moving && "https://rutube.ru/".equals(panel.url)
                && "RUTUBE".equals(panel.title), "A new site and the option reach the open browser");
        view.setVehicle(parked);

        check(!view.handleBack(), "The back key is left alone when the browser has no use for it");
        panel.backUsed = true;
        check(view.handleBack(), "The back key goes to the browser of the open tab");
        int sent = actions.size();
        panel.host.openVideoSettings();
        check(actions.size() == sent + 1 && "video-settings".equals(actions.get(sent)),
                "The gear above the page opens the video settings");

        view.setNavigationResumed(false);
        check(!panel.hostActive && panel.hostVisible, "A dialog over the launcher pauses the page");
        view.setNavigationStarted(false);
        check(!panel.hostVisible, "Another application in front hides the page");
        view.setNavigationStarted(true);
        view.setNavigationResumed(true);
        check(panel.hostVisible && panel.hostActive, "Returning to the launcher resumes the page");

        tab(view, 1);
        check(field.get(view) == panel && !panel.hostVisible && !panel.hostActive && findTarget(view, "play") != null
                        && contains(draw(view), "Рекуперация"),
                "Leaving the tab pauses the page, keeps it loaded and restores the player and the header");
        check(!view.handleBack(), "On another tab the back key is not taken");
        view.setNavigationResumed(false);
        view.setNavigationResumed(true);
        check(!panel.hostActive, "Resuming on another tab keeps the page paused");
        tab(view, last);
        check(field.get(view) == panel && panel.hostVisible && panel.hostActive && !panel.destroyed,
                "Returning to the tab reuses the loaded browser");

        view.setVideoOptions(false, "RUTUBE", "https://rutube.ru/", true);
        view.layout(0, 0, w, h);
        check(field.get(view) == null && panel.destroyed && !view.isVideoSelected()
                        && findTarget(view, "detail:" + last) == null && target(view, "detail:1").isSelected()
                        && !contains(draw(view), "Видео") && findTarget(view, "play") != null,
                "Switching the open tab off frees the browser and returns to Trip");

        view.setVideoOptions(true, "Свой адрес", null, true);
        view.layout(0, 0, w, h);
        tab(view, last);
        VideoPanel empty = (VideoPanel) field.get(view);
        check(empty != null && empty != panel && empty.url == null && "Свой адрес".equals(empty.title) && empty.hostVisible,
                "With no address typed the tab still opens, to say so");
        view.setVideoOptions(true, "example.com", "https://example.com/", true);
        check(field.get(view) == empty && "https://example.com/".equals(empty.url), "A typed address reaches the open tab");
        view.releaseVideo();
        check(field.get(view) == null && empty.destroyed && !view.handleBack(), "The browser is freed with the launcher's screen");
        view.releaseVideo();

        // The first edition has no such tab.
        DashboardView legacy = new DashboardView(new Context(), actions::add, new PreviewMain.Preferences(), false);
        legacy.setVideoOptions(true, "YouTube", "https://m.youtube.com/", true);
        legacy.layout(0, 0, 1080, 1501);
        check(!legacy.isVideoSelected() && !legacy.handleBack() && field.get(legacy) == null,
                "The first edition ignores the video tab");
    }

    private static void measure(DashboardView view, int width, int height) {
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, width, height);
    }

    /** Draws the dashboard, keeps the picture in a file and checks that no label is cut. */
    private static Canvas picture(DashboardView view, String file) throws Exception {
        BufferedImage image = new BufferedImage(view.getWidth(), view.getHeight(), BufferedImage.TYPE_INT_RGB);
        Canvas canvas = uncut(view, drawSurface(view, image));
        check(canvas.overflow.isEmpty(), "No text outside the picture: " + canvas.overflow);
        javax.imageio.ImageIO.write(image, "png", new java.io.File(file));
        return canvas;
    }

    /** Every touch target of the dashboard, with the action it stands for. */
    private static java.util.LinkedHashMap<String, View> targets(DashboardView view) throws Exception {
        java.lang.reflect.Field list = DashboardView.class.getDeclaredField("targets");
        list.setAccessible(true);
        java.util.LinkedHashMap<String, View> result = new java.util.LinkedHashMap<>();
        for (Object each : (ArrayList<?>) list.get(view)) {
            java.lang.reflect.Field action = each.getClass().getDeclaredField("action");
            java.lang.reflect.Field button = each.getClass().getDeclaredField("button");
            action.setAccessible(true);
            button.setAccessible(true);
            result.put((String) action.get(each), (View) button.get(each));
        }
        return result;
    }

    /** In landscape a unit is nine tenths of a pixel; every target must still be large enough for a finger. */
    private static void fullSizeTargets(DashboardView view, String where) throws Exception {
        int minimum = 48 * view.getWidth() / 1920;
        for (java.util.Map.Entry<String, View> each : targets(view).entrySet()) {
            View target = each.getValue();
            inBounds(view, target, each.getKey());
            check(target.getWidth() >= minimum && target.getHeight() >= minimum,
                    "A full-size touch target in landscape, " + where + ": " + each.getKey() + " "
                            + target.getWidth() + "x" + target.getHeight());
        }
    }

    /**
     * The scene of the picture once more with the screen turned: the same tab, the same actions. The
     * picture is kept beside the portrait one, and the portrait dashboard is restored for the checks
     * that follow.
     */
    private static void turned(DashboardView view, VehicleState state, String portraitFile, int width, int height) throws Exception {
        // A picture of the block with the limit is kept for the main screen and the map, in each size.
        boolean keep = new java.io.File(portraitFile).getName().matches("preview-v2-(status|navigation)(-compact-short)?\\.png");
        checkSpeedLimit(view, state, keep ? portraitFile.replaceFirst("\\.png$", "-speed-limit.png") : null);
        if (width == 1080 && height != 1580) return; // The shortened window has no turned counterpart.
        int wide = width * 16 / 9, tall = Math.round(wide * 844 / 1920f);
        ArrayList<String> portrait = new ArrayList<>(targets(view).keySet());
        measure(view, wide, tall);
        picture(view, portraitFile.replaceFirst("\\.png$", "-landscape.png"));
        check(view.isWide(), "A view wider than tall is laid out for landscape");
        checkSpeedLimit(view, state, keep ? portraitFile.replaceFirst("\\.png$", "-landscape-speed-limit.png") : null);
        fullSizeTargets(view, "the scene of the picture");
        ArrayList<String> landscape = new ArrayList<>(targets(view).keySet());
        boolean embedded = view.isNavigationSelected() || view.isVideoSelected();
        if (embedded) {
            // Beside a map the page shrinks to a column: the shortcuts wait on the other tabs.
            check(portrait.stream().allMatch(id -> landscape.contains(id) || id.startsWith("app:")),
                    "Landscape keeps every action of the portrait map: " + landscape);
        } else {
            check(landscape.equals(portrait), "Landscape has the same touch targets as portrait: " + landscape);
        }
        measure(view, width, height);
        check(!view.isWide() && new ArrayList<>(targets(view).keySet()).equals(portrait),
                "Turning back restores every portrait target");
    }

    /**
     * The head unit turns its screen: 1920 by 844 is what its bars leave to the launcher in landscape.
     * The same dashboard is laid out as two portrait halves: the tabs with the open one on the left,
     * the player, the header, the alerts and the shortcuts on the right. A map or a browser takes the
     * screen and leaves a column of readings at the right edge.
     */
    private static void checkLandscape(DashboardView view, VideoPanel panel, VehicleState parked, int videoTab,
                                       ArrayList<String> actions, PreviewMain.Preferences prefs, int w, int h)
            throws Exception {
        java.lang.reflect.Field field = DashboardView.class.getDeclaredField("video");
        field.setAccessible(true);
        int ww = 1920, wh = 844;
        ArrayList<String> portraitActions = new ArrayList<>(targets(view).keySet());
        measure(view, ww, wh);
        Canvas wide = picture(view, "build/preview-landscape-video.png");
        check(view.isWide() && view.isVideoSelected() && !view.isNavigationSelected() && field.get(view) == panel
                        && panel.hostVisible && panel.hostActive && !panel.destroyed,
                "Turning the screen keeps the open page");
        check(target(view, "detail:" + videoTab).isSelected(), "Turning the screen keeps the video tab open");
        for (String term : new String[]{"Скорость", "км/ч", "Рекуперация", "Заряд", "Запас хода", "Видео", "Поездка"}) {
            check(contains(wide, term), "Landscape video shows " + term);
        }
        for (Canvas.TextRecord text : wide.texts) {
            check(text.right <= panel.getLeft() || text.left >= panel.getRight(),
                    "Nothing is written under the browser: " + text.text);
        }
        for (int i = 0; i <= videoTab; i++) {
            View tab = target(view, "detail:" + i);
            check(tab.getLeft() < ww * .02f && tab.getRight() <= panel.getLeft(),
                    "The tab column stays at the left edge in landscape: " + i);
        }
        for (String id : new String[]{"speed", "battery", "range-settings", "state", "telemetry", "settings"}) {
            check(target(view, id).getLeft() >= panel.getRight() && target(view, id).getRight() > ww * .9f,
                    "The reading stands in the column at the right edge: " + id);
        }
        check(target(view, "state").getTop() > target(view, "range-settings").getBottom()
                        && target(view, "state").getTop() == target(view, "settings").getTop()
                        && separateTargets(target(view, "state"), target(view, "telemetry"))
                        && separateTargets(target(view, "telemetry"), target(view, "settings")),
                "State, data and settings are three buttons at the foot of the column");
        check(panel.getLeft() > target(view, "detail:0").getRight() && panel.getTop() < 40 && panel.getBottom() > wh - 40
                        && panel.getBottom() <= wh && panel.getWidth() > ww * .76f,
                "The browser takes the screen between the tabs and the column");
        check(panel.getWidth() >= panel.getHeight() * 16 / 9, "A 16:9 picture fits the browser at its full height");
        for (String id : new String[]{"play", "previous", "next", "bluetooth", "music-app", "app:0"}) {
            check(findTarget(view, id) == null, "No invisible target beside the landscape browser: " + id);
        }
        check(!contains(wide, "Карты"), "No shortcuts are drawn beside the landscape browser");
        fullSizeTargets(view, "video");
        action(view, actions, "battery", "energy", true);
        action(view, actions, "range-settings", "range-settings", false);
        action(view, actions, "telemetry", "telemetry", false);
        action(view, actions, "settings", "settings", false);
        check(String.valueOf(target(view, "battery").getContentDescription()).contains("удерживайте"),
                "The charge says what holding it does, in landscape as well");

        VehicleState open = new VehicleState(parked);
        open.doorsOpen[1] = true;
        open.speedKmh = 87.0;
        open.speedAlert = true;
        open.speedLimitKmh = 80;
        view.setVehicle(open);
        Canvas warned = picture(view, "build/preview-landscape-video-warning.png");
        check(contains(warned, "Передняя правая") && contains(warned, "дверь открыта") && contains(warned, "87"),
                "A warning about the car is shown in the column");
        check(panel.moving, "In motion the picture is covered in landscape as well");
        view.setVehicle(parked);

        int padded = 40;
        view.setPadding(0, 0, 0, padded);
        measure(view, ww, wh);
        check(panel.getBottom() <= wh - padded && target(view, "settings").getBottom() <= wh - padded,
                "The strip reserved above the climate bar stays free in landscape");
        picture(view, "build/preview-landscape-video-inset.png");
        fullSizeTargets(view, "video above the climate bar");
        view.setPadding(0, 0, 0, 0);
        measure(view, ww, wh);

        // "All instruments": the browser keeps its portrait place and the page stays beside it.
        int stripWidth = panel.getWidth();
        prefs.putInt(DashboardV2.VIDEO_STYLE_KEY, DashboardV2.NAV_FULL).apply();
        view.setVideoOptions(true, "YouTube", "https://m.youtube.com/", true);
        measure(view, ww, wh);
        Canvas full = picture(view, "build/preview-landscape-video-all-instruments.png");
        check(field.get(view) == panel && panel.hostVisible && panel.getRight() <= ww / 2 && panel.getWidth() < stripWidth
                        && target(view, "play").getLeft() >= panel.getRight() && target(view, "app:0").getLeft() >= panel.getRight()
                        && contains(full, "Рекуперация") && full.texts.stream().anyMatch(text -> text.text.matches("\\d{2}:\\d{2}")),
                "The full arrangement keeps the page with the player, the clock and the shortcuts beside the browser");
        fullSizeTargets(view, "video with all instruments");
        prefs.putInt(DashboardV2.VIDEO_STYLE_KEY, DashboardV2.NAV_LINE).apply();
        view.setVideoOptions(true, "YouTube", "https://m.youtube.com/", true);
        measure(view, ww, wh);
        check(panel.getWidth() == stripWidth, "Returning to the default arrangement gives the browser the screen again");

        // The state button of the column opens the tab about the car without turning the screen back.
        target(view, "state").performClick();
        measure(view, ww, wh);
        check(view.isWide() && !view.isVideoSelected() && !panel.hostVisible && findTarget(view, "play") != null,
                "From the column the state button opens the tab about the car, and the page is hidden");

        // Every other tab: the open tab on the left half, the page of the portrait header on the right.
        java.lang.reflect.Field mapField = DashboardView.class.getDeclaredField("navigation");
        mapField.setAccessible(true);
        for (int i = 0; i < videoTab; i++) {
            tab(view, i);
            measure(view, ww, wh);
            Canvas page = picture(view, "build/preview-landscape-tab-" + i + ".png");
            check(view.isWide() && target(view, "detail:" + i).isSelected() && !panel.hostVisible,
                    "The tab opens in landscape: " + i);
            fullSizeTargets(view, "tab " + i);
            View rail = target(view, "detail:0");
            check(rail.getLeft() < ww * .02f && target(view, "detail:" + videoTab).getBottom() <= wh,
                    "The tab column keeps its place: " + i);
            if (view.isNavigationSelected()) {
                View map = (View) mapField.get(view);
                check(map != null && map.getLeft() > rail.getRight() && map.getWidth() > ww * .76f
                                && map.getRight() <= target(view, "speed").getLeft() && findTarget(view, "play") == null
                                && findTarget(view, "app:0") == null,
                        "The map takes the screen between the tabs and the column of readings");
                continue;
            }
            View play = target(view, "play"), speed = target(view, "speed"), state = target(view, "state");
            View first = target(view, "app:0"), settings = target(view, "settings");
            check(play.getLeft() > ww / 2 && play.getTop() < wh * .14f && speed.getLeft() > ww / 2
                            && speed.getTop() > play.getBottom() && state.getTop() >= speed.getBottom()
                            && first.getTop() >= state.getBottom() && settings.getRight() > ww * .95f,
                    "Player, header, alerts and shortcuts stand one under another on the right half: " + i);
            check(state.getLeft() > ww / 2 && state.getWidth() > ww * .45f, "The alert strip is as wide as its half");
            int rows = 0, lastTop = -1, count = 0;
            for (int slot = 0; findTarget(view, "app:" + slot) != null; slot++) {
                View shortcut = target(view, "app:" + slot);
                check(shortcut.getLeft() > ww / 2 && shortcut.getBottom() <= wh, "The shortcut is on the right half: " + slot);
                if (shortcut.getTop() != lastTop) rows++;
                lastTop = shortcut.getTop();
                count++;
            }
            check(rows == 2 && count >= DashboardV2.MIN_SHORTCUTS, "The shortcuts stand in two rows: " + count);
            for (Canvas.TextRecord text : page.texts) {
                check(text.right <= ww / 2 + 1 || text.left >= ww / 2 - 1, "No text crosses the middle of the screen: " + text.text);
            }
            check(page.texts.stream().anyMatch(text -> text.text.matches("\\d{2}:\\d{2}") && text.left > ww / 2)
                            && contains(page, "Рекуперация") && contains(page, "Запас хода"),
                    "The header with the clock and the drive readings is on the right half: " + i);
            check(heroPicture(page) != null && heroPicture(page).left > ww / 2 && heroPicture(page).right < ww,
                    "The picture of the car is in the header on the right half");
        }
        tab(view, 1);
        measure(view, ww, wh);
        action(view, actions, "battery", "energy", true);
        action(view, actions, "app:0", "edit:0", true);
        action(view, actions, "bluetooth", "pairing", true);
        action(view, actions, "trip-summary", "trip-reset", true);

        // Portrait has exactly the same actions.
        tab(view, videoTab);
        measure(view, ww, wh);
        ArrayList<String> landscapeActions = new ArrayList<>(targets(view).keySet());
        check(new java.util.HashSet<>(landscapeActions).containsAll(java.util.Arrays.asList(
                        "speed", "battery", "range-settings", "state", "telemetry", "settings"))
                        && portraitActions.stream().allMatch(id -> landscapeActions.contains(id) || id.startsWith("app:")),
                "Beside the landscape browser only the shortcuts of the portrait video tab are missing: " + landscapeActions);
        measure(view, w, h);
        check(!view.isWide() && view.isVideoSelected() && target(view, "detail:" + videoTab).isSelected()
                        && findTarget(view, "app:0") != null && panel.hostVisible && panel.getWidth() < w,
                "Turning back restores the portrait dashboard with the video tab open");
        check(new ArrayList<>(targets(view).keySet()).equals(portraitActions), "And every portrait target with it");

        // Turned on another tab, the screen keeps that tab.
        tab(view, 1);
        ArrayList<String> portraitTrip = new ArrayList<>(targets(view).keySet());
        check(!panel.hostVisible, "On another tab the page is hidden");
        measure(view, ww, wh);
        check(view.isWide() && !view.isVideoSelected() && target(view, "detail:1").isSelected() && !panel.hostVisible
                        && !panel.hostActive, "In landscape the open tab stays open and the page stays hidden");
        check(new ArrayList<>(targets(view).keySet()).equals(portraitTrip),
                "A tab has the same targets in both orientations");
        measure(view, w, h);
        check(!view.isWide() && !view.isVideoSelected() && target(view, "detail:1").isSelected() && !panel.hostVisible
                        && findTarget(view, "play") != null,
                "Back in portrait the same tab is open");

        tab(view, videoTab);
        measure(view, w, h);
        check(!view.isWide() && view.isVideoSelected() && panel.hostVisible, "The portrait video tab opens as before");

        // Landscape does not depend on the video tab.
        DashboardView plain = new DashboardView(new Context(), id -> { }, new PreviewMain.Preferences(), true);
        plain.setVehicle(parked);
        plain.setNavigationStarted(true);
        plain.setNavigationResumed(true);
        measure(plain, ww, wh);
        check(plain.isWide() && !plain.isVideoSelected() && field.get(plain) == null && findTarget(plain, "play") != null
                        && target(plain, "play").getLeft() > ww / 2,
                "With the video tab off the dashboard is laid out for landscape all the same");
        picture(plain, "build/preview-landscape-plain.png");
        plain.setVideoOptions(true, "YouTube", "https://m.youtube.com/", true);
        measure(plain, ww, wh);
        check(plain.isWide() && !plain.isVideoSelected() && field.get(plain) == null,
                "Switching the video tab on in landscape neither opens it nor starts the browser");
        int added = 0;
        while (findTarget(plain, "detail:" + (added + 1)) != null) added++;
        tab(plain, added);
        measure(plain, ww, wh);
        VideoPanel brought = (VideoPanel) field.get(plain);
        check(plain.isVideoSelected() && brought != null && brought.hostVisible && brought.hostActive
                        && brought.getWidth() > ww * .76f, "Opened in landscape, the tab gives the browser the screen");
        plain.setVideoOptions(false, "YouTube", "https://m.youtube.com/", true);
        measure(plain, ww, wh);
        check(plain.isWide() && !plain.isVideoSelected() && field.get(plain) == null && brought.destroyed
                        && findTarget(plain, "play") != null,
                "Switching it off in landscape frees the browser and returns to a tab of the dashboard");

        // A shorter window keeps the proportions: nothing leaves the screen.
        measure(plain, 1920, 760);
        picture(plain, "build/preview-landscape-short.png");
        fullSizeTargets(plain, "short window");
    }

    private static void checkShortcutRestore() throws Exception {
        String first = "qa.shortcuts/.Maps", second = "qa.shortcuts/.Music";
        PreviewMain.Preferences prefs = new PreviewMain.Preferences();
        prefs.putString("app_0", first).apply();
        LatePackageManager pm = new LatePackageManager();
        ArrayList<String> actions = new ArrayList<>();
        DashboardView view = shortcutDashboard(pm, prefs, actions);
        View slot = target(view, "app:0");
        check(!hasCenteredPlus(slot, draw(view), 1), "An assigned slot is occupied before PackageManager is ready");
        check(!slot.getContentDescription().toString().contains("Добавить"), "Assigned slot retains launch accessibility");
        action(view, actions, "app:0", "app:0", false);
        check(first.equals(prefs.getString("app_0", null)) && view.retryShortcutIcons(false),
                "Early package lookup failure preserves the component and stays retryable");

        pm.available = true;
        check(!view.retryShortcutIcons(false) && shortcutPixel(view, 0) == LatePackageManager.BLUE,
                "A retry displays the installed activity icon in the already open dashboard");
        check(slot.getContentDescription().toString().contains("Карты"), "Retry updates the existing shortcut label");
        int reads = pm.reads;
        view.retryShortcutIcons(false);
        view.reloadShortcutPackage("qa.unrelated");
        check(pm.reads == reads, "Resolved slots are skipped on retries and unrelated package changes");

        pm.available = false;
        view.reloadShortcutPackage("qa.shortcuts");
        check(view.retryShortcutIcons(true), "An installed package on unavailable storage keeps its shortcut");
        check(shortcutPixel(view, 0) == LatePackageManager.BLUE && contains(draw(view), "Карты"),
                "A temporarily unresolved package update keeps the previous real icon and label");
        PreviewMain.Preferences restoredPrefs = new PreviewMain.Preferences();
        restoredPrefs.values.putAll(prefs.values);
        DashboardView restored = shortcutDashboard(new LatePackageManager(), restoredPrefs, actions);
        check(shortcutPixel(restored, 0) == LatePackageManager.BLUE && contains(draw(restored), "Карты"),
                "A fresh dashboard draws the persisted icon and label before package discovery");

        pm.color = LatePackageManager.GREEN;
        pm.label = "Карты 2";
        pm.available = true;
        view.reloadShortcutPackage("qa.shortcuts");
        check(shortcutPixel(view, 0) == LatePackageManager.GREEN && contains(draw(view), "Карты 2"),
                "Package replacement refreshes its actual icon and label");
        pm.hasIcon = false;
        pm.declaredResource = true;
        view.reloadShortcutPackage("qa.shortcuts");
        check(view.retryShortcutIcons(true) && shortcutPixel(view, 0) == LatePackageManager.GREEN,
                "An unavailable declared resource cannot replace cached art with Android's generic drawable");
        pm.hasIcon = true;
        pm.color = LatePackageManager.BLUE;
        check(!view.retryShortcutIcons(false) && shortcutPixel(view, 0) == LatePackageManager.BLUE,
                "The pending slot picks up a declared resource that becomes available late");
        pm.available = false;
        prefs.putString("app_0", second).apply();
        view.reloadShortcuts();
        check(!hasCenteredPlus(target(view, "app:0"), draw(view), 1)
                        && shortcutPixel(view, 0) != LatePackageManager.BLUE && !contains(draw(view), "Карты 2"),
                "Reassigning another activity in the same package cannot reuse the old icon or label");
        pm.available = true;
        pm.color = LatePackageManager.RED;
        pm.label = "Музыка";
        check(!view.retryShortcutIcons(false) && shortcutPixel(view, 0) == LatePackageManager.RED
                        && contains(draw(view), "Музыка"), "The replacement activity supplies its own icon and label");
        pm.available = false;
        pm.installed = false;
        view.reloadShortcuts();
        check(view.retryShortcutIcons(false) && shortcutPixel(view, 0) == LatePackageManager.RED,
                "Package discovery can fail on startup without clearing a cached shortcut");
        check(!view.retryShortcutIcons(true), "Stop retrying a confirmed absent package");
        check(prefs.getString("app_0", null) == null && prefs.getString("shortcut_art_0_png", null) == null
                        && hasCenteredPlus(target(view, "app:0"), draw(view), 1),
                "Returning HOME clears a missed uninstall, cached image and pending retries");
    }

    private static Canvas.TextRecord renderedText(Canvas canvas, String russian) {
        String text = Lang.t(russian);
        Canvas.TextRecord found = canvas.texts.stream().filter(record -> text.equals(record.text)).findFirst().orElse(null);
        if (found == null && otherLanguage) return absent(text);
        if (found == null) throw new AssertionError("Missing display text: " + text);
        return found;
    }

    private static Rectangle inkBounds(BufferedImage image, Canvas.TextRecord text) {
        return inkBounds(image, text.left, text.top, text.right, text.bottom, text.color, text.text);
    }

    private static Rectangle inkBounds(BufferedImage image, double leftEdge, double topEdge,
                                       double rightEdge, double bottomEdge, int paintColor, String label) {
        int left = Math.max(0, (int) Math.floor(leftEdge));
        int top = Math.max(0, (int) Math.floor(topEdge));
        int right = Math.min(image.getWidth(), (int) Math.ceil(rightEdge));
        int bottom = Math.min(image.getHeight(), (int) Math.ceil(bottomEdge));
        int color = paintColor & 0x00ffffff;
        int minX = right, minY = bottom, maxX = -1, maxY = -1;
        for (int y = top; y < bottom; y++) {
            for (int x = left; x < right; x++) {
                if ((image.getRGB(x, y) & 0x00ffffff) == color) {
                    minX = Math.min(minX, x);
                    minY = Math.min(minY, y);
                    maxX = Math.max(maxX, x);
                    maxY = y;
                }
            }
        }
        if (maxY < 0 && otherLanguage) return new Rectangle();
        if (maxY < 0) throw new AssertionError("No pixels found for " + label);
        return new Rectangle(minX, minY, maxX - minX + 1, maxY - minY + 1);
    }

    private static boolean inside(Canvas.TextRecord text, View target) {
        return text.left >= target.getLeft() - 1 && text.right <= target.getRight() + 1
                && text.top >= target.getTop() - 1 && text.bottom <= target.getBottom() + 1;
    }

    /** A large reading is drawn as a number followed by its smaller unit. */
    private static Canvas.TextRecord valueWithUnit(Canvas canvas, String value, String russianUnit) {
        String unit = Lang.t(russianUnit);
        for (Canvas.TextRecord number : canvas.texts) {
            if (!value.equals(number.text)) continue;
            for (Canvas.TextRecord suffix : canvas.texts) {
                if (unit.equals(suffix.text) && suffix.left >= number.right && suffix.left - number.right < number.bottom - number.top
                        && suffix.top < number.bottom && suffix.bottom > number.top) return number;
            }
        }
        if (otherLanguage) return absent(value);
        throw new AssertionError("Missing reading: " + value + " " + unit);
    }

    private static void checkInstrumentChips(Canvas canvas, BufferedImage image, View speed, View status,
                                             String gearLabel, String driveMode, String recuperation) {
        Canvas.TextRecord[] gears = new Canvas.TextRecord[4];
        String[] letters = {"P", "R", "N", "D"};
        Canvas.TextRecord active = null;
        for (int i = 0; i < letters.length; i++) {
            gears[i] = renderedText(canvas, letters[i]);
            check(gears[i].left > speed.getRight() && (i == 0 || gears[i].left > gears[i - 1].right),
                    "The gear selector lists P R N D to the right of the speed: " + letters[i]);
            check(inkBounds(image, gears[i]).getMaxY() < status.getTop() && gears[i].top >= speed.getTop() - 1,
                    "Gear letters stay in the instrument row above the alert strip");
            if (letters[i].equals(gearLabel)) active = gears[i];
        }
        for (Canvas.TextRecord gear : gears) {
            check(gear == active || gear.color != active.color, "Only the engaged gear " + gearLabel + " is highlighted");
        }
        Canvas.TextRecord mode = renderedText(canvas, driveMode);
        Canvas.TextRecord caption = renderedText(canvas, "Рекуперация"), level = renderedText(canvas, recuperation);
        check(mode.left > gears[3].right && mode.right < caption.left && mode.top >= speed.getTop() - 1
                        && mode.bottom <= speed.getBottom() + 1,
                "Drive mode " + driveMode + " sits between the gear selector and recuperation");
        int iconColor = "ECO".equals(driveMode) ? Theme.get().green : Theme.get().amber;
        check(mode.color == iconColor, "The " + driveMode + " label uses the colour of its mode");
        Rectangle icon = inkBounds(image, gears[3].right, speed.getTop(), mode.left, speed.getBottom(),
                iconColor, driveMode + " icon");
        check(icon.getMaxX() < mode.left + 1, "The " + driveMode + " icon precedes its label");
        check(Math.abs(level.left - caption.left) < 1 && level.top > caption.top && level.right <= image.getWidth()
                        && level.bottom <= speed.getBottom() + 1 && caption.top >= speed.getTop() - 1,
                "Recuperation shows its level under the caption: " + recuperation);
    }

    private static int speedLimitDrawings;

    private static Canvas.TextRecord textIn(Canvas canvas, View target, String text) {
        for (Canvas.TextRecord record : canvas.texts) if (text.equals(record.text) && inside(record, target)) return record;
        return null;
    }

    /**
     * The speed of the alert at the right of the speed, in whatever arrangement the screen has now: a chip
     * with a caption and a reading (the limit is a column of its own at the right: «Лимит» and the number)
     * or the tall cell beside a map (the limit stands at the right of the caption). Nothing is cut short,
     * nothing runs into its neighbour and everything stays inside the block, with a one-digit and a
     * three-digit speed and limit, during the alert and with the trip maximum shown.
     */
    private static void checkSpeedLimit(DashboardView view, VehicleState original, String file) throws Exception {
        View speed = findTarget(view, "speed");
        if (speed == null || speed.getWidth() <= 0) return;
        if (textIn(draw(view), speed, Lang.t("Скорость")) == null) return; // The block is not drawn in this scene.
        VehicleState car = new VehicleState(original);
        TripStatistics trip = new TripStatistics();
        trip.sample(1000, 1000, 2, 188.0, null);
        car.trip = trip.snapshot();
        for (int mode = 0; mode < 2; mode++) {
            boolean maximum = mode == 1;
            if (maximum) check(speed.performLongClick(), "A hold shows the trip maximum");
            for (boolean alert : new boolean[]{false, true}) for (int kmh : new int[]{7, 120, 188}) {
                for (int limit : new int[]{5, 90, 160, 300}) {
                    car.speedKmh = (double) kmh;
                    car.speedAlert = alert;
                    car.speedLimitKmh = limit;
                    view.setVehicle(car);
                    BufferedImage image = new BufferedImage(view.getWidth(), view.getHeight(), BufferedImage.TYPE_INT_RGB);
                    Canvas canvas = uncut(view, drawSurface(view, image));
                    String scene = (maximum ? "maximum, " : "") + (alert ? "alert, " : "") + kmh + " km/h, limit " + limit
                            + ", " + view.getWidth() + "x" + view.getHeight();
                    check(canvas.overflow.isEmpty(), "No text outside the picture: " + scene + " " + canvas.overflow);
                    int shown = maximum && !alert ? 188 : kmh;
                    String captionText = !maximum ? Lang.t("Скорость") : alert ? Lang.t("Макс. ") + "188" : Lang.t("Максимум");
                    Canvas.TextRecord caption = textIn(canvas, speed, captionText);
                    Canvas.TextRecord joined = textIn(canvas, speed, Lang.t("Лимит ") + limit);
                    check(caption != null, "The caption of the speed is whole: " + captionText + ", " + scene);
                    if (joined != null) {
                        Canvas.TextRecord reading = textIn(canvas, speed, String.valueOf(shown));
                        check(reading != null && caption.right + 3 <= joined.left && joined.bottom <= reading.bottom
                                        && Math.abs(joined.bottom - caption.bottom) < 3,
                                "Beside a map the limit stands at the right of the caption, above the reading: " + scene);
                    } else {
                        Canvas.TextRecord label = textIn(canvas, speed, Lang.t("Лимит"));
                        Canvas.TextRecord number = textIn(canvas, speed, String.valueOf(limit));
                        Canvas.TextRecord reading = textIn(canvas, speed, shown + Lang.t(" км/ч"));
                        check(label != null && number != null && reading != null, "The speed, «Лимит» and its number are whole: " + scene);
                        check(caption.right + 3 <= label.left && reading.right + 3 <= number.left,
                                "The limit stands at the right of the speed and does not touch it: " + scene
                                        + " (" + (label.left - caption.right) + ", " + (number.left - reading.right) + ")");
                        // The boxes are those of the ink, so a letter with a tail moves an edge by a few pixels.
                        double captionHeight = caption.bottom - caption.top, readingHeight = reading.bottom - reading.top;
                        check(Math.abs(label.right - number.right) <= 4 && label.bottom < number.bottom
                                        && Math.abs(number.bottom - reading.bottom) <= readingHeight * .35
                                        && Math.abs(label.bottom - caption.bottom) <= captionHeight * .45,
                                "«Лимит» is in the row of the caption and its number in the row of the reading: " + scene
                                        + " label " + label.left + ".." + label.right + " x " + label.top + ".." + label.bottom
                                        + " number " + number.left + ".." + number.right + " x " + number.top + ".." + number.bottom
                                        + " caption " + caption.top + ".." + caption.bottom
                                        + " reading " + reading.top + ".." + reading.bottom);
                        check(number.bottom - number.top >= (reading.bottom - reading.top) * .5,
                                "The number of the limit stays large enough to read: " + scene);
                    }
                    speedLimitDrawings++;
                    if (file != null && !maximum && !alert && kmh == 120 && limit == 90)
                        javax.imageio.ImageIO.write(image, "png", new java.io.File(file));
                }
            }
            if (maximum) check(speed.performLongClick(), "A second hold brings the current speed back");
        }
        view.setVehicle(original);
    }

    private static void checkInstrumentRow(DashboardView view, VehicleState original) throws Exception {
        VehicleState moving = new VehicleState(original);
        moving.speedKmh = 120.0;
        moving.speedAlert = false;
        moving.gearRaw = 2;
        moving.driveModeRaw = 1;
        moving.recuperationLevel = 2;
        moving.rangeKm = 701;
        moving.rangeEstimated = false;
        TripStatistics trip = new TripStatistics();
        trip.sample(1000, 1000, 2, 145.0, null);
        moving.trip = trip.snapshot();
        view.setVehicle(moving);
        BufferedImage image = new BufferedImage(view.getWidth(), view.getHeight(), BufferedImage.TYPE_INT_ARGB);
        Canvas canvas = uncut(view, drawSurface(view, image));

        View speed = target(view, "speed"), status = target(view, "state"), range = target(view, "range-settings");
        inBounds(view, speed, "speed");
        inBounds(view, status, "state");
        check(speed.getBottom() < status.getTop() && range.getBottom() <= speed.getTop(),
                "The instrument row sits between the range reading and the alert strip");
        check(inside(valueWithUnit(canvas, "701", "км"), range) && inside(renderedText(canvas, "Запас хода  ›"), range),
                "The range reading and its caption fit their touch target");
        Canvas.TextRecord value = renderedText(canvas, "120 км/ч"), caption = renderedText(canvas, "Скорость");
        check(inside(value, speed) && inside(caption, speed) && caption.bottom <= value.bottom && caption.top < value.top,
                "Three-digit speed and its caption fit the speed chip");
        checkInstrumentChips(canvas, image, speed, status, "D", "ECO", "Высокая");
        Integer[] otherLevels = {0, 1, null};
        String[] otherLabels = {"Выключена", "Средняя", "—"};
        moving.gearRaw = 0;
        moving.driveModeRaw = 2;
        for (int i = 0; i < otherLevels.length; i++) {
            moving.recuperationLevel = otherLevels[i];
            view.setVehicle(moving);
            Canvas other = drawSurface(view, image);
            checkInstrumentChips(other, image, speed, status, "P", "SPORT", otherLabels[i]);
        }

        // A tap asks the activity to switch the speed alert and leaves the reading as it is.
        check(speed.performClick() && contains(draw(view), "120 км/ч") && !contains(draw(view), "Макс. за поездку"),
                "A tap on the speed chip does not change what it shows");
        check(String.valueOf(speed.getContentDescription()).contains("лимит скорости")
                        && String.valueOf(speed.getContentDescription()).contains("удерживайте"),
                "The speed chip says what a tap and a hold do");
        // The alert switched on shows its speed at the right of the reading; the caption stays as it was.
        for (int limit : new int[]{5, 90, 300}) {
            moving.speedLimitKmh = limit;
            view.setVehicle(moving);
            BufferedImage limitImage = new BufferedImage(view.getWidth(), view.getHeight(), BufferedImage.TYPE_INT_ARGB);
            Canvas limited = uncut(view, drawSurface(view, limitImage));
            Canvas.TextRecord limitLabel = renderedText(limited, "Лимит"), limitNumber = renderedText(limited, String.valueOf(limit));
            Canvas.TextRecord limitValue = renderedText(limited, "120 км/ч"), limitCaption = renderedText(limited, "Скорость");
            check(inside(limitLabel, speed) && inside(limitNumber, speed) && inside(limitValue, speed) && inside(limitCaption, speed)
                            && limitValue.right < limitNumber.left && limitCaption.right < limitLabel.left
                            && limitLabel.bottom < limitNumber.bottom && Math.abs(limitLabel.right - limitNumber.right) <= 4,
                    "The speed of the alert stands at the right of the reading, under its own caption: " + limit
                            + " label " + limitLabel.left + ".." + limitLabel.right + " number " + limitNumber.left + ".."
                            + limitNumber.right + " value ..." + limitValue.right + " caption ..." + limitCaption.right);
        }
        moving.speedAlert = true;
        view.setVehicle(moving);
        check(contains(draw(view), "Лимит") && contains(draw(view), "300") && contains(draw(view), "120 км/ч"),
                "During the alert the block shows the current speed and the speed of the alert");
        moving.speedAlert = false;
        moving.speedLimitKmh = null;
        view.setVehicle(moving);
        check(draw(view).texts.stream().anyMatch(text -> text.text.equals("Скорость")) && !contains(draw(view), "Лимит"),
                "With the alert off the caption is back");
        check(speed.performLongClick(), "Holding the speed chip displays the trip maximum");
        BufferedImage maximumImage = new BufferedImage(view.getWidth(), view.getHeight(), BufferedImage.TYPE_INT_ARGB);
        Canvas maximum = drawSurface(view, maximumImage);
        Canvas.TextRecord maximumValue = renderedText(maximum, "145 км/ч");
        Canvas.TextRecord maximumCaption = renderedText(maximum, "Макс. за поездку");
        check(inside(maximumValue, speed) && inside(maximumCaption, speed), "Trip maximum and its caption fit the speed chip");
        Rectangle valueInk = inkBounds(maximumImage, maximumValue);
        Rectangle captionInk = inkBounds(maximumImage, maximumCaption);
        check(captionInk.getMinY() >= speed.getTop() && captionInk.getMaxY() < valueInk.getMinY()
                        && valueInk.getMaxY() < status.getTop(),
                "The trip maximum and its caption are two distinct lines above the alert strip");
        check(speed.performLongClick() && contains(draw(view), "120 км/ч"),
                "Holding the speed chip again restores the current speed");
        view.setVehicle(original);
    }

    private static void checkConsumption(DashboardView view, Canvas canvas, String mean, String current) throws Exception {
        Canvas.TextRecord meanTitle = renderedText(canvas, "Средний расход");
        Canvas.TextRecord currentTitle = renderedText(canvas, "Мгновенный расход");
        View choice = target(view, "window:10"), last = target(view, "window:100");
        check(meanTitle.right < currentTitle.left && currentTitle.right < last.getRight()
                        && meanTitle.top >= choice.getBottom() && currentTitle.top >= choice.getBottom(),
                "Average and instantaneous consumption have separate columns below the choices");
        Canvas.TextRecord meanValue = consumptionValue(canvas, mean, meanTitle);
        check(meanValue.right < currentTitle.left, "Average reading fits its own column");
        Canvas.TextRecord currentValue = consumptionValue(canvas, current, currentTitle);
        check(currentValue.right <= last.getRight(), "Instantaneous reading stays inside the card");
        check(target(view, "chart:consumption").isSelected() && !target(view, "chart:speed").isSelected(),
                "The switch shows that the chart is of the consumption");
        check(!contains(canvas, "Средняя скорость") && !contains(canvas, "Максимальная скорость"), "And no reading of the speed is there");
    }

    /** A drive of so many kilometres, sampled every second: streets with lights, then a road, then streets again. */
    private static SpeedHistory.Snapshot drive(double km, double street, double road) {
        SpeedHistory history = new SpeedHistory();
        java.util.Random random = new java.util.Random(5);
        double driven = 0, speed = 0;
        long now = 1000;
        while (driven < km) {
            double wanted = driven % 40 < 14 ? street * (.7 + random.nextDouble() * .5) : road * (.85 + random.nextDouble() * .2);
            boolean light = driven % 40 < 14 && random.nextInt(3) == 0;
            for (int second = 0; second < 25 && driven < km; second++) {
                double target = light ? 0 : wanted;
                speed = speed < target ? Math.min(target, speed + 6) : Math.max(target, speed - 9);
                history.sample(now += 1000, true, speed, false);
                driven += speed / 3600;
            }
        }
        return history.snapshot(1.058);
    }

    /** The other side of the switch: the speed over the same distances. */
    private static void checkSpeedChart(DashboardView view, ArrayList<String> actions, PreviewMain.Preferences prefs,
                                        VehicleState state) throws Exception {
        tab(view, 1);
        View consumption = target(view, "chart:consumption"), speed = target(view, "chart:speed");
        View first = target(view, "window:10");
        inBounds(view, consumption, "chart:consumption");
        inBounds(view, speed, "chart:speed");
        check(consumption.getRight() <= speed.getLeft() + 1 && speed.getRight() < first.getLeft()
                        && consumption.getTop() == first.getTop() && speed.getBottom() == first.getBottom(),
                "The switch stands in one row with the distances and does not touch them");
        int sent = actions.size();
        consumption.performClick();
        check(!prefs.getBoolean(DashboardV2.SPEED_CHART_KEY, true) && consumption.isSelected() && !speed.isSelected(),
                "A tap on «Расход» shows the consumption");
        check(contains(draw(view), "Средний расход") && contains(draw(view), "Мгновенный расход"), "With its two readings");
        check(String.valueOf(first.getContentDescription()).equals(Lang.t("Средний расход за последние ") + 10 + Lang.t(" км")),
                "The distances say what they are for: " + first.getContentDescription());
        speed.performClick();
        check(prefs.getBoolean(DashboardV2.SPEED_CHART_KEY, false) && speed.isSelected() && !consumption.isSelected(),
                "A tap on «Скорость» shows the speed and is remembered");
        check(String.valueOf(first.getContentDescription()).equals(Lang.t("Средняя и максимальная скорость за последние ")
                + 10 + Lang.t(" км")), "And the distances say so: " + first.getContentDescription());
        check(actions.size() == sent, "The switch sends nothing to the car");
        for (int distance : new int[]{50, 100, 10}) {
            target(view, "window:" + distance).performClick();
            check(prefs.getInt("window_km", -1) == distance, "The distances work for the speed too");
            checkSpeedReadings(view, state.speeds.window(distance), distance + " km");
        }
        // The widest numbers there can be, a crawl, a drive that has just begun, and no history at all.
        double[][] drives = {{120, 180, 188}, {120, 6, 7}, {3, 40, 60}, {.15, 40, 60}, {0, 0, 0}};
        for (double[] drive : drives) {
            VehicleState car = new VehicleState(state);
            car.speeds = drive(drive[0], drive[1], drive[2]);
            view.setVehicle(car);
            for (int distance : new int[]{50, 100, 10}) {
                target(view, "window:" + distance).performClick();
                checkSpeedReadings(view, car.speeds.window(distance), drive[0] + " km driven, window " + distance);
            }
        }
        VehicleState none = new VehicleState(state);
        none.speeds = null;
        view.setVehicle(none);
        check(contains(draw(view), "История скорости появится во время движения"), "Without a history the chart says when it will come");
        view.setVehicle(state);
        // Turned, the card has the same readings.
        int width = view.getWidth(), height = view.getHeight(), wide = width * 16 / 9, tall = Math.round(wide * 844 / 1920f);
        measure(view, wide, tall);
        checkSpeedReadings(view, state.speeds.window(10), "landscape");
        measure(view, width, height);
        DashboardView again = new DashboardView(new Context(), new ArrayList<String>()::add, prefs, true);
        again.setVehicle(state);
        again.layout(0, 0, width, height);
        check(contains(draw(again), "Средняя скорость"), "After a restart the same chart is open");
    }

    private static void checkSpeedReadings(DashboardView view, SpeedHistory.Window shown, String scene) throws Exception {
        BufferedImage image = new BufferedImage(view.getWidth(), view.getHeight(), BufferedImage.TYPE_INT_ARGB);
        Canvas canvas = uncut(view, drawSurface(view, image));
        check(canvas.overflow.isEmpty(), "No text outside the picture: " + scene + " " + canvas.overflow);
        check(!contains(canvas, "Средний расход") && !contains(canvas, "Мгновенный расход"), "No reading of the consumption: " + scene);
        int known = 0;
        for (float point : shown.points) if (!Float.isNaN(point)) known++;
        check(contains(canvas, "История скорости появится во время движения") == known < 2, "A chart or the reason why there is none: " + scene);
        if (otherLanguage) return;
        Canvas.TextRecord mean = renderedText(canvas, "Средняя скорость"), top = renderedText(canvas, "Максимальная скорость");
        View last = target(view, "window:100");
        check(mean.right < top.left && mean.top >= last.getBottom() && Math.abs(mean.left - target(view, "chart:consumption").getLeft()) < 8,
                "The two readings stand in columns below the switch: " + scene);
        Canvas.TextRecord meanValue = speedValue(canvas, shown.averageKmh, mean), topValue = speedValue(canvas, shown.maximumKmh, top);
        check(meanValue.right < top.left && topValue.right <= last.getRight(), "Each fits its column: " + scene);
        // Turned, the card is less than half of the screen, for which the check of the line is not made.
        if (known >= 2 && !view.isWide()) checkAverageLine(view, canvas, shown.averageKmh, "средняя");
    }

    private static Canvas.TextRecord speedValue(Canvas canvas, Double value, Canvas.TextRecord title) {
        String number = value == null ? "—" : String.valueOf(Math.round(value));
        for (Canvas.TextRecord record : canvas.texts) {
            if (!number.equals(record.text) || Math.abs(record.left - title.left) > 4 || record.top <= title.top) continue;
            if (value == null) return record;
            for (Canvas.TextRecord unit : canvas.texts) {
                if (unit.text.equals("км/ч") && unit.left >= record.right && unit.left - record.right < record.bottom - record.top
                        && unit.top < record.bottom && unit.bottom > record.top) return unit;
            }
        }
        throw new AssertionError("Missing speed " + number + " under " + title.text);
    }

    private static Canvas.TextRecord consumptionValue(Canvas canvas, String expected, Canvas.TextRecord title) {
        String unit = " кВт·ч/100 км";
        boolean known = expected.endsWith(unit);
        String number = known ? expected.substring(0, expected.length() - unit.length()) : expected;
        for (Canvas.TextRecord record : canvas.texts) {
            if (!number.equals(record.text) || Math.abs(record.left - title.left) > 1 || record.top <= title.top) continue;
            if (!known) return record;
            for (Canvas.TextRecord suffix : canvas.texts) {
                if (unit.trim().equals(suffix.text) && suffix.left >= record.right && suffix.top < record.bottom
                        && suffix.bottom > record.top && suffix.left - record.right < record.bottom - record.top) return suffix;
            }
        }
        if (otherLanguage) return absent(expected);
        throw new AssertionError("Missing consumption reading " + expected + " under " + title.text);
    }

    private static void checkTrip(DashboardView view, ArrayList<String> actions, PreviewMain.Preferences prefs,
                                  VehicleState state)
            throws Exception {
        tab(view, 1);
        Canvas canvas = draw(view);
        for (String caption : new String[]{"Эта поездка", "Средний расход", "Общий пробег", "Trip A", "Trip B"}) {
            check(contains(canvas, caption), "Trip tab simultaneously displays " + caption);
        }
        checkConsumption(view, canvas, "16,4 кВт·ч/100 км", "20,3 кВт·ч/100 км");
        String[] means = {"17,4 кВт·ч/100 км", "18,4 кВт·ч/100 км", "16,4 кВт·ч/100 км"};
        int index = 0;
        for (int distance : new int[]{50, 100, 10}) {
            View choice = target(view, "window:" + distance);
            choice.performClick();
            inBounds(view, choice, "window:" + distance);
            check(prefs.getInt("window_km", -1) == distance, "Consumption window sets distance directly");
            check(choice.isSelected(), "Active consumption distance exposes its selected state");
            checkConsumption(view, draw(view), means[index++], "20,3 кВт·ч/100 км");
        }
        VehicleState zero = new VehicleState(state);
        zero.actualConsumption = 0.0;
        view.setVehicle(zero);
        checkConsumption(view, draw(view), "16,4 кВт·ч/100 км", "0,0 кВт·ч/100 км");
        VehicleState invalid = new VehicleState(state);
        invalid.actualConsumption = Double.NaN;
        view.setVehicle(invalid);
        checkConsumption(view, draw(view), "16,4 кВт·ч/100 км", "—");
        VehicleState parked = new VehicleState(state);
        parked.physicalSpeedKmh = 0.0;
        parked.speedKmh = 0.0;
        parked.gearRaw = 0;
        view.setVehicle(parked);
        checkConsumption(view, draw(view), "16,4 кВт·ч/100 км", "—");
        VehicleState unknownSpeed = new VehicleState(state);
        unknownSpeed.physicalSpeedKmh = null;
        view.setVehicle(unknownSpeed);
        checkConsumption(view, draw(view), "16,4 кВт·ч/100 км", "—");
        view.setVehicle(state);
        action(view, actions, "trip-summary", "trip-reset", true);
    }

    private static void checkControls(DashboardView view, VehicleState state, QuickControlsState controls, int page,
                                      ArrayList<String> actions) throws Exception {
        tab(view, page);
        ArrayList<View> tiles = new ArrayList<>();
        ArrayList<String> expected = new ArrayList<>();
        for (String action : expectedControls(state)) expected.add(action);
        if (controls.hasSteering) expected.add("steering-assist");
        if (controls.hasEsp) expected.add("esp");
        for (String name : expected) {
            View control = target(view, "control:" + name);
            inBounds(view, control, name);
            check(control.isSelected() == Boolean.TRUE.equals(controls.enabled(name)),
                    "Control state follows the latest confirmed value");
            if (controls.available(name)) action(view, actions, "control:" + name, "control:" + name, false);
            tiles.add(control);
        }
        check(tiles.size() >= 2 && tiles.get(0).getTop() == tiles.get(1).getTop()
                        && tiles.get(0).getRight() < tiles.get(1).getLeft(), "Controls form a grid with separate columns");
        for (int first = 0; first < tiles.size(); first++) {
            View tile = tiles.get(first);
            check(tile.getLeft() >= target(view, "detail:0").getRight() && tile.getTop() > target(view, "state").getBottom()
                            && tile.getBottom() <= contentBottom(view),
                    "Control tiles stay beside the tab column, between the alert strip and the dock");
            for (int second = first + 1; second < tiles.size(); second++) {
                View other = tiles.get(second);
                check(tile.getRight() < other.getLeft() || other.getRight() < tile.getLeft()
                                || tile.getBottom() < other.getTop() || other.getBottom() < tile.getTop(),
                        "Control tiles are separated by a gap");
            }
        }
        check(findTarget(view, "control:central-lock") == null, "Controls omit the removed central lock action");
        checkModeControls(view, controls, actions);
        tab(view, 1);
        for (String name : new String[]{"brightness", "screensaver", "handles", "auto-hold", "creep", "hdc", "steering-assist", "esp"}) {
            check(findTarget(view, "control:" + name) == null, "Controls are actionable only on their own tab");
        }
    }

    private static void checkModeControls(DashboardView view, QuickControlsState controls, ArrayList<String> actions)
            throws Exception {
        if (!controls.hasSteering && !controls.hasEsp) {
            check(findTarget(view, "control:steering-assist") == null && findTarget(view, "control:esp") == null,
                    "Unsupported steering and ESP have no tiles");
            return;
        }
        View steering = target(view, "control:steering-assist"), esp = target(view, "control:esp");
        checkModeTile(draw(view), steering, "Усиление руля", "Спорт");
        checkModeTile(draw(view), esp, "ESP", "Нормальный");

        QuickControlsState update = new QuickControlsState();
        update.hasSteering = update.hasEsp = true;
        update.steeringMode = 2;
        update.espMode = 2;
        update.pendingAction = "esp";
        view.setControls(update);
        check("Усиление руля. Комфорт · Ожидание данных".contentEquals(steering.getContentDescription()),
                "An externally selected comfort mode remains visible when editing is unavailable");
        checkModeTile(draw(view), esp, "ESP", "Отключён · Отправка…");
        int sent = actions.size();
        esp.performClick();
        check(!esp.isEnabled() && sent == actions.size(), "A pending mode change cannot receive a second request");

        view.setControls(new QuickControlsState());
        view.layout(0, 0, view.getWidth(), view.getHeight());
        check(findTarget(view, "control:steering-assist") == null && findTarget(view, "control:esp") == null,
                "Losing equipment support removes both hot zones on the open tab");
        view.setControls(controls);
        view.layout(0, 0, view.getWidth(), view.getHeight());
        check(findTarget(view, "control:steering-assist") != null && findTarget(view, "control:esp") != null,
                "Late equipment detection adds both hot zones without reopening the tab");
    }

    private static void checkModeTile(Canvas canvas, View tile, String title, String mode) {
        Canvas.TextRecord caption = renderedText(canvas, title), value = renderedText(canvas, mode);
        check(caption.left >= tile.getLeft() && caption.right < tile.getRight() && caption.top > tile.getTop()
                        && value.left >= tile.getLeft() && value.right < tile.getRight()
                        && value.top > caption.bottom && value.bottom < tile.getBottom(),
                "Mode and title fit in the tile " + title);
    }

    private static void checkEquipmentChanges(DashboardView view, VehicleState original) throws Exception {
        tab(view, 4);
        VehicleState limited = fixture("status");
        limited.equipment = equipmentFixture(original.equipment, "car_tpms", 0);
        limited.equipment = equipmentFixture(limited.equipment, "car_psunfoof", 0);
        limited.equipment = equipmentFixture(limited.equipment, "car_battery_heat", 0);
        view.setVehicle(limited);
        view.layout(0, 0, view.getWidth(), view.getHeight());
        check(target(view, "detail:3").isSelected(), "Removing TPMS preserves the active status tab");
        Canvas status = draw(view);
        check(!contains(status, "PTC") && !contains(status, "люк крыши") && !contains(status, "дизель"),
                "Status omits the sunroof and heaters on vehicles without them");
        view.setVehicle(original);
        view.layout(0, 0, view.getWidth(), view.getHeight());
        check(target(view, "detail:4").isSelected(), "Restoring TPMS preserves the active status tab");
    }

    private static void checkNavigation(DashboardView view, VehicleState state, PreviewMain.Preferences prefs) throws Exception {
        FrameLayout scroll = new FrameLayout(view.getContext());
        view.setParentForPreview(scroll);
        tab(view, 1);
        view.setMusicAppAvailable(true);
        int railWithPlayer = target(view, "detail:0").getTop();
        int dockTop = target(view, "app:0").getTop();
        view.setNavigationStarted(true);
        view.setNavigationResumed(true);
        view.showNavigation();
        int w = view.getWidth(), h = view.getHeight();
        view.layout(0, 0, w, h);
        java.lang.reflect.Field field = DashboardView.class.getDeclaredField("navigation");
        field.setAccessible(true);
        OpenHeadUnitPanel panel = (OpenHeadUnitPanel) field.get(view);
        check(view.isNavigationSelected() && panel.hostActive, "Resumed navigation activates its native host");
        Canvas navigation = draw(view);
        check(target(view, "detail:0").isSelected() &&
                tabLabel(navigation, "Навигация", target(view, "detail:0")) &&
                target(view, "detail:0").getBottom() <= target(view, "detail:1").getTop() &&
                target(view, "detail:0").getLeft() == target(view, "detail:1").getLeft(),
                "Navigation is selected above Trip in the tab column");
        check(!contains(navigation, "Дорога домой") && navigation.texts.stream()
                .noneMatch(text -> text.text.matches("\\d{2}:\\d{2}")), "The instrument line leaves the clock to the system bar and hides the track");
        check(contains(navigation, "Скорость") && contains(navigation, "Заряд") && contains(navigation, "Запас хода")
                        && !contains(navigation, "Рекуперация"),
                "The instrument line keeps speed, charge and range in one row");
        for (String id : new String[]{"speed", "battery", "range-settings", "state", "telemetry", "settings"}) {
            View button = target(view, id);
            inBounds(view, button, id);
            check(button.getBottom() <= target(view, "detail:0").getTop() && button.getTop() == target(view, "speed").getTop()
                            && button.getWidth() >= 48 && button.getHeight() >= 48,
                    "The instrument line keeps a full-size touch target for " + id);
        }
        for (String id : new String[]{"previous", "play", "next", "bluetooth", "music-app"}) {
            check(findTarget(view, id) == null, "Map has no invisible media control: " + id);
        }
        check(railWithPlayer - target(view, "detail:0").getTop() > w * .09f &&
                target(view, "app:0").getTop() == dockTop, "Map gains the header and player height while the dock remains fixed");
        check(panel.getLeft() > target(view, "detail:0").getRight() && panel.getTop() > target(view, "state").getBottom()
                && panel.getWidth() > w * 3 / 4 && panel.getBottom() < target(view, "app:0").getTop(),
                "Projection has a wide bounded viewport clear of the instruments, tab column and app shortcuts");
        check(panel.getHeight() > panel.getWidth() * 1.25f, "The default map viewport is clearly portrait");
        int lineHeight = panel.getHeight(), lineTop = panel.getTop();

        // The other two arrangements come from the saved choice in the navigation settings.
        prefs.putInt(DashboardV2.NAV_STYLE_KEY, DashboardV2.NAV_MAP_ONLY).apply();
        view.setNavigationOptions(true);
        view.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, w, h);
        Canvas mapOnly = draw(view);
        check(panel == field.get(view) && panel.hostActive, "Changing the arrangement keeps the running projection");
        check(findTarget(view, "app:0") == null && findTarget(view, "app:5") == null && !contains(mapOnly, "Карты"),
                "The map-only arrangement removes the shortcuts and their touch targets");
        check(panel.getTop() == lineTop && panel.getHeight() > lineHeight + h * .07f && panel.getBottom() <= h,
                "The map-only arrangement extends the viewport over the dock");
        check(contains(mapOnly, "Скорость") && target(view, "detail:0").isSelected(),
                "The map-only arrangement keeps the instrument line and the tab column");

        prefs.putInt(DashboardV2.NAV_STYLE_KEY, DashboardV2.NAV_FULL).apply();
        view.setNavigationOptions(true);
        view.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, w, h);
        Canvas full = draw(view);
        check(full.texts.stream().anyMatch(text -> text.text.matches("\\d{2}:\\d{2}")) && contains(full, "Рекуперация")
                        && contains(full, "Запас хода") && !contains(full, "Дорога домой"),
                "The full arrangement keeps the clock and every drive instrument above the map");
        check(target(view, "state").getWidth() > w * .9f && target(view, "state").getTop() > target(view, "speed").getBottom(),
                "The full arrangement keeps the alert strip under the instruments");
        check(target(view, "app:0").getTop() == dockTop && panel.getTop() > lineTop && panel.getHeight() < lineHeight
                        && panel.getHeight() > panel.getWidth(),
                "The full arrangement keeps the dock and a portrait, shorter viewport");

        prefs.putInt(DashboardV2.NAV_STYLE_KEY, DashboardV2.NAV_LINE).apply();
        view.setNavigationOptions(true);
        view.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, w, h);
        check(panel.getTop() == lineTop && panel.getHeight() == lineHeight && target(view, "app:0").getTop() == dockTop,
                "Returning to the default arrangement restores its viewport");
        float x = panel.getLeft() + 20, y = panel.getTop() + 30;
        MotionEvent down = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, x, y, 0);
        check(!view.onInterceptTouchEvent(down) && scroll.isInterceptDisallowedForPreview(),
                "A map touch stays with its host instead of scrolling the parent");
        MotionEvent move = MotionEvent.obtain(0, 20, MotionEvent.ACTION_MOVE, x + w/3, y, 0);
        check(!view.onInterceptTouchEvent(move), "A horizontal map gesture cannot page the dashboard");
        view.onInterceptTouchEvent(MotionEvent.obtain(0, 50, MotionEvent.ACTION_UP, x + w/3, y, 0));
        view.setNavigationResumed(false);
        check(!panel.hostActive && panel.hostVisible, "A translucent prompt pauses polling while the selected host remains visible");
        view.setNavigationStarted(false);
        check(!panel.hostVisible, "Covering the launcher releases the navigation host");
        view.setNavigationStarted(true);
        view.setNavigationResumed(true);
        VehicleState noTpms = new VehicleState(state);
        noTpms.equipment = equipmentFixture(state.equipment, "car_tpms", 0);
        view.setVehicle(noTpms);
        view.layout(0, 0, w, h);
        check(view.isNavigationSelected() && target(view, "detail:0").isSelected() &&
                panel == field.get(view) && panel.hostActive, "Equipment changes preserve the active projection");
        view.setVehicle(state);
        view.layout(0, 0, w, h);
        int oldBottom = panel.getBottom();
        view.setPadding(0, 0, 0, 25);
        view.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, w, h);
        check(panel.getBottom()<oldBottom && panel.getBottom()<target(view,"app:0").getTop(), "Climate inset resizes the native viewport");
        view.setPadding(0,0,0,0);
        view.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));
        tab(view, 1);
        check(field.get(view) == panel && !panel.hostActive && !panel.hostVisible, "Leaving navigation releases the reusable projection host");
        view.setNavigationResumed(true);
        check(!panel.hostActive, "Resuming a different tab keeps navigation hidden");
        view.showNavigation();
        check(field.get(view) == panel && panel.hostActive, "Returning to navigation reuses its container");
        view.setNavigationOptions(false);
        view.showNavigation();
        view.layout(0, 0, w, h);
        check(!view.isNavigationSelected() && target(view, "detail:0").isSelected() &&
                !contains(draw(view), "Навигация") && field.get(view) == null && !panel.hostActive && !panel.hostVisible,
                "Disabling the open navigation tab releases Open HeadUnit and returns to Trip");
        check(findTarget(view, "play") != null && findTarget(view, "music-app") != null &&
                contains(draw(view), "Дорога домой"), "Returning to Trip restores player controls and track");
        tab(view, 1); // Battery when navigation is disabled.
        view.setNavigationOptions(true);
        view.layout(0, 0, w, h);
        check(target(view, "detail:2").isSelected() && field.get(view) == null,
                "Enabling navigation preserves Battery and defers host creation");
        tab(view, 1);
        view.setParentForPreview(null);
    }

    private static void checkPersistentActions(DashboardView view, int lastTab) throws Exception {
        String[] ids = {"previous", "play", "next", "bluetooth", "settings", "telemetry", "range-settings", "battery", "speed", "app:0", "app:5"};
        ArrayList<View> before = new ArrayList<>();
        for (String id : ids) before.add(target(view, id));
        for (int page = 1; page <= lastTab; page++) {
            tab(view, page);
            for (int index = 0; index < ids.length; index++) {
                View old = before.get(index), current = target(view, ids[index]);
                inBounds(view, current, ids[index]);
                check(old.getLeft() == current.getLeft() && old.getTop() == current.getTop()
                                && old.getWidth() == current.getWidth() && old.getHeight() == current.getHeight(),
                        "Persistent button stays in place across tabs: " + ids[index]);
            }
        }
        tab(view, 1);
    }

    private static void checkTelemetryButton(DashboardView view, Canvas canvas) throws Exception {
        View button = target(view, "telemetry");
        View settings = target(view, "settings");
        View range = target(view, "range-settings");
        inBounds(view, button, "telemetry");
        inBounds(view, settings, "settings");
        check(button.getRight() <= settings.getLeft() && button.getTop() >= settings.getTop()
                        && button.getBottom() <= settings.getBottom(),
                "Telemetry opens from the pill beside the settings gear");
        check(separateTargets(button, range) && separateTargets(settings, range)
                        && separateTargets(button, target(view, "battery")),
                "Header buttons do not overlap the battery and range touch targets");
        check(canvas.texts.stream().anyMatch(text -> "Данные".equals(text.text)
                        && text.left >= button.getLeft() && text.right <= button.getRight() + 1
                        && text.top >= button.getTop() && text.bottom <= button.getBottom() + 1),
                "Telemetry caption fits inside its touch target");
    }

    private static boolean panelText(DashboardView view, Canvas canvas, String russian) throws Exception {
        String text = Lang.t(russian);
        View tab = target(view, "detail:0"), state = target(view, "state");
        int bottom = contentBottom(view);
        return canvas.texts.stream().anyMatch(record -> text.equals(record.text)
                && record.left >= tab.getRight() && record.top >= state.getBottom() && record.bottom < bottom);
    }

    private static Canvas updateVehicle(DashboardView view, VehicleState state) throws Exception {
        view.setVehicle(state);
        view.layout(0, 0, view.getWidth(), view.getHeight());
        return draw(view);
    }

    private static void checkDieselReading(DashboardView view, Canvas canvas, String expected) throws Exception {
        check(panelText(view, canvas, DIESEL_HEATING), "Diesel battery heater has its own labelled row");
        Canvas.TextRecord title = renderedText(canvas, DIESEL_HEATING);
        check(canvas.texts.stream().anyMatch(record -> expected.equals(record.text)
                        && record.left > title.right && Math.abs(record.top - title.top) < 1),
                "Diesel battery heater displays " + expected + " inside the selected panel");
        check(canvas.overflow.isEmpty(), "Diesel battery heating text fits the app content region");
    }

    private static void checkDieselHeating(DashboardView view, VehicleState charging, int statusPage, Canvas canvas)
            throws Exception {
        checkDieselReading(view, canvas, "Активен");
        check(contains(canvas, "Дизель · нагрев батареи"), "Active diesel battery heating stays apparent in the header");

        VehicleState parked = new VehicleState(charging);
        parked.charging = false;
        parked.chargingSlow = false;
        parked.chargeMinutesRemaining = null;
        parked.batteryPtcClimateSignal = true;
        view.setVehicle(parked);
        checkDieselReading(view, draw(view), "Активен");
        tab(view, statusPage);
        Canvas status = draw(view);
        checkDieselReading(view, status, "Активен");
        check(contains(status, "PTC АКБ · активен"), "Active PTC and diesel heating have independent readings");

        parked.heaterError = true;
        view.setVehicle(new VehicleState(parked));
        Canvas fault = draw(view);
        check(contains(fault, "Ошибка подогревателя") && contains(fault, DIESEL_HEATING + " · активен"),
                "A reported heater fault does not hide the independent battery-heating signal");

        parked.heaterError = false;
        parked.batteryFuelHeating = false;
        view.setVehicle(new VehicleState(parked));
        status = draw(view);
        checkDieselReading(view, status, "Не активен");
        check(contains(status, DIESEL_HEATING + " · не активен"), "Header distinguishes the known inactive state");
        tab(view, 2);
        checkDieselReading(view, draw(view), "Не активен");

        parked.batteryFuelHeating = null;
        view.setVehicle(new VehicleState(parked));
        checkDieselReading(view, draw(view), "Нет данных");
        tab(view, statusPage);
        status = draw(view);
        checkDieselReading(view, status, "Нет данных");
        check(contains(status, DIESEL_HEATING + " · нет данных"), "Header distinguishes missing diesel heating data");

        parked.equipment = equipmentFixture(parked.equipment, "car_battery_heat", 4);
        parked.batteryFuelHeating = true;
        view.setVehicle(new VehicleState(parked));
        status = draw(view);
        check(!contains(status, DIESEL_HEATING) && !contains(status, "Дизель ·")
                        && contains(status, "PTC АКБ · активен"),
                "A PTC-only car excludes the diesel state even with a stale diesel signal");
        tab(view, 2);
        check(!contains(draw(view), DIESEL_HEATING), "Battery tab excludes diesel on a PTC-only car");
        view.setVehicle(charging);
    }

    private static void checkRearHeating(DashboardView view, VehicleState original, Canvas canvas) throws Exception {
        check(panelText(view, canvas, REAR_AND_MIRROR_HEATING) && panelText(view, canvas, "Включён"),
                "Rear glass and mirrors use one visible enabled state on an equipped car");

        VehicleState equipped = new VehicleState(original);
        equipped.batteryFuelHeating = true;
        equipped.positionLightsOn = true;
        equipped.lowBeamOn = true;
        equipped.highBeamOn = true;
        equipped.equipment = equipmentFixture(original.equipment, "car_seatch", 1);
        equipped.driverSeatHeating = true;
        equipped.passengerSeatHeating = false;
        Canvas allRows = updateVehicle(view, equipped);
        ArrayList<Canvas.TextRecord> captions = new ArrayList<>();
        for (String label : new String[]{"Медленная зарядка · AC", "Быстрая зарядка · DC", DIESEL_HEATING,
                "PTC АКБ · активен", REAR_AND_MIRROR_HEATING, "Включён",
                DIESEL_PERMISSION, "Догрев разрешён",
                DRIVER_SEAT, PASSENGER_SEAT, "Выключен", "Люк", "Открыть", "Выключить",
                "Габариты · вкл.", "Ближний · вкл.", "Дальний · вкл."}) {
            check(panelText(view, allRows, label), "Full Status panel shows " + label);
            captions.add(renderedText(allRows, label));
        }
        for (int first = 0; first < captions.size(); first++) {
            Canvas.TextRecord a = captions.get(first);
            for (int second = first + 1; second < captions.size(); second++) {
                Canvas.TextRecord b = captions.get(second);
                check(a.right <= b.left || b.right <= a.left || a.bottom <= b.top || b.bottom <= a.top,
                        "Status labels stay separate: " + a.text + " / " + b.text);
            }
        }

        VehicleState rearOnly = new VehicleState(original);
        rearOnly.equipment = equipmentFixture(original.equipment, "car_ermh", 0);
        Canvas rear = updateVehicle(view, rearOnly);
        check(panelText(view, rear, REAR_HEATING) && !contains(rear, REAR_AND_MIRROR_HEATING),
                "Without mirror heaters the status names the rear glass only");

        VehicleState mirrorOnly = new VehicleState(original);
        mirrorOnly.equipment = equipmentFixture(original.equipment, "car_rwhd", 0);
        check(!contains(updateVehicle(view, mirrorOnly), REAR_HEATING), "Mirror-only equipment does not use the shared rear glass getter");
        check(findTarget(view, DEFOG_OFF) == null, "Live capability removal also removes the previous defog control");
        mirrorOnly.equipment = equipmentFixture(mirrorOnly.equipment, "car_ermh", 0);
        check(!contains(updateVehicle(view, new VehicleState(mirrorOnly)), REAR_HEATING),
                "Absent rear heating hides the row even with an obsolete reading");
        updateVehicle(view, original);
    }

    private static View checkStatusAction(DashboardView view, Canvas canvas, String id, String title,
                                          String measured, String caption, boolean enabled) throws Exception {
        View button = target(view, id);
        inBounds(view, button, id);
        check(button.getLeft() > target(view, "detail:0").getRight() && button.getTop() > target(view, "state").getBottom()
                        && button.getBottom() <= contentBottom(view),
                "Status action stays inside the information panel: " + id);
        check(button.isEnabled() == enabled, "Status action reflects availability: " + id);
        String description = String.valueOf(button.getContentDescription()).toLowerCase(Locale.ROOT);
        check(description.contains(title.toLowerCase(Locale.ROOT)) && description.contains(measured.toLowerCase(Locale.ROOT)),
                "Accessible action retains title and observed state: " + id);
        boolean oneLine = canvas.texts.stream().anyMatch(record -> measured.equals(record.text));
        for (String part : oneLine ? new String[]{measured} : measured.split(" · ")) {
            check(canvas.texts.stream().anyMatch(record -> part.equals(record.text) && record.right <= button.getLeft()
                            && record.top >= button.getTop() - 1 && record.bottom <= button.getBottom() + 1),
                    "Status subtitle stays visible beside its touch target: " + part);
        }
        check(canvas.texts.stream().anyMatch(record -> caption.equals(record.text)
                        && record.left >= button.getLeft() - 1 && record.right <= button.getRight() + 1
                        && record.top >= button.getTop() - 1 && record.bottom <= button.getBottom() + 1),
                "Status action caption fits inside its touch target: " + id);
        return button;
    }

    private static void checkNoDispatch(View button, ArrayList<String> actions) {
        int before = actions.size();
        button.performClick();
        check(actions.size() == before, "An unavailable or stale control never dispatches a command");
    }

    private static boolean separateTargets(View a, View b) {
        return a.getBottom() <= b.getTop() || b.getBottom() <= a.getTop()
                || a.getRight() <= b.getLeft() || b.getRight() <= a.getLeft();
    }

    private static void checkStatusActions(DashboardView view, VehicleState original, QuickControlsState controls,
                                           int statusPage, ArrayList<String> actions) throws Exception {
        Canvas canvas = draw(view);
        View roof = checkStatusAction(view, canvas, ROOF_OPEN, "Люк", "Закрыт", "Открыть", true);
        View defog = checkStatusAction(view, canvas, DEFOG_OFF, REAR_AND_MIRROR_HEATING, "Включён", "Выключить", true);
        check(separateTargets(roof, defog), "Roof and defog commands have separate touch targets");
        action(view, actions, ROOF_OPEN, ROOF_OPEN, false);
        action(view, actions, DEFOG_OFF, DEFOG_OFF, false);
        check(findTarget(view, ROOF_CLOSE) == null && findTarget(view, DEFOG_ON) == null,
                "Click dispatch waits for telemetry to change the reported state");

        VehicleState changed = new VehicleState(original);
        changed.sunroofRaw = 6;
        changed.sunroofOpen = true;
        changed.rearDefogEnabled = false;
        canvas = updateVehicle(view, changed);
        checkNoDispatch(roof, actions);
        checkNoDispatch(defog, actions);
        checkStatusAction(view, canvas, ROOF_CLOSE, "Люк", "Открыт", "Закрыть", true);
        checkStatusAction(view, canvas, DEFOG_ON, REAR_AND_MIRROR_HEATING, "Выключен", "Включить", true);
        action(view, actions, ROOF_CLOSE, ROOF_CLOSE, false);
        action(view, actions, DEFOG_ON, DEFOG_ON, false);

        controls.pendingAction = "sunroof";
        view.setControls(controls);
        checkNoDispatch(checkStatusAction(view, draw(view), ROOF_CLOSE, "Люк", "Открыт", "Ожидание…", false), actions);
        controls.pendingAction = "rear-defog";
        view.setControls(controls);
        checkNoDispatch(checkStatusAction(view, draw(view), DEFOG_ON, REAR_AND_MIRROR_HEATING, "Выключен", "Ожидание…", false), actions);
        controls.pendingAction = null;
        view.setControls(controls);

        VehicleState unavailable = new VehicleState(changed);
        unavailable.sunroofRaw = 2;
        unavailable.rearDefogEnabled = null;
        canvas = updateVehicle(view, unavailable);
        checkNoDispatch(checkStatusAction(view, canvas, ROOF_IDLE, "Люк", "Защита от защемления", "Недоступно", false), actions);
        checkNoDispatch(checkStatusAction(view, canvas, DEFOG_IDLE, REAR_AND_MIRROR_HEATING, "Нет данных", "Недоступно", false), actions);
        unavailable.sunroofRaw = null;
        unavailable.sunroofOpen = null;
        canvas = updateVehicle(view, new VehicleState(unavailable));
        checkStatusAction(view, canvas, ROOF_IDLE, "Люк", "Нет данных", "Недоступно", false);

        VehicleState withoutPower = new VehicleState(original);
        withoutPower.powerModeRaw = 1;
        canvas = updateVehicle(view, withoutPower);
        checkNoDispatch(checkStatusAction(view, canvas, ROOF_OPEN, "Люк", "Закрыт", "Открыть", false), actions);
        checkNoDispatch(checkStatusAction(view, canvas, DEFOG_OFF, REAR_AND_MIRROR_HEATING, "Включён", "Выключить", false), actions);

        VehicleState absent = new VehicleState(original);
        absent.equipment = equipmentFixture(original.equipment, "car_psunfoof", 0);
        absent.equipment = equipmentFixture(absent.equipment, "car_rwhd", 0);
        canvas = updateVehicle(view, absent);
        check(findTarget(view, ROOF_OPEN) == null && findTarget(view, DEFOG_OFF) == null
                        && !panelText(view, canvas, "Люк") && !contains(canvas, REAR_HEATING),
                "Stale status controls disappear during a live change to a profile without equipment");

        updateVehicle(view, original);
        tab(view, 1);
        check(findTarget(view, ROOF_OPEN) == null && findTarget(view, DEFOG_OFF) == null,
                "Roof and defog targets exist only on Status");
        tab(view, statusPage);
    }

    private static void checkFuelTelemetry(VehicleState car, boolean fuelVisible) {
        boolean permissionFound = false, fuelFound = false;
        for (TelemetryDetails.Section section : TelemetryDetails.sections(car, null)) {
            for (TelemetryDetails.Row row : section.rows) {
                if (row.label.equals("Разрешение дизельного догрева")) permissionFound = true;
                if (row.label.equals("Топливо подогревателя")) {
                    fuelFound = true;
                    check(row.value.equals(car.fuelLabel()), "Fuel diagnostics match the READY reading");
                }
            }
        }
        check(permissionFound && fuelFound == fuelVisible, "Telemetry retains heater permission while gating the fuel row");
    }

    private static void checkDieselPermission(DashboardView view, VehicleState original, QuickControlsState controls,
                                              int statusPage, ArrayList<String> actions) throws Exception {
        Canvas canvas = draw(view);
        View off = checkStatusAction(view, canvas, DIESEL_OFF, DIESEL_PERMISSION, "Догрев разрешён", "Выключить", true);
        check(separateTargets(off, target(view, ROOF_OPEN)) && separateTargets(off, target(view, DEFOG_OFF)),
                "Diesel action has its own touch target beside roof and defog");
        checkDieselReading(view, canvas, "Не активен");
        check(contains(canvas, "Дизельный подогрев разрешён") && !contains(canvas, "Догрев салона"),
                "The header describes heating permission without claiming cabin-only operation");
        action(view, actions, DIESEL_OFF, DIESEL_OFF, false);
        check(findTarget(view, DIESEL_ON) == null, "A request to disable diesel does not change the observed permission");

        for (Integer mode : new Integer[]{0, 1, 3, null}) {
            VehicleState parked = new VehicleState(original);
            parked.powertrainModeRaw = mode;
            parked.fuelLevel = mode == null ? null : Integer.valueOf(0);
            canvas = updateVehicle(view, parked);
            check(!contains(canvas, "топлив") && contains(canvas, "Дизельный подогрев разрешён")
                    && contains(canvas, "Передняя левая дверь открыта"), "Only fuel disappears when READY ends");
            checkNoDispatch(checkStatusAction(view, canvas, DIESEL_OFF, DIESEL_PERMISSION,
                    "Догрев разрешён · Управление в READY", "Выключить", false), actions);
            checkFuelTelemetry(parked, false);
        }
        canvas = updateVehicle(view, original);
        check(contains(canvas, original.fuelLabel()), "Fuel returns on re-entering READY");
        checkFuelTelemetry(original, true);

        VehicleState disabled = new VehicleState(original);
        disabled.heaterEnabled = false;
        canvas = updateVehicle(view, disabled);
        check(contains(canvas, "Разрешение догрева снято"), "The header distinguishes revoked permission");

        VehicleState changed = new VehicleState(disabled);
        changed.batteryFuelHeating = true;
        changed.fuelLevel = 1;
        canvas = updateVehicle(view, changed);
        checkNoDispatch(off, actions);
        View on = checkStatusAction(view, canvas, DIESEL_ON, DIESEL_PERMISSION, "Разрешение снято", "Включить", true);
        checkDieselReading(view, canvas, "Активен");
        check(contains(canvas, "Дизель · нагрев батареи"), "Active battery heating stays visible after revoking permission");
        action(view, actions, DIESEL_ON, DIESEL_ON, false);

        controls.pendingAction = "diesel-heater";
        view.setControls(controls);
        checkNoDispatch(checkStatusAction(view, draw(view), DIESEL_ON, DIESEL_PERMISSION, "Разрешение снято", "Ожидание…", false),
                actions);
        controls.pendingAction = null;
        view.setControls(controls);

        VehicleState unknown = new VehicleState(changed);
        unknown.heaterEnabled = null;
        canvas = updateVehicle(view, unknown);
        checkNoDispatch(checkStatusAction(view, canvas, DIESEL_IDLE, DIESEL_PERMISSION, "Нет данных", "Недоступно", false),
                actions);
        checkDieselReading(view, canvas, "Активен");
        VehicleState unknownWithReason = new VehicleState(unknown);
        unknownWithReason.heaterError = null;
        canvas = updateVehicle(view, unknownWithReason);
        checkNoDispatch(checkStatusAction(view, canvas, DIESEL_IDLE, DIESEL_PERMISSION,
                "Нет данных · Нет данных об исправности", "Недоступно", false), actions);

        VehicleState blocked = new VehicleState(changed);
        blocked.fuelLevel = 0;
        canvas = updateVehicle(view, new VehicleState(blocked));
        checkNoDispatch(checkStatusAction(view, canvas, DIESEL_ON, DIESEL_PERMISSION, "Разрешение снято · Недостаточно топлива", "Включить", false),
                actions);
        check(contains(canvas, "Разрешение снято · Недостаточно топлива"), "The disabled diesel control explains empty fuel");
        blocked.heaterEnabled = true;
        blocked.fuelLevel = 2;
        blocked.heaterError = true;
        canvas = updateVehicle(view, new VehicleState(blocked));
        checkNoDispatch(checkStatusAction(view, canvas, DIESEL_OFF, DIESEL_PERMISSION, "Догрев разрешён · Ошибка подогревателя", "Выключить", false),
                actions);
        check(contains(canvas, "Догрев разрешён · Ошибка подогревателя"), "The disabled diesel control explains the heater fault");
        blocked.heaterError = null;
        canvas = updateVehicle(view, new VehicleState(blocked));
        checkNoDispatch(checkStatusAction(view, canvas, DIESEL_OFF, DIESEL_PERMISSION, "Догрев разрешён · Нет данных об исправности",
                "Выключить", false), actions);
        blocked.heaterError = false;
        blocked.fuelLevel = null;
        canvas = updateVehicle(view, new VehicleState(blocked));
        checkNoDispatch(checkStatusAction(view, canvas, DIESEL_OFF, DIESEL_PERMISSION, "Догрев разрешён · Нет данных о топливе",
                "Выключить", false), actions);
        blocked.fuelLevel = 2;
        blocked.powerModeRaw = 0;
        canvas = updateVehicle(view, new VehicleState(blocked));
        checkNoDispatch(checkStatusAction(view, canvas, DIESEL_OFF, DIESEL_PERMISSION, "Догрев разрешён", "Выключить", false),
                actions);

        VehicleState otherEquipment = new VehicleState(changed);
        otherEquipment.equipment = equipmentFixture(original.equipment, "car_battery_heat", 7);
        canvas = updateVehicle(view, new VehicleState(otherEquipment));
        checkStatusAction(view, canvas, DIESEL_ON, DIESEL_PERMISSION, "Разрешение снято", "Включить", true);
        otherEquipment.equipment = equipmentFixture(original.equipment, "car_battery_heat", 5);
        canvas = updateVehicle(view, new VehicleState(otherEquipment));
        check(findTarget(view, DIESEL_ON) == null && !contains(canvas, DIESEL_PERMISSION),
                "Battery heater configuration 5 has no cabin permission action");
        checkDieselReading(view, canvas, "Активен");
        otherEquipment.equipment = equipmentFixture(original.equipment, "car_heating_function", 0);
        canvas = updateVehicle(view, new VehicleState(otherEquipment));
        check(findTarget(view, DIESEL_ON) == null && !contains(canvas, DIESEL_PERMISSION),
                "Legacy heating keeps its battery state without a cabin permission action");
        checkDieselReading(view, canvas, "Активен");
        otherEquipment.equipment = equipmentFixture(original.equipment, "car_battery_heat", 4);
        canvas = updateVehicle(view, new VehicleState(otherEquipment));
        check(findTarget(view, DIESEL_ON) == null && !contains(canvas, DIESEL_PERMISSION) && !contains(canvas, DIESEL_HEATING),
                "A car without diesel equipment does not show either diesel row");
        checkNoDispatch(on, actions);

        updateVehicle(view, original);
        tab(view, 1);
        check(findTarget(view, DIESEL_OFF) == null, "Diesel action appears only on Status");
        tab(view, statusPage);
    }

    private static void checkSeatHeating(DashboardView view, VehicleState original, QuickControlsState controls,
                                         Canvas initial, ArrayList<String> actions) throws Exception {
        check(!contains(initial, DRIVER_SEAT) && !contains(initial, PASSENGER_SEAT),
                "Saved project profile has no seat heaters");
        check(findTarget(view, "status:seat-driver-off") == null
                        && findTarget(view, "status:seat-passenger-idle") == null,
                "A car without seat heaters has no invisible seat controls");
        VehicleState equipped = new VehicleState(original);
        equipped.equipment = equipmentFixture(original.equipment, "car_seatch", 1);
        equipped.driverSeatHeating = true;
        equipped.passengerSeatHeating = null;
        java.util.Arrays.fill(equipped.doorsOpen, true);
        equipped.positionLightsOn = true;
        equipped.lowBeamOn = true;
        equipped.highBeamOn = false;
        Canvas seats = updateVehicle(view, new VehicleState(equipped));
        check(panelText(view, seats, DRIVER_SEAT) && panelText(view, seats, PASSENGER_SEAT),
                "An equipped car reports both front seats");
        Canvas.TextRecord driver = renderedText(seats, DRIVER_SEAT);
        Canvas.TextRecord passenger = renderedText(seats, PASSENGER_SEAT);
        check(seats.texts.stream().anyMatch(record -> "Включён".equals(record.text)
                        && record.left >= driver.left - 1 && record.left - driver.left < 44 && driver.top < record.top),
                "The reported active state remains under the driver heater");
        check(seats.texts.stream().anyMatch(record -> "Нет данных".equals(record.text)
                        && record.left >= passenger.left - 1 && record.left - passenger.left < 44 && passenger.top < record.top),
                "The unread passenger heater is unknown, not off");
        View driverButton = target(view, "status:seat-driver-off");
        View passengerUnknown = target(view, "status:seat-passenger-idle");
        inBounds(view, driverButton, DRIVER_SEAT);
        inBounds(view, passengerUnknown, PASSENGER_SEAT);
        View diesel = target(view, DashboardV2.dieselAction(equipped).id);
        int seatsBottom = Math.max(driverButton.getBottom(), passengerUnknown.getBottom());
        check(diesel.getBottom() <= driverButton.getTop() && diesel.getBottom() <= passengerUnknown.getTop()
                        && seatsBottom <= renderedText(seats, "Медленная зарядка · AC").top
                        && seatsBottom <= renderedText(seats, "Быстрая зарядка · DC").top,
                "Both seat buttons sit below the diesel control and above the AC and DC charge ports");
        check(driverButton.getTop() == passengerUnknown.getTop()
                        && driverButton.getRight() < passengerUnknown.getLeft()
                        && driverButton.getBottom() < target(view, "app:0").getTop()
                        && panelText(view, seats, "Габариты · вкл."),
                "Both seats and the other status readings fit above the app dock");
        check(driverButton.isEnabled() && !passengerUnknown.isEnabled()
                        && String.valueOf(passengerUnknown.getContentDescription()).contains("Нет данных"),
                "The seat actions expose both known and unavailable states");
        action(view, actions, "status:seat-driver-off", "status:seat-driver-off", false);
        checkNoDispatch(passengerUnknown, actions);

        equipped.passengerSeatHeating = false;
        seats = updateVehicle(view, new VehicleState(equipped));
        check(panelText(view, seats, "Выключен"), "A confirmed off state is visible");
        action(view, actions, "status:seat-passenger-on", "status:seat-passenger-on", false);
        controls.pendingAction = "passenger-seat-heat";
        view.setControls(controls);
        seats = draw(view);
        check(panelText(view, seats, "Выключен") && panelText(view, seats, "Ожидание…"),
                "A pending request keeps the measured seat state until confirmation");
        checkNoDispatch(target(view, "status:seat-passenger-on"), actions);
        controls.pendingAction = null;
        view.setControls(controls);

        equipped.equipment = equipmentFixture(original.equipment, "car_seatch", 2);
        seats = updateVehicle(view, new VehicleState(equipped));
        check(!contains(seats, DRIVER_SEAT) && !contains(seats, PASSENGER_SEAT)
                        && findTarget(view, "status:seat-driver-off") == null
                        && findTarget(view, "status:seat-passenger-on") == null,
                "An unconfirmed equipment code hides seat rows and removes their actions");
        updateVehicle(view, original);
    }

    private static void checkComfort(DashboardView view, VehicleState equipped, Canvas canvas,
                                     ArrayList<String> actions) throws Exception {
        check(panelText(view, canvas, "Звук заднего хода")
                        && panelText(view, canvas, "Запоминать настройку")
                        && panelText(view, canvas, "Вкл. обогрев при READY")
                        && panelText(view, canvas, "Вкл. обогрев сидений при READY"),
                "Comfort shows the exact reversing-sound and READY heating labels");
        ArrayList<DashboardV2.ComfortItem> items = DashboardV2.comfortItems(equipped);
        check(items.size() == 6, "All six settings are available in the equipped fixture");
        for (DashboardV2.ComfortItem item : items) {
            View button = target(view, item.id);
            inBounds(view, button, item.id);
            check(button.getBottom() < target(view, "app:0").getTop(), "Comfort button stays above the dock");
            action(view, actions, item.id, item.id, false);
        }
        check(target(view, "comfort:keep-defog").isSelected() &&
                target(view, "comfort:auto-driver").isSelected() &&
                !target(view, "comfort:auto-passenger").isSelected(), "Stored startup choices are shown independently");
        VehicleState unknown = new VehicleState(equipped);
        unknown.reverseSoundEnabled = null;
        updateVehicle(view, new VehicleState(unknown));
        check(!target(view, "comfort:reverse-sound").isEnabled(), "Unknown reversing-sound state cannot be toggled");
        unknown.equipment = equipmentFixture(unknown.equipment, "car_avas", 0);
        unknown.equipment = equipmentFixture(unknown.equipment, "car_seatch", 0);
        Canvas reduced = updateVehicle(view, new VehicleState(unknown));
        check(findTarget(view, "comfort:reverse-sound") == null && findTarget(view, "comfort:auto-driver") == null &&
                !contains(reduced, "Вкл. обогрев сидений при READY"), "Unsupported comfort controls are absent");
        unknown.equipment = equipmentFixture(unknown.equipment, "car_rwhd", 0);
        Canvas noComfort = updateVehicle(view, new VehicleState(unknown));
        check(findTarget(view, "comfort:keep-defog") == null && !contains(noComfort, "Комфорт"),
                "The empty Comfort tab disappears when equipment has no supported functions");
        updateVehicle(view, equipped);
        tab(view, equipped.equipment.hasTpms ? 6 : 5);
    }

    /** Every tab of the dashboard, upright and turned. */
    private static void everyTab(DashboardView view, int width, int height) throws Exception {
        int tabs = 0;
        while (findTarget(view, "detail:" + tabs) != null) tabs++;
        int wide = width * 16 / 9, tall = Math.round(wide * 844 / 1920f);
        for (int index = 0; index < tabs; index++) {
            tab(view, index);
            draw(view);
            if (width == 1080 && height != 1580) continue; // The shortened window has no turned counterpart.
            measure(view, wide, tall);
            draw(view);
            measure(view, width, height);
        }
    }

    /**
     * The run in English or Chinese. The stages of the Russian run are gone through for the states they put
     * the dashboard in; then come the texts that the service makes and no fixture carries: every Bluetooth
     * status in the player and every telemetry message in the warning row.
     */
    private static void languageFlow(DashboardView view, VehicleState state, QuickControlsState controls,
                                     PreviewMain.Preferences prefs, ArrayList<String> actions, Canvas canvas, String scenario,
                                     int width, int height, int statusPage, int controlsPage, int selected) {
        stage("every tab", () -> everyTab(view, width, height));
        stage("back to the tab of the picture", () -> tab(view, selected));
        if (scenario.equals("comfort")) stage("comfort", () -> checkComfort(view, state, canvas, actions));
        if (scenario.equals("charging")) stage("diesel heating", () -> checkDieselHeating(view, state, statusPage, canvas));
        if (scenario.equals("status")) {
            stage("instrument row", () -> checkInstrumentRow(view, state));
            stage("rear heating", () -> checkRearHeating(view, state, canvas));
            stage("status actions", () -> checkStatusActions(view, state, controls, statusPage, actions));
            stage("diesel permission", () -> checkDieselPermission(view, state, controls, statusPage, actions));
            stage("seat heating", () -> checkSeatHeating(view, state, controls, canvas, actions));
        }
        if (scenario.startsWith("controls-")) {
            stage("controls", () -> checkControls(view, state, controls, controlsPage, actions));
        }
        if (scenario.equals("trip-speed")) stage("speed chart", () -> checkSpeedChart(view, actions, prefs, state));
        if (!scenario.equals("trip")) return;
        if (width == 1080) {
            stage("shortcut restore", () -> checkShortcutRestore());
            stage("full dock", () -> checkFullDock());
            stage("shortcut count", () -> checkShortcutCount());
            stage("video", () -> checkVideo(state));
            stage("clock labels", () -> checkClockLabels());
        }
        stage("persistent actions", () -> checkPersistentActions(view, controlsPage));
        stage("trip", () -> checkTrip(view, actions, prefs, state));
        stage("equipment changes", () -> checkEquipmentChanges(view, state));
        stage("navigation", () -> checkNavigation(view, state, prefs));
        stage("service texts", () -> serviceTexts(view, state, width, height));
    }

    /** Statuses of the Bluetooth service, as media/BluetoothController words them. */
    private static final String[] MEDIA_STATUSES = {"Служба Bluetooth недоступна", "Включение Bluetooth…",
            "Сначала подключите телефон", "Музыка после завершения звонка", "Телефон не принял команду",
            "Запуск ожидает аудиофокус", "Телефонный разговор", "Open HeadUnit не передаёт трек", "Bluetooth подключён",
            "Bluetooth выключен", "Подключение к телефону…", "Телефон не подключён",
            "Удерживайте Bluetooth для выбора телефона", "Подключение аудио…", "Выберите сопряжённый телефон в Bluetooth",
            "Повтор подключения к телефону…", "Нет доступа к штатному Bluetooth"};
    /** Messages of the telemetry service, as vehicle/VehicleRepository words them. */
    private static final String[] VEHICLE_MESSAGES = {"Автомобиль подключён",
            "Нет телеметрии · проверьте доступ к службам автомобиля", "Ожидание состояния автомобиля"};

    private static void serviceTexts(DashboardView view, VehicleState state, int width, int height) throws Exception {
        int wide = width * 16 / 9, tall = Math.round(wide * 844 / 1920f);
        tab(view, 1);
        for (String status : MEDIA_STATUSES) {
            check(!otherLanguage || !Lang.t(status).equals(status), "A status of the Bluetooth service is translated: " + status);
            // Without a phone the second line of the player is the status; with Android Auto and no track as well.
            view.setMedia(new MediaState(true, false, false, -1, false, "", "", "", "", 0, 0, 0, Lang.t(status)));
            draw(view);
            measure(view, wide, tall);
            draw(view);
            measure(view, width, height);
            view.setMedia(new MediaState(true, false, false, -1, false, false, "", "", "", "", 0, 0, 0, Lang.t(status), true));
            draw(view);
        }
        for (String message : VEHICLE_MESSAGES) {
            VehicleState quiet = fixture("unknown");
            quiet.statusMessage = Lang.t(message);
            view.setVehicle(quiet);
            draw(view);
            measure(view, wide, tall);
            draw(view);
            measure(view, width, height);
        }
        view.setVehicle(state);
    }

    public static void main(String[] args) throws Exception {
        int language = Lang.fromCode(System.getProperty("preview.language"));
        Lang.set(language < 0 ? Lang.RUSSIAN : language);
        otherLanguage = Lang.current() != Lang.RUSSIAN;
        run(args);
        if (LanguageFit.ON && !otherLanguage) {
            // Russian is looked at in the same extra states as the other languages, to compare like with like.
            final DashboardView view = shownView;
            final int width = Integer.parseInt(args[1]), height = Integer.parseInt(args[2]);
            stage("every tab", () -> everyTab(view, width, height));
            if (args[3].equals("trip")) stage("service texts", () -> serviceTexts(view, shownState, width, height));
        }
        LanguageFit.report(tolerated, stopped);
    }

    private static DashboardView shownView;
    private static VehicleState shownState;

    private static void run(String[] args) throws Exception {
        String scenario = args[3];
        boolean seatsExample = scenario.equals("status-seats");
        boolean dieselActiveExample = scenario.equals("status-diesel-active");
        boolean showStatus = scenario.equals("status") || seatsExample || dieselActiveExample;
        boolean comfortExample = scenario.equals("comfort");
        int width = Integer.parseInt(args[1]), height = Integer.parseInt(args[2]);
        VehicleState state = fixture(scenario.equals("battery") ? "insulation-raw" : scenario);
        // Optional overrides for looking at other cars: -Dpreview.colour=1 -Dpreview.my20=false -Dpreview.soc=33.
        Integer colour = Integer.getInteger("preview.colour");
        if (colour != null) {
            state.equipment = equipmentFixture(state.equipment, "car_colour", colour);
            state.equipment = equipmentFixture(state.equipment, "car_decorate_light",
                    "false".equals(System.getProperty("preview.my20")) ? 0 : 1);
        }
        if (System.getProperty("preview.soc") != null) state.socPercent = Double.valueOf(System.getProperty("preview.soc"));
        if ("spiky".equals(System.getProperty("preview.history"))) {
            // Shaped like a real 10 km history from the car: full-scale jumps between neighbouring samples.
            state.history10 = new int[]{0, 15, 45, 35, 52, 25, 50, 47, 40, 20, 39, 35, 47, 12, 22, 33, 33, 50, 27, 51, 0, 18, 18,
                    6, 6, 5, 1, 12, 30, 12, 42, 13, 24, 12, 9, 13, 16, 28, 8, 20, 47, 18, 5, 35, 0, 22, 33, 7, 37, 22, 0, 25, 25};
        }
        if (!scenario.equals("unknown")) { // -Dpreview.driven=3 shows the chart of a launcher that has recorded three kilometres.
            state.speeds = drive(Integer.getInteger("preview.driven", 130), 52, 108);
        }
        if (scenario.equals("trip") || scenario.equals("trip-speed")) {
            state.actualConsumption = 20.3;
            state.physicalSpeedKmh = 48.0;
            state.speedKmh = 50.0;
            state.gearRaw = 2;
        }
        if (scenario.equals("charging")) state.chargingSlow = true;
        if (scenario.equals("controls-known")) checkIcons();
        if (showStatus) {
            state.powerModeRaw = 2;
            state.heaterError = false;
            state.doorsOpen[0] = true;
            state.chargePortsOpen[1] = true;
            state.batteryPtcClimateSignal = true;
            state.rearDefogEnabled = true;
        }
        if (dieselActiveExample) state.batteryFuelHeating = true;
        if (seatsExample) {
            state.equipment = equipmentFixture(state.equipment, "car_seatch", 1);
            state.driverSeatHeating = true;
            state.passengerSeatHeating = false;
        }
        if (comfortExample) {
            state.equipment = equipmentFixture(state.equipment, "car_seatch", 1);
            state.equipment = equipmentFixture(state.equipment, "car_avas", 1);
            state.powerModeRaw = 2;
            state.reverseSoundEnabled = false;
        }
        if (scenario.equals("without-tpms")) state.equipment = equipmentFixture(state.equipment, "car_tpms", 0);

        PreviewMain.Preferences prefs = new PreviewMain.Preferences();
        if ("light".equals(System.getProperty("preview.theme"))) prefs.putInt(Theme.KEY, Theme.LIGHT).apply();
        int navigationStyle = Integer.getInteger("preview.navigation", DashboardV2.NAV_LINE);
        prefs.putInt(DashboardV2.NAV_STYLE_KEY, navigationStyle).apply();
        if (scenario.equals("trip-speed")) prefs.putBoolean(DashboardV2.SPEED_CHART_KEY, true)
                .putInt("window_km", Integer.getInteger("preview.window", 10)).apply();
        if (comfortExample) prefs.putBoolean(ComfortPreferences.KEEP_REAR_DEFOG, true)
                .putBoolean(ComfortPreferences.AUTO_DRIVER_SEAT_HEAT, true).apply();
        String[] packages = {"maps", "music", "camera", "settings"};
        for (int index = 0; index < packages.length; index++) {
            prefs.putString("app_" + index, "qa." + packages[index] + "/.Main");
        }
        ArrayList<String> actions = new ArrayList<>();
        DashboardView view = new DashboardView(new Context(), actions::add, prefs, true);
        QuickControlsState controls = controlsFixture(scenario);
        if (scenario.equals("controls-known")) {
            view.setBrightness(100);
            controls.hasSteering = controls.hasEsp = true;
            controls.canSetSteering = controls.canSetEsp = true;
            controls.steeringMode = 1;
            controls.espMode = 0;
        }
        view.setControls(controls);
        view.setVehicle(state);
        shownView = view;
        shownState = state;
        if (scenario.equals("player-aa")) {
            // Android Auto through a wireless adapter: no Bluetooth link to the head unit, the track is the
            // one the receiver's media session carries.
            view.setMedia(new MediaState(true, false, false, -1, true, false, "Ночная трасса", "Радио Маяк",
                    "В пути", "", 96000, 244000, 0, "Android Auto", true));
        } else if (scenario.equals("player-aa-empty")) {
            // The receiver's setting is off: its session holds a filler, the card says why there is no track.
            view.setMedia(new MediaState(true, false, false, -1, false, false, "", "", "", "", 0, 0, 0,
                    Lang.t("Open HeadUnit не передаёт трек"), true));
        } else if (!scenario.equals("unknown")) {
            view.setMedia(new MediaState(true, true, false, 1, false, "Дорога домой", "Маяк",
                    null, "Телефон", 76000, 218000, 0, "Подключено"));
        }
        view.layout(0, 0, width, height);
        check(actions.isEmpty(), "Constructing and drawing do not send vehicle commands");

        int statusPage = state.equipment.hasTpms ? 4 : 3;
        int controlsPage = statusPage + 1;
        int selected = scenario.equals("battery") || scenario.equals("charging") ? 2 : 1;
        if (scenario.equals("tyres")) selected = 3;
        if (showStatus) selected = statusPage;
        if (scenario.startsWith("controls-")) selected = controlsPage;
        if (comfortExample) selected = controlsPage + 1;
        boolean navigationExample = scenario.equals("navigation");
        if (navigationExample) {
            selected = 0;
            view.setNavigationStarted(true);
            view.setNavigationResumed(true);
        }
        tab(view, selected);
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Canvas canvas = uncut(view, drawSurface(view, image));
        ImageIO.write(image, "png", new File(args[0]));
        turned(view, state, args[0], width, height);
        for (String overflow : canvas.overflow) System.out.println("OVERFLOW " + overflow);
        check(canvas.overflow.isEmpty(), "All V2 text stays inside the app content region");
        if (otherLanguage) {
            final int shown = selected;
            languageFlow(view, state, controls, prefs, actions, canvas, scenario, width, height, statusPage, controlsPage, shown);
            System.out.println("Rendered actual V2 dashboard: " + width + "x" + height + " scenario=" + scenario
                    + " language=" + Lang.code(Lang.current()));
            return;
        }
        check(!contains(canvas, "Центральный замок"), "The removed central lock setting has no tile");
        check(!contains(canvas, "Быстрый запуск")
                && !contains(canvas, "температура недоступна"), "Redundant and unsupported labels are excluded");
        boolean instrumentLine = navigationExample && navigationStyle != DashboardV2.NAV_FULL;
        check(instrumentLine != canvas.texts.stream().anyMatch(text -> text.text.matches("\\d{2}:\\d{2}")),
                "The large clock is on every screen except the one-line navigation header");
        check(instrumentLine != canvas.texts.stream().anyMatch(text -> text.text.matches("[А-Яа-яЁё]+, \\d{1,2} [А-Яа-яЁё]+")),
                "The clock includes date and weekday wherever it is shown");
        if (navigationExample) {
            // The map screenshot: no player, the chosen instruments above, a tall viewport beside the tab column.
            View first = target(view, "detail:0"), dock = findTarget(view, "app:0");
            check(view.isNavigationSelected() && findTarget(view, "play") == null && !contains(canvas, "Дорога домой"),
                    "The map hides the player and its controls");
            for (String id : new String[]{"settings", "telemetry", "battery", "range-settings", "speed", "state"}) {
                View button = target(view, id);
                inBounds(view, button, id);
                check(button.getBottom() <= first.getTop() && button.getWidth() >= 48 * width / 1080
                                && button.getHeight() >= 48 * width / 1080,
                        "The navigation header keeps " + id + " above the tab column");
            }
            check(separateTargets(target(view, "battery"), target(view, "range-settings"))
                            && separateTargets(target(view, "range-settings"), target(view, "telemetry"))
                            && separateTargets(target(view, "battery"), target(view, "speed"))
                            && separateTargets(target(view, "state"), target(view, "telemetry"))
                            && separateTargets(target(view, "state"), target(view, "range-settings")),
                    "Navigation header touch targets do not overlap");
            check(valueWithUnit(canvas, "294", "км") != null && contains(canvas, "Запас хода")
                            && contains(canvas, "Рекуперация") == !instrumentLine,
                    "The navigation header keeps range; the full arrangement also keeps the drive instruments");
            check((dock == null) == (navigationStyle == DashboardV2.NAV_MAP_ONLY),
                    "Only the map-only arrangement hides the dock");
            int mapBottom = dock == null ? height : dock.getTop();
            check(mapBottom - first.getTop() > height * (navigationStyle == DashboardV2.NAV_FULL ? .65 : .78),
                    "The map viewport takes most of the screen");
            if (dock != null) shortcutSlots(view, canvas);
            System.out.println("Rendered actual V2 dashboard: " + width + "x" + height + " scenario=" + scenario);
            System.out.println("Passed " + assertions + " drawing / real button assertions");
            return;
        }
        if (scenario.equals("player-aa")) {
            check(contains(canvas, "Ночная трасса") && contains(canvas, "Радио Маяк"),
                    "The Android Auto track is shown without a Bluetooth link");
            check(!contains(canvas, "Музыка с телефона") && !contains(canvas, "Android Auto"),
                    "A track with a title and an artist needs no filler line");
            check("Пауза".contentEquals(target(view, "play").getContentDescription()), "A playing track offers a pause");
        } else if (scenario.equals("player-aa-empty")) {
            check(contains(canvas, "Android Auto") && contains(canvas, "Open HeadUnit не передаёт трек"),
                    "Without a track the card names the source and the reason");
            check(!contains(canvas, "Музыка с телефона") && !contains(canvas, "Bluetooth Audio"),
                    "And does not pretend that nothing is connected");
            check("Воспроизвести".contentEquals(target(view, "play").getContentDescription()), "A silent session offers play");
        } else if (!scenario.equals("unknown")) check(contains(canvas, "Дорога домой"), "Media title is shown in the player bar");
        shortcutSlots(view, canvas);
        checkTelemetryButton(view, canvas);
        Rectangle2D.Double panel = checkWorkspaceGaps(view, canvas);
        if (comfortExample) checkComfort(view, state, canvas, actions);

        if (scenario.equals("battery")) {
            check(contains(canvas, "SOH") && contains(canvas, "839") && contains(canvas, "raw"),
                    "Battery tab labels health and preserves uncalibrated isolation value");
            checkPackSections(view, state, canvas);
        }
        if (view.getHeight() == 1580 && !scenario.equals("navigation")) checkHeroPaint(view, state, canvas);
        if (scenario.equals("charging")) {
            check(contains(canvas, "Зарядка AC") && contains(canvas, "12 ч"), "Battery tab presents charging type and ETA");
            checkDieselHeating(view, state, statusPage, canvas);
        }
        if (scenario.equals("tyres")) {
            check(contains(canvas, "°C") && !contains(canvas, "AC") && !contains(canvas, "DC"),
                    "Tyres show temperatures and no charge-port labels");
            checkTireLeaders(canvas, panel);
            Canvas.BitmapRecord car = canvas.bitmaps.stream().filter(b -> "car_tires".equals(b.bitmap.resource)).findFirst()
                    .orElseThrow(() -> new AssertionError("The tyre tab shows the stock top view of the car"));
            double shown = (car.right - car.left) / car.bitmap.getWidth();
            check(Math.abs(shown - (car.bottom - car.top) / car.bitmap.getHeight()) < .01 && shown <= 1.6
                            && Math.abs((car.left + car.right) / 2 - panel.getCenterX()) < 1
                            && car.top >= panel.getMinY() && car.bottom <= panel.getMaxY(),
                    "The tyre picture keeps its proportions, is not enlarged too far and sits in the middle of the tab");
        }
        if (scenario.equals("status")) {
            check(contains(canvas, "AC") && contains(canvas, "DC") && contains(canvas, "PTC"),
                    "Status distinguishes both charge ports and battery PTC");
            checkInstrumentRow(view, state);
            check(contains(canvas, "Передняя левая дверь открыта") && contains(canvas, "Топливо в норме"),
                    "An open-door alert does not hide the fuel reading");
            checkRearHeating(view, state, canvas);
            checkStatusActions(view, state, controls, statusPage, actions);
            checkDieselPermission(view, state, controls, statusPage, actions);
            checkSeatHeating(view, state, controls, canvas, actions);
        }
        if (seatsExample) {
            check(panelText(view, canvas, DRIVER_SEAT) && panelText(view, canvas, PASSENGER_SEAT)
                            && panelText(view, canvas, "Выключен"),
                    "Seat example shows both equipped front seats with mixed heating states");
        }
        if (dieselActiveExample) {
            checkStatusAction(view, canvas, DIESEL_OFF, DIESEL_PERMISSION, "Догрев разрешён", "Выключить", true);
            checkDieselReading(view, canvas, "Активен");
            check(contains(canvas, "Дизель · нагрев батареи"), "Status screenshot shows active diesel battery heating");
        }
        if (scenario.equals("sport")) check(contains(canvas, "SPORT"), "Sport drive mode persists above tabs");

        String[] tabs = state.equipment.hasTpms
                ? new String[]{"Навигация", "Поездка", "Батарея", "Шины", "Состояние", "Управление", "Комфорт"}
                : new String[]{"Навигация", "Поездка", "Батарея", "Состояние", "Управление", "Комфорт"};
        int tabBottom = target(view, "state").getBottom(), tabLeft = target(view, "detail:0").getLeft();
        for (int index = 0; index < tabs.length; index++) {
            View button = target(view, "detail:" + index);
            inBounds(view, button, tabs[index]);
            check(button.getTop() >= tabBottom && button.getLeft() == tabLeft
                            && button.getRight() < panel.getMinX()
                            && button.getBottom() < target(view, "app:0").getTop(),
                    "Tabs form one narrow column on the left, between the alert strip and the dock");
            check(button.getHeight() >= 48 && button.getWidth() >= 48, "Every tab is a full-size touch target");
            check(tabLabel(canvas, tabs[index], button), "Tab label stays within its tab");
            tabBottom = button.getBottom();
        }
        if (!state.equipment.hasTpms) {
            check(findTarget(view, "detail:6") == null && !contains(canvas, "Шины"), "Missing TPMS removes the entire tab");
        }
        if (scenario.equals("trip")) {
            checkChartSmoothing(view, canvas);
            checkAverageLine(view, canvas, state.consumption10, "средний");
            if (width == 1080) {
                checkShortcutRestore();
                checkFullDock();
                checkShortcutCount();
                checkVideo(state);
                checkClockLabels();
            }
            checkPersistentActions(view, controlsPage);
            checkTrip(view, actions, prefs, state);
            action(view, actions, "previous", "previous", false);
            action(view, actions, "play", "play", false);
            action(view, actions, "next", "next", false);
            action(view, actions, "bluetooth", "bluetooth", false);
            action(view, actions, "bluetooth", "pairing", true);
            action(view, actions, "range-settings", "range-settings", false);
            action(view, actions, "telemetry", "telemetry", false);
            action(view, actions, "battery", "energy", true);
            action(view, actions, "app:5", "app:5", false);
            action(view, actions, "app:0", "edit:0", true);
            checkEquipmentChanges(view, state);
            checkNavigation(view, state, prefs);
        }
        if (scenario.equals("trip-speed")) checkSpeedChart(view, actions, prefs, state);
        if (scenario.equals("unknown")) {
            checkConsumption(view, canvas, "—", "—");
            action(view, actions, "telemetry", "telemetry", false);
        }
        if (scenario.startsWith("controls-")) checkControls(view, state, controls, controlsPage, actions);
        System.out.println("Rendered actual V2 dashboard: " + width + "x" + height + " scenario=" + scenario);
        System.out.println("Passed " + assertions + " drawing / real button assertions");
    }
}
