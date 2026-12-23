package com.welt.launcher;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.SystemClock;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Navigation content only. DashboardView owns its bounds and the persistent launcher chrome. */
final class OpenHeadUnitPanel extends FrameLayout {
    private static final String STACK_PERMISSION = "android.permission.MANAGE_ACTIVITY_STACKS";
    private static final String TAG = "WeltNavigation";
    private static final long HANDOFF_TIMEOUT_MS = 5000;
    private static final long HANDOFF_CHECK_MS = 200;
    private final FrameLayout screen;
    private final LinearLayout notice;
    private final TextView message;
    private final Button action;
    private final Button setup;
    private final OpenHeadUnitSession.HostBinding hostBinding;
    private boolean hostVisible;
    private OpenHeadUnitSession.Target target;
    private OpenHeadUnitSession monitor;
    private OpenHeadUnitSession.State state = OpenHeadUnitSession.State.UNKNOWN;
    private Android6Projection projection;
    private boolean hostActive, launched, blocked, stateReceived, closedDuringSession;
    private boolean retriedClosedWindow;
    private boolean firstStateOnTab = true;
    private boolean waitingForWireless;
    private long handoffDeadline;
    private boolean deferredWireless;
    private boolean repeatedClaim;
    private OpenHeadUnitSession.WirelessReply wirelessReply;
    private int screenWidth, screenHeight;
    /** Containers made by this process: each one is a display the stock cluster clients add windows for. */
    private static int containers;
    /** Why the last container was released, whichever panel had it: the line about the next one repeats it. */
    private static String lastRelease;
    private final Runnable mount = new Runnable() {
        @Override public void run() { mountIfReady(); }
    };
    private final Runnable checkHandoff = new Runnable() {
        @Override public void run() { updateSessionView(); }
    };

