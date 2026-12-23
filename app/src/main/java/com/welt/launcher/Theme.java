package com.welt.launcher;

import android.content.SharedPreferences;

/** Colour palettes of the second edition: a dark premium theme and a light day theme. */
final class Theme {
    static final String KEY = "ui_theme";
    static final int DARK = 0, LIGHT = 1;

    final boolean light;
    /** Window background gradient and the soft accent glow behind the header. */
    final int bgTop, bgBottom, glow;
    /** Glass cards, raised cards, recessed wells (tracks, chips) and their outlines. */
    final int card, cardHigh, well, stroke, divider;
    final int text, muted, faint;
    final int accent, accentStart, accentEnd, accentInk, accentSoft, accentStroke;
    final int amber, amberSoft, red, redSoft, green;
    final int speedRed, speedRedDim;
    final int ripple, scrim;

    private static final Theme DARK_THEME = new Theme(false);
    private static final Theme LIGHT_THEME = new Theme(true);
    private static Theme current = DARK_THEME;

    private Theme(boolean light) {
        this.light = light;
        if (light) {
            bgTop = 0xfff4f7fb; bgBottom = 0xffe2e9f2; glow = 0x4d5aa9ff;
            card = 0xf2ffffff; cardHigh = 0xffffffff; well = 0xffebf0f6; stroke = 0xffd2dbe7; divider = 0xffe1e7ef;
            text = 0xff0f1826; muted = 0xff5a6779; faint = 0xff98a4b4;
            accent = 0xff0a78ea; accentStart = 0xff0a6cf0; accentEnd = 0xff00a6f2; accentInk = 0xffffffff;
            accentSoft = 0xffe2f0ff; accentStroke = 0xff8fc3f5;
            amber = 0xffb86a00; amberSoft = 0xfffff0d6; red = 0xffd43838; redSoft = 0xffffe3e3; green = 0xff0f9460;
            speedRed = 0xffd43838; speedRedDim = 0xffe9a0a0;
            ripple = 0x330a78ea; scrim = 0x66101826;
        } else {
            bgTop = 0xff060a12; bgBottom = 0xff0a1320; glow = 0x402f8bff;
            card = 0xe6111a28; cardHigh = 0xff17243a; well = 0xff0b121e; stroke = 0xff22324a; divider = 0xff1a2739;
            text = 0xfff2f6fb; muted = 0xff8fa1b8; faint = 0xff5b6c84;
            accent = 0xff3db8ff; accentStart = 0xff2f7dff; accentEnd = 0xff35d6ff; accentInk = 0xff03121f;
            accentSoft = 0xff12304d; accentStroke = 0xff2b6ba9;
            amber = 0xffffb454; amberSoft = 0xff3a2a14; red = 0xffff7070; redSoft = 0xff3d1c20; green = 0xff5fe0a8;
            speedRed = 0xffff797c; speedRedDim = 0xffb35e61;
            ripple = 0x333db8ff; scrim = 0x99000000;
        }
    }

    static Theme get() { return current; }

    static int mode() { return current.light ? LIGHT : DARK; }

    /** Applies the saved choice; returns true when the palette changed. */
    static boolean load(SharedPreferences prefs) {
        return set(prefs == null ? DARK : prefs.getInt(KEY, DARK));
    }

    static boolean set(int mode) {
        Theme next = mode == LIGHT ? LIGHT_THEME : DARK_THEME;
        if (next == current) return false;
        current = next;
        return true;
    }

    static String label(int mode) { return mode == LIGHT ? Lang.t("Светлая") : Lang.t("Тёмная"); }

    /** Opaque variant of the card colour for native views that cannot blend with the canvas. */
    int solidCard() { return light ? 0xffffffff : 0xff111a28; }
}
