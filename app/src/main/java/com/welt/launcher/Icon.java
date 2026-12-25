package com.welt.launcher;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;

import java.util.HashMap;

/**
 * Two-tone icons of the second edition. Every icon is drawn on a 24-unit grid from up to three layers of one
 * colour: a soft tone that fills the body, a line with round caps, joins and corners, and a solid part for the
 * detail that matters (the play mark, the charge, the wheels).
 * Path data uses the SVG path syntax. An icon becomes a picture once for every size it is shown at.
 */
enum Icon {
    // Tabs
    NAVIGATION("M5.1 11.87 A1.5 1.5 0 0 1 4.93 9.04 L17.78 3.74 A1.9 1.9 0 0 1 20.26 6.22 L14.96 19.07"
            + " A1.5 1.5 0 0 1 12.13 18.9 L10.78 14.05 A1.2 1.2 0 0 0 9.95 13.22 Z", null, Icon.BODY),
    TRIP("M8.3 4 L4 20 M15.7 4 L20 20 M12 4.8 V6.4 M12 10.9 V13.3 M12 17.8 V20", null,
            "M8.3 4 L15.7 4 L20 20 L4 20 Z"),
    BATTERY("M5.5 6.8 H16.1 A3.2 3.2 0 0 1 19.3 10 V14 A3.2 3.2 0 0 1 16.1 17.2 H5.5 A3.2 3.2 0 0 1"
            + " 2.3 14 V10 A3.2 3.2 0 0 1 5.5 6.8 Z M22 10.6 V13.4",
            "M6.2 10.1 H10.6 A0.6 0.6 0 0 1 11.2 10.7 V13.3 A0.6 0.6 0 0 1 10.6 13.9 H6.2 A0.6 0.6 0 0 1 5.6"
            + " 13.3 V10.7 A0.6 0.6 0 0 1 6.2 10.1 Z", Icon.BODY),
    BATTERY_CHARGING("M5.5 6.8 H16.1 A3.2 3.2 0 0 1 19.3 10 V14 A3.2 3.2 0 0 1 16.1 17.2 H5.5 A3.2 3.2"
            + " 0 0 1 2.3 14 V10 A3.2 3.2 0 0 1 5.5 6.8 Z M22 10.6 V13.4",
            "M11.43 9.52 A0.2 0.2 0 0 0 11.09 9.33 L8.32 12.26 A0.2 0.2 0 0 0 8.46 12.6 L10.35 12.6 A0.2 0.2"
            + " 0 0 1 10.54 12.84 L10.17 14.48 A0.2 0.2 0 0 0 10.51 14.67 L13.28 11.74 A0.2 0.2 0 0 0 13.14"
            + " 11.4 L11.25 11.4 A0.2 0.2 0 0 1 11.06 11.16 Z", Icon.BODY),
    TIRE("M12 2.8 A9.2 9.2 0 1 1 12 21.2 A9.2 9.2 0 1 1 12 2.8 Z M12 6.8 A5.2 5.2 0 1 1 12 17.2 A5.2"
            + " 5.2 0 1 1 12 6.8 Z M12 10.6 L12 6.8 M13.33 11.57 L16.95 10.39 M12.82 13.13 L15.06 16.21 M11.18"
            + " 13.13 L8.94 16.21 M10.67 11.57 L7.05 10.39",
            "M12 11.3 A0.7 0.7 0 1 1 12 12.7 A0.7 0.7 0 1 1 12 11.3 Z",
            "M12 2.8 A9.2 9.2 0 1 1 12 21.2 A9.2 9.2 0 1 1 12 2.8 Z M12 6.8 A5.2 5.2 0 1 0 12 17.2 A5.2 5.2 0"
            + " 1 0 12 6.8 Z"),
    CAR("M5.4 10.6 L6.7 7 A3.2 3.2 0 0 1 9.7 4.8 H14.3 A3.2 3.2 0 0 1 17.3 7 L18.6 10.6 M6.2 10.6"
            + " H17.8 A3.2 3.2 0 0 1 21 13.8 V16.2 A1.8 1.8 0 0 1 19.2 18 H4.8 A1.8 1.8 0 0 1 3 16.2 V13.8 A3.2"
            + " 3.2 0 0 1 6.2 10.6 Z M5.8 18 V19.6 M18.2 18 V19.6 M6.8 14.3 H8.3 M15.7 14.3 H17.2", null,
            "M6.2 10.6 H17.8 A3.2 3.2 0 0 1 21 13.8 V16.2 A1.8 1.8 0 0 1 19.2 18 H4.8 A1.8 1.8 0 0 1 3 16.2"
            + " V13.8 A3.2 3.2 0 0 1 6.2 10.6 Z"),
    /** Two switches, one on and one off, like the tiles of the tab. */
    CONTROLS("M6 3.6 H18 A3.6 3.6 0 0 1 21.6 7.2 A3.6 3.6 0 0 1 18 10.8 H6 A3.6 3.6 0 0 1 2.4 7.2 A3.6"
            + " 3.6 0 0 1 6 3.6 Z M6 13.2 H18 A3.6 3.6 0 0 1 21.6 16.8 A3.6 3.6 0 0 1 18 20.4 H6 A3.6 3.6 0 0 1"
            + " 2.4 16.8 A3.6 3.6 0 0 1 6 13.2 Z M6.2 15.9 A0.9 0.9 0 1 1 6.2 17.7 A0.9 0.9 0 1 1 6.2 15.9 Z",
            "M17.8 6.3 A0.9 0.9 0 1 1 17.8 8.1 A0.9 0.9 0 1 1 17.8 6.3 Z", Icon.BODY),
    SEAT_HEAT("M4.61 7.11 A1.7 1.7 0 0 1 5.92 5.05 L6.51 4.93 A1.7 1.7 0 0 1 8.5 6.17 L10.07 12.3 A1.2"
            + " 1.2 0 0 0 11.23 13.2 L17.2 13.2 A2.2 2.2 0 0 1 19.4 15.4 L19.4 15.6 A2.2 2.2 0 0 1 17.2 17.8"
            + " L9.09 17.8 A2.4 2.4 0 0 1 6.76 15.96 Z M9.4 21.2 H17.6 M13.2 2.8 C10.6 5.07 15.8 7.33 13.2 9.6"
            + " M17.6 2.8 C15 5.07 20.2 7.33 17.6 9.6", null, Icon.BODY),
    /** The comfort tab: a heating radiator with warmth rising from it. */
    COMFORT("M5.8 10.8 H18.2 A2.8 2.8 0 0 1 21 13.6 V16.8 A2.8 2.8 0 0 1 18.2 19.6 H5.8 A2.8 2.8 0 0 1"
            + " 3 16.8 V13.6 A2.8 2.8 0 0 1 5.8 10.8 Z M9 10.8 V19.6 M15 10.8 V19.6 M6.4 19.6 V21.4 M17.6 19.6"
            + " V21.4 M6 2.4 C3.6 4.2 8.4 6 6 7.8 M12 2.4 C9.6 4.2 14.4 6 12 7.8 M18 2.4 C15.6 4.2 20.4 6 18"
            + " 7.8", null, Icon.BODY),
    SEAT("M4.61 7.11 A1.7 1.7 0 0 1 5.92 5.05 L6.51 4.93 A1.7 1.7 0 0 1 8.5 6.17 L10.07 12.3 A1.2 1.2"
            + " 0 0 0 11.23 13.2 L17.2 13.2 A2.2 2.2 0 0 1 19.4 15.4 L19.4 15.6 A2.2 2.2 0 0 1 17.2 17.8 L9.09"
            + " 17.8 A2.4 2.4 0 0 1 6.76 15.96 Z M9.4 21.2 H17.6", null, Icon.BODY),
    /** The video tab: a screen with the play mark. */
    VIDEO("M5.8 4.4 H18.2 A3.4 3.4 0 0 1 21.6 7.8 V16.2 A3.4 3.4 0 0 1 18.2 19.6 H5.8 A3.4 3.4 0 0 1"
            + " 2.4 16.2 V7.8 A3.4 3.4 0 0 1 5.8 4.4 Z",
            "M10.2 9.85 A0.5 0.5 0 0 1 10.94 9.41 L14.81 11.56 A0.5 0.5 0 0 1 14.81 12.44 L10.94 14.59 A0.5"
            + " 0.5 0 0 1 10.2 14.15 Z", Icon.BODY),

