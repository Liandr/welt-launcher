package com.welt.launcher;

/** The map page is requested once for each Android Auto session, and only with the option on. */
public final class ClusterMapRuleTest {
    private static int checks;
    private static void check(boolean result, String message) {
        checks++;
        if (!result) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        ClusterMapRule rule = new ClusterMapRule();
        check(!rule.onSession("connecting", true), "nothing while the phone connects");
        check(!rule.onSession("connected", true), "nothing before video");
        check(rule.onSession("projecting", true), "map when projection starts");
        check(!rule.onSession("projecting", true), "one request per session");
        check(!rule.live(true), "a running session that already had its map is left alone");
        check(!rule.onSession("disconnected", true), "nothing when the phone leaves");
        check(rule.onSession("projecting", true), "map again for the next session");
        check(!rule.onSession("connecting", true) && rule.onSession("projecting", true),
                "a new attempt ends the old session even without a disconnect");
        check(!rule.onSession("failed", true) && rule.onSession("projecting", true), "a failed attempt ends it too");

        rule = new ClusterMapRule();
        check(!rule.onSession("projecting", false), "nothing with the option off");
        check(rule.live(true), "switched on during a session: map at once");
        check(!rule.onSession("projecting", true), "and not a second time");
        rule.idle();
        check(rule.live(true), "map for a session found running at start");
        check(!rule.live(true), "found twice, requested once");

        rule = new ClusterMapRule();
        check(!rule.onSession(null, true) && !rule.onSession("", true) && !rule.onSession("unheard-of", true),
                "unknown states request nothing");
        check(rule.onSession("projecting", true), "and do not use up the session");
        check(ClusterMapSwitch.MAP_PAGE.equals(
                "{\"gid\":\"com.wm.hu\",\"uid\":\"server\",\"type\":\"sync\",\"ctlcode\":\"MajorTabType\",\"data\":2}"),
                "the message is the one the cluster answered to on the car");
        System.out.println("ClusterMapRuleTest: " + checks + " assertions passed");
    }
}
