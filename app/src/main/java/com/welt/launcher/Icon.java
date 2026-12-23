package com.welt.launcher;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;

/**
 * Line icons of the second edition. Every icon is drawn on a 24-unit grid with one stroke weight,
 * round caps and round joins; a few have a solid part (play, pause, lamps).
 * Path data uses the SVG path syntax and is parsed once.
 */
enum Icon {
    // Tabs
    NAVIGATION("M3.5 10.6 L20.5 3.5 L13.4 20.5 L11.3 12.7 Z"),
    TRIP("M8.5 3.5 L4.5 20.5 M15.5 3.5 L19.5 20.5 M12 4.5 V6.5 M12 10.5 V13.5 M12 17.5 V19.5"),
    BATTERY("M4 7.5 H16 A2 2 0 0 1 18 9.5 V14.5 A2 2 0 0 1 16 16.5 H4 A2 2 0 0 1 2 14.5 V9.5 A2 2 0 0 1 4 7.5 Z"
            + " M21.5 10.5 V13.5 M6 10.5 V13.5 M10 10.5 V13.5"),
    BATTERY_CHARGING("M8 7.5 H4 A2 2 0 0 0 2 9.5 V14.5 A2 2 0 0 0 4 16.5 H6.5 M13.5 7.5 H16 A2 2 0 0 1 18 9.5 V14.5"
            + " A2 2 0 0 1 16 16.5 H12 M21.5 10.5 V13.5 M11.5 6 L8 12 H12 L8.5 18"),
    TIRE("M12 3 A9 9 0 1 0 12 21 A9 9 0 1 0 12 3 Z M12 8.8 A3.2 3.2 0 1 0 12 15.2 A3.2 3.2 0 1 0 12 8.8 Z"
            + " M12 8.8 L12 3 M15.04 11.01 L20.56 9.22 M13.88 14.59 L17.29 19.28 M10.12 14.59 L6.71 19.28"
            + " M8.96 11.01 L3.44 9.22"),
    CAR("M5 11 L6.6 6.4 A2 2 0 0 1 8.5 5 H15.5 A2 2 0 0 1 17.4 6.4 L19 11 M5 11 H19 A2 2 0 0 1 21 13 V17 H3 V13"
            + " A2 2 0 0 1 5 11 Z M5.5 17 V19 M18.5 17 V19 M6.5 14 H8.5 M15.5 14 H17.5"),
    CONTROLS("M3 6 H10.5 M15.5 6 H21 M3 12 H6.5 M11.5 12 H21 M3 18 H12.5 M17.5 18 H21"
            + " M15.5 6 A2.5 2.5 0 1 1 10.5 6 A2.5 2.5 0 1 1 15.5 6 Z M11.5 12 A2.5 2.5 0 1 1 6.5 12 A2.5 2.5 0 1 1 11.5 12 Z"
            + " M17.5 18 A2.5 2.5 0 1 1 12.5 18 A2.5 2.5 0 1 1 17.5 18 Z"),
    SEAT_HEAT("M5.5 4 L7.7 13.6 A1.8 1.8 0 0 0 9.5 15 H18.5 M9 19.5 H18.5"
            + " M12 3.5 C10.8 5 13.2 6.5 12 8 C10.8 9.5 13.2 10.6 12 12 M16.5 3.5 C15.3 5 17.7 6.5 16.5 8 C15.3 9.5 17.7 10.6 16.5 12"),
    /** The comfort tab: a heating radiator with warmth rising from it. */
    COMFORT("M5.5 11.5 H18.5 A2 2 0 0 1 20.5 13.5 V18 A2 2 0 0 1 18.5 20 H5.5 A2 2 0 0 1 3.5 18 V13.5 A2 2 0 0 1 5.5 11.5 Z"
            + " M9.2 11.5 V20 M14.8 11.5 V20 M6.4 20 V21.8 M17.6 20 V21.8"
            + " M6.4 8.6 C5 6.9 7.8 5 6.4 3.2 M12 8.6 C10.6 6.9 13.4 5 12 3.2 M17.6 8.6 C16.2 6.9 19 5 17.6 3.2"),
    SEAT("M6.5 3.5 L8.7 13.6 A1.8 1.8 0 0 0 10.5 15 H18.5 M10 19.5 H18.5 M6.5 3.5 C8.5 3 10 3.6 10.3 5.4 L11.6 11.5"),
    /** The video tab: a screen with the play mark. */
    VIDEO("M4 5 H20 A1.5 1.5 0 0 1 21.5 6.5 V17.5 A1.5 1.5 0 0 1 20 19 H4 A1.5 1.5 0 0 1 2.5 17.5 V6.5 A1.5 1.5 0 0 1 4 5 Z",
            "M10.2 9.2 V14.8 L15 12 Z"),