    // Header and player
    SETTINGS("M9.77 5.33 A1.1 1.1 0 0 0 10.44 4.48 L10.6 3.41 A1.1 1.1 0 0 1 11.69 2.48 L12.31 2.48"
            + " A1.1 1.1 0 0 1 13.4 3.41 L13.56 4.48 A1.1 1.1 0 0 0 14.23 5.33 L15.14 5.71 A1.1 1.1 0 0 0 16.21"
            + " 5.58 L17.08 4.94 A1.1 1.1 0 0 1 18.51 5.05 L18.95 5.49 A1.1 1.1 0 0 1 19.06 6.92 L18.42 7.79"
            + " A1.1 1.1 0 0 0 18.29 8.86 L18.67 9.77 A1.1 1.1 0 0 0 19.52 10.44 L20.59 10.6 A1.1 1.1 0 0 1"
            + " 21.52 11.69 L21.52 12.31 A1.1 1.1 0 0 1 20.59 13.4 L19.52 13.56 A1.1 1.1 0 0 0 18.67 14.23"
            + " L18.29 15.14 A1.1 1.1 0 0 0 18.42 16.21 L19.06 17.08 A1.1 1.1 0 0 1 18.95 18.51 L18.51 18.95"
            + " A1.1 1.1 0 0 1 17.08 19.06 L16.21 18.42 A1.1 1.1 0 0 0 15.14 18.29 L14.23 18.67 A1.1 1.1 0 0 0"
            + " 13.56 19.52 L13.4 20.59 A1.1 1.1 0 0 1 12.31 21.52 L11.69 21.52 A1.1 1.1 0 0 1 10.6 20.59"
            + " L10.44 19.52 A1.1 1.1 0 0 0 9.77 18.67 L8.86 18.29 A1.1 1.1 0 0 0 7.79 18.42 L6.92 19.06 A1.1"
            + " 1.1 0 0 1 5.49 18.95 L5.05 18.51 A1.1 1.1 0 0 1 4.94 17.08 L5.58 16.21 A1.1 1.1 0 0 0 5.71"
            + " 15.14 L5.33 14.23 A1.1 1.1 0 0 0 4.48 13.56 L3.41 13.4 A1.1 1.1 0 0 1 2.48 12.31 L2.48 11.69"
            + " A1.1 1.1 0 0 1 3.41 10.6 L4.48 10.44 A1.1 1.1 0 0 0 5.33 9.77 L5.71 8.86 A1.1 1.1 0 0 0 5.58"
            + " 7.79 L4.94 6.92 A1.1 1.1 0 0 1 5.05 5.49 L5.49 5.05 A1.1 1.1 0 0 1 6.92 4.94 L7.79 5.58 A1.1"
            + " 1.1 0 0 0 8.86 5.71 Z M12 9 A3 3 0 1 1 12 15 A3 3 0 1 1 12 9 Z", null,
            "M9.77 5.33 A1.1 1.1 0 0 0 10.44 4.48 L10.6 3.41 A1.1 1.1 0 0 1 11.69 2.48 L12.31 2.48 A1.1 1.1 0"
            + " 0 1 13.4 3.41 L13.56 4.48 A1.1 1.1 0 0 0 14.23 5.33 L15.14 5.71 A1.1 1.1 0 0 0 16.21 5.58"
            + " L17.08 4.94 A1.1 1.1 0 0 1 18.51 5.05 L18.95 5.49 A1.1 1.1 0 0 1 19.06 6.92 L18.42 7.79 A1.1"
            + " 1.1 0 0 0 18.29 8.86 L18.67 9.77 A1.1 1.1 0 0 0 19.52 10.44 L20.59 10.6 A1.1 1.1 0 0 1 21.52"
            + " 11.69 L21.52 12.31 A1.1 1.1 0 0 1 20.59 13.4 L19.52 13.56 A1.1 1.1 0 0 0 18.67 14.23 L18.29"
            + " 15.14 A1.1 1.1 0 0 0 18.42 16.21 L19.06 17.08 A1.1 1.1 0 0 1 18.95 18.51 L18.51 18.95 A1.1 1.1"
            + " 0 0 1 17.08 19.06 L16.21 18.42 A1.1 1.1 0 0 0 15.14 18.29 L14.23 18.67 A1.1 1.1 0 0 0 13.56"
            + " 19.52 L13.4 20.59 A1.1 1.1 0 0 1 12.31 21.52 L11.69 21.52 A1.1 1.1 0 0 1 10.6 20.59 L10.44"
            + " 19.52 A1.1 1.1 0 0 0 9.77 18.67 L8.86 18.29 A1.1 1.1 0 0 0 7.79 18.42 L6.92 19.06 A1.1 1.1 0 0"
            + " 1 5.49 18.95 L5.05 18.51 A1.1 1.1 0 0 1 4.94 17.08 L5.58 16.21 A1.1 1.1 0 0 0 5.71 15.14 L5.33"
            + " 14.23 A1.1 1.1 0 0 0 4.48 13.56 L3.41 13.4 A1.1 1.1 0 0 1 2.48 12.31 L2.48 11.69 A1.1 1.1 0 0 1"
            + " 3.41 10.6 L4.48 10.44 A1.1 1.1 0 0 0 5.33 9.77 L5.71 8.86 A1.1 1.1 0 0 0 5.58 7.79 L4.94 6.92"
            + " A1.1 1.1 0 0 1 5.05 5.49 L5.49 5.05 A1.1 1.1 0 0 1 6.92 4.94 L7.79 5.58 A1.1 1.1 0 0 0 8.86"
            + " 5.71 Z M12 9 A3 3 0 1 0 12 15 A3 3 0 1 0 12 9 Z"),
    /** Live readings: a trace that ends in its latest point. */
    PULSE("M2.2 12.6 L5.59 12.6 A0.9 0.9 0 0 0 6.42 12.03 L8.66 6.29 A0.7 0.7 0 0 1 9.99 6.34 L13.37"
            + " 17.52 A0.7 0.7 0 0 0 14.7 17.55 L16.19 13.21 A0.9 0.9 0 0 1 17.04 12.6 L17.8 12.6",
            "M21 11.9 A0.7 0.7 0 1 1 21 13.3 A0.7 0.7 0 1 1 21 11.9 Z"),
    CHEVRON("M9.2 5.6 L15.03 11.43 A0.8 0.8 0 0 1 15.03 12.57 L9.2 18.4"),
    BLUETOOTH("M6.4 7.6 L16.59 15.9 A0.7 0.7 0 0 1 16.63 16.95 L12.85 20.59 A0.5 0.5 0 0 1 12 20.23"
            + " L12 3.77 A0.5 0.5 0 0 1 12.85 3.41 L16.63 7.05 A0.7 0.7 0 0 1 16.59 8.1 L6.4 16.4"),
    MUSIC("M9.4 17.4 V7 A2 2 0 0 1 10.9 5.1 L17.9 3.2 A1.7 1.7 0 0 1 20 4.8 V15.2 M9.4 10.4 L20 7.7",
            "M6.9 15.9 A1.7 1.7 0 1 1 6.9 19.3 A1.7 1.7 0 1 1 6.9 15.9 Z M17.5 13.7 A1.7 1.7 0 1 1 17.5 17.1"
            + " A1.7 1.7 0 1 1 17.5 13.7 Z",
            "M9.4 7 A2 2 0 0 1 10.9 5.1 L17.9 3.2 A1.7 1.7 0 0 1 20 4.8 V7.7 L9.4 10.4 Z"),
    PREVIOUS("M5 5.4 V18.6",
            "M17.84 5.65 A1 1 0 0 1 19.4 6.48 L19.4 17.52 A1 1 0 0 1 17.84 18.35 L9.63 12.83 A1 1 0 0 1 9.63"
            + " 11.17 Z"),
    NEXT("M19 5.4 V18.6",
            "M4.6 6.48 A1 1 0 0 1 6.16 5.65 L14.37 11.17 A1 1 0 0 1 14.37 12.83 L6.16 18.35 A1 1 0 0 1 4.6"
            + " 17.52 Z"),
    PLAY(null,
            "M7.6 6.18 A1.2 1.2 0 0 1 9.44 5.17 L18.6 10.99 A1.2 1.2 0 0 1 18.6 13.01 L9.44 18.83 A1.2 1.2 0"
            + " 0 1 7.6 17.82 Z"),
    PAUSE(null,
            "M7.4 5 H8.2 A0.8 0.8 0 0 1 9 5.8 V18.2 A0.8 0.8 0 0 1 8.2 19 H7.4 A0.8 0.8 0 0 1 6.6 18.2 V5.8"
            + " A0.8 0.8 0 0 1 7.4 5 Z M15.8 5 H16.6 A0.8 0.8 0 0 1 17.4 5.8 V18.2 A0.8 0.8 0 0 1 16.6 19 H15.8"
            + " A0.8 0.8 0 0 1 15 18.2 V5.8 A0.8 0.8 0 0 1 15.8 5 Z"),
    PLUS("M12 5 V19 M5 12 H19"),
    CLOSE("M5.6 5.6 L18.4 18.4 M18.4 5.6 L5.6 18.4"),
    EXTERNAL("M14.6 3.6 H20.4 V9.4 M20 4 L11.8 12.2 M19 14 V17.2 A3.2 3.2 0 0 1 15.8 20.4 H6.8 A3.2"
            + " 3.2 0 0 1 3.6 17.2 V8.2 A3.2 3.2 0 0 1 6.8 5 H10", null,
            "M6.8 5 H15.8 A3.2 3.2 0 0 1 19 8.2 V17.2 A3.2 3.2 0 0 1 15.8 20.4 H6.8 A3.2 3.2 0 0 1 3.6 17.2"
            + " V8.2 A3.2 3.2 0 0 1 6.8 5 Z"),

