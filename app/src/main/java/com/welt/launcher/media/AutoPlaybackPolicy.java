package com.welt.launcher.media;

/** Monotonic-clock policy, independent of Android and transport; no repeated play after user pause. */
public final class AutoPlaybackPolicy {
    private static final long[] CONNECT_DELAYS = {0L, 7000L, 20000L, 45000L, 80000L};
    private boolean enabled = true;
    private boolean autoConnect = true;
    private boolean wasConnected;
    private boolean manuallyControlled;
    private boolean played;
    private long nextConnectAt;
    private long connectedAt;
    private long lastPlayAttempt = -10000L;
    private int connectAttempts;
    private int playAttempts;

    public AutoPlaybackPolicy(long now) { reset(now); }

    public void reset(long now) {
        nextConnectAt = now;
        connectedAt = now;
        connectAttempts = 0;
        playAttempts = 0;
        lastPlayAttempt = -10000L;
        manuallyControlled = false;
        played = false;
        wasConnected = false;
    }

    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public void setAutoConnectEnabled(boolean enabled) { autoConnect = enabled; }

    public void observe(boolean connected, boolean playing, long now) {
        if (connected && !wasConnected) {
            connectedAt = now;
            playAttempts = 0;
            manuallyControlled = false;
            played = false;
        } else if (!connected && wasConnected) {
            reset(now);
        }
        wasConnected = connected;
        if (playing) played = true;
    }

    public boolean shouldConnect(boolean hasAddress, boolean connecting, long now) {
        return autoConnect && !wasConnected && hasAddress && !connecting
                && connectAttempts < CONNECT_DELAYS.length
                && now >= nextConnectAt;
    }

    public void connectAttempted(long now) {
        connectAttempts++;
        if (connectAttempts < CONNECT_DELAYS.length)
            nextConnectAt = now + CONNECT_DELAYS[connectAttempts] - CONNECT_DELAYS[connectAttempts - 1];
    }

    public boolean shouldPlay(boolean callActive, boolean stateKnown, long now) {
        return enabled && wasConnected && !played && !manuallyControlled
                && stateKnown && !callActive && playAttempts < 3
                && now - connectedAt >= 2500L && now - connectedAt <= 120000L
                && now - lastPlayAttempt >= 6000L;
    }

    public void playAttempted(long now) { playAttempts++; lastPlayAttempt = now; }
    public void userControlled() { manuallyControlled = true; }
}