    // Header and player
    SETTINGS("M9.99 4.88 L10.42 2.53 L13.58 2.53 L14.01 4.88 L15.62 5.54 L17.58 4.19 L19.81 6.42 L18.46 8.38"
            + " L19.12 9.99 L21.47 10.42 L21.47 13.58 L19.12 14.01 L18.46 15.62 L19.81 17.58 L17.58 19.81 L15.62 18.46"
            + " L14.01 19.12 L13.58 21.47 L10.42 21.47 L9.99 19.12 L8.38 18.46 L6.42 19.81 L4.19 17.58 L5.54 15.62"
            + " L4.88 14.01 L2.53 13.58 L2.53 10.42 L4.88 9.99 L5.54 8.38 L4.19 6.42 L6.42 4.19 L8.38 5.54 Z"
            + " M12 8.8 A3.2 3.2 0 1 0 12 15.2 A3.2 3.2 0 1 0 12 8.8 Z"),
    PULSE("M2.5 12 H6.5 L9.5 4.5 L14.5 19.5 L17.5 12 H21.5"),
    CHEVRON("M9 5.5 L15.5 12 L9 18.5"),
    BLUETOOTH("M6.5 7.5 L17 16.5 L12 21.5 V2.5 L17 7.5 L6.5 16.5"),
    MUSIC("M9 18 V5.5 L20 3.5 V16 M9 18 A3 3 0 1 1 3 18 A3 3 0 1 1 9 18 Z M20 16 A3 3 0 1 1 14 16 A3 3 0 1 1 20 16 Z"),
    PREVIOUS("M5.5 5 V19", "M19 5.2 V18.8 L8.8 12 Z"),
    NEXT("M18.5 5 V19", "M5 5.2 V18.8 L15.2 12 Z"),
    PLAY(null, "M8.2 5 V19 L19.2 12 Z"),
    PAUSE(null, "M7.2 5.5 H9.8 V18.5 H7.2 Z M14.2 5.5 H16.8 V18.5 H14.2 Z"),
    PLUS("M12 5 V19 M5 12 H19"),
    CLOSE("M6 6 L18 18 M18 6 L6 18"),
    EXTERNAL("M14 4.5 H19.5 V10 M19.5 4.5 L11 13 M18 14 V18 A1.5 1.5 0 0 1 16.5 19.5 H6 A1.5 1.5 0 0 1 4.5 18 V7.5"
            + " A1.5 1.5 0 0 1 6 6 H10"),