    // Drive modes, alerts and energy
    LEAF("M5.4 18.6 C2.4 11.4 7.6 4.2 19.2 4 A1 1 0 0 1 20.2 5 C20.2 16 12.8 21.6 5.4 18.6 Z M3.4 20.8"
            + " L13 11", null, Icon.BODY),
    GAUGE("M4.75 18.66 A9.2 9.2 0 1 1 19.25 18.66 M12.6 12.2 L16.2 8.2",
            "M12 12 A1 1 0 1 1 12 14 A1 1 0 1 1 12 12 Z",
            "M4.75 18.66 A9.2 9.2 0 1 1 19.25 18.66 Z"),
    HEAT("M6 4.6 C2.6 7.07 9.4 9.53 6 12 C2.6 14.47 9.4 16.93 6 19.4 M12 3 C8.2 6 15.8 9 12 12 C8.2 15"
            + " 15.8 18 12 21 M18 4.6 C14.6 7.07 21.4 9.53 18 12 C14.6 14.47 21.4 16.93 18 19.4"),
    FUEL("M10.9 3.5 A1.5 1.5 0 0 1 13.1 3.5 C15.6 6.4 18.6 10.4 18.6 14.4 A6.6 6.6 0 0 1 5.4 14.4 C5.4"
            + " 10.4 8.4 6.4 10.9 3.5 Z M9 14.6 A3 3 0 0 0 11.8 17.6", null, Icon.BODY),
    WARNING("M9.76 6 A2.6 2.6 0 0 1 14.24 6 L20.29 16.28 A2.6 2.6 0 0 1 18.05 20.2 L5.95 20.2 A2.6 2.6"
            + " 0 0 1 3.71 16.28 Z M12 9 V13 M12 16.6 V16.7", null, Icon.BODY),
    CHECK("M12 2.8 A9.2 9.2 0 1 1 12 21.2 A9.2 9.2 0 1 1 12 2.8 Z M7.8 12.4 L10.43 14.85 A0.5 0.5 0 0"
            + " 0 11.14 14.82 L16.2 9.2", null, Icon.BODY),
    BOLT("M13.4 4.69 A0.9 0.9 0 0 0 11.8 4.06 L5.75 11.65 A1.2 1.2 0 0 0 6.69 13.6 L10.46 13.6 A0.5"
            + " 0.5 0 0 1 10.96 14.13 L10.6 19.31 A0.9 0.9 0 0 0 12.2 19.94 L18.25 12.35 A1.2 1.2 0 0 0 17.31"
            + " 10.4 L13.54 10.4 A0.5 0.5 0 0 1 13.04 9.87 Z", null, Icon.BODY),
    PLUG("M8.6 2.8 V7.4 M15.4 2.8 V7.4 M5 9.2 A1.6 1.6 0 0 1 6.6 7.6 L17.4 7.6 A1.6 1.6 0 0 1 19 9.2"
            + " L19 12.5 A4.9 4.9 0 0 1 14.1 17.4 L9.9 17.4 A4.9 4.9 0 0 1 5 12.5 Z M12 17.4 V21.4", null,
            "M5 9.2 A1.6 1.6 0 0 1 6.6 7.6 L17.4 7.6 A1.6 1.6 0 0 1 19 9.2 L19 12.5 A4.9 4.9 0 0 1 14.1 17.4"
            + " L9.9 17.4 A4.9 4.9 0 0 1 5 12.5 Z"),
    THERMOMETER("M9 13 V5.6 A3 3 0 0 1 15 5.6 V13 A5 5 0 1 1 9 13 Z M12 9 V15",
            "M12 16.1 A0.9 0.9 0 1 1 12 17.9 A0.9 0.9 0 1 1 12 16.1 Z", Icon.BODY),
    SNOW("M12 12 L12 2.8 M10.09 4.49 L12 6.4 L13.91 4.49 M12 12 L19.97 7.4 M17.55 6.59 L16.85 9.2"
            + " L19.46 9.9 M12 12 L19.97 16.6 M19.46 14.1 L16.85 14.8 L17.55 17.41 M12 12 L12 21.2 M13.91 19.51"
            + " L12 17.6 L10.09 19.51 M12 12 L4.03 16.6 M6.45 17.41 L7.15 14.8 L4.54 14.1 M12 12 L4.03 7.4"
            + " M4.54 9.9 L7.15 9.2 L6.45 6.59"),

