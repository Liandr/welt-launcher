package com.welt.launcher;

/** Display-only snapshot. Unknown never means disabled; buttons do not store car settings. */
public final class QuickControlsState {
    public Boolean autoHoldEnabled, creepEnabled, hdcEnabled;
    public Integer steeringMode, espMode;
    public String autoHoldReason=Lang.t("Ожидание данных"), creepReason=Lang.t("Ожидание данных"),
            hdcReason=Lang.t("Ожидание данных"), handlesReason=Lang.t("Ожидание данных"),
            steeringReason=Lang.t("Ожидание данных"), espReason=Lang.t("Ожидание данных");
    public String espOffReason=Lang.t("Ожидание данных");
    public boolean canSetAutoHold, canSetCreep, canSetHdc, canExtendHandles;
    public boolean hasSteering, hasEsp, canSetSteering, canSetEsp;
    public String pendingAction;

    public Boolean enabled(String action) {
        return "auto-hold".equals(action)?autoHoldEnabled:"creep".equals(action)?creepEnabled:
                "hdc".equals(action)?hdcEnabled:null;
    }
    public String reason(String action) {
        return "auto-hold".equals(action)?autoHoldReason:"creep".equals(action)?creepReason:
                "hdc".equals(action)?hdcReason:"handles".equals(action)?handlesReason:
                "steering-assist".equals(action)?steeringReason:"esp".equals(action)?espReason:"";
    }
    public boolean available(String action) {
        return "auto-hold".equals(action)?canSetAutoHold:"creep".equals(action)?canSetCreep:
                "hdc".equals(action)?canSetHdc:"handles".equals(action)?canExtendHandles:
                "steering-assist".equals(action)?canSetSteering:!"esp".equals(action)||canSetEsp;
    }
}