    // Drive modes, alerts and energy
    LEAF("M4.5 19.5 C3.8 10.5 9.5 5 19.5 4.5 C20 14.5 14 20.2 4.5 19.5 Z M4.5 19.5 L12.5 11.5"),
    GAUGE("M5 17.5 A9 9 0 1 1 19 17.5 M12 12.5 L16 7.5 M12 12.5 A0.6 0.6 0 1 0 12.01 12.5 Z M3.2 12 H4.6 M19.4 12 H20.8"),
    HEAT("M7 20 C9 17 5 15 7 12 C9 9 5 7 7 4 M12 20 C14 17 10 15 12 12 C14 9 10 7 12 4 M17 20 C19 17 15 15 17 12 C19 9 15 7 17 4"),
    FUEL("M12 3 C9.5 6.3 6 10.6 6 14.5 A6 6 0 0 0 18 14.5 C18 10.6 14.5 6.3 12 3 Z M9.5 15 A2.6 2.6 0 0 0 12 17.5"),
    WARNING("M12 4 L21.3 19.5 H2.7 Z M12 10 V14 M12 17 V17.1"),
    CHECK("M5 12.5 L10 17.5 L19 7"),
    BOLT("M13 2.5 L5 13.5 H11.5 L10.5 21.5 L19 10.5 H12.3 Z"),
    PLUG("M9 3 V8 M15 3 V8 M6 8 H18 V11.5 A6 6 0 0 1 6 11.5 Z M12 17.5 V21.5"),
    THERMOMETER("M10 13.6 V5 A2 2 0 0 1 14 5 V13.6 A4.2 4.2 0 1 1 10 13.6 Z M12 9 V15.5"),
    SNOW("M12 3 V21 M4.2 7.5 L19.8 16.5 M19.8 7.5 L4.2 16.5 M9.5 4.5 L12 7 L14.5 4.5 M9.5 19.5 L12 17 L14.5 19.5"),

    // Body
    SUNROOF("M2.5 17 V14.5 A1.6 1.6 0 0 1 3.8 13 L6.3 12.4 L8.8 9.3 A1.6 1.6 0 0 1 10 8.7 H15 A1.6 1.6 0 0 1 16.3 9.4 L18.5 12.4"
            + " L20.3 12.9 A1.6 1.6 0 0 1 21.5 14.5 V17 H19.6 M9 17 H15 M2.5 17 H4.4 M9 17 A2.3 2.3 0 1 1 4.4 17 A2.3 2.3 0 1 1 9 17 Z"
            + " M19.6 17 A2.3 2.3 0 1 1 15 17 A2.3 2.3 0 1 1 19.6 17 Z M10 6 L15.5 3.6"),
    DEFOG("M3.5 8 C8.5 5.3 15.5 5.3 20.5 8 L18.8 18.5 H5.2 Z M8.5 16 C9.6 14.6 7.4 13.4 8.5 12 C9.6 10.6 7.4 9.9 8.5 8.5"
            + " M12 16 C13.1 14.6 10.9 13.4 12 12 C13.1 10.6 10.9 9.9 12 8.5 M15.5 16 C16.6 14.6 14.4 13.4 15.5 12 C16.6 10.6 14.4 9.9 15.5 8.5"),
    DOOR("M4.5 20 V11.5 L11 4 H19.5 V20 Z M4.5 11.5 H19.5 M15 14.5 H17"),
    LOW_BEAM("M13.5 5 C18.5 5 21 8.3 21 12 C21 15.7 18.5 19 13.5 19 C12.3 17 11.8 14.6 11.8 12 C11.8 9.4 12.3 7 13.5 5 Z"
            + " M8.5 7 L3 9 M8.5 11 L3 13 M8.5 15 L3 17"),
    HIGH_BEAM("M13.5 5 C18.5 5 21 8.3 21 12 C21 15.7 18.5 19 13.5 19 C12.3 17 11.8 14.6 11.8 12 C11.8 9.4 12.3 7 13.5 5 Z"
            + " M8.5 6.5 H3 M8.5 10.2 H3 M8.5 13.8 H3 M8.5 17.5 H3"),
    POSITION_LIGHTS("M9.5 8 C7 8 5.8 9.9 5.8 12 C5.8 14.1 7 16 9.5 16 Z M14.5 8 C17 8 18.2 9.9 18.2 12 C18.2 14.1 17 16 14.5 16 Z"
            + " M3.3 9.3 L2 8.6 M3 12 H1.5 M3.3 14.7 L2 15.4 M20.7 9.3 L22 8.6 M21 12 H22.5 M20.7 14.7 L22 15.4"),