    // Body
    /** The cabin with its roof panel raised. */
    SUNROOF("M4 18.6 L3.6 18.6 A1.2 1.2 0 0 1 2.4 17.4 L2.4 16.33 A2.22 2.22 0 0 1 4.2 14.15 L5.62"
            + " 13.87 A0.8 0.8 0 0 0 6.18 13.46 L7.73 10.49 A2.4 2.4 0 0 1 9.85 9.2 L13.59 9.2 A2.6 2.6 0 0 1"
            + " 15.77 10.38 L17.82 13.53 A0.8 0.8 0 0 0 18.32 13.87 L19.8 14.2 A2.3 2.3 0 0 1 21.6 16.44 L21.6"
            + " 17.4 A1.2 1.2 0 0 1 20.4 18.6 L20 18.6 M9.7 18.6 H14.3 M8.6 5 L15.4 2.4",
            "M6.9 17.5 A1.1 1.1 0 1 1 6.9 19.7 A1.1 1.1 0 1 1 6.9 17.5 Z M17.1 17.5 A1.1 1.1 0 1 1 17.1 19.7"
            + " A1.1 1.1 0 1 1 17.1 17.5 Z",
            "M4 18.6 L3.2 18.6 A0.8 0.8 0 0 1 2.4 17.8 L2.4 16.33 A2.22 2.22 0 0 1 4.2 14.15 L5.62 13.87 A0.8"
            + " 0.8 0 0 0 6.18 13.46 L7.73 10.49 A2.4 2.4 0 0 1 9.85 9.2 L13.59 9.2 A2.6 2.6 0 0 1 15.77 10.38"
            + " L17.82 13.53 A0.8 0.8 0 0 0 18.32 13.87 L19.8 14.2 A2.3 2.3 0 0 1 21.6 16.44 L21.6 17.8 A0.8"
            + " 0.8 0 0 1 20.8 18.6 L20 18.6 Z"),
    DEFOG("M3.55 7.92 A2.6 2.6 0 0 1 6.13 5.6 L17.87 5.6 A2.6 2.6 0 0 1 20.45 7.92 L21.28 15.52 A2.6"
            + " 2.6 0 0 1 18.7 18.4 L5.3 18.4 A2.6 2.6 0 0 1 2.72 15.52 Z M7.6 8.8 C5.2 10.93 10 13.07 7.6 15.2"
            + " M12 8.8 C9.6 10.93 14.4 13.07 12 15.2 M16.4 8.8 C14 10.93 18.8 13.07 16.4 15.2", null, Icon.BODY),
    DOOR("M6.8 20 A2.6 2.6 0 0 1 4.2 17.4 L4.2 12.2 A2 2 0 0 1 4.75 10.82 L10.37 4.88 A2.8 2.8 0 0 1"
            + " 12.41 4 L17.2 4 A2.6 2.6 0 0 1 19.8 6.6 L19.8 17.4 A2.6 2.6 0 0 1 17.2 20 Z M4.6 11.4 H19.8"
            + " M14.6 15.2 H16.4", null,
            "M4.2 11.4 H19.8 V17.4 A2.6 2.6 0 0 1 17.2 20 H6.8 A2.6 2.6 0 0 1 4.2 17.4 Z"),
    LOW_BEAM("M13.9 4.8 H14.6 C18.8 4.8 21.6 8 21.6 12 C21.6 16 18.8 19.2 14.6 19.2 H13.9 A2 2 0 0 1"
            + " 12 17.8 C11 14 11 10 12 6.2 A2 2 0 0 1 13.9 4.8 Z M8 6.4 L2.6 8.4 M7.6 11.2 L2.4 13.2 M8 16"
            + " L2.6 18", null, Icon.BODY),
    HIGH_BEAM("M13.9 4.8 H14.6 C18.8 4.8 21.6 8 21.6 12 C21.6 16 18.8 19.2 14.6 19.2 H13.9 A2 2 0 0 1"
            + " 12 17.8 C11 14 11 10 12 6.2 A2 2 0 0 1 13.9 4.8 Z M8 6 H2.6 M7.4 10 H2.4 M7.4 14 H2.4 M8 18"
            + " H2.6", null, Icon.BODY),
    POSITION_LIGHTS("M9.4 8 H8.8 A4 4 0 0 0 8.8 16 H9.4 A.9 .9 0 0 0 10.2 15.1 V8.9 A.9 .9 0 0 0 9.4 8"
            + " Z M14.6 8 H15.2 A4 4 0 0 1 15.2 16 H14.6 A.9 .9 0 0 1 13.8 15.1 V8.9 A.9 .9 0 0 1 14.6 8 Z M2.9"
            + " 8 L1.7 7.2 M2.2 12 H1 M2.9 16 L1.7 16.8 M21.1 8 L22.3 7.2 M21.8 12 H23 M21.1 16 L22.3 16.8", null,
            "M9.4 8 H8.8 A4 4 0 0 0 8.8 16 H9.4 A.9 .9 0 0 0 10.2 15.1 V8.9 A.9 .9 0 0 0 9.4 8 Z M14.6 8"
            + " H15.2 A4 4 0 0 1 15.2 16 H14.6 A.9 .9 0 0 1 13.8 15.1 V8.9 A.9 .9 0 0 1 14.6 8 Z"),

