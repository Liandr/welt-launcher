package com.welt.launcher;

import java.util.Locale;

/** Sites of the video tab and the rules for an address typed by the driver. Plain Java, no Android classes. */
final class VideoSites {
    static final String YOUTUBE = "youtube", RUTUBE = "rutube", VK_VIDEO = "vkvideo", CUSTOM = "custom";
    /** In the order of the choices in the settings. */
    static final String[] IDS = {YOUTUBE, RUTUBE, VK_VIDEO, CUSTOM};
    static final String[] LABELS = {"YouTube", "RUTUBE", Lang.key("VK Видео"), Lang.key("Свой адрес")};
    private static final String[] START = {"https://m.youtube.com/", "https://rutube.ru/", "https://vkvideo.ru/", null};
    private static final int MAX_LENGTH = 2000;

    private VideoSites() { }

    /** Position of a saved choice; an unknown value means the first site. */
    static int index(String id) {
        for (int i = 0; i < IDS.length; i++) if (IDS[i].equals(id)) return i;
        return 0;
    }

    /** Address the tab opens first, or null when an own address is chosen and none is saved. */
    static String startUrl(String id, String custom) {
        int index = index(id);
        return CUSTOM.equals(IDS[index]) ? normalize(custom) : START[index];
    }

    /** Name for the toolbar of the tab: the site, or the host of an own address. */
    static String title(String id, String custom) {
        int index = index(id);
        if (!CUSTOM.equals(IDS[index])) return Lang.t(LABELS[index]);
        String url = normalize(custom);
        return url == null ? Lang.t(LABELS[index]) : host(url);
    }

    /**
     * Turns typed text into an address the tab may open: http or https with a host name or an IPv4 address.
     * A bare name gets https, a bare IPv4 address gets http, as devices on a local network rarely have
     * a certificate. Returns null for anything else, including every other scheme.
     */
    static String normalize(String typed) {
        if (typed == null) return null;
        String text = typed.trim();
        if (text.isEmpty() || text.length() > MAX_LENGTH) return null;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c <= ' ' || c == 0x7f || c == '\\' || c == '"' || c == '<' || c == '>') return null;
        }
        String lower = text.toLowerCase(Locale.ROOT);
        String scheme = null, rest = text;
        if (lower.startsWith("https://")) {
            scheme = "https://";
            rest = text.substring(8);
        } else if (lower.startsWith("http://")) {
            scheme = "http://";
            rest = text.substring(7);
        } else if (namesScheme(lower)) {
            return null;
        }
        int end = rest.length();
        for (int i = 0; i < rest.length(); i++) {
            char c = rest.charAt(i);
            if (c == '/' || c == '?' || c == '#') {
                end = i;
                break;
            }
        }
        String authority = rest.substring(0, end).toLowerCase(Locale.ROOT);
        String tail = rest.substring(end);
        // "name@host" shows one site and opens another.
        if (authority.isEmpty() || authority.indexOf('@') >= 0) return null;
        String name = authority;
        int colon = authority.lastIndexOf(':');
        if (colon >= 0) {
            name = authority.substring(0, colon);
            if (!validPort(authority.substring(colon + 1))) return null;
        }
        boolean address = isIpv4(name);
        if (!address && !validName(name)) return null;
        if (scheme == null) scheme = address ? "http://" : "https://";
        if (tail.isEmpty() || tail.charAt(0) != '/') tail = "/" + tail;
        return scheme + authority + tail;
    }

    /** Host of an address made by {@link #normalize}, without the port. */
    static String host(String url) {
        if (url == null) return "";
        int start = url.indexOf("://");
        if (start < 0) return "";
        int end = start + 3;
        while (end < url.length() && "/?#:".indexOf(url.charAt(end)) < 0) end++;
        return url.substring(start + 3, end);
    }

    /**
     * True for an address that is loaded inside the tab. Every other scheme would start another
     * application or reach files of the head unit, so the tab ignores such links.
     */
    static boolean staysInTab(String url) {
        if (url == null) return false;
        String lower = url.trim().toLowerCase(Locale.ROOT);
        return lower.startsWith("https://") || lower.startsWith("http://") || lower.startsWith("about:")
                || lower.startsWith("blob:") || lower.startsWith("data:");
    }

    /**
     * A WebView on a wide screen introduces itself as a tablet and is given desktop pages.
     * The touch version of a site is chosen by the word Mobile; the browser version stays as it is.
     */
    static String mobileUserAgent(String standard) {
        if (standard == null || standard.isEmpty() || standard.contains(" Mobile")) return standard;
        int safari = standard.lastIndexOf(" Safari/");
        return safari < 0 ? standard + " Mobile" : standard.substring(0, safari) + " Mobile" + standard.substring(safari);
    }

    /** "javascript:alert(1)" names a scheme; "example.com:8080/x" names a port. */
    private static boolean namesScheme(String lower) {
        int colon = lower.indexOf(':');
        if (colon <= 0) return false;
        for (int i = 0; i < colon; i++) {
            char c = lower.charAt(i);
            boolean letter = c >= 'a' && c <= 'z';
            if (i == 0 ? !letter : !(letter || c >= '0' && c <= '9' || c == '+' || c == '-' || c == '.')) return false;
        }
        int end = colon + 1;
        while (end < lower.length() && lower.charAt(end) >= '0' && lower.charAt(end) <= '9') end++;
        boolean port = end > colon + 1 && (end == lower.length() || "/?#".indexOf(lower.charAt(end)) >= 0);
        // A name without a dot followed by digits is "tel:112", not a host with a port.
        return !port || lower.substring(0, colon).indexOf('.') < 0;
    }

    private static boolean validPort(String text) {
        if (text.isEmpty() || text.length() > 5) return false;
        for (int i = 0; i < text.length(); i++) if (text.charAt(i) < '0' || text.charAt(i) > '9') return false;
        int port = Integer.parseInt(text);
        return port >= 1 && port <= 65535;
    }

    private static boolean isIpv4(String name) {
        String[] parts = name.split("\\.", -1);
        if (parts.length != 4) return false;
        for (String part : parts) {
            if (part.isEmpty() || part.length() > 3) return false;
            for (int i = 0; i < part.length(); i++) if (part.charAt(i) < '0' || part.charAt(i) > '9') return false;
            if (Integer.parseInt(part) > 255) return false;
        }
        return true;
    }

    /** At least two labels of letters, digits and hyphens; the last one is not a number. */
    private static boolean validName(String name) {
        if (name.length() > 253) return false;
        String[] labels = name.split("\\.", -1);
        if (labels.length < 2) return false;
        for (String label : labels) {
            if (label.isEmpty() || label.length() > 63) return false;
            if (label.charAt(0) == '-' || label.charAt(label.length() - 1) == '-') return false;
            for (int i = 0; i < label.length(); i++) {
                char c = label.charAt(i);
                if (!(Character.isLetterOrDigit(c) || c == '-')) return false;
            }
        }
        String last = labels[labels.length - 1];
        for (int i = 0; i < last.length(); i++) if (!Character.isDigit(last.charAt(i))) return true;
        return false;
    }
}