    OpenHeadUnitPanel(Context activity) {
        super(activity);
        hostBinding = new OpenHeadUnitSession.HostBinding(activity);
        setClipToOutline(true);
        setVisibility(GONE);
        screen = new FrameLayout(activity);
        addView(screen, new LayoutParams(-1, -1));
        notice = new LinearLayout(activity);
        notice.setOrientation(LinearLayout.VERTICAL);
        notice.setGravity(Gravity.CENTER);
        notice.setPadding(dp(16), dp(10), dp(16), dp(10));
        notice.setClickable(true);
        addView(notice, new LayoutParams(-1, -1));
        message = new TextView(activity);
        message.setGravity(Gravity.CENTER);
        message.setTextSize(18);
        notice.addView(message);
        action = new Button(activity);
        action.setAllCaps(false);
        action.setMinHeight(dp(48));
        action.setTextSize(16);
        action.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        LinearLayout.LayoutParams button = new LinearLayout.LayoutParams(-2, -2);
        button.topMargin = dp(12);
        notice.addView(action, button);
        setup = new Button(activity);
        setup.setAllCaps(false);
        setup.setText(Lang.t("Настроить подключение"));
        setup.setMinHeight(dp(48));
        setup.setVisibility(GONE);
        setup.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View view) { openSetup(); }
        });
        notice.addView(setup, new LinearLayout.LayoutParams(-2, -2));
        applyTheme();
    }

    /** Colours follow the dashboard theme; called again when the driver switches it. */
    /** The words on the panel follow the language of the settings; a problem stays as written until it is retried. */
    void languageChanged() {
        setup.setText(Lang.t("Настроить подключение"));
        if (hostActive && !blocked) renderState();
    }

    void applyTheme() {
        Theme theme = Theme.get();
        GradientDrawable background = new GradientDrawable();
        background.setColor(theme.solidCard());
        background.setCornerRadius(dp(14));
        setBackground(background);
        notice.setBackgroundColor(theme.solidCard());
        message.setTextColor(theme.text);
        action.setTextColor(theme.accent);
        setup.setTextColor(theme.accent);
    }

    void setHostVisible(boolean visible) {
        if (hostVisible == visible) return;
        hostVisible = visible;
        setVisibility(visible ? VISIBLE : GONE);
        if (!visible) {
            setHostActive(false);
            hostBinding.release();
            firstStateOnTab = true;
        } else if (isAttachedToWindow()) {
            claimVisibleHost(OpenHeadUnitSession.find(getContext()));
        }
    }

    private void claimVisibleHost(OpenHeadUnitSession.Target candidate) {
        if (hostVisible && Build.VERSION.SDK_INT == 23
                && getContext().checkSelfPermission(STACK_PERMISSION) == PackageManager.PERMISSION_GRANTED) {
            // The embedded window stays even if the full-screen one took the picture meanwhile:
            // Open HeadUnit hands the decoder back when the embedded window resumes. A new container
            // would add a display, and the stock cluster clients never close the windows they add for one.
            hostBinding.bind(candidate);
        }
    }

    void setHostActive(boolean active) {
        if (active == hostActive) return;
        hostActive = active;
        if (active) {
            if (isAttachedToWindow()) activate();
        } else {
            suspend();
        }
    }

    void leaveTab() {
        setHostVisible(false);
        firstStateOnTab = true;
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (hostActive) activate();
        else if (hostVisible) claimVisibleHost(OpenHeadUnitSession.find(getContext()));
    }

    @Override protected void onDetachedFromWindow() {
        suspend();
        hostBinding.release();
        disposeProjection(detachReason());
        super.onDetachedFromWindow();
    }

    /** Android recreating the home screen is the costly case: it repeats with whatever changed the configuration. */
    private String detachReason() {
        Context context = getContext();
        while (!(context instanceof Activity) && context instanceof ContextWrapper)
            context = ((ContextWrapper) context).getBaseContext();
        if (context instanceof Activity) {
            Activity activity = (Activity) context;
            if (activity.isChangingConfigurations())
                return "Android recreates the home screen, changed configuration 0x"
                        + Integer.toHexString(activity.getChangingConfigurations());
            if (activity.isFinishing() || activity.isDestroyed()) return "the home screen closes";
        }
        return "the panel left the home screen";
    }

    private void suspend() {
        removeCallbacks(mount);
        clearHandoffWait();
        deferredWireless = false;
        repeatedClaim = false;
        clearWirelessWait();
        if (monitor != null) monitor.stop();
        monitor = null;
        if (projection != null) projection.setActive(false);
    }

    private void activate() {
        suspend();
        OpenHeadUnitSession.Target next = OpenHeadUnitSession.find(getContext());
        claimVisibleHost(next);
        // A retry after a problem reuses the container: only another receiver needs a new one.
        if (target == null || next == null || !next.projection.equals(target.projection) || !next.embeddable)
            disposeProjection("another receiver: " + (next == null ? "none" : next.projection.flattenToShortString()));
        target = next;
        blocked = false;
        closedDuringSession = false;
        retriedClosedWindow = false;
        stateReceived = false;
        state = OpenHeadUnitSession.State.UNKNOWN;
        if (target == null) {
            problem(Lang.t("Установите Open HeadUnit WELT для CQ1301."));
            return;
        }
        if (!target.embeddable) {
            problem(Lang.t("Эта версия Open HeadUnit не разрешает показывать проекцию в окне. Установите совместимую сборку Open HeadUnit WELT."));
            return;
        }
        if (Build.VERSION.SDK_INT != 23) {
            problem(Lang.t("Оконный режим этой сборки рассчитан на ГУ с Android 6."));
            return;
        }
        if (getContext().checkSelfPermission(STACK_PERMISSION) != PackageManager.PERMISSION_GRANTED) {
            problem(Lang.t("Для показа навигации в окне обновите системную версию Welt Launcher на ГУ."));
            return;
        }
        renderState();
        monitor = new OpenHeadUnitSession(getContext(), target, new OpenHeadUnitSession.Listener() {
            @Override public void onState(OpenHeadUnitSession.State value) {
                Log.i(TAG, "Open HeadUnit session: " + value);
                stateReceived = true;
                state = value;
                if (state == OpenHeadUnitSession.State.ACTIVE) clearWirelessWait();
                if (state.isIdle() || state == OpenHeadUnitSession.State.CONNECTING) {
                    retriedClosedWindow = false;
                    if (closedDuringSession) {
                        closedDuringSession = false;
                        blocked = false;
                    }
                }
                updateSessionView();
            }
        });
        monitor.start();
        postMount();
    }

    private void updateSessionView() {
        if (!hostActive || monitor == null || blocked) return;
        if (target.supportsHandoff() && !canOpenProjection()) return;
        renderState();
        boolean startNative = firstStateOnTab && state == OpenHeadUnitSession.State.IDLE_NATIVE_WIFI;
        if (state != OpenHeadUnitSession.State.UNKNOWN) firstStateOnTab = false;
        if ((startNative || deferredWireless) && state.isIdle() && !launched) requestWireless();
        else deferredWireless = false;
        postMount();
    }

    /**
     * The driver's layout choice reaches the panel as a new size, which is all the container needs:
     * an open window is refitted, the next one gets a container of the new size (see mountIfReady).
     */
    void setLayoutOptions(int style, int inset) { }

    @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        if (projection != null && width > 0 && height > 0) {
            // The display keeps the size the container was made with: fit it inside a smaller panel
            // (camera bars back, turned screen, another layout). The view transform also maps touches back.
            float scale = Math.min(1f, Math.min((float) width / screenWidth, (float) height / screenHeight));
            projection.view().setScaleX(scale);
            projection.view().setScaleY(scale);
        }
        if (hostActive) postMount();
    }

    private void postMount() {
        removeCallbacks(mount);
        post(mount);
    }

    /**
     * One container, and with it one virtual display, serves every visit of the tab and every window
     * of Open HeadUnit. Leaving the tab, HOME, the camera, a turned screen or another layout only hide,
     * show or refit it. A new one is made only when there is none, when Android removed it, when the
     * panel itself goes away, and, between two windows, when the panel no longer has the container's size.
     */
    private void mountIfReady() {
        int width = getWidth(), height = getHeight();
        if (!hostActive || monitor == null || blocked || !isAttachedToWindow() || width <= 1 || height <= 1) return;
        // Stock Open HeadUnit opens its standalone MainActivity if projection starts without a phone.
        if (state != OpenHeadUnitSession.State.ACTIVE) return;
        try {
            if (projection != null && !launched && (width != screenWidth || height != screenHeight)) {
                // Android 6 cannot resize the display. While a window is open the view is scaled
                // (onSizeChanged); the next window gets a container of the panel's present size.
                if (!canOpenProjection()) return;
                disposeProjection("the panel is " + width + "×" + height + " now");
            }
            if (projection == null) {
                if (!canOpenProjection()) return;
                projection = new Android6Projection(getContext(), target.projection, new Android6Projection.Listener() {
                    @Override public boolean mayStart() {
                        if (!hostActive || blocked || state != OpenHeadUnitSession.State.ACTIVE) return false;
                        return canOpenProjection();
                    }
                    @Override public void started() {
                        Log.i(TAG, "Embedded projection start requested");
                        launched = true;
                        if (hostActive) renderState();
                    }
                    @Override public void ended() {
                        Log.i(TAG, "Embedded projection window closed; its container stays");
                        launched = false;
                        windowClosed();
                    }
                    @Override public void lost() {
                        disposeProjection("Android removed it with its last window");
                        windowClosed();
                    }
                    @Override public void failed() {
                        disposeProjection("Android refused to open the window in it");
                        problem(Lang.t("ГУ не удалось открыть окно Open HeadUnit."));
                    }
                });
                containers++;
                screenWidth = width;
                screenHeight = height;
                // Android 6 keeps the original virtual display size. Keep its TextureView in sync.
                screen.addView(projection.view(), new LayoutParams(width, height, Gravity.CENTER));
                Log.i(TAG, "Projection container #" + containers + " " + width + "×" + height
                        + (lastRelease == null ? "" : "; the one before: " + lastRelease));
            }
            projection.setActive(true);
        } catch (RuntimeException | LinkageError unavailable) {
            Log.w(TAG, "Projection container unavailable", unavailable);
            disposeProjection("it failed: " + unavailable);
            problem(Lang.t("Прошивке ГУ не удалось создать окно навигации."));
        }
    }

    private void windowClosed() {
        if (!hostActive) return;
        if (state == OpenHeadUnitSession.State.ACTIVE && !retriedClosedWindow) {
            // A clean disconnect and reconnect can both fall between two polls.
            // Recheck the phone before reopening. Bound the retry if the new
            // Activity itself immediately exits while the same session is live.
            retriedClosedWindow = true;
            state = OpenHeadUnitSession.State.UNKNOWN;
            stateReceived = false;
            showMessage(Lang.t("Проверяем подключение телефона…"), null, null);
            monitor.refreshAfterChildExit();
        } else if (state == OpenHeadUnitSession.State.ACTIVE) {
            closedDuringSession = true;
            problem(Lang.t("Окно Open HeadUnit закрыто."));
        } else {
            renderState();
        }
    }

    /** @param reason goes to the log: the next container is a new display, and the cluster keeps its windows */
    private void disposeProjection(String reason) {
        if (projection != null) {
            lastRelease = reason;
            Log.i(TAG, "Projection container #" + containers + " " + screenWidth + "×" + screenHeight
                    + " released: " + reason);
            projection.release();
            screen.removeAllViews();
            projection = null;
        }
        launched = false;
    }

    private void problem(String text) {
        clearHandoffWait();
        blocked = true;
        showRetry(text);
    }

    private void showRetry(String text) {
        showMessage(text, Lang.t("Повторить"), new OnClickListener() {
            @Override public void onClick(View view) {
                if (hostActive) {
                    firstStateOnTab = true;
                    if (target != null && target.supportsHandoff()) hostBinding.requestWindow();
                    activate();
                }
            }
        });
    }

    private boolean canOpenProjection() {
        // An embedded window left behind a full-screen one stays: it takes the decoder back on resume.
        if (target.supportsHandoff() && hostBinding.takeClosedStandalone() && launched)
            Log.i(TAG, "Open HeadUnit closed its full-screen window; the embedded one stays");
        OpenHeadUnitTasks.State window = OpenHeadUnitTasks.inspect(getContext(), target);
        if (target.supportsHandoff() && window != OpenHeadUnitTasks.State.UNAVAILABLE
                && (!hostBinding.hasClaimedWindow() || window == OpenHeadUnitTasks.State.SEPARATE)) {
            if (window == OpenHeadUnitTasks.State.SEPARATE && hostBinding.hasClaimedWindow() && !repeatedClaim) {
                repeatedClaim = true;
                hostBinding.requestWindow();
            }
            long now = SystemClock.elapsedRealtime();
            if (handoffDeadline == 0) handoffDeadline = now + HANDOFF_TIMEOUT_MS;
            if (now >= handoffDeadline) {
                problem(Lang.t("Open HeadUnit не передал окно навигации."));
            } else {
                showMessage(Lang.t("Открываем проекцию во вкладке…"), null, null);
                removeCallbacks(checkHandoff);
                postDelayed(checkHandoff, HANDOFF_CHECK_MS);
            }
            return false;
        }
        clearHandoffWait();
        repeatedClaim = false;
        if (window == OpenHeadUnitTasks.State.CLEAR || window == OpenHeadUnitTasks.State.EMBEDDED) return true;
        Log.i(TAG, "Open HeadUnit window check: " + window);
        if (window == OpenHeadUnitTasks.State.SEPARATE) {
            problem(Lang.t("Open HeadUnit уже открыт отдельно. Для автоматического перехода обновите Open HeadUnit WELT. В этой версии закройте отдельное окно и нажмите «Повторить»."));
        } else {
            problem(Lang.t("Не удалось проверить открытые окна Open HeadUnit. Проверьте, что на ГУ установлена системная версия Welt Launcher."));
        }
        return false;
    }

    private void clearHandoffWait() {
        handoffDeadline = 0;
        removeCallbacks(checkHandoff);
    }

    private void renderState() {
        if (blocked) return;
        if (launched) {
            // The receiver owns its reconnect overlay until its Activity actually finishes.
            notice.setVisibility(GONE);
        } else if (waitingForWireless) {
            String text = Lang.t("Ожидание беспроводного подключения телефона…");
            if (state == OpenHeadUnitSession.State.CONNECTING) text = Lang.t("Телефон подключается…");
            else if (wirelessReply == null) text = Lang.t("Запрашиваем подключение по Wi-Fi…");
            showMessage(text, null, null);
            setup.setVisibility(VISIBLE);
        } else if (state.isIdle()) {
            showWirelessButton(Lang.t("Подключите телефон для Android Auto."));
        } else if (state == OpenHeadUnitSession.State.UNKNOWN && stateReceived) {
            showRetry(Lang.t("Open HeadUnit не сообщил состояние подключения."));
            setup.setVisibility(VISIBLE);
        } else {
            showMessage(state == OpenHeadUnitSession.State.CONNECTING ? Lang.t("Телефон подключается…") : Lang.t("Открывается Open HeadUnit…"), null, null);
        }
    }

    private void showWirelessButton(String text) {
        showMessage(text, Lang.t("Подключить по Wi-Fi"), new OnClickListener() {
            @Override public void onClick(View view) { requestWireless(); }
        });
        setup.setVisibility(VISIBLE);
    }

    private void requestWireless() {
        if (monitor == null || !hostActive || blocked || launched || waitingForWireless
                || state == OpenHeadUnitSession.State.ACTIVE) return;
        if (!canOpenProjection()) {
            deferredWireless = handoffDeadline != 0;
            return;
        }
        deferredWireless = false;
        waitingForWireless = true;
        renderState();
        postDelayed(wirelessWait, 10000);
        Log.i(TAG, "Requested wireless connection with no_ui");
        monitor.startWireless(new OpenHeadUnitSession.WirelessListener() {
            @Override public void onReply(OpenHeadUnitSession.WirelessReply reply) {
                handleWirelessReply(reply);
            }
        });
    }

    private void handleWirelessReply(OpenHeadUnitSession.WirelessReply reply) {
        Log.i(TAG, "Open HeadUnit wireless reply: " + reply);
        if (!waitingForWireless || blocked) return;
        if (reply == OpenHeadUnitSession.WirelessReply.ACCEPTED) {
            wirelessReply = reply;
            renderState();
            return;
        }
        clearWirelessWait();
        if (state == OpenHeadUnitSession.State.CONNECTING) {
            renderState();
        } else {
            showWirelessButton(reply == OpenHeadUnitSession.WirelessReply.REJECTED
                    ? Lang.t("Open HeadUnit отклонил запрос на подключение по Wi-Fi.")
                    : Lang.t("Open HeadUnit не подтвердил запрос на подключение по Wi-Fi."));
        }
    }

    private void openSetup() {
        Intent settings = getContext().getPackageManager().getLaunchIntentForPackage(target.packageName);
        if (settings != null) {
            try { getContext().startActivity(settings); return; }
            catch (RuntimeException unavailable) { /* Package may have changed since discovery. */ }
        }
        problem(Lang.t("Не удалось открыть настройки Open HeadUnit."));
    }

    private void showMessage(String text, String button, OnClickListener listener) {
        notice.setVisibility(VISIBLE);
        setup.setVisibility(GONE);
        message.setText(text);
        action.setVisibility(button == null ? GONE : VISIBLE);
        action.setText(button);
        action.setOnClickListener(listener);
    }

    private final Runnable wirelessWait = new Runnable() {
        @Override public void run() {
            clearWirelessWait();
            if (hostActive) renderState();
        }
    };

    private void clearWirelessWait() {
        waitingForWireless = false;
        wirelessReply = null;
        removeCallbacks(wirelessWait);
        if (monitor != null) monitor.cancelWirelessReply();
    }
    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
}