    // Quick controls and comfort
    BRIGHTNESS("M12 7.6 A4.4 4.4 0 1 1 12 16.4 A4.4 4.4 0 1 1 12 7.6 Z M20 12 L21.8 12 M17.66 17.66"
            + " L18.93 18.93 M12 20 L12 21.8 M6.34 17.66 L5.07 18.93 M4 12 L2.2 12 M6.34 6.34 L5.07 5.07 M12 4"
            + " L12 2.2 M17.66 6.34 L18.93 5.07", null, Icon.BODY),
    SCREENSAVER("M5.6 3.6 H18.4 A3.2 3.2 0 0 1 21.6 6.8 V13.2 A3.2 3.2 0 0 1 18.4 16.4 H5.6 A3.2 3.2 0"
            + " 0 1 2.4 13.2 V6.8 A3.2 3.2 0 0 1 5.6 3.6 Z M8.4 20.4 H15.6",
            "M12.4 6.6 A3.4 3.4 0 1 0 15.6 11.4 A3 3 0 0 1 12.4 6.6 Z", Icon.BODY),
    AUTO_HOLD("M12 5.6 A6.4 6.4 0 1 1 12 18.4 A6.4 6.4 0 1 1 12 5.6 Z M9.6 14.9 L11.54 10.06 A0.5 0.5"
            + " 0 0 1 12.46 10.06 L14.4 14.9 M10.5 13 H13.5 M3.96 18.28 A10.2 10.2 0 0 1 3.96 5.72 M20.04 5.72"
            + " A10.2 10.2 0 0 1 20.04 18.28", null, Icon.BODY),
    CREEP("M4 13 L3.6 13 A1.2 1.2 0 0 1 2.4 11.8 L2.4 10.73 A2.22 2.22 0 0 1 4.2 8.55 L5.62 8.27 A0.8"
            + " 0.8 0 0 0 6.18 7.86 L7.73 4.89 A2.4 2.4 0 0 1 9.85 3.6 L13.59 3.6 A2.6 2.6 0 0 1 15.77 4.78"
            + " L17.82 7.93 A0.8 0.8 0 0 0 18.32 8.27 L19.8 8.6 A2.3 2.3 0 0 1 21.6 10.84 L21.6 11.8 A1.2 1.2 0"
            + " 0 1 20.4 13 L20 13 M9.7 13 H14.3 M4.4 19.6 H19 M16.4 17 L19 19.6 L16.4 22.2",
            "M6.9 11.9 A1.1 1.1 0 1 1 6.9 14.1 A1.1 1.1 0 1 1 6.9 11.9 Z M17.1 11.9 A1.1 1.1 0 1 1 17.1 14.1"
            + " A1.1 1.1 0 1 1 17.1 11.9 Z",
            "M4 13 L3.2 13 A0.8 0.8 0 0 1 2.4 12.2 L2.4 10.73 A2.22 2.22 0 0 1 4.2 8.55 L5.62 8.27 A0.8 0.8 0"
            + " 0 0 6.18 7.86 L7.73 4.89 A2.4 2.4 0 0 1 9.85 3.6 L13.59 3.6 A2.6 2.6 0 0 1 15.77 4.78 L17.82"
            + " 7.93 A0.8 0.8 0 0 0 18.32 8.27 L19.8 8.6 A2.3 2.3 0 0 1 21.6 10.84 L21.6 12.2 A0.8 0.8 0 0 1"
            + " 20.8 13 L20 13 Z"),
    /** A car on the slope of a hill. */
    HILL_DESCENT("M7.23 10.3 A1 1 0 0 1 6.66 9.01 L6.81 8.6 A1.8 1.8 0 0 1 8.76 7.47 L9.91 7.64 A0.7"
            + " 0.7 0 0 0 10.5 7.45 L12.62 5.39 A2 2 0 0 1 14.73 4.95 L17.28 5.93 A2.2 2.2 0 0 1 18.66 7.64"
            + " L19.16 10.82 A0.7 0.7 0 0 0 19.47 11.3 L20.47 11.96 A1.8 1.8 0 0 1 21.15 14.1 L21 14.51 A1 1 0"
            + " 0 1 19.7 15.09 Z M2.2 12.2 L21.8 19.72",
            "M9.43 11.08 A0.75 0.75 0 1 1 9.43 12.58 A0.75 0.75 0 1 1 9.43 11.08 Z M17.05 14 A0.75 0.75 0 1 1"
            + " 17.05 15.5 A0.75 0.75 0 1 1 17.05 14 Z", Icon.BODY),
    /** A door handle pushed out of the panel. */
    HANDLES("M6.4 11.6 H17.6 A4 4 0 0 1 21.6 15.6 A4 4 0 0 1 17.6 19.6 H6.4 A4 4 0 0 1 2.4 15.6 A4 4 0"
            + " 0 1 6.4 11.6 Z M6.8 15.6 H12.8 M17.2 15.6 V15.7 M12 7.8 V2.8 M9 5.5 L12 2.5 L15 5.5", null, Icon.BODY),
    STEERING("M12 2.8 A9.2 9.2 0 1 1 12 21.2 A9.2 9.2 0 1 1 12 2.8 Z M7.14 11.42 A1.8 1.8 0 0 1 8.89"
            + " 9.2 L15.11 9.2 A1.8 1.8 0 0 1 16.86 11.42 L16.28 13.81 A2.6 2.6 0 0 1 13.75 15.8 L10.25 15.8"
            + " A2.6 2.6 0 0 1 7.72 13.81 Z M2.9 10.6 L6.9 11.2 M21.1 10.6 L17.1 11.2 M12 16 V21.2", null,
            "M7.14 11.42 A1.8 1.8 0 0 1 8.89 9.2 L15.11 9.2 A1.8 1.8 0 0 1 16.86 11.42 L16.28 13.81 A2.6 2.6"
            + " 0 0 1 13.75 15.8 L10.25 15.8 A2.6 2.6 0 0 1 7.72 13.81 Z"),
    STABILITY("M5.8 9 L6.9 5.6 A2.8 2.8 0 0 1 9.6 3.6 H14.4 A2.8 2.8 0 0 1 17.1 5.6 L18.2 9 M6.4 9"
            + " H17.6 A2.8 2.8 0 0 1 20.4 11.8 V13.4 A1.2 1.2 0 0 1 19.2 14.6 H4.8 A1.2 1.2 0 0 1 3.6 13.4"
            + " V11.8 A2.8 2.8 0 0 1 6.4 9 Z M7 17.6 C4.8 19 9.2 20.4 7 21.8 M17 17.6 C14.8 19 19.2 20.4 17"
            + " 21.8", null,
            "M6.4 9 H17.6 A2.8 2.8 0 0 1 20.4 11.8 V13.4 A1.2 1.2 0 0 1 19.2 14.6 H4.8 A1.2 1.2 0 0 1 3.6"
            + " 13.4 V11.8 A2.8 2.8 0 0 1 6.4 9 Z"),
    SPEAKER("M3 10.5 A1.6 1.6 0 0 1 4.6 8.9 L6.61 8.9 A0.8 0.8 0 0 0 7.12 8.72 L10.64 5.82 A1.2 1.2 0"
            + " 0 1 12.6 6.74 L12.6 17.26 A1.2 1.2 0 0 1 10.64 18.18 L7.12 15.28 A0.8 0.8 0 0 0 6.61 15.1 L4.6"
            + " 15.1 A1.6 1.6 0 0 1 3 13.5 Z M15.66 8.83 A4.4 4.4 0 0 1 15.66 15.17 M18.44 5.96 A8.4 8.4 0 0 1"
            + " 18.44 18.04", null, Icon.BODY),
    BOOKMARK("M6 6.2 A2.8 2.8 0 0 1 8.8 3.4 L15.2 3.4 A2.8 2.8 0 0 1 18 6.2 L18 18.83 A1 1 0 0 1 16.41"
            + " 19.63 L12.47 16.75 A0.8 0.8 0 0 0 11.53 16.75 L7.59 19.63 A1 1 0 0 1 6 18.83 Z", null, Icon.BODY),
    POWER("M12 2.8 V11.4 M17.17 6.18 A8.4 8.4 0 1 1 6.83 6.18"),
    REPEAT("M3.6 12 A8.4 8.4 0 0 1 18.8 7.06 M19.2 2.8 V7.2 H14.8 M20.4 12 A8.4 8.4 0 0 1 5.2 16.94"
            + " M4.8 21.2 V16.8 H9.2"),

