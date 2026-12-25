package com.welt.launcher;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.http.SslCertificate;
import android.net.http.SslError;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.ConsoleMessage;
import android.webkit.DownloadListener;
import android.webkit.GeolocationPermissions;
import android.webkit.PermissionRequest;
import android.webkit.SslErrorHandler;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import java.io.InputStream;
import java.util.concurrent.Callable;
import java.util.concurrent.Executor;

/**
 * The video tab: the system WebView under a short toolbar. It lies over the panel of the dashboard
 * like the navigation views. Pages get no access to files, location, camera or other applications.
 * The toolbar also turns the screen of the head unit, for a wide picture.
 */
final class VideoPanel extends FrameLayout {
    interface Host {
        void openVideoSettings();
        /** Turn the screen of the head unit to its other position. */
        void rotateScreen();
        /** A full-screen video has covered the launcher or gone. */
        void fullscreenChanged();
    }

    private static final String TAG = "WeltVideo";
    private static final String ROOTS = "video/roots.pem";
    /** Stops the players of the page; written for the JavaScript of 2018. */
    private static final String STOP_PLAYERS = "(function(){var m=document.querySelectorAll('video,audio');for(var i=0;i<m.length;i++){try{m[i].pause();}catch(e){}}})()";
    /** Console errors written to the log for one page; enough to see why a site does not start. */
    private static final int CONSOLE_LINES = 12;

    private final Host host;
    private final LinearLayout toolbar, notice;
    private final ImageButton back, reload, home, rotate, settings;
    private final TextView title, message, curtain;
    private final Button noticeAction;
    private final ProgressBar progress;
    private final FrameLayout stage;
    private final Handler main = new Handler(Looper.getMainLooper());
    private WebView web;
    private VideoTrust trust;
    private String siteTitle = "", startUrl, openedStart, pageUrl;
    private boolean hostVisible, hostActive, moving, unavailable, freshHistory, certificateNotice;
    private int consoleLines;
    private Runnable noticeRun;
    private FrameLayout fullscreenHolder;
    private WebChromeClient.CustomViewCallback fullscreenDone;

