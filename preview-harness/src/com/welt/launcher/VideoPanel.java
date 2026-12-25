package com.welt.launcher;

import android.content.Context;
import android.widget.FrameLayout;

/** Java2D stand-in for the browser of the video tab. */
final class VideoPanel extends FrameLayout {
    interface Host {
        void openVideoSettings();
        void rotateScreen();
        void fullscreenChanged();
    }

    final Host host;
    String title, url;
    boolean hostActive, hostVisible, moving, destroyed, backUsed;

    VideoPanel(Context context, Host host) {
        super(context);
        this.host = host;
    }
    void setSite(String name, String address) {
        title = name;
        url = address;
    }
    void setHostVisible(boolean visible) {
        hostVisible = visible;
        if (!visible) setHostActive(false);
    }
    void setHostActive(boolean active) { hostActive = active; }
    void setMoving(boolean value) { moving = value; }
    boolean handleBack() { return backUsed; }
    void applyTheme() { }
    void languageChanged() { }
    void leaveTab() { setHostVisible(false); }
    void destroy() { destroyed = true; }

    boolean isFullscreen() { return false; }
}