    // Settings menu
    ROUTE("M5.8 16 A2.6 2.6 0 1 1 5.8 21.2 A2.6 2.6 0 1 1 5.8 16 Z M8.6 18.6 H15 A3.3 3.3 0 0 0 15 12"
            + " H9 A3.3 3.3 0 0 1 9 5.4 H15.6",
            "M18.2 3.6 A1.8 1.8 0 1 1 18.2 7.2 A1.8 1.8 0 1 1 18.2 3.6 Z", Icon.BODY),
    CHART("M3.6 3.8 V17.2 A3.2 3.2 0 0 0 6.8 20.4 H20.4 M7.6 14.6 C9.6 14.6 9.8 9.4 12 9.4 C14 9.4 14"
            + " 12.4 15.8 12.4 C17.8 12.4 18.4 8 20.4 5.2", null,
            "M7.6 14.6 C9.6 14.6 9.8 9.4 12 9.4 C14 9.4 14 12.4 15.8 12.4 C17.8 12.4 18.4 8 20.4 5.2 V17 H7.6"
            + " Z"),
    BELL("M12 3 A6.2 6.2 0 0 1 18.2 9.2 V12.4 C18.2 14 19 14.9 19.8 15.9 A1.2 1.2 0 0 1 18.9 17.8 H5.1"
            + " A1.2 1.2 0 0 1 4.2 15.9 C5 14.9 5.8 14 5.8 12.4 V9.2 A6.2 6.2 0 0 1 12 3 Z M9.6 21 H14.4", null, Icon.BODY),
    AUTOPLAY("M12 2.8 A9.2 9.2 0 1 1 12 21.2 A9.2 9.2 0 1 1 12 2.8 Z",
            "M10 9.55 A0.5 0.5 0 0 1 10.74 9.11 L15.2 11.56 A0.5 0.5 0 0 1 15.2 12.44 L10.74 14.89 A0.5 0.5 0"
            + " 0 1 10 14.45 Z", Icon.BODY),
    SIGNAL(null,
            "M3.9 17 H4.1 A0.5 0.5 0 0 1 4.6 17.5 V19.3 A0.5 0.5 0 0 1 4.1 19.8 H3.9 A0.5 0.5 0 0 1 3.4 19.3"
            + " V17.5 A0.5 0.5 0 0 1 3.9 17 Z M9.1 13.2 H9.3 A0.5 0.5 0 0 1 9.8 13.7 V19.3 A0.5 0.5 0 0 1 9.3"
            + " 19.8 H9.1 A0.5 0.5 0 0 1 8.6 19.3 V13.7 A0.5 0.5 0 0 1 9.1 13.2 Z M14.3 9 H14.5 A0.5 0.5 0 0 1"
            + " 15 9.5 V19.3 A0.5 0.5 0 0 1 14.5 19.8 H14.3 A0.5 0.5 0 0 1 13.8 19.3 V9.5 A0.5 0.5 0 0 1 14.3 9"
            + " Z M19.5 4.4 H19.7 A0.5 0.5 0 0 1 20.2 4.9 V19.3 A0.5 0.5 0 0 1 19.7 19.8 H19.5 A0.5 0.5 0 0 1"
            + " 19 19.3 V4.9 A0.5 0.5 0 0 1 19.5 4.4 Z"),
    TERMINAL("M5.8 4.4 H18.2 A3.4 3.4 0 0 1 21.6 7.8 V16.2 A3.4 3.4 0 0 1 18.2 19.6 H5.8 A3.4 3.4 0 0"
            + " 1 2.4 16.2 V7.8 A3.4 3.4 0 0 1 5.8 4.4 Z M6.8 9 L9.61 11.64 A0.5 0.5 0 0 1 9.61 12.36 L6.8 15"
            + " M12.8 15 H16.8", null, Icon.BODY),
    CLOCK("M12 2.8 A9.2 9.2 0 1 1 12 21.2 A9.2 9.2 0 1 1 12 2.8 Z M12 6.8 L12 11.91 A0.5 0.5 0 0 0"
            + " 12.26 12.34 L15.6 14.2", null, Icon.BODY),
    INSET("M6.8 3 H17.2 A3.4 3.4 0 0 1 20.6 6.4 V17.6 A3.4 3.4 0 0 1 17.2 21 H6.8 A3.4 3.4 0 0 1 3.4"
            + " 17.6 V6.4 A3.4 3.4 0 0 1 6.8 3 Z M3.4 15.8 H20.6 M12 12.2 V6.8 M9.4 9.2 L12 6.6 L14.6 9.2", null,
            "M3.4 15.8 H20.6 V17.6 A3.4 3.4 0 0 1 17.2 21 H6.8 A3.4 3.4 0 0 1 3.4 17.6 Z"),
    HOME("M3.8 11.03 A1.4 1.4 0 0 1 4.28 9.98 L10.81 4.24 A1.8 1.8 0 0 1 13.19 4.24 L19.72 9.98 A1.4"
            + " 1.4 0 0 1 20.2 11.03 L20.2 17.6 A2.8 2.8 0 0 1 17.4 20.4 L6.6 20.4 A2.8 2.8 0 0 1 3.8 17.6 Z"
            + " M9.4 20.4 V16.2 A2.6 2.6 0 0 1 14.6 16.2 V20.4", null, Icon.BODY),
    THEME("M12 2.8 A9.2 9.2 0 1 1 12 21.2 A9.2 9.2 0 1 1 12 2.8 Z",
            "M12 2.8 A9.2 9.2 0 0 1 12 21.2 Z", Icon.BODY),
    HELP("M12 2.8 A9.2 9.2 0 1 1 12 21.2 A9.2 9.2 0 1 1 12 2.8 Z M9.3 9.6 A2.7 2.7 0 1 1 12.9 12.1"
            + " C12.3 12.4 12 12.8 12 13.6 M12 16.8 V16.9", null, Icon.BODY),
    /** A globe: the language of the interface. */
    GLOBE("M12 2.8 A9.2 9.2 0 1 1 12 21.2 A9.2 9.2 0 1 1 12 2.8 Z M2.8 12 H21.2 M12 2.8 C7.8 7.2 7.8"
            + " 16.8 12 21.2 C16.2 16.8 16.2 7.2 12 2.8 Z", null, Icon.BODY),
    MAP("M8.74 4.3 A0.7 0.7 0 0 1 9.26 4.3 L14.74 6.5 A0.7 0.7 0 0 0 15.26 6.5 L19.08 4.97 A1.4 1.4 0"
            + " 0 1 21 6.27 L21 16.45 A1.4 1.4 0 0 1 20.12 17.75 L15.26 19.7 A0.7 0.7 0 0 1 14.74 19.7 L9.26"
            + " 17.5 A0.7 0.7 0 0 0 8.74 17.5 L4.92 19.03 A1.4 1.4 0 0 1 3 17.73 L3 7.55 A1.4 1.4 0 0 1 3.88"
            + " 6.25 Z M9 4.4 V17.4 M15 6.6 V19.6", null, Icon.BODY),
    /** The row of shortcuts at the bottom of the screen. */
    APPS("M6.8 3 H17.2 A3.4 3.4 0 0 1 20.6 6.4 V17.6 A3.4 3.4 0 0 1 17.2 21 H6.8 A3.4 3.4 0 0 1 3.4"
            + " 17.6 V6.4 A3.4 3.4 0 0 1 6.8 3 Z M3.4 14.6 H20.6 M7.8 17.8 V17.9 M12 17.8 V17.9 M16.2 17.8"
            + " V17.9", null,
            "M3.4 14.6 H20.6 V17.6 A3.4 3.4 0 0 1 17.2 21 H6.8 A3.4 3.4 0 0 1 3.4 17.6 Z"),

