package com.welt.launcher;

import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.util.Base64;

import java.io.ByteArrayOutputStream;

/** Retains each assigned shortcut's last artwork across a cold HOME start. */
final class ShortcutArtworkCache {
    /** The most slots either edition has; the first edition uses six of them. */
    private static final int SLOT_COUNT = DashboardV2.SHORTCUTS;
    private static final int ICON_SIZE = 72;
    private static final int MAX_ENCODED_LENGTH = 40000;
    private final Resources resources;
    private final SharedPreferences prefs;

    ShortcutArtworkCache(Context context, SharedPreferences prefs) {
        resources = context.getResources();
        this.prefs = prefs;
    }

    private static String key(int slot) {
        if (slot < 0 || slot >= SLOT_COUNT) throw new IllegalArgumentException("Unknown shortcut slot");
        return "shortcut_art_" + slot;
    }

    private boolean matches(String key, String flattened) {
        return flattened != null && !flattened.isEmpty() && flattened.equals(prefs.getString(key, null));
    }

    String label(int slot, String flattened) {
        String key = key(slot);
        return matches(key, flattened) ? prefs.getString(key + "_label", null) : null;
    }

    Drawable icon(int slot, String flattened) {
        String key = key(slot);
        if (!matches(key, flattened)) return null;
        String encoded = prefs.getString(key + "_png", null);
        if (encoded == null || encoded.isEmpty() || encoded.length() > MAX_ENCODED_LENGTH) return null;
        try {
            byte[] png = Base64.decode(encoded, Base64.NO_WRAP);
            BitmapFactory.Options size = new BitmapFactory.Options();
            size.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(png, 0, png.length, size);
            if (size.outWidth != ICON_SIZE || size.outHeight != ICON_SIZE) return null;
            Bitmap bitmap = BitmapFactory.decodeByteArray(png, 0, png.length);
            return bitmap == null ? null : new BitmapDrawable(resources, bitmap);
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    void save(int slot, String flattened, Drawable icon, String label) {
        String key = key(slot);
        if (flattened == null || flattened.isEmpty()) return;
        boolean same = matches(key, flattened);
        String oldImage = same ? prefs.getString(key + "_png", null) : null;
        String oldLabel = same ? prefs.getString(key + "_label", null) : null;
        String image = snapshot(icon);
        if (image == null) image = oldImage;
        String name = label == null || label.isEmpty() ? oldLabel : label;
        if (same && java.util.Objects.equals(name, oldLabel) && java.util.Objects.equals(image, oldImage)) return;
        prefs.edit().putString(key, flattened).putString(key + "_label", name)
                .putString(key + "_png", image).apply();
    }

    private String snapshot(Drawable icon) {
        if (icon == null) return null;
        Bitmap bitmap = null;
        try {
            bitmap = Bitmap.createBitmap(ICON_SIZE, ICON_SIZE, Bitmap.Config.ARGB_8888);
            Rect previous = icon.copyBounds();
            try {
                icon.setBounds(0, 0, ICON_SIZE, ICON_SIZE);
                icon.draw(new Canvas(bitmap));
            } finally {
                icon.setBounds(previous);
            }
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, bytes)) return null;
            String encoded = Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP);
            return encoded.length() <= MAX_ENCODED_LENGTH ? encoded : null;
        } catch (RuntimeException unavailable) {
            return null;
        } finally {
            if (bitmap != null) bitmap.recycle();
        }
    }

    void clear(int slot) {
        String key = key(slot);
        if (prefs.getString(key, null) == null) return;
        prefs.edit().remove(key).remove(key + "_label").remove(key + "_png").apply();
    }

    static void removePackage(SharedPreferences prefs, String packageName) {
        SharedPreferences.Editor edit = prefs.edit();
        for (int slot = 0; slot < SLOT_COUNT; slot++) {
            ComponentName pinned = ComponentName.unflattenFromString(prefs.getString("app_" + slot, ""));
            if (pinned != null && pinned.getPackageName().equals(packageName)) {
                String art = key(slot);
                edit.remove("app_" + slot).remove(art).remove(art + "_label").remove(art + "_png");
            }
        }
        edit.apply();
    }
}
