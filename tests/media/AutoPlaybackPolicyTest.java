package com.welt.launcher.media;

/** Run with plain javac/java. Tests real policy boundaries, no Android test dependency. */
public final class AutoPlaybackPolicyTest {
    private static int assertions;
    private static void check(boolean value, String message) {
        assertions++;
        if (!value) throw new AssertionError(message);
    }
    public static void main(String[] args) {
        AutoPlaybackPolicy p = new AutoPlaybackPolicy(0L);
        check(!p.shouldConnect(false, false, 0L), "No guessed phone");
        check(!p.shouldConnect(true, true, 0L), "Do not restart a connecting profile");
        check(p.shouldConnect(true, false, 0L), "Initial connection");
        p.connectAttempted(0L);
        check(!p.shouldConnect(true, false, 6999L), "Reconnect backoff");
        check(p.shouldConnect(true, false, 7000L), "Reconnect deadline");
        p.connectAttempted(7000L); p.connectAttempted(20000L);
        p.connectAttempted(45000L); p.connectAttempted(80000L);
        check(!p.shouldConnect(true, false, 900000L), "Bounded retries");
        p.reset(0L); p.connectAttempted(300000L);
        check(!p.shouldConnect(true, false, 300001L), "Late vendor service cannot burst retries");
        p.observe(true, false, 310000L);
        check(!p.shouldConnect(true, false, 400000L), "Connected phone untouched");
        check(!p.shouldPlay(false, true, 312499L), "Profiles must settle");
        check(!p.shouldPlay(true, true, 312500L), "Call blocks autoplay");
        check(!p.shouldPlay(false, false, 312500L), "Unknown state blocks autoplay");
        check(p.shouldPlay(false, true, 312500L), "Settled connection starts music");
        p.playAttempted(312500L);
        check(!p.shouldPlay(false, true, 318499L), "Play retry spacing");
        check(p.shouldPlay(false, true, 318500L), "Play retry after refusal");
        p.playAttempted(318500L); p.playAttempted(324500L);
        check(!p.shouldPlay(false, true, 330500L), "Play retries bounded");
        p.reset(0L); p.observe(true, false, 0L); p.userControlled();
        check(!p.shouldPlay(false, true, 4000L), "Respect user pause");
        p.observe(true, false, 5000L);
        check(!p.shouldPlay(false, true, 6000L), "Poll never clears user control");
        p.observe(false, false, 7000L); p.observe(true, false, 8000L);
        check(p.shouldPlay(false, true, 11000L), "Fresh reconnection permits autoplay");
        p.observe(true, true, 12000L); p.observe(true, false, 14000L);
        check(!p.shouldPlay(false, true, 15000L), "Do not restart later phone-side pause");
        p.reset(0L); p.observe(true, false, 0L);
        check(!p.shouldPlay(false, true, 120001L), "Autoplay window expires");
        p.setEnabled(false);
        check(!p.shouldPlay(false, true, 5000L), "Play setting disabled");
        p.observe(false, false, 130000L);
        check(p.shouldConnect(true, false, 130000L), "Play setting independent of reconnect");
        p.setAutoConnectEnabled(false);
        check(!p.shouldConnect(true, false, 130000L), "Reconnect setting disabled");
        System.out.println("AutoPlaybackPolicy: " + assertions + " assertions passed");
    }
}