    // Toolbar of the video tab
    BACK("M20 12 H4.4 M10.8 5.4 L4.77 11.43 A0.8 0.8 0 0 0 4.77 12.57 L10.8 18.6"),
    RELOAD("M20.2 12 A8.2 8.2 0 1 1 17.6 6 L19.8 8.2 M20.2 3.4 V8.4 H15.2"),
    /** Turn the screen: a wide screen between the two arrows of a turn. */
    ROTATE("M8.2 8.2 H15.8 A2.4 2.4 0 0 1 18.2 10.6 V13.4 A2.4 2.4 0 0 1 15.8 15.8 H8.2 A2.4 2.4 0 0 1"
            + " 5.8 13.4 V10.6 A2.4 2.4 0 0 1 8.2 8.2 Z M13.34 2.49 A9.6 9.6 0 0 1 20.77 8.1 M21.6 4.8 L20.8"
            + " 8.1 L17.6 7.3 M10.66 21.51 A9.6 9.6 0 0 1 3.23 15.9 M2.4 19.2 L3.2 15.9 L6.4 16.7", null, Icon.BODY);

    /** As the tone of an icon: fill the first closed contour of its line. */
    static final String BODY = "body";
    /** Share of the colour's own opacity that the tone keeps. */
    static final float TONE = .22f;

