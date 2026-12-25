package com.welt.launcher;

import android.app.Activity;
import android.net.http.SslCertificate;
import android.net.http.SslError;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.SslErrorHandler;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.TextView;
import java.util.ArrayList;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowWebView;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

/** The browser of the video tab on the Android 6 API: what it opens, what it refuses and how it is covered. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 23, manifest = Config.NONE)
@LooperMode(LooperMode.Mode.PAUSED)
public class VideoPanelTest {
    @org.junit.Rule public final RussianTexts russianTexts = new RussianTexts();

    private static final String SITE = "https://m.youtube.com/";
    private final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
    private int settingsOpened, turnsAsked;

    private VideoPanel show(String title, String url) {
        VideoPanel panel = new VideoPanel(activity, new VideoPanel.Host() {
            @Override public void openVideoSettings() { settingsOpened++; }
            @Override public void rotateScreen() { turnsAsked++; }
            @Override public void fullscreenChanged() { }
        });
        panel.setSite(title, url);
        activity.setContentView(panel);
        panel.setHostActive(true);
        panel.setHostVisible(true);
        panel.layout(0, 0, 900, 1300);
        shadowOf(Looper.getMainLooper()).idle();
        return panel;
    }

    private static <T extends View> void collect(View root, Class<T> type, ArrayList<T> found) {
        if (type.isInstance(root)) found.add(type.cast(root));
        if (!(root instanceof ViewGroup)) return;
        ViewGroup group = (ViewGroup) root;
        for (int i = 0; i < group.getChildCount(); i++) collect(group.getChildAt(i), type, found);
    }

    private static WebView browser(View root) {
        ArrayList<WebView> found = new ArrayList<>();
        collect(root, WebView.class, found);
        assertTrue("one browser at most", found.size() <= 1);
        return found.isEmpty() ? null : found.get(0);
    }

    private static TextView text(View root, String start) {
        ArrayList<TextView> found = new ArrayList<>();
        collect(root, TextView.class, found);
        for (TextView view : found) if (view.getText().toString().startsWith(start)) return view;
        return null;
    }

    private static ImageButton tool(View root, String description) {
        ArrayList<ImageButton> found = new ArrayList<>();
        collect(root, ImageButton.class, found);
        for (ImageButton button : found) if (description.contentEquals(button.getContentDescription())) return button;
        throw new AssertionError("Missing button: " + description);
    }

    private static boolean shown(View view) {
        for (View at = view; at != null; at = at.getParent() instanceof View ? (View) at.getParent() : null) {
            if (at.getVisibility() != View.VISIBLE) return false;
        }
        return true;
    }

    @Test public void opensTheChosenSiteInABrowserWithoutAccessToTheHeadUnit() {
        VideoPanel panel = show("YouTube", SITE);
        WebView web = browser(panel);
        assertNotNull(web);
        assertEquals(SITE, shadowOf(web).getLastLoadedUrl());
        assertEquals("YouTube", text(panel, "YouTube").getText().toString());
        WebSettings options = web.getSettings();
        assertTrue(options.getJavaScriptEnabled());
        assertTrue(options.getDomStorageEnabled());
        assertFalse(options.getMediaPlaybackRequiresUserGesture());
        assertFalse("no files", options.getAllowFileAccess());
        assertFalse("no content providers", options.getAllowContentAccess());
        assertFalse(options.getAllowFileAccessFromFileURLs());
        assertFalse(options.getAllowUniversalAccessFromFileURLs());
        assertFalse("links never open a second window", options.supportMultipleWindows());
        assertTrue("touch version of the sites", options.getUserAgentString().contains("Mobile"));
        assertNull("nothing of the launcher is exposed to pages", shadowOf(web).getJavascriptInterface("welt"));
        assertTrue(shown(web));
        assertFalse("no message over a page that loads", shown(text(panel, "В движении")));
    }

    @Test public void linksThatWouldStartAnotherApplicationAreIgnored() {
        VideoPanel panel = show("YouTube", SITE);
        WebView web = browser(panel);
        WebViewClient pages = shadowOf(web).getWebViewClient();
        for (String url : new String[]{"https://m.youtube.com/watch?v=1", "http://example.com/", "about:blank"}) {
            assertFalse(url, pages.shouldOverrideUrlLoading(web, url));
        }
        for (String url : new String[]{"intent://scan/#Intent;scheme=zxing;end", "market://details?id=x", "vnd.youtube:x",
                "tel:112", "file:///sdcard/x.html", "content://settings/system"}) {
            assertTrue(url, pages.shouldOverrideUrlLoading(web, url));
        }
        assertTrue("nothing was started", shadowOf(activity).getNextStartedActivity() == null);
    }

    @Test public void pictureIsCoveredInMotionAndThePageKeepsRunning() {
        VideoPanel panel = show("YouTube", SITE);
        WebView web = browser(panel);
        TextView curtain = text(panel, "В движении изображение скрыто");
        assertNotNull(curtain);
        assertFalse(shown(curtain));
        panel.setMoving(true);
        assertTrue(shown(curtain));
        assertTrue("the cover takes the touches", curtain.isClickable());
        assertTrue("the page is not paused, so the sound goes on", shown(web) && !shadowOf(web).wasOnPauseCalled()
                && shadowOf(web).getLastEvaluatedJavascript() == null);
        shadowOf(web).pushEntryToHistory("https://m.youtube.com/a");
        shadowOf(web).pushEntryToHistory("https://m.youtube.com/b");
        assertFalse("no browsing by the back key in motion", panel.handleBack());
        panel.setMoving(false);
        assertFalse(shown(curtain));
        assertTrue(panel.handleBack());
        assertEquals(1, shadowOf(web).getGoBackInvocations());
    }

    @Test public void toolbarGoesBackReloadsReturnsHomeAndOpensSettings() {
        VideoPanel panel = show("YouTube", SITE);
        WebView web = browser(panel);
        ShadowWebView shadow = shadowOf(web);
        WebViewClient pages = shadow.getWebViewClient();
        ImageButton back = tool(panel, "Предыдущая страница");
        assertFalse("nowhere to go back at first", back.isEnabled());
        pages.onPageStarted(web, SITE, null);
        pages.onPageFinished(web, SITE);
        assertTrue("a new site starts with an empty way back", shadow.wasClearHistoryCalled());
        shadow.pushEntryToHistory(SITE);
        shadow.pushEntryToHistory("https://m.youtube.com/watch?v=1");
        pages.doUpdateVisitedHistory(web, "https://m.youtube.com/watch?v=1", false);
        assertTrue(back.isEnabled());
        assertTrue(back.performClick());
        assertEquals(1, shadow.getGoBackInvocations());

        web.loadUrl("https://m.youtube.com/watch?v=1");
        assertTrue(tool(panel, "Обновить страницу").performClick());
        assertEquals(1, shadow.getReloadInvocations());
        assertTrue(tool(panel, "Первая страница сайта").performClick());
        assertEquals(SITE, shadow.getLastLoadedUrl());
        assertTrue(tool(panel, "Настройки видео").performClick());
        assertEquals(1, settingsOpened);
        for (String name : new String[]{"Предыдущая страница", "Обновить страницу", "Первая страница сайта", "Настройки видео"}) {
            ImageButton button = tool(panel, name);
            assertTrue(name + " is a full-size touch target", button.getWidth() >= 48 && button.getHeight() >= 48);
        }
    }

    @Test public void turnButtonIsShownOnlyWhereTheScreenTurns() {
        VideoPanel plain = show("YouTube", SITE);
        ImageButton hidden = tool(plain, "Повернуть экран");
        assertFalse("A device without the screen drive has no turn button", hidden.isShown());
        ImageButton gear = tool(plain, "Настройки видео");
        assertTrue("The settings stay at the right edge of the toolbar", gear.getRight() >= plain.getWidth() - 40);

        org.robolectric.shadows.ShadowSystemProperties.override("persist.sys.hwrotation", "3");
        try {
            VideoPanel panel = show("YouTube", SITE);
            ImageButton turn = tool(panel, "Повернуть экран");
            ImageButton settings = tool(panel, "Настройки видео");
            assertTrue("The turn button is shown where the screen turns", turn.isShown());
            assertTrue("A full-size touch target", turn.getWidth() >= 48 && turn.getHeight() >= 48);
            assertTrue("It stands before the settings, on the same line",
                    turn.getRight() <= settings.getLeft() && turn.getTop() == settings.getTop());
            assertTrue("And after the name of the site", tool(panel, "Первая страница сайта").getRight() <= turn.getLeft());
            assertNotNull("It has a picture", turn.getDrawable());
            assertEquals(0, turnsAsked);
            assertTrue(turn.performClick());
            assertEquals("A press asks the launcher for one turn", 1, turnsAsked);
            assertEquals("And does nothing else", 0, settingsOpened);
            // In landscape the panel is wide and low; the toolbar keeps every button.
            panel.layout(0, 0, 1640, 800);
            shadowOf(Looper.getMainLooper()).idle();
            assertTrue(turn.isShown() && turn.getRight() <= settings.getLeft() && settings.getRight() <= 1640);
        } finally {
            org.robolectric.shadows.ShadowSystemProperties.override("persist.sys.hwrotation", "");
        }
    }

    @Test public void fullScreenVideoCoversTheLauncherAndClosesByTheBackKey() {
        VideoPanel panel = show("YouTube", SITE);
        WebView web = browser(panel);
        WebChromeClient chrome = shadowOf(web).getWebChromeClient();
        ViewGroup content = (ViewGroup) activity.findViewById(android.R.id.content);
        int children = content.getChildCount();
        final int[] hidden = {0};
        WebChromeClient.CustomViewCallback done = new WebChromeClient.CustomViewCallback() {
            @Override public void onCustomViewHidden() { hidden[0]++; }
        };
        View picture = new View(activity);
        chrome.onShowCustomView(picture, done);
        assertEquals(children + 1, content.getChildCount());
        View holder = content.getChildAt(children);
        assertSame(holder, picture.getParent());
        assertEquals(0, hidden[0]);
        assertTrue("the back key closes the video first", panel.handleBack());
        assertEquals(children, content.getChildCount());
        assertEquals(1, hidden[0]);
        assertNull(picture.getParent());

        chrome.onShowCustomView(picture, done);
        assertTrue(tool(content, "Свернуть видео").performClick());
        assertEquals(children, content.getChildCount());
        assertEquals(2, hidden[0]);

        chrome.onShowCustomView(picture, done);
        chrome.onHideCustomView();
        assertEquals("the page may close it itself", children, content.getChildCount());

        chrome.onShowCustomView(picture, done);
        panel.setMoving(true);
        assertEquals("motion closes a full-screen video", children, content.getChildCount());
        int before = hidden[0];
        chrome.onShowCustomView(picture, done);
        assertEquals("and none opens in motion", children, content.getChildCount());
        assertEquals(before + 1, hidden[0]);
        panel.setMoving(false);

        chrome.onShowCustomView(picture, done);
        panel.leaveTab();
        assertEquals("leaving the tab closes it too", children, content.getChildCount());
    }

    /** The second opinion on an issuer, without the network: it answers what the test tells it to. */
    private static final class Opinion extends VideoTrust {
        final ArrayList<String> asked = new ArrayList<>();
        boolean trusted;
        byte[] leaf;

        Opinion() {
            super(new java.util.concurrent.Callable<java.io.InputStream>() {
                @Override public java.io.InputStream call() { return new java.io.ByteArrayInputStream(new byte[0]); }
            }, new java.util.concurrent.Executor() {
                @Override public void execute(Runnable task) { task.run(); }
            });
        }

        @Override void check(String address, byte[] leaf, Verdict verdict) {
            asked.add(address);
            this.leaf = leaf;
            verdict.result(trusted, trusted ? null : "unknown issuer");
        }
    }

    private static Opinion replaceTrust(VideoPanel panel) throws Exception {
        java.lang.reflect.Field field = VideoPanel.class.getDeclaredField("trust");
        field.setAccessible(true);
        ((VideoTrust) field.get(panel)).close();
        Opinion opinion = new Opinion();
        field.set(panel, opinion);
        return opinion;
    }

    /** The first certificate of the root list packed into the application. */
    private static java.security.cert.X509Certificate packedCertificate() throws Exception {
        java.util.Properties config = new java.util.Properties();
        try (java.io.InputStream in = VideoPanelTest.class.getResourceAsStream("/com/android/tools/test_config.properties")) {
            config.load(new java.io.InputStreamReader(in, "UTF-8"));
        }
        try (java.util.zip.ZipFile apk = new java.util.zip.ZipFile(config.getProperty("android_resource_apk"))) {
            java.util.zip.ZipEntry roots = apk.getEntry("assets/video/roots.pem");
            assertNotNull("the root list is packed into the application", roots);
            java.io.ByteArrayOutputStream text = new java.io.ByteArrayOutputStream();
            try (java.io.InputStream in = apk.getInputStream(roots)) {
                byte[] buffer = new byte[8192];
                for (int n; (n = in.read(buffer)) > 0; ) text.write(buffer, 0, n);
            }
            String pem = text.toString("US-ASCII");
            int from = pem.indexOf("-----BEGIN CERTIFICATE-----"), to = pem.indexOf("-----END CERTIFICATE-----", from);
            byte[] first = pem.substring(from, to + 25).getBytes("US-ASCII");
            return (java.security.cert.X509Certificate) java.security.cert.CertificateFactory.getInstance("X.509")
                    .generateCertificate(new java.io.ByteArrayInputStream(first));
        }
    }

    /**
     * The certificate as the WebView reports it. The platform constructor needs a library the test
     * runtime lacks, so the object is assembled field by field.
     */
    private static SslCertificate reported(java.security.cert.X509Certificate x509) throws Exception {
        java.lang.reflect.Field access = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe");
        access.setAccessible(true);
        Object unsafe = access.get(null);
        java.lang.reflect.Method allocate = unsafe.getClass().getMethod("allocateInstance", Class.class);
        SslCertificate certificate = (SslCertificate) allocate.invoke(unsafe, SslCertificate.class);
        for (String name : new String[]{"mIssuedTo", "mIssuedBy"}) {
            java.lang.reflect.Field field = SslCertificate.class.getDeclaredField(name);
            field.setAccessible(true);
            field.set(certificate, allocate.invoke(unsafe, SslCertificate.DName.class));
        }
        java.lang.reflect.Field field = SslCertificate.class.getDeclaredField("mX509Certificate");
        field.setAccessible(true);
        field.set(certificate, x509);
        return certificate;
    }

    @Test public void certificateProblemsAreRefusedAndExplained() throws Exception {
        VideoPanel panel = show("YouTube", SITE);
        WebView web = browser(panel);
        WebViewClient pages = shadowOf(web).getWebViewClient();
        pages.onPageStarted(web, SITE, null);
        Opinion opinion = replaceTrust(panel);
        java.security.cert.X509Certificate x509 = packedCertificate();
        SslCertificate certificate = reported(x509);

        // A picture from another host: refused silently.
        SslErrorHandler other = Shadow.newInstanceOf(SslErrorHandler.class);
        pages.onReceivedSslError(web, other, new SslError(SslError.SSL_EXPIRED, certificate, "https://cdn.example/a.png"));
        assertTrue(shadowOf(other).wasCancelCalled());
        assertFalse(shadowOf(other).wasProceedCalled());
        TextView early = text(panel, "Не удалось открыть сайт");
        assertTrue("no message for a refused picture", early == null || !shown(early));

        // An issuer the head unit does not know and the current root list does: the page goes on.
        opinion.trusted = true;
        SslErrorHandler known = Shadow.newInstanceOf(SslErrorHandler.class);
        pages.onReceivedSslError(web, known, new SslError(SslError.SSL_UNTRUSTED, certificate, SITE));
        assertTrue(shadowOf(known).wasProceedCalled());
        assertFalse(shadowOf(known).wasCancelCalled());
        assertEquals(1, opinion.asked.size());
        assertEquals(SITE, opinion.asked.get(0));
        assertArrayEquals("the site's own certificate is what gets checked", x509.getEncoded(), opinion.leaf);
        assertTrue(text(panel, "Не удалось открыть сайт") == null || !shown(text(panel, "Не удалось открыть сайт")));

        // Anything besides an unknown issuer is refused without asking: the second opinion covers the issuer only.
        opinion.asked.clear();
        for (int kind : new int[]{SslError.SSL_EXPIRED, SslError.SSL_IDMISMATCH, SslError.SSL_DATE_INVALID,
                SslError.SSL_INVALID, SslError.SSL_NOTYETVALID}) {
            SslErrorHandler handler = Shadow.newInstanceOf(SslErrorHandler.class);
            pages.onReceivedSslError(web, handler, new SslError(kind, certificate, SITE));
            assertTrue("error " + kind + " is refused", shadowOf(handler).wasCancelCalled());
            assertFalse("error " + kind + " is never waved through", shadowOf(handler).wasProceedCalled());
            SslError both = new SslError(SslError.SSL_UNTRUSTED, certificate, SITE);
            both.addError(kind);
            SslErrorHandler mixed = Shadow.newInstanceOf(SslErrorHandler.class);
            pages.onReceivedSslError(web, mixed, both);
            assertTrue("an unknown issuer with error " + kind + " is refused", shadowOf(mixed).wasCancelCalled());
            assertFalse(shadowOf(mixed).wasProceedCalled());
        }
        assertTrue("no second opinion on other problems", opinion.asked.isEmpty());

        // A report without a readable certificate is refused as well.
        SslErrorHandler blank = Shadow.newInstanceOf(SslErrorHandler.class);
        pages.onReceivedSslError(web, blank, new SslError(SslError.SSL_UNTRUSTED, reported(null), SITE));
        assertTrue(shadowOf(blank).wasCancelCalled());
        assertFalse(shadowOf(blank).wasProceedCalled());
        assertTrue(opinion.asked.isEmpty());

        // An issuer nobody knows: refused with a reason and a way to try again.
        web.loadUrl(SITE);
        pages.onPageStarted(web, SITE, null);
        opinion.trusted = false;
        SslErrorHandler unknown = Shadow.newInstanceOf(SslErrorHandler.class);
        pages.onReceivedSslError(web, unknown, new SslError(SslError.SSL_UNTRUSTED, certificate, SITE));
        assertTrue(shadowOf(unknown).wasCancelCalled());
        assertFalse(shadowOf(unknown).wasProceedCalled());
        assertEquals(1, opinion.asked.size());
        TextView message = text(panel, "Не удалось открыть сайт");
        assertNotNull(message);
        assertTrue(shown(message));
        assertTrue(message.getText().toString(), message.getText().toString().contains("Защищённое соединение отклонено"));
        // The error that the WebView reports after the refusal does not replace the reason.
        pages.onPageStarted(web, SITE, null);
        assertTrue("the reason stays over the failed page", shown(message));
        ArrayList<Button> buttons = new ArrayList<>();
        collect(panel, Button.class, buttons);
        Button retry = null;
        for (Button button : buttons) if ("Повторить".contentEquals(button.getText())) retry = button;
        assertNotNull(retry);
        assertTrue(shown(retry));
        web.loadUrl("about:blank");
        assertTrue(retry.performClick());
        assertEquals("the retry opens the page again", SITE, shadowOf(web).getLastLoadedUrl());
        assertFalse(shown(message));
    }

    @Test public void withoutAnAddressTheTabSaysSoAndOffersTheSettings() {
        VideoPanel panel = show("Свой адрес", null);
        assertNull("no browser without an address", browser(panel));
        TextView message = text(panel, "Адрес сайта не задан");
        assertNotNull(message);
        assertTrue(shown(message));
        ArrayList<Button> buttons = new ArrayList<>();
        collect(panel, Button.class, buttons);
        Button open = null;
        for (Button button : buttons) if ("Настройки видео".contentEquals(button.getText())) open = button;
        assertNotNull(open);
        assertTrue(open.performClick());
        assertEquals(1, settingsOpened);
        panel.setSite("example.com", "https://example.com/tv");
        WebView web = browser(panel);
        assertNotNull(web);
        assertEquals("https://example.com/tv", shadowOf(web).getLastLoadedUrl());
        assertFalse(shown(message));
        assertEquals("example.com", text(panel, "example.com").getText().toString());
        panel.setSite("RUTUBE", "https://rutube.ru/");
        assertSame("a new site reuses the browser", web, browser(panel));
        assertEquals("https://rutube.ru/", shadowOf(web).getLastLoadedUrl());
        panel.setSite("Свой адрес", null);
        assertTrue(shown(message));
        assertEquals("the old page is not left behind the message", "about:blank", shadowOf(web).getLastLoadedUrl());
    }

    @Test public void pageIsPausedOutOfSightAndFreedWithTheTab() {
        VideoPanel panel = show("YouTube", SITE);
        WebView web = browser(panel);
        ShadowWebView shadow = shadowOf(web);
        assertFalse("a page in sight runs", shadow.wasOnPauseCalled());
        assertNull(shadow.getLastEvaluatedJavascript());
        panel.setHostActive(false);
        assertTrue(shadow.wasOnPauseCalled());
        String stop = shadow.getLastEvaluatedJavascript();
        assertTrue("the players are told to stop: " + stop, stop != null && stop.contains("video,audio") && stop.contains(".pause()"));
        assertFalse("in the JavaScript the old engine knows", stop.contains("=>") || stop.contains("?.") || stop.contains("let ")
                || stop.contains("const "));
        assertFalse(shadow.wasOnResumeCalled());
        panel.setHostActive(true);
        assertTrue(shadow.wasOnResumeCalled());
        panel.leaveTab();
        assertEquals(View.GONE, panel.getVisibility());
        panel.setHostVisible(true);
        panel.setHostActive(true);
        assertSame("the loaded page is kept while another tab is open", web, browser(panel));
        assertEquals(SITE, shadow.getLastLoadedUrl());
        assertFalse(shadow.wasDestroyCalled());
        panel.destroy();
        assertTrue(shadow.wasDestroyCalled());
        assertNull(browser(panel));
        assertFalse(panel.handleBack());
    }
}