    // Quick controls and comfort
    BRIGHTNESS("M12 8 A4 4 0 1 0 12 16 A4 4 0 1 0 12 8 Z M18.6 12 L21.4 12 M16.67 16.67 L18.65 18.65 M12 18.6 L12 21.4"
            + " M7.33 16.67 L5.35 18.65 M5.4 12 L2.6 12 M7.33 7.33 L5.35 5.35 M12 5.4 L12 2.6 M16.67 7.33 L18.65 5.35"),
    SCREENSAVER("M4 4 H20 A1.5 1.5 0 0 1 21.5 5.5 V14.5 A1.5 1.5 0 0 1 20 16 H4 A1.5 1.5 0 0 1 2.5 14.5 V5.5 A1.5 1.5 0 0 1 4 4 Z"
            + " M8 20 H16 M12 16 V20 M13 7 A3.4 3.4 0 1 0 15.4 12.2 A2.9 2.9 0 0 1 13 7 Z"),
    AUTO_HOLD("M12 5.5 A6.5 6.5 0 1 0 12 18.5 A6.5 6.5 0 1 0 12 5.5 Z M9.6 15 L12 9 L14.4 15 M10.4 13 H13.6"
            + " M4.4 6 A9.6 9.6 0 0 0 4.4 18 M19.6 6 A9.6 9.6 0 0 1 19.6 18"),
    CREEP("M3 13 V11 A1.5 1.5 0 0 1 4.3 9.5 L6.3 9.2 L8.6 5.8 A1.6 1.6 0 0 1 9.9 5 H14.2 A1.6 1.6 0 0 1 15.5 5.7 L18 9.2 L19.8 9.6"
            + " A1.5 1.5 0 0 1 21 11 V13 H19.3 M9.3 13 H14.7 M3 13 H4.7 M9.3 13 A2.3 2.3 0 1 1 4.7 13 A2.3 2.3 0 1 1 9.3 13 Z"
            + " M19.3 13 A2.3 2.3 0 1 1 14.7 13 A2.3 2.3 0 1 1 19.3 13 Z M4 19.5 H19.5 M16.8 17 L19.5 19.5 L16.8 22"),
    HILL_DESCENT("M2 10.4 L22 20.6 M5.02 9.56 L6.02 7.6 L8.61 8.24 L12.2 6.48 L16.83 8.84 L17.69 12.88 L19.74 14.59 L18.74 16.55"
            + " M10.01 11.46 A1.7 1.7 0 1 1 6.61 11.46 A1.7 1.7 0 1 1 10.01 11.46 Z M17.14 15.09 A1.7 1.7 0 1 1 13.74 15.09"
            + " A1.7 1.7 0 1 1 17.14 15.09 Z"),
    HANDLES("M3 9 H21 M3 20 H21 M7 12.5 H17 A2 2 0 0 1 17 16.5 H7 A2 2 0 0 1 7 12.5 Z M12 6.5 V2.5 M9.8 4.5 L12 2.5 L14.2 4.5"),
    STEERING("M12 3 A9 9 0 1 0 12 21 A9 9 0 1 0 12 3 Z M12 10 A2 2 0 1 0 12 14 A2 2 0 1 0 12 10 Z"
            + " M3.3 10 L10.1 11.4 M20.7 10 L13.9 11.4 M12 14 V21"),
    STABILITY("M5.5 9.5 L6.8 5.6 A1.6 1.6 0 0 1 8.3 4.5 H15.7 A1.6 1.6 0 0 1 17.2 5.6 L18.5 9.5 M5.5 9.5 H18.5 A1.5 1.5 0 0 1 20 11"
            + " V14 H4 V11 A1.5 1.5 0 0 1 5.5 9.5 Z M7 17 C5.2 18.4 8.8 19.4 7 21 M17 17 C15.2 18.4 18.8 19.4 17 21"),
    SPEAKER("M4 9.5 H7.2 L12 5.5 V18.5 L7.2 14.5 H4 Z M15.5 9 A4.2 4.2 0 0 1 15.5 15 M18 6.3 A8 8 0 0 1 18 17.7"),
    BOOKMARK("M7 4 H17 V20 L12 16 L7 20 Z"),
    POWER("M12 3 V11 M7.2 6.2 A8 8 0 1 0 16.8 6.2"),
    REPEAT("M4 12 A8 8 0 0 1 18.3 7.2 M18.5 3.2 V7.4 H14.3 M20 12 A8 8 0 0 1 5.7 16.8 M5.5 20.8 V16.6 H9.7"),

