package com.welt.launcher;

import android.content.Context;
import android.widget.FrameLayout;

/** Records the host contract; Java2D does not run the Android projection service. */
final class OpenHeadUnitPanel extends FrameLayout {
    void leaveTab() { setHostVisible(false); }
    boolean hostActive, hostVisible;
    OpenHeadUnitPanel(Context context) { super(context); }
    void setHostVisible(boolean visible) {
        hostVisible = visible;
        if (!visible) setHostActive(false);
    }
    void setHostActive(boolean active) { hostActive = active; }
    void setLayoutOptions(int style, int inset) { }
    void applyTheme() { }
    void languageChanged() { }
}