    VideoPanel(Context context, Host host) {
        super(context);
        this.host = host;
        setClipToOutline(true);
        setVisibility(GONE);

        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        addView(column, new LayoutParams(-1, -1));

        toolbar = new LinearLayout(context);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        back = toolButton(Icon.BACK, Lang.t("Предыдущая страница"));
        back.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View view) { if (web != null && web.canGoBack()) web.goBack(); }
        });
        reload = toolButton(Icon.RELOAD, Lang.t("Обновить страницу"));
        reload.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View view) { retry(); }
        });
        home = toolButton(Icon.HOME, Lang.t("Первая страница сайта"));
        home.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View view) {
                openedStart = null;
                openStart();
            }
        });
        title = new TextView(context);
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        title.setTextSize(20);
        title.setGravity(Gravity.CENTER_VERTICAL);
        title.setPadding(dp(12), 0, dp(12), 0);
        rotate = toolButton(Icon.ROTATE, Lang.t("Повернуть экран"));
        rotate.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View view) { VideoPanel.this.host.rotateScreen(); }
        });
        // Only a head unit with the screen drive has something to turn.
        rotate.setVisibility(ScreenRotation.isSupported() ? VISIBLE : GONE);
        settings = toolButton(Icon.SETTINGS, Lang.t("Настройки видео"));
        settings.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View view) { VideoPanel.this.host.openVideoSettings(); }
        });
        toolbar.addView(back, new LinearLayout.LayoutParams(dp(64), dp(64)));
        toolbar.addView(reload, new LinearLayout.LayoutParams(dp(64), dp(64)));
        toolbar.addView(home, new LinearLayout.LayoutParams(dp(64), dp(64)));
        toolbar.addView(title, new LinearLayout.LayoutParams(0, dp(64), 1));
        toolbar.addView(rotate, new LinearLayout.LayoutParams(dp(64), dp(64)));
        toolbar.addView(settings, new LinearLayout.LayoutParams(dp(64), dp(64)));
        column.addView(toolbar, new LinearLayout.LayoutParams(-1, dp(64)));

        progress = new ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        progress.setVisibility(INVISIBLE);
        column.addView(progress, new LinearLayout.LayoutParams(-1, dp(3)));

        stage = new FrameLayout(context);
        column.addView(stage, new LinearLayout.LayoutParams(-1, 0, 1));

        notice = new LinearLayout(context);
        notice.setOrientation(LinearLayout.VERTICAL);
        notice.setGravity(Gravity.CENTER);
        notice.setPadding(dp(24), dp(16), dp(24), dp(16));
        notice.setClickable(true);
        notice.setVisibility(GONE);
        message = new TextView(context);
        message.setGravity(Gravity.CENTER);
        message.setTextSize(20);
        notice.addView(message);
        noticeAction = new Button(context);
        noticeAction.setAllCaps(false);
        noticeAction.setTextSize(18);
        noticeAction.setMinHeight(dp(56));
        noticeAction.setPadding(dp(24), 0, dp(24), 0);
        noticeAction.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View view) { if (noticeRun != null) noticeRun.run(); }
        });
        LinearLayout.LayoutParams action = new LinearLayout.LayoutParams(-2, -2);
        action.topMargin = dp(16);
        notice.addView(noticeAction, action);
        stage.addView(notice, new LayoutParams(-1, -1));

        curtain = new TextView(context);
        curtain.setText(Lang.t("В движении изображение скрыто.\nЗвук продолжает играть."));
        curtain.setGravity(Gravity.CENTER);
        curtain.setTextSize(22);
        curtain.setClickable(true);
        curtain.setVisibility(GONE);
        stage.addView(curtain, new LayoutParams(-1, -1));

        applyTheme();
        updateButtons();
    }

    /** Colours follow the dashboard theme; called again when the driver switches it. */
    /** The words on the panel follow the language of the settings. */
    void languageChanged() {
        back.setContentDescription(Lang.t("Предыдущая страница"));
        reload.setContentDescription(Lang.t("Обновить страницу"));
        home.setContentDescription(Lang.t("Первая страница сайта"));
        rotate.setContentDescription(Lang.t("Повернуть экран"));
        settings.setContentDescription(Lang.t("Настройки видео"));
        curtain.setText(Lang.t("В движении изображение скрыто.\nЗвук продолжает играть."));
    }

    void applyTheme() {
        Theme theme = Theme.get();
        GradientDrawable background = new GradientDrawable();
        background.setColor(theme.solidCard());
        background.setCornerRadius(dp(14));
        setBackground(background);
        toolbar.setBackgroundColor(theme.solidCard());
        stage.setBackgroundColor(theme.solidCard());
        notice.setBackgroundColor(theme.solidCard());
        curtain.setBackgroundColor(theme.solidCard());
        title.setTextColor(theme.text);
        message.setTextColor(theme.text);
        curtain.setTextColor(theme.muted);
        GradientDrawable action = new GradientDrawable();
        action.setColor(theme.accent);
        action.setCornerRadius(dp(14));
        noticeAction.setBackground(new RippleDrawable(ColorStateList.valueOf(theme.ripple), action, null));
        noticeAction.setTextColor(theme.accentInk);
        noticeAction.setStateListAnimator(null);
        progress.setProgressTintList(ColorStateList.valueOf(theme.accent));
        progress.setProgressBackgroundTintList(ColorStateList.valueOf(Color.TRANSPARENT));
        paint(back, Icon.BACK, theme);
        paint(reload, Icon.RELOAD, theme);
        paint(home, Icon.HOME, theme);
        paint(rotate, Icon.ROTATE, theme);
        paint(settings, Icon.SETTINGS, theme);
        if (web != null) web.setBackgroundColor(theme.solidCard());
    }

    /** Name for the toolbar and the first page of the tab; null while an own address is not typed. */
    void setSite(String name, String url) {
        siteTitle = name == null ? "" : name;
        title.setText(siteTitle);
        boolean changed = url == null ? startUrl != null : !url.equals(startUrl);
        startUrl = url;
        if (changed || url == null) openStart();
    }

    void setHostVisible(boolean visible) {
        if (hostVisible == visible) return;
        hostVisible = visible;
        setVisibility(visible ? VISIBLE : GONE);
        if (visible) {
            openStart();
        } else {
            leaveFullscreen();
            setHostActive(false);
        }
    }

    /**
     * A page out of sight is paused. Its players are stopped first: pausing the old WebView alone
     * does not promise that the sound ends.
     */
    void setHostActive(boolean active) {
        if (hostActive == active) return;
        hostActive = active;
        if (web == null) return;
        if (active) {
            web.onResume();
        } else {
            try {
                web.evaluateJavascript(STOP_PLAYERS, null);
            } catch (RuntimeException unavailable) {
                Log.w(TAG, "players not stopped: " + unavailable);
            }
            web.onPause();
        }
    }

    void leaveTab() { setHostVisible(false); }

    /** Covers the picture while the car moves. The page keeps running, so the sound goes on. */
    void setMoving(boolean value) {
        if (moving == value) return;
        moving = value;
        curtain.setVisibility(value ? VISIBLE : GONE);
        if (value) leaveFullscreen();
    }

    /** @return true when the back key was used here: to close a full-screen video or to go a page back */
    boolean handleBack() {
        if (fullscreenHolder != null) {
            leaveFullscreen();
            return true;
        }
        if (hostVisible && !moving && web != null && web.canGoBack()) {
            web.goBack();
            return true;
        }
        return false;
    }

    /** Frees the browser when the tab is switched off in the settings. */
    void destroy() {
        leaveFullscreen();
        hostVisible = false;
        if (trust != null) {
            trust.close();
            trust = null;
        }
        if (web != null) {
            WebView old = web;
            web = null;
            stage.removeView(old);
            old.stopLoading();
            old.destroy();
        }
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        openStart();
    }

    @Override protected void onDetachedFromWindow() {
        leaveFullscreen();
        super.onDetachedFromWindow();
    }

    private void openStart() {
        if (!hostVisible || !isAttachedToWindow()) return;
        if (startUrl == null) {
            openedStart = null;
            if (web != null) {
                web.stopLoading();
                web.loadUrl("about:blank");
            }
            showNotice(Lang.t("Адрес сайта не задан.\nУкажите его в настройках видео."), Lang.t("Настройки видео"), new Runnable() {
                @Override public void run() { host.openVideoSettings(); }
            });
            return;
        }
        if (startUrl.equals(openedStart)) return;
        if (web == null && !unavailable) createWeb();
        if (web == null) return;
        openedStart = startUrl;
        freshHistory = true;
        load(startUrl);
    }

    private void load(String url) {
        hideNotice();
        pageUrl = url;
        Log.i(TAG, "open " + brief(url));
        web.loadUrl(url);
    }

    private void retry() {
        if (web == null) {
            openedStart = null;
            openStart();
            return;
        }
        String current = web.getUrl();
        if (notice.getVisibility() == VISIBLE || current == null || !VideoSites.staysInTab(current)
                || current.startsWith("about:")) {
            String target = pageUrl != null ? pageUrl : startUrl;
            if (target != null) load(target);
        } else {
            web.reload();
        }
    }

    private void createWeb() {
        Context context = getContext();
        try {
            if ("1".equals(systemProperty("debug.welt.video"))) WebView.setWebContentsDebuggingEnabled(true);
            web = new WebView(context);
        } catch (RuntimeException | LinkageError missing) {
            Log.w(TAG, "no WebView: " + missing);
            unavailable = true;
            web = null;
            showNotice(Lang.t("На этом головном устройстве недоступен системный WebView."), null, null);
            return;
        }
        WebSettings options = web.getSettings();
        options.setJavaScriptEnabled(true);
        options.setDomStorageEnabled(true);
        options.setDatabaseEnabled(true);
        options.setMediaPlaybackRequiresUserGesture(false);
        options.setUseWideViewPort(true);
        options.setLoadWithOverviewMode(true);
        options.setSupportZoom(true);
        options.setBuiltInZoomControls(true);
        options.setDisplayZoomControls(false);
        options.setSupportMultipleWindows(false);
        options.setJavaScriptCanOpenWindowsAutomatically(false);
        // Pages stay on the network: no files, no content providers, no location.
        options.setAllowFileAccess(false);
        options.setAllowContentAccess(false);
        options.setAllowFileAccessFromFileURLs(false);
        options.setAllowUniversalAccessFromFileURLs(false);
        options.setGeolocationEnabled(false);
        options.setSaveFormData(false);
        options.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        options.setUserAgentString(VideoSites.mobileUserAgent(options.getUserAgentString()));
        Log.i(TAG, "agent " + options.getUserAgentString());
        web.setWebViewClient(new Pages());
        web.setWebChromeClient(new Chrome());
        web.setDownloadListener(new DownloadListener() {
            @Override public void onDownloadStart(String url, String agent, String disposition, String type, long length) {
                Notice.show(getContext(), Lang.t("Вкладка не сохраняет файлы"));
            }
        });
        web.setFocusable(true);
        web.setFocusableInTouchMode(true);
        web.setOverScrollMode(OVER_SCROLL_NEVER);
        web.setBackgroundColor(Theme.get().solidCard());
        stage.addView(web, 0, new LayoutParams(-1, -1));
        if (!hostActive) web.onPause();
        final Context application = context.getApplicationContext();
        trust = new VideoTrust(new Callable<InputStream>() {
            @Override public InputStream call() throws Exception { return application.getAssets().open(ROOTS); }
        }, new Executor() {
            @Override public void execute(Runnable task) { main.post(task); }
        });
    }

    private void updateButtons() {
        boolean canGoBack = web != null && web.canGoBack();
        back.setEnabled(canGoBack);
        back.setAlpha(canGoBack ? 1f : .35f);
    }

    private void showNotice(String text, String actionLabel, Runnable action) {
        message.setText(text);
        noticeRun = action;
        noticeAction.setText(actionLabel == null ? "" : actionLabel);
        noticeAction.setVisibility(actionLabel == null ? GONE : VISIBLE);
        notice.setVisibility(VISIBLE);
        progress.setVisibility(INVISIBLE);
    }

    private void hideNotice() {
        certificateNotice = false;
        noticeRun = null;
        notice.setVisibility(GONE);
    }

    private void fail(String reason) {
        showNotice(Lang.t("Не удалось открыть сайт.\n") + reason, Lang.t("Повторить"), new Runnable() {
            @Override public void run() { retry(); }
        });
    }

    private static String explain(int code, CharSequence description) {
        switch (code) {
            case WebViewClient.ERROR_HOST_LOOKUP: return Lang.t("Адрес не найден или нет связи с Интернетом.");
            case WebViewClient.ERROR_CONNECT:
            case WebViewClient.ERROR_IO: return Lang.t("Нет соединения с сайтом.");
            case WebViewClient.ERROR_TIMEOUT: return Lang.t("Сайт не ответил вовремя.");
            case WebViewClient.ERROR_FAILED_SSL_HANDSHAKE: return Lang.t("Защищённое соединение не установлено.");
            case WebViewClient.ERROR_BAD_URL:
            case WebViewClient.ERROR_UNSUPPORTED_SCHEME: return Lang.t("Такой адрес открыть нельзя.");
            default: return description == null || description.length() == 0 ? Lang.t("Ошибка ") + code : description.toString();
        }
    }

    private static String certificateProblem(SslError error) {
        if (error.hasError(SslError.SSL_IDMISMATCH)) return Lang.t("Сертификат выдан другому сайту.");
        if (error.hasError(SslError.SSL_EXPIRED) || error.hasError(SslError.SSL_NOTYETVALID)
                || error.hasError(SslError.SSL_DATE_INVALID)) {
            return Lang.t("Срок сертификата сайта истёк, или на головном устройстве неверная дата.");
        }
        return Lang.t("Сертификат сайта не подтверждён.");
    }

    /** The WebView hands over the server's own certificate; its issuers are fetched by {@link VideoTrust}. */
    private static byte[] encoded(SslCertificate certificate) {
        if (certificate == null) return null;
        try {
            Bundle saved = SslCertificate.saveState(certificate);
            return saved == null ? null : saved.getByteArray("x509-certificate");
        } catch (RuntimeException unreadable) {
            // Without the certificate there is nothing to check, and the connection is refused.
            return null;
        }
    }

    private void refuse(SslErrorHandler handler, SslError error, String reason) {
        handler.cancel();
        String address = error.getUrl();
        Log.w(TAG, "certificate refused for " + brief(address) + ": " + reason);
        // Only the page itself deserves a message; a refused picture or script just stays out.
        if (pageUrl != null && VideoSites.host(pageUrl).equalsIgnoreCase(VideoSites.host(String.valueOf(address)))) {
            fail(Lang.t("Защищённое соединение отклонено. ") + certificateProblem(error));
            certificateNotice = true;
        }
    }

    private void enterFullscreen(View picture, WebChromeClient.CustomViewCallback done) {
        View content = moving || fullscreenHolder != null ? null : getRootView().findViewById(android.R.id.content);
        if (!(content instanceof ViewGroup)) {
            done.onCustomViewHidden();
            return;
        }
        FrameLayout holder = new FrameLayout(getContext());
        holder.setBackgroundColor(Color.BLACK);
        holder.setClickable(true);
        holder.addView(picture, new LayoutParams(-1, -1, Gravity.CENTER));
        ImageButton close = new ImageButton(getContext());
        close.setContentDescription(Lang.t("Свернуть видео"));
        close.setScaleType(ImageButton.ScaleType.CENTER);
        close.setImageDrawable(new IconDrawable(Icon.CLOSE, 0xffffffff, 0x99000000, dp(52)));
        close.setBackground(null);
        close.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View view) { leaveFullscreen(); }
        });
        LayoutParams corner = new LayoutParams(dp(72), dp(72), Gravity.TOP | Gravity.END);
        holder.addView(close, corner);
        LayoutParams whole = new LayoutParams(-1, -1);
        // The dashboard's bottom padding is the strip the driver reserved above the climate bar.
        if (getParent() instanceof View) whole.bottomMargin = ((View) getParent()).getPaddingBottom();
        ((ViewGroup) content).addView(holder, whole);
        fullscreenHolder = holder;
        fullscreenDone = done;
        host.fullscreenChanged();
    }

    /** True while a video covers the whole launcher. */
    boolean isFullscreen() { return fullscreenHolder != null; }

    private void leaveFullscreen() {
        FrameLayout holder = fullscreenHolder;
        if (holder == null) return;
        WebChromeClient.CustomViewCallback done = fullscreenDone;
        fullscreenHolder = null;
        fullscreenDone = null;
        if (holder.getParent() instanceof ViewGroup) ((ViewGroup) holder.getParent()).removeView(holder);
        holder.removeAllViews();
        host.fullscreenChanged();
        if (done != null) done.onCustomViewHidden();
    }

    private ImageButton toolButton(Icon icon, String description) {
        ImageButton button = new ImageButton(getContext());
        button.setContentDescription(description);
        button.setScaleType(ImageButton.ScaleType.CENTER);
        button.setPadding(0, 0, 0, 0);
        return button;
    }

    private void paint(ImageButton button, Icon icon, Theme theme) {
        button.setImageDrawable(new IconDrawable(icon, theme.text, 0, dp(30)));
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(theme.ripple), null, new ColorDrawable(Color.WHITE)));
    }

    private static String systemProperty(String name) {
        try {
            return (String) Class.forName("android.os.SystemProperties").getMethod("get", String.class).invoke(null, name);
        } catch (Exception | LinkageError unavailable) {
            return "";
        }
    }

    private static String brief(String url) {
        if (url == null) return "null";
        return url.length() > 120 ? url.substring(0, 120) + "…" : url;
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    private final class Pages extends WebViewClient {
        @SuppressWarnings("deprecation")
        @Override public boolean shouldOverrideUrlLoading(WebView view, String url) {
            if (VideoSites.staysInTab(url)) return false;
            // intent:, market:, tel: and the like would start another application.
            Log.i(TAG, "ignored " + brief(url));
            return true;
        }

        @Override public void onPageStarted(WebView view, String url, Bitmap icon) {
            pageUrl = url;
            consoleLines = 0;
            if (!certificateNotice) hideNotice();
            Log.i(TAG, "started " + brief(url));
            updateButtons();
        }

        @Override public void onPageFinished(WebView view, String url) {
            Log.i(TAG, "finished " + brief(url));
            if (freshHistory && url != null && !url.startsWith("about:")) {
                // A new site starts with an empty way back.
                freshHistory = false;
                view.clearHistory();
            }
            progress.setVisibility(INVISIBLE);
            updateButtons();
        }

        @Override public void doUpdateVisitedHistory(WebView view, String url, boolean reload) { updateButtons(); }

        @Override public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
            if (!request.isForMainFrame()) return;
            Log.w(TAG, "error " + error.getErrorCode() + " " + error.getDescription() + " " + brief(String.valueOf(request.getUrl())));
            if (!certificateNotice) fail(explain(error.getErrorCode(), error.getDescription()));
        }

        @Override public void onReceivedSslError(WebView view, final SslErrorHandler handler, final SslError error) {
            final byte[] leaf = encoded(error.getCertificate());
            boolean onlyUnknownIssuer = error.hasError(SslError.SSL_UNTRUSTED) && !error.hasError(SslError.SSL_EXPIRED)
                    && !error.hasError(SslError.SSL_NOTYETVALID) && !error.hasError(SslError.SSL_IDMISMATCH)
                    && !error.hasError(SslError.SSL_DATE_INVALID) && !error.hasError(SslError.SSL_INVALID);
            if (!onlyUnknownIssuer || leaf == null || trust == null) {
                refuse(handler, error, "error " + error.getPrimaryError());
                return;
            }
            // The 2016 trust store does not know the issuer. Ask the current root list before giving up.
            trust.check(error.getUrl(), leaf, new VideoTrust.Verdict() {
                @Override public void result(boolean trusted, String reason) {
                    if (trusted) handler.proceed();
                    else refuse(handler, error, String.valueOf(reason));
                }
            });
        }
    }

    private final class Chrome extends WebChromeClient {
        @Override public void onProgressChanged(WebView view, int value) {
            progress.setProgress(value);
            progress.setVisibility(value < 100 && notice.getVisibility() != VISIBLE ? VISIBLE : INVISIBLE);
        }

        @Override public void onShowCustomView(View view, CustomViewCallback done) { enterFullscreen(view, done); }

        @Override public void onHideCustomView() { leaveFullscreen(); }

        @Override public boolean onConsoleMessage(ConsoleMessage line) {
            if (line.messageLevel() == ConsoleMessage.MessageLevel.ERROR && consoleLines < CONSOLE_LINES) {
                consoleLines++;
                Log.w(TAG, "console " + brief(line.message()) + " @ " + brief(line.sourceId()) + ":" + line.lineNumber());
            }
            return true;
        }

        @Override public void onPermissionRequest(PermissionRequest request) { request.deny(); }

        @Override public void onGeolocationPermissionsShowPrompt(String origin, GeolocationPermissions.Callback answer) {
            answer.invoke(origin, false, false);
        }

        /** Without this the old WebView draws a grey film frame over every video before it starts. */
        @Override public Bitmap getDefaultVideoPoster() {
            return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
        }
    }
}