    // Settings menu
    ROUTE("M8 18 H14.5 A3 3 0 0 0 14.5 12 H9.5 A3 3 0 0 1 9.5 6 H16 M8 18 A2 2 0 1 1 4 18 A2 2 0 1 1 8 18 Z"
            + " M20 6 A2 2 0 1 1 16 6 A2 2 0 1 1 20 6 Z"),
    CHART("M4 4 V20 H20 M8 15.5 L12 10.5 L15 13.5 L20 7"),
    BELL("M6 16 V11 A6 6 0 0 1 18 11 V16 L20 18.5 H4 Z M10 21.5 H14"),
    AUTOPLAY("M12 3 A9 9 0 1 0 12 21 A9 9 0 1 0 12 3 Z M10 8.4 V15.6 L16 12 Z"),
    SIGNAL("M5 20 V17 M10 20 V13 M15 20 V9 M20 20 V4.5"),
    TERMINAL("M4 5 H20 A1.5 1.5 0 0 1 21.5 6.5 V17.5 A1.5 1.5 0 0 1 20 19 H4 A1.5 1.5 0 0 1 2.5 17.5 V6.5 A1.5 1.5 0 0 1 4 5 Z"
            + " M6.5 9.5 L9.5 12 L6.5 14.5 M12 14.5 H16.5"),
    CLOCK("M12 3 A9 9 0 1 0 12 21 A9 9 0 1 0 12 3 Z M12 7 V12 L15.5 14"),
    INSET("M5 3 H19 A1.5 1.5 0 0 1 20.5 4.5 V19.5 A1.5 1.5 0 0 1 19 21 H5 A1.5 1.5 0 0 1 3.5 19.5 V4.5 A1.5 1.5 0 0 1 5 3 Z"
            + " M3.5 16 H20.5 M12 12.5 V7 M9.5 9.5 L12 7 L14.5 9.5"),
    HOME("M4 11 L12 4 L20 11 V19 A1 1 0 0 1 19 20 H15 V14 H9 V20 H5 A1 1 0 0 1 4 19 Z"),
    THEME("M12 3 A9 9 0 1 0 12 21 A9 9 0 1 0 12 3 Z", "M12 3 A9 9 0 0 1 12 21 Z"),
    HELP("M12 3 A9 9 0 1 0 12 21 A9 9 0 1 0 12 3 Z M9.5 9.5 A2.5 2.5 0 1 1 12 12 V13.5 M12 16.9 V17"),
    /** A globe: the language of the interface. */
    GLOBE("M12 3 A9 9 0 1 0 12 21 A9 9 0 1 0 12 3 Z M3 12 H21 M12 3 C8.4 6.6 8.4 17.4 12 21 M12 3 C15.6 6.6 15.6 17.4 12 21"),
    MAP("M9 4.5 L3.5 6.5 V19.5 L9 17.5 L15 19.5 L20.5 17.5 V4.5 L15 6.5 Z M9 4.5 V17.5 M15 6.5 V19.5"),
    /** The row of shortcuts at the bottom of the screen. */
    APPS("M5 3 H19 A1.5 1.5 0 0 1 20.5 4.5 V19.5 A1.5 1.5 0 0 1 19 21 H5 A1.5 1.5 0 0 1 3.5 19.5 V4.5 A1.5 1.5 0 0 1 5 3 Z"
            + " M3.5 14.5 H20.5 M7.5 17.7 V17.8 M12 17.7 V17.8 M16.5 17.7 V17.8"),

