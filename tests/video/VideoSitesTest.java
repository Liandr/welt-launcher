package com.welt.launcher;

/** Addresses of the video tab: the three sites, and what a typed address may and may not be. */
public final class VideoSitesTest {
    private static int checks;
    private static void check(boolean result, String message) {
        checks++;
        if (!result) throw new AssertionError(message);
    }
    private static void same(String expected, String actual, String message) {
        checks++;
        if (expected == null ? actual != null : !expected.equals(actual)) {
            throw new AssertionError(message + ": expected " + expected + ", got " + actual);
        }
    }

    public static void main(String[] args) {
        check(VideoSites.IDS.length == 4 && VideoSites.LABELS.length == 4, "three sites and an own address");
        same("https://m.youtube.com/", VideoSites.startUrl(VideoSites.YOUTUBE, ""), "YouTube opens its touch version");
        same("https://rutube.ru/", VideoSites.startUrl(VideoSites.RUTUBE, null), "RUTUBE");
        same("https://vkvideo.ru/", VideoSites.startUrl(VideoSites.VK_VIDEO, "ignored.example"), "VK Видео");
        same("https://m.youtube.com/", VideoSites.startUrl("unknown", ""), "an unknown choice means the first site");
        same(null, VideoSites.startUrl(VideoSites.CUSTOM, ""), "an own address that is not typed opens nothing");
        same(null, VideoSites.startUrl(VideoSites.CUSTOM, "javascript:alert(1)"), "a stored bad address opens nothing");
        same("https://example.com/", VideoSites.startUrl(VideoSites.CUSTOM, "example.com"), "own address");
        same("YouTube", VideoSites.title(VideoSites.YOUTUBE, ""), "site name in the toolbar");
        same("VK Видео", VideoSites.title(VideoSites.VK_VIDEO, ""), "site name in the toolbar");
        same("example.com", VideoSites.title(VideoSites.CUSTOM, "https://example.com:8443/tv"), "host of an own address");
        same("Свой адрес", VideoSites.title(VideoSites.CUSTOM, ""), "label while nothing is typed");

        // What the driver may type.
        same("https://example.com/", VideoSites.normalize("example.com"), "a bare name gets https");
        same("https://example.com/", VideoSites.normalize("  Example.COM  "), "spaces around and capitals in the name");
        same("https://example.com/video?list=1#top", VideoSites.normalize("example.com/video?list=1#top"), "path is kept");
        same("https://example.com/?q=1", VideoSites.normalize("example.com?q=1"), "a query without a path");
        same("http://example.com/", VideoSites.normalize("http://example.com"), "typed http stays http");
        same("https://example.com/Watch", VideoSites.normalize("HTTPS://example.com/Watch"), "the path keeps its case");
        same("https://example.com:8443/", VideoSites.normalize("example.com:8443"), "a port is not a scheme");
        same("http://192.168.1.10:8096/", VideoSites.normalize("192.168.1.10:8096"), "a local address gets http");
        same("https://192.168.1.10/", VideoSites.normalize("https://192.168.1.10"), "unless https is typed");
        same("https://кино.рф/", VideoSites.normalize("кино.рф"), "names in Cyrillic");
        same("https://my-site.example.org/", VideoSites.normalize("my-site.example.org"), "hyphen inside a label");

        // What the tab must never open.
        String[] refused = {null, "", "   ", "javascript:alert(1)", "JavaScript:alert(1)", "file:///sdcard/a.html",
                "content://settings/system", "intent://scan/#Intent;scheme=zxing;end", "about:blank", "data:text/html,x",
                "ftp://example.com", "tel:112", "market://details?id=x", "localhost", "localhost:8080", "example",
                "https://", "http:///path", "example.com:0", "example.com:65536", "example.com:port", "999.1.1.1",
                "1.2.3", "user@example.com", "https://youtube.com@evil.example/", "exa mple.com", "example.com/a b",
                "-bad.example.com", "bad-.example.com", "a..example.com", ".example.com", "example.123",
                "https://example.com\\@evil.example", "exam\"ple.com", "<script>.com"};
        for (String text : refused) same(null, VideoSites.normalize(text), "refused: " + text);
        StringBuilder huge = new StringBuilder("example.com/");
        while (huge.length() < 2100) huge.append('a');
        same(null, VideoSites.normalize(huge.toString()), "an absurdly long address");

        same("example.com", VideoSites.host("https://example.com/x"), "host");
        same("example.com", VideoSites.host("https://example.com:8443/x"), "host without the port");
        same("example.com", VideoSites.host("https://example.com?x"), "host before a query");
        same("", VideoSites.host("nonsense"), "no host");
        same("", VideoSites.host(null), "no address");

        // Links that stay in the tab, and links that would start something else.
        for (String url : new String[]{"https://m.youtube.com/watch?v=1", "http://example.com/", "HTTPS://EXAMPLE.COM",
                "about:blank", "blob:https://rutube.ru/1", "data:text/html,x"}) {
            check(VideoSites.staysInTab(url), "stays in the tab: " + url);
        }
        for (String url : new String[]{null, "", "intent://x#Intent;end", "market://details?id=x", "vnd.youtube:abc",
                "tel:112", "mailto:a@example.com", "file:///sdcard/x", "content://x", "javascript:alert(1)", "vk://video"}) {
            check(!VideoSites.staysInTab(url), "leaves the tab: " + url);
        }

        String tablet = "Mozilla/5.0 (Linux; Android 6.0.1; CQ1301 Build/M4B30Z; wv) AppleWebKit/537.36 (KHTML, like Gecko) "
                + "Version/4.0 Chrome/66.0.3359.158 Safari/537.36";
        String phone = "Mozilla/5.0 (Linux; Android 6.0.1; CQ1301 Build/M4B30Z; wv) AppleWebKit/537.36 (KHTML, like Gecko) "
                + "Version/4.0 Chrome/66.0.3359.158 Mobile Safari/537.36";
        same(phone, VideoSites.mobileUserAgent(tablet), "a tablet agent asks for the touch version");
        same(phone, VideoSites.mobileUserAgent(phone), "a phone agent is left alone");
        same("Engine/1 Mobile", VideoSites.mobileUserAgent("Engine/1"), "an agent of another shape");
        same("", VideoSites.mobileUserAgent(""), "nothing to change");
        same(null, VideoSites.mobileUserAgent(null), "nothing to change");
        System.out.println("VideoSitesTest: " + checks + " assertions passed");
    }
}