    /** Room around the 24-unit square for the soft edge of the lines, in pixels. */
    private static final int MARGIN = 2;

    private final String line, solid, tone;
    /** Ready pictures by their side in pixels. An icon has few sizes, so they are all kept. */
    private final HashMap<Integer, Bitmap> pictures = new HashMap<Integer, Bitmap>();

    Icon(String line) { this(line, null, null); }

    Icon(String line, String solid) { this(line, solid, null); }

    Icon(String line, String solid, String tone) {
        this.line = line;
        this.solid = solid;
        this.tone = tone;
    }

    /** Draws the icon centred on (cx, cy) inside a square of the given size. Main thread. */
    void draw(Canvas canvas, Paint paint, float cx, float cy, float size, int color) {
        draw(canvas, paint, cx, cy, size, color, 1);
    }

    /** @param pixels pixels of the screen in one unit of the canvas, when the caller has scaled the canvas */
    void draw(Canvas canvas, Paint paint, float cx, float cy, float size, int color, float pixels) {
        if (size <= 0 || pixels <= 0) return;
        Bitmap picture = picture(size * pixels);
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        if (pixels != 1) {
            canvas.save();
            canvas.scale(1 / pixels, 1 / pixels);
        }
        canvas.drawBitmap(picture, Math.round(cx * pixels - picture.getWidth() / 2f),
                Math.round(cy * pixels - picture.getHeight() / 2f), paint);
        if (pixels != 1) canvas.restore();
    }

    /**
     * The icon in the pixels of the screen, without a colour. It is drawn once for a size and then put onto
     * whole pixels. A path must not go to the window itself: Android 6 first draws it in its own units, here
     * 24 pixels wide, and stretches that, so every icon was blurred (seen on the head unit on 23.12.2026).
     */
    private Bitmap picture(float size) {
        // The line grows a little slower than the icon, so a 24 px and a 64 px icon look like one family;
        // a line under 2 px would look pale.
        int stroke = Math.max(2, Math.round(2.1f + (size - 24) * .05f));
        // Both even or both odd: then a line through the middle, as in the plus, covers whole pixels.
        int side = stroke + 2 * Math.round((size - stroke) / 2);
        Bitmap picture = pictures.get(side);
        if (picture != null) return picture;
        picture = Bitmap.createBitmap(side + MARGIN * 2, side + MARGIN * 2, Bitmap.Config.ALPHA_8);
        picture.setDensity(Bitmap.DENSITY_NONE);
        Canvas canvas = new Canvas(picture);
        float unit = side / 24f;
        canvas.translate(MARGIN, MARGIN);
        canvas.scale(unit, unit);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setStrokeWidth(stroke / unit);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStyle(Paint.Style.FILL);
        if (tone != null) {
            paint.setAlpha(Math.round(255 * TONE));
            canvas.drawPath(parse(BODY.equals(tone) ? line.substring(0, line.indexOf('Z') + 1) : tone), paint);
            paint.setAlpha(255);
        }
        if (solid != null) {
            Path path = parse(solid);
            canvas.drawPath(path, paint);
            // The same line rounds the corners of a solid part.
            paint.setStyle(Paint.Style.STROKE);
            canvas.drawPath(path, paint);
        }
        if (line != null) {
            paint.setStyle(Paint.Style.STROKE);
            canvas.drawPath(parse(line), paint);
        }
        pictures.put(side, picture);
        return picture;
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
                    i == segments - 1 ? x : (float) (cx + rX * (cos * c2) - rY * (sin * s2)),
                    i == segments - 1 ? y : (float) (cy + rX * (sin * c2) + rY * (cos * s2)));
            angle = next;
        }
    }
}