    // Toolbar of the video tab
    BACK("M19.5 12 H4.5 M10.5 6 L4.5 12 L10.5 18"),
    RELOAD("M19.5 12 A7.5 7.5 0 1 1 17.3 6.7 M17.6 2.8 V7 H13.4"),
    /** Turn the screen: a wide screen between the two arrows of a turn. */
    ROTATE("M7.5 8.5 H16.5 A1.5 1.5 0 0 1 18 10 V14 A1.5 1.5 0 0 1 16.5 15.5 H7.5 A1.5 1.5 0 0 1 6 14 V10 A1.5 1.5 0 0 1 7.5 8.5 Z"
            + " M13.6 3.1 A9 9 0 0 1 20.2 8.2 M21 5.3 L20.2 8.2 L17.5 6.9"
            + " M10.4 20.9 A9 9 0 0 1 3.8 15.8 M3 18.7 L3.8 15.8 L6.5 17.1");

    private final String outline, solid;
    private Path outlinePath, solidPath;

    Icon(String outline) { this(outline, null); }

    Icon(String outline, String solid) {
        this.outline = outline;
        this.solid = solid;
    }

    /** Draws the icon centred on (cx, cy) inside a square of the given size. */
    void draw(Canvas canvas, Paint paint, float cx, float cy, float size, int color) {
        draw(canvas, paint, cx, cy, size, color, 1f);
    }

    void draw(Canvas canvas, Paint paint, float cx, float cy, float size, int color, float weight) {
        if (size <= 0) return;
        if (outline != null && outlinePath == null) outlinePath = parse(outline);
        if (solid != null && solidPath == null) solidPath = parse(solid);
        // Larger icons get a slightly lighter line, so a 24 px and a 64 px icon look like one family.
        float strokePx = (2f + Math.max(0, size - 24) * .035f) * weight;
        float unit = size / 24f;
        canvas.save();
        canvas.translate(cx - size / 2, cy - size / 2);
        canvas.scale(unit, unit);
        paint.setShader(null);
        paint.setColor(color);
        paint.setStrokeWidth(strokePx / unit);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        if (solidPath != null) {
            paint.setStyle(Paint.Style.FILL);
            canvas.drawPath(solidPath, paint);
            // The same outline rounds the corners of a solid part.
            paint.setStyle(Paint.Style.STROKE);
            canvas.drawPath(solidPath, paint);
        }
        if (outlinePath != null) {
            paint.setStyle(Paint.Style.STROKE);
            canvas.drawPath(outlinePath, paint);
        }
        paint.setStyle(Paint.Style.FILL);
        canvas.restore();
    }

    /** Minimal SVG path reader: M L H V C Q A Z in absolute and relative form. */
    static Path parse(String data) {
        Path path = new Path();
        int length = data.length();
        int[] at = {0};
        char command = 'M';
        float x = 0, y = 0, startX = 0, startY = 0;
        while (true) {
            skip(data, at);
            if (at[0] >= length) break;
            char next = data.charAt(at[0]);
            if (Character.isLetter(next)) {
                command = next;
                at[0]++;
                if (command == 'Z' || command == 'z') {
                    path.close();
                    x = startX;
                    y = startY;
                    continue;
                }
            }
            boolean relative = Character.isLowerCase(command);
            float ox = relative ? x : 0, oy = relative ? y : 0;
            switch (Character.toUpperCase(command)) {
                case 'M':
                    x = ox + number(data, at);
                    y = oy + number(data, at);
                    path.moveTo(x, y);
                    startX = x;
                    startY = y;
                    command = relative ? 'l' : 'L';
                    break;
                case 'L':
                    x = ox + number(data, at);
                    y = oy + number(data, at);
                    path.lineTo(x, y);
                    break;
                case 'H':
                    x = ox + number(data, at);
                    path.lineTo(x, y);
                    break;
                case 'V':
                    y = oy + number(data, at);
                    path.lineTo(x, y);
                    break;
                case 'C': {
                    float x1 = ox + number(data, at), y1 = oy + number(data, at);
                    float x2 = ox + number(data, at), y2 = oy + number(data, at);
                    x = ox + number(data, at);
                    y = oy + number(data, at);
                    path.cubicTo(x1, y1, x2, y2, x, y);
                    break;
                }
                case 'Q': {
                    float x1 = ox + number(data, at), y1 = oy + number(data, at);
                    x = ox + number(data, at);
                    y = oy + number(data, at);
                    path.quadTo(x1, y1, x, y);
                    break;
                }
                case 'A': {
                    float rx = number(data, at), ry = number(data, at), rotation = number(data, at);
                    boolean large = number(data, at) != 0, sweep = number(data, at) != 0;
                    float ex = ox + number(data, at), ey = oy + number(data, at);
                    arc(path, x, y, rx, ry, rotation, large, sweep, ex, ey);
                    x = ex;
                    y = ey;
                    break;
                }
                default:
                    throw new IllegalArgumentException("Unsupported path command " + command);
            }
        }
        return path;
    }

    private static void skip(String data, int[] at) {
        while (at[0] < data.length()) {
            char c = data.charAt(at[0]);
            if (c == ' ' || c == ',' || c == '\n') at[0]++;
            else break;
        }
    }

    private static float number(String data, int[] at) {
        skip(data, at);
        int start = at[0], length = data.length();
        if (at[0] < length && (data.charAt(at[0]) == '-' || data.charAt(at[0]) == '+')) at[0]++;
        while (at[0] < length) {
            char c = data.charAt(at[0]);
            if (c >= '0' && c <= '9' || c == '.') at[0]++;
            else break;
        }
        return Float.parseFloat(data.substring(start, at[0]));
    }

    /** Endpoint arc converted to cubic segments of at most a quarter turn. */
    private static void arc(Path path, float x0, float y0, float rx, float ry, float degrees,
                            boolean large, boolean sweep, float x, float y) {
        if (rx == 0 || ry == 0 || x0 == x && y0 == y) {
            path.lineTo(x, y);
            return;
        }
        double phi = Math.toRadians(degrees), cos = Math.cos(phi), sin = Math.sin(phi);
        double dx = (x0 - x) / 2.0, dy = (y0 - y) / 2.0;
        double px = cos * dx + sin * dy, py = -sin * dx + cos * dy;
        double rX = Math.abs(rx), rY = Math.abs(ry);
        double lambda = px * px / (rX * rX) + py * py / (rY * rY);
        if (lambda > 1) {
            double scale = Math.sqrt(lambda);
            rX *= scale;
            rY *= scale;
        }
        double numerator = rX * rX * rY * rY - rX * rX * py * py - rY * rY * px * px;
        double denominator = rX * rX * py * py + rY * rY * px * px;
        double factor = denominator == 0 ? 0 : Math.sqrt(Math.max(0, numerator / denominator));
        if (large == sweep) factor = -factor;
        double cxp = factor * rX * py / rY, cyp = -factor * rY * px / rX;
        double cx = cos * cxp - sin * cyp + (x0 + x) / 2.0, cy = sin * cxp + cos * cyp + (y0 + y) / 2.0;
        double start = Math.atan2((py - cyp) / rY, (px - cxp) / rX);
        double end = Math.atan2((-py - cyp) / rY, (-px - cxp) / rX);
        double delta = end - start;
        if (sweep && delta < 0) delta += 2 * Math.PI;
        else if (!sweep && delta > 0) delta -= 2 * Math.PI;
        int segments = (int) Math.ceil(Math.abs(delta) / (Math.PI / 2) - 1e-6);
        double step = delta / segments, handle = 4.0 / 3.0 * Math.tan(step / 4);
        double angle = start;
        for (int i = 0; i < segments; i++) {
            double next = angle + step;
            double c1 = Math.cos(angle), s1 = Math.sin(angle), c2 = Math.cos(next), s2 = Math.sin(next);
            double ax = c1 - handle * s1, ay = s1 + handle * c1;
            double bx = c2 + handle * s2, by = s2 - handle * c2;
            path.cubicTo(
                    (float) (cx + rX * (cos * ax) - rY * (sin * ay)), (float) (cy + rX * (sin * ax) + rY * (cos * ay)),
                    (float) (cx + rX * (cos * bx) - rY * (sin * by)), (float) (cy + rX * (sin * bx) + rY * (cos * by)),
                    (float) (cx + rX * (cos * c2) - rY * (sin * s2)), (float) (cy + rX * (sin * c2) + rY * (cos * s2)));
            angle = next;
        }
    }
}
