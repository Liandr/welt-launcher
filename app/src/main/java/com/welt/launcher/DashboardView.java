package com.welt.launcher;

import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.os.SystemClock;
import android.view.View;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.widget.Button;
import android.widget.FrameLayout;
import com.welt.launcher.media.MediaState;
import com.welt.launcher.DashboardV2.Tab;
import com.welt.launcher.vehicle.VehicleState;
import com.welt.launcher.vehicle.RangeEstimator;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/** GPU rendered dashboard. Transparent native buttons provide ripple, focus and TalkBack targets. */
public final class DashboardView extends FrameLayout {
    public interface Actions { void action(String action); }
    private static final int BG=0xff0b1018, CARD=0xff131d29, LINE=0xff253344, WHITE=0xffeff6fc, MUTED=0xff8c9eaf, MINT=0xff71e2c3, AMBER=0xffffc17b, RED=0xffff797e;
    private final SharedPreferences prefs;
    private final Actions actions;
    private final Surface surface;
    private final DashboardV2 v2;
    private OpenHeadUnitPanel navigation;
    private VideoPanel video;
    private boolean navigationEnabled = true;
    private boolean videoEnabled, videoCurtain = true;
    private String videoTitle = "", videoUrl;
    /** Arrangement of the video tab: one of DashboardV2.NAV_LINE, NAV_MAP_ONLY and NAV_FULL. */
    private int videoStyle = DashboardV2.NAV_LINE;
    /** The screen is turned to landscape and the video tab is on: the browser takes the screen. */
    private boolean wide;
    private Tab[] tabs;
    private boolean navigationStarted, navigationResumed;
    private Runnable clockListener;
    private final ArrayList<Target> targets=new ArrayList<Target>();
    /** Shortcut slots: six in the first edition, DashboardV2.SHORTCUTS in the second, where some may be hidden. */
    private final Drawable[] appIcons;
    private final String[] appNames;
    private final ComponentName[] appComponents;
    private final boolean[] shortcutPending;
    private final ShortcutArtworkCache shortcutArtwork;
    private VehicleState state=new VehicleState();
    private QuickControlsState controls=new QuickControlsState();
    private MediaState media;
    private boolean musicAppAvailable;
    private int metric;
    private boolean maxSpeed;
    private int detailPage;
    private int tripPage;
    private int gestureRegion;
    private float touchDownX,touchDownY;
    private boolean detailsGesture,draggingDetails;
    private final int touchSlop;
    private float h, scale=1;
    private int layoutWidth=-1,layoutHeight=-1,layoutBottom=-1;
    private RectF music, clock, battery, trip, vehicle, details, dock;
    private final SimpleDateFormat timeFormat=new SimpleDateFormat("HH:mm",Locale.getDefault());
    private SimpleDateFormat dateFormat=Lang.dateFormat();
    private boolean systemTimeConfirmed;
    private long displayTimeMillis;

    public DashboardView(Context context, Actions actions,SharedPreferences prefs) {
        this(context,actions,prefs,LauncherEdition.isV2(context));
    }

    DashboardView(Context context, Actions actions, SharedPreferences prefs, boolean secondEdition) {
        super(context);this.actions=actions;this.prefs=prefs;metric=prefs.getInt("battery_metric",1);
        int slots = secondEdition ? DashboardV2.SHORTCUTS : 6;
        appIcons = new Drawable[slots];
        appNames = new String[slots];
        java.util.Arrays.fill(appNames, Lang.t("Добавить"));
        appComponents = new ComponentName[slots];
        shortcutPending = new boolean[slots];
        shortcutArtwork = new ShortcutArtworkCache(context, prefs);
        if(metric<1||metric>3){metric=1;prefs.edit().putInt("battery_metric",metric).apply();}
        tripPage=Math.max(0,prefs.getInt("trip_page",0))%4;
        if(secondEdition)Theme.load(prefs);
        v2=secondEdition?new DashboardV2():null;
        if (v2 != null) v2.navigationStyle = DashboardV2.navigationStyle(prefs);
        if (v2 != null) videoStyle = DashboardV2.videoStyle(prefs);
        if (v2 != null) v2.shortcuts = DashboardV2.shortcutCount(prefs);
        if (v2 != null) rebuildTabs(Tab.TRIP);
        if (v2 != null) displayTimeMillis = DisplayClock.forDisplay(System.currentTimeMillis(), false, prefs.getInt(DisplayClock.OFFSET_KEY, 0));
        setBackgroundColor(v2==null?BG:DashboardV2.background()); setClipChildren(true);
        touchSlop=ViewConfiguration.get(context).getScaledTouchSlop();
        surface=new Surface(context);addView(surface,new LayoutParams(-1,-1));
        reloadShortcuts();
    }
    public void setVehicle(VehicleState value){
        boolean hadTpms=state.equipment.hasTpms,wasControls=detailPage==controlsPage();
        Tab selected = v2 != null ? tabs[detailPage] : null;
        boolean statusChanged=selected == Tab.STATUS && DashboardV2.statusTargetsChanged(state,value);
        int oldComfort = DashboardV2.comfortCapabilities(state), newComfort = DashboardV2.comfortCapabilities(value);
        boolean comfortTabChanged = (oldComfort == 0) != (newComfort == 0);
        boolean comfortChanged = comfortTabChanged || selected == Tab.COMFORT && oldComfort != newComfort;
        int oldCapabilities=controlCapabilities();state=value;
        if(metric==0&&!hasBatteryEnergy()){metric=1;prefs.edit().putInt("battery_metric",metric).apply();}
        if(hadTpms!=state.equipment.hasTpms||oldCapabilities!=controlCapabilities()||statusChanged||comfortChanged){
            if (v2 != null) {
                if (hadTpms != state.equipment.hasTpms || comfortTabChanged) rebuildTabs(selected);
            } else if (wasControls) detailPage=controlsPage();
            else if (hadTpms && detailPage==2 && !state.equipment.hasTpms) detailPage=0;
            layoutWidth=-1;requestLayout();
        }
        if (video != null) video.setMoving(videoMoving());
        updateDescriptions();surface.invalidate();
    }
    public void setMedia(MediaState value){media=value;updateDescriptions();surface.invalidate();}
    void setMusicAppAvailable(boolean available) {
        if (musicAppAvailable == available) return;
        musicAppAvailable = available;
        layoutWidth = -1;
        requestLayout();
    }
    public void setControls(QuickControlsState value){
        boolean supportChanged = controls.hasSteering != value.hasSteering || controls.hasEsp != value.hasEsp;
        controls=value;
        if (v2 != null && tabs[detailPage] == Tab.CONTROLS && supportChanged) {
            layoutWidth = -1;
            requestLayout();
        }
        updateDescriptions();surface.invalidate();
    }
    void setBrightness(Integer value){if(v2!=null){v2.brightness=value;updateDescriptions();surface.invalidate();}}
    void comfortPreferencesChanged(){updateDescriptions();surface.invalidate();}
    /** Re-reads the saved palette and rebuilds everything that caches a colour. */
    void applyTheme(){
        if(v2==null)return;
        Theme.load(prefs);
        setBackgroundColor(DashboardV2.background());
        if(navigation!=null)navigation.applyTheme();
        if(video!=null)video.applyTheme();
        layoutWidth=-1;layoutTargets();requestLayout();invalidate();
    }
    /** Shows everything again in the language chosen in the settings. */
    void languageChanged(){
        dateFormat=Lang.dateFormat();
        reloadShortcuts();
        if(navigation!=null)navigation.languageChanged();
        if(video!=null)video.languageChanged();
        layoutWidth=-1;layoutTargets();requestLayout();updateDescriptions();invalidate();
    }
    /** Re-reads how many shortcut cells the bottom row shows. */
    void applyShortcutCount(){
        if(v2==null)return;
        int count=DashboardV2.shortcutCount(prefs);
        if(v2.shortcuts==count)return;
        v2.shortcuts=count;
        layoutWidth=-1;layoutTargets();requestLayout();invalidate();
    }
    public void refreshClock() { setClockSample(System.currentTimeMillis(), systemTimeConfirmed); }

    void setClockSample(long systemMillis, boolean confirmed) {
        systemTimeConfirmed = confirmed;
        if (v2 != null) displayTimeMillis = DisplayClock.forDisplay(systemMillis, confirmed, prefs.getInt(DisplayClock.OFFSET_KEY, 0));
        TimeZone zone = TimeZone.getDefault();
        timeFormat.setTimeZone(zone);
        dateFormat.setTimeZone(zone);
        surface.invalidate();
    }


    @Override public void invalidate(){super.invalidate();if(surface!=null)surface.invalidate();}
    public void reloadShortcuts() {
        for (int slot = 0; slot < appComponents.length; slot++) {
            ComponentName selected = ComponentName.unflattenFromString(prefs.getString("app_" + slot, ""));
            if (selected == null) {
                if (appComponents[slot] != null) shortcutArtwork.clear(slot);
                showEmptyShortcut(slot);
                continue;
            }
            if (!selected.equals(appComponents[slot])) {
                appComponents[slot] = selected;
                String key = selected.flattenToString();
                appIcons[slot] = shortcutArtwork.icon(slot, key);
                if (appIcons[slot] == null) {
                    try { appIcons[slot] = getContext().getPackageManager().getDefaultActivityIcon(); }
                    catch (RuntimeException unavailable) { /* The dock also has a built-in placeholder. */ }
                }
                String savedLabel = shortcutArtwork.label(slot, key);
                appNames[slot] = savedLabel == null ? selected.getPackageName() : savedLabel;
            }
            loadShortcut(slot);
        }
        updateDescriptions();
        invalidate();
    }

    private void showEmptyShortcut(int slot) {
        appComponents[slot] = null;
        appIcons[slot] = null;
        appNames[slot] = Lang.t("Добавить");
        shortcutPending[slot] = false;
    }

    @SuppressWarnings("deprecation")
    boolean removeShortcutsIfUninstalled(String packageName) {
        try {
            // Android 6 retains installed-package records while external APKs are unmounted
            // or their activities and resources are still unavailable to HOME.
            ApplicationInfo app = getContext().getPackageManager().getApplicationInfo(packageName,
                    PackageManager.GET_UNINSTALLED_PACKAGES);
            if ((app.flags & ApplicationInfo.FLAG_INSTALLED) != 0) return false;
        } catch (PackageManager.NameNotFoundException absent) {
            // No installed or retained package record for this user.
        } catch (RuntimeException unavailable) {
            return false;
        }
        ShortcutArtworkCache.removePackage(prefs, packageName);
        return true;
    }

    private void loadShortcut(int slot) {
        ComponentName selected = appComponents[slot];
        PackageManager packages = getContext().getPackageManager();
        shortcutPending[slot] = true;
        ActivityInfo activity;
        try {
            activity = packages.getActivityInfo(selected, 0);
        } catch (PackageManager.NameNotFoundException | RuntimeException unavailable) {
            // CQ1301 registers some activities after HOME is already visible.
            return;
        }
        Drawable icon = null;
        String name = null;
        try {
            // loadIcon silently substitutes the generic icon if a declared APK resource is not ready.
            int resource = activity.getIconResource();
            icon = resource == 0 ? activity.loadIcon(packages)
                    : packages.getDrawable(activity.packageName, resource, activity.applicationInfo);
            if (icon != null) appIcons[slot] = icon;
        } catch (RuntimeException unavailable) { /* Keep the last known artwork. */ }
        try {
            CharSequence label = activity.loadLabel(packages);
            if (label != null && label.length() > 0) {
                name = label.toString();
                appNames[slot] = name;
            }
        } catch (RuntimeException unavailable) { /* Icon and label can become available separately. */ }
        shortcutPending[slot] = icon == null || name == null;
        if (icon != null || name != null) {
            shortcutArtwork.save(slot, selected.flattenToString(), icon, name);
        }
    }

    boolean hasPendingShortcutIcons() {
        for (boolean pending : shortcutPending) if (pending) return true;
        return false;
    }

    boolean retryShortcutIcons(boolean lastAttempt) {
        if (!hasPendingShortcutIcons()) return false;
        for (int slot = 0; slot < shortcutPending.length; slot++) {
            if (!shortcutPending[slot]) continue;
            loadShortcut(slot);
            if (lastAttempt && shortcutPending[slot]) {
                // Reconcile legacy pins and uninstalls missed while force-stopped, after HOME's
                // discovery retries. A single early lookup failure must preserve a valid pin.
                String packageName = appComponents[slot].getPackageName();
                if (removeShortcutsIfUninstalled(packageName)) showEmptyShortcut(slot);
            }
        }
        updateDescriptions();
        invalidate();
        return hasPendingShortcutIcons();
    }

    boolean reloadShortcutPackage(String packageName) {
        boolean matched = false;
        for (int slot = 0; slot < appComponents.length; slot++) {
            ComponentName selected = appComponents[slot];
            if (selected != null && selected.getPackageName().equals(packageName)) {
                loadShortcut(slot);
                matched = true;
            }
        }
        if (matched) {
            updateDescriptions();
            invalidate();
        }
        return matched;
    }
    @Override protected void onMeasure(int widthSpec,int heightSpec){
        int w=MeasureSpec.getSize(widthSpec);
        int minimum=(int)(w*(v2==null?1.39f:1.29f))+getPaddingBottom();
        int available=MeasureSpec.getSize(heightSpec);
        if(MeasureSpec.getMode(heightSpec)==MeasureSpec.UNSPECIFIED)available=minimum;
        int height = v2 != null && MeasureSpec.getMode(heightSpec) == MeasureSpec.EXACTLY
                ? available : Math.max(minimum, available);
        syncWide(w, height);
        View panel = currentEmbeddedPanel();
        if (panel != null && w > 0) {
            if (panel == navigation) navigation.setLayoutOptions(v2.navigationStyle, getPaddingBottom());
            setEmbeddedBounds((LayoutParams) panel.getLayoutParams(), w, height);
        }
        super.onMeasure(widthSpec,MeasureSpec.makeMeasureSpec(height,MeasureSpec.EXACTLY));
    }
    /** Places the map or the browser over the panel of the open tab. */
    private void setEmbeddedBounds(LayoutParams params, int width, int height) {
        float factor = width / designWidth();
        if (wide) v2.layoutWide((height - getPaddingBottom()) / factor, true, embeddedStyle());
        else v2.layout((height - getPaddingBottom()) / factor, true, embeddedStyle());
        RectF panel = v2.panel;
        params.leftMargin = Math.round((panel.left + 8) * factor);
        params.topMargin = Math.round((panel.top + 8) * factor);
        params.width = Math.max(1, Math.round((panel.right - 8) * factor) - params.leftMargin);
        params.height = Math.max(1, Math.round((panel.bottom - 8) * factor) - params.topMargin);
    }

    /** Units across the layout: the portrait dashboard is drawn 1080 wide, the landscape one wider. */
    private float designWidth() { return wide ? DashboardV2.WIDE_WIDTH : 1080f; }

    /**
     * The landscape arrangement follows the size of the view: the head unit turns its screen and the
     * activity stays. The open tab stays open; only the blocks around it are laid out anew.
     */
    private void syncWide(int width, int height) {
        boolean landscape = v2 != null && width > 0 && width > height;
        if (wide == landscape) return;
        wide = landscape;
        layoutWidth = -1;
        updateDescriptions();
    }

    /** True while the dashboard is laid out for the screen turned to landscape. */
    boolean isWide() { return wide; }

    public void setNavigationStarted(boolean started) {
        navigationStarted = started;
        if (navigation != null) navigation.setHostVisible(started && isNavigationSelected());
        if (video != null) video.setHostVisible(started && isVideoSelected());
        reportClock();
    }

    /** Called when the launcher's own clock has come to the screen or left it; see {@link ClockOnScreen}. */
    void setClockListener(Runnable listener) { clockListener = listener; }

    /** True when this dashboard is laid out with its clock, whether or not it is on the screen now. */
    boolean drawsClock() { return v2 != null && v2.drawsClock(); }

    private void reportClock() {
        // Blocks about to be laid out anew: their new arrangement is told then, not the old one now.
        if (v2 == null || navigationStarted && layoutWidth <= 0) return;
        boolean visible = navigationStarted && drawsClock() && (video == null || !video.isFullscreen());
        if (ClockOnScreen.report(this, visible) && clockListener != null) clockListener.run();
    }

    public void setNavigationResumed(boolean resumed) {
        navigationResumed = resumed;
        if (navigation != null) navigation.setHostActive(resumed && isNavigationSelected());
        if (video != null) video.setHostActive(resumed && isVideoSelected());
    }

    private void rebuildTabs(Tab selected) {
        tabs = Tab.visible(navigationEnabled, state.equipment.hasTpms, DashboardV2.comfortCapabilities(state) != 0,
                videoEnabled);
        detailPage = Arrays.asList(tabs).indexOf(selected);
        if (detailPage < 0) detailPage = Arrays.asList(tabs).indexOf(Tab.TRIP);
    }

    public void setNavigationOptions(boolean enabled) {
        if (v2 == null) return;
        int style = DashboardV2.navigationStyle(prefs);
        boolean restyled = v2.navigationStyle != style;
        v2.navigationStyle = style;
        if (navigationEnabled == enabled) {
            // Only the arrangement of the navigation tab changed: move the map and the touch targets.
            if (restyled) changeDetailPage(detailPage);
            return;
        }
        Tab selected = tabs[detailPage];
        if (!enabled && navigation != null) {
            navigation.leaveTab();
            removeView(navigation);
            navigation = null;
        }
        navigationEnabled = enabled;
        rebuildTabs(selected);
        changeDetailPage(detailPage);
    }

    /**
     * Shows or hides the video tab and tells it what to open.
     * @param url first page of the tab, or null when the driver has not typed an own address yet
     * @param hideInMotion cover the picture while the car moves
     */
    public void setVideoOptions(boolean enabled, String title, String url, boolean hideInMotion) {
        if (v2 == null) return;
        videoTitle = title;
        videoUrl = url;
        videoCurtain = hideInMotion;
        int style = DashboardV2.videoStyle(prefs);
        boolean restyled = videoStyle != style;
        videoStyle = style;
        if (video != null) {
            video.setSite(title, url);
            video.setMoving(videoMoving());
        }
        if (videoEnabled == enabled) {
            // Only the arrangement of the video tab changed: move the browser and the touch targets.
            if (restyled && isVideoSelected()) changeDetailPage(detailPage);
            return;
        }
        Tab selected = tabs[detailPage];
        videoEnabled = enabled;
        if (!enabled && video != null) {
            video.destroy();
            removeView(video);
            video = null;
        }
        rebuildTabs(selected);
        changeDetailPage(detailPage);
    }

    /** Frees the browser together with the activity: a page left behind would go on playing. */
    public void releaseVideo() {
        if (video == null) return;
        VideoPanel old = video;
        video = null;
        old.destroy();
        removeView(old);
    }

    public boolean isVideoSelected() { return v2 != null && tabs[detailPage] == Tab.VIDEO; }

    /** The back key belongs to the browser while it has a full-screen video or a previous page. */
    boolean handleBack() { return video != null && isVideoSelected() && video.handleBack(); }

    private boolean videoMoving() { return videoCurtain && state.speedKmh != null && state.speedKmh > 0.5; }

    private boolean isEmbeddedSelected() { return v2 != null && tabs[detailPage].embedded(); }

    private View currentEmbeddedPanel() {
        return isVideoSelected() ? video : isNavigationSelected() ? navigation : null;
    }

    /** The map and the browser each follow their own setting. */
    private int embeddedStyle() { return isVideoSelected() ? videoStyle : v2.navigationStyle; }

    public boolean isNavigationSelected() { return v2 != null && tabs[detailPage] == Tab.NAVIGATION; }
    public void showNavigation() {
        if (v2 != null && navigationEnabled) changeDetailPage(Arrays.asList(tabs).indexOf(Tab.NAVIGATION));
    }

    private void updateNavigationPanel() {
        if (isNavigationSelected()) {
            if (navigation == null) {
                navigation = new OpenHeadUnitPanel(getContext());
                LayoutParams params = new LayoutParams(1, 1, android.view.Gravity.TOP | android.view.Gravity.LEFT);
                if (getWidth() > 0) setEmbeddedBounds(params, getWidth(), getHeight());
                addView(navigation, params);
            }
            setNavigationStarted(navigationStarted);
            setNavigationResumed(navigationResumed);
        } else if (navigation != null) {
            // Marshmallow keeps a HandlerThread per ActivityView; reuse this container on return.
            navigation.leaveTab();
        }
        if (isVideoSelected()) {
            if (video == null) {
                video = new VideoPanel(getContext(), new VideoPanel.Host() {
                    @Override public void openVideoSettings() { actions.action("video-settings"); }
                    @Override public void rotateScreen() { actions.action("rotate-screen"); }
                    @Override public void fullscreenChanged() { reportClock(); }
                });
                video.setSite(videoTitle, videoUrl);
                LayoutParams params = new LayoutParams(1, 1, android.view.Gravity.TOP | android.view.Gravity.LEFT);
                if (getWidth() > 0) setEmbeddedBounds(params, getWidth(), getHeight());
                addView(video, params);
            }
            video.setMoving(videoMoving());
            video.setHostVisible(navigationStarted);
            video.setHostActive(navigationResumed);
        } else if (video != null) {
            // The page stays loaded, so coming back does not start the site from its first page.
            video.leaveTab();
        }
    }
    @Override protected void onSizeChanged(int w,int height,int oldw,int oldh){super.onSizeChanged(w,height,oldw,oldh);syncWide(w,height);layoutTargets();}
    @Override public void setPadding(int l,int t,int r,int b){super.setPadding(l,t,r,b);requestLayout();}
    @Override protected void onLayout(boolean changed,int l,int t,int r,int b){
        super.onLayout(changed,l,t,r,b);layoutTargets();
        for(Target target:targets){RectF q=target.bounds;target.button.layout((int)(q.left*scale),(int)(q.top*scale),(int)(q.right*scale),(int)(q.bottom*scale));}
    }
    private void layoutTargets(){
        if(getWidth()==0)return;
        if(layoutWidth==getWidth()&&layoutHeight==getHeight()&&layoutBottom==getPaddingBottom())return;
        layoutWidth=getWidth();layoutHeight=getHeight();layoutBottom=getPaddingBottom();
        scale=getWidth()/designWidth();h=(getHeight()-getPaddingBottom())/scale;
        if(targets.size()>0){for(Target target:targets)removeView(target.button);targets.clear();}
        if(v2!=null){layoutV2();reportClock();return;}
        music=new RectF(28,20,1052,182);
        clock=new RectF(28,202,1052,363);
        battery=new RectF(28,383,524,685);trip=new RectF(544,383,1052,685);
        dock=new RectF(28,h-170,1052,h-22);
        vehicle=new RectF(28,705,1052,929);
        details=new RectF(28,949,1052,dock.top-20);
        addTarget(new RectF(878,40,1032,108),"bluetooth","pairing","Подключить Bluetooth; удерживайте для сопряжения");
        addTarget(new RectF(750,108,836,174),"previous",null,"Предыдущий трек");
        addTarget(new RectF(846,108,932,174),"play",null,"Воспроизведение / пауза");
        addTarget(new RectF(942,108,1028,174),"next",null,"Следующий трек");
        addTarget(new RectF(938,232,1030,322),"settings",null,"Настройки лаунчера");
        addTarget(battery,"battery","energy","Батарея; удерживайте для энергопотребления");
        addTarget(new RectF(battery.left+18,battery.top+197,battery.right-18,battery.top+268),"range-settings","energy","Запас хода; нажмите для выбора способа расчёта");
        addTarget(new RectF(trip.left+20,trip.top+8,trip.right-20,trip.top+173),"trip_cycle","trip-reset","Переключить показание пробега; удерживайте «Эта поездка» для сброса");
        addTarget(new RectF(trip.right-154,trip.top+8,trip.right-86,trip.top+65),"trip_previous",null,"Предыдущее показание пробега");
        addTarget(new RectF(trip.right-82,trip.top+8,trip.right-14,trip.top+65),"trip_next",null,"Следующее показание пробега");
        addTarget(new RectF(trip.left+18,trip.top+190,trip.right-18,trip.bottom-14),"window",null,"Изменить окно среднего расхода");
        addTarget(new RectF(792,clock.top+18,928,clock.bottom-15),"speed",null,"Скорость / максимум за поездку");
        addTarget(vehicle,"vehicle_details","diagnostics","Открыть сведения об автомобиле; удерживайте для помощи");
        float tabWidth=(details.width()-40)/detailPageCount();
        String[] tabNames=state.equipment.hasTpms?new String[]{"График расхода","Состояние батареи","Давление и температура шин","Управление автомобилем"}:new String[]{"График расхода","Состояние батареи","Управление автомобилем"};
        for(int i=0;i<detailPageCount();i++)addTarget(new RectF(details.left+20+i*tabWidth,details.top+12,details.left+20+(i+1)*tabWidth,details.top+76),"detail:"+i,null,tabNames[i]);
        if(detailPage==controlsPage())for(int i=0;i<controlActions().length;i++)addTarget(controlBounds(i),"control:"+controlActions()[i],null,controlName(controlActions()[i]));
        addTarget(new RectF(details.left+12,details.bottom-62,details.left+84,details.bottom-4),"detail_previous",null,"Предыдущая карточка");
        addTarget(new RectF(details.right-84,details.bottom-62,details.right-12,details.bottom-4),"detail_next",null,"Следующая карточка");
        float cell=(dock.width()-50)/6f;
        for(int i=0;i<6;i++)addTarget(new RectF(dock.left+i*(cell+10),dock.top,dock.left+i*(cell+10)+cell,dock.bottom),"app:"+i,"edit:"+i,appNames[i]+"; удерживайте для замены");
        updateDescriptions();
    }

    private void layoutV2(){
        // Both orientations have the same blocks and the same actions; only their places differ.
        if (wide) v2.layoutWide(h, isEmbeddedSelected(), embeddedStyle());
        else v2.layout(h, isEmbeddedSelected(), embeddedStyle());
        details=v2.panel;
        if (v2.playerVisible()) {
            if (musicAppAvailable) addTarget(v2.album,"music-app",null,Lang.t("Открыть приложение «Музыка»"));
            addTarget(v2.previous,"previous",null,Lang.t("Предыдущий трек"));
            addTarget(v2.play,"play",null,Lang.t("Воспроизведение / пауза"));
            addTarget(v2.next,"next",null,Lang.t("Следующий трек"));
            addTarget(v2.bluetooth,"bluetooth","pairing",Lang.t("Подключить Bluetooth; удерживайте для сопряжения"));
        }
        addTarget(v2.settings,"settings",null,Lang.t("Настройки лаунчера"));
        addTarget(v2.telemetry,"telemetry",null,Lang.t("Данные телеметрии автомобиля"));
        addTarget(v2.battery,"battery","energy",Lang.t("Батарея; удерживайте для энергопотребления"));
        addTarget(v2.range,"range-settings","energy",Lang.t("Запас хода; нажмите для выбора способа расчёта"));
        addTarget(v2.speed,"speed","speed-max",Lang.t("Скорость; нажмите, чтобы включить или выключить лимит скорости; удерживайте для максимума за поездку"));
        addTarget(v2.status,"state",null,Lang.t("Состояние автомобиля"));
        for(int i=0;i<tabs.length;i++)addTarget(v2.tab(i,tabs.length),"detail:"+i,null,tabs[i].label());
        Tab selected = tabs[detailPage];
        if(selected == Tab.TRIP){
            addTarget(v2.trip,"trip-summary","trip-reset",Lang.t("Эта поездка; удерживайте для сброса"));
            for(int i=0;i<DashboardV2.WINDOWS.length;i++){
                int window=DashboardV2.WINDOWS[i];
                addTarget(v2.window(i),"window:"+window,null,""); // Named below: it depends on what the chart shows.
            }
            addTarget(v2.chartKind(0),"chart:consumption",null,Lang.t("График расхода"));
            addTarget(v2.chartKind(1),"chart:speed",null,Lang.t("График скорости"));
        }else if(selected == Tab.BATTERY){
            addTarget(v2.energy,"energy",null,Lang.t("Энергопотребление в VehicleCenter"));
        }else if(selected == Tab.STATUS){
            DashboardV2.StatusLayout layout=v2.new StatusLayout(state);
            if(layout.roofButton!=null)addTarget(layout.roofButton,DashboardV2.roofAction(state).id,null,Lang.t("Люк"));
            if(layout.defogButton!=null)addTarget(layout.defogButton,DashboardV2.defogAction(state).id,null,state.rearDefogLabel());
            if(layout.dieselButton!=null)addTarget(layout.dieselButton,DashboardV2.dieselAction(state).id,null,DashboardV2.dieselHeaterLabel());
            if(layout.driverSeatButton!=null)addTarget(layout.driverSeatButton,DashboardV2.seatAction(state,true).id,null,DashboardV2.driverSeatLabel());
            if(layout.passengerSeatButton!=null)addTarget(layout.passengerSeatButton,DashboardV2.seatAction(state,false).id,null,DashboardV2.passengerSeatLabel());
        }else if(selected == Tab.CONTROLS){
            String[] actions=controlActions();
            for(int i=0;i<actions.length;i++)addTarget(v2.control(i,actions.length),"control:"+actions[i],null,controlName(actions[i]));
        }else if(selected == Tab.COMFORT){
            ArrayList<DashboardV2.ComfortItem> items = DashboardV2.comfortItems(state);
            for(int i=0;i<items.size();i++){
                DashboardV2.ComfortItem item = items.get(i);
                addTarget(v2.comfortButton(i,items.size()),item.id,null,item.label());
            }
        }
        if(v2.dockVisible())for(int i=0;i<v2.shortcuts;i++)addTarget(v2.shortcut(i),"app:"+i,"edit:"+i,appNames[i]);
        updateDescriptions();
    }

    private void addTarget(RectF bounds,final String action,final String hold,String description){
        Button button=new Button(getContext());button.setText("");button.setMinHeight(0);button.setMinWidth(0);button.setPadding(0,0,0,0);
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(v2==null?0x3371e2c3:Theme.get().ripple),new ColorDrawable(Color.TRANSPARENT),new ColorDrawable(Color.WHITE)));
        button.setContentDescription(description);button.setOnClickListener(new OnClickListener(){public void onClick(View v){
            if("battery".equals(action)){int[] modes=batteryMetrics();int index=0;for(int i=0;i<modes.length;i++)if(modes[i]==metric)index=i;metric=modes[(index+1)%modes.length];prefs.edit().putInt("battery_metric",metric).apply();updateDescriptions();invalidate();}
            // The second edition switches its speed alert by the tap; the fastest speed of the trip is on the hold.
            else if("speed".equals(action)){if(v2!=null)actions.action("speed-alert");else{maxSpeed=!maxSpeed;invalidate();}}
            else if("window".equals(action)){int n=prefs.getInt("window_km",10);prefs.edit().putInt("window_km",n==10?50:n==50?100:10).apply();invalidate();}
            else if(action.startsWith("window:")){prefs.edit().putInt("window_km",Integer.parseInt(action.substring(7))).apply();updateDescriptions();invalidate();}
            else if(action.startsWith("chart:")){prefs.edit().putBoolean(DashboardV2.SPEED_CHART_KEY,"chart:speed".equals(action)).apply();updateDescriptions();invalidate();}
            else if("state".equals(action)){changeDetailPage(Arrays.asList(tabs).indexOf(v2.opensTireAlert(state)?Tab.TIRES:Tab.STATUS));}
            else if("trip-summary".equals(action)){/* Only a long press changes the trip. */}
            else if(action.startsWith("detail:")){changeDetailPage(Integer.parseInt(action.substring(7)));}
            else if("detail_next".equals(action)){changeDetailPage(detailPage+1);}
            else if("detail_previous".equals(action)){changeDetailPage(detailPage-1);}
            else if("vehicle_details".equals(action)){changeDetailPage(state.equipment.hasTpms?2:0);}
            else if("trip_cycle".equals(action)||"trip_next".equals(action)){changeTripPage(tripPage+1);}
            else if("trip_previous".equals(action)){changeTripPage(tripPage-1);}
            else if(action.startsWith("status:")){
                DashboardV2.BodyAction command=currentBodyAction(action);
                if(command!=null && command.available(state,controls))actions.action(command.id);
            }else if(action.startsWith("control:") && DashboardV2.isModeControl(action.substring(8))){
                if(modeControlAvailable(action.substring(8)))actions.action(action);
            }else actions.action(action);
        }});
        if(hold!=null)button.setOnLongClickListener(new OnLongClickListener(){public boolean onLongClick(View v){
            if("speed-max".equals(hold)){maxSpeed=!maxSpeed;invalidate();}
            else if(!"trip-reset".equals(hold)||v2!=null||tripPage==0)actions.action(hold);
            return true;}});
        targets.add(new Target(bounds,button,action));addView(button,new LayoutParams(1,1));
    }
    private int detailPageCount(){return v2!=null?tabs.length:state.equipment.hasTpms?4:3;}
    private int controlsPage(){return v2!=null?Arrays.asList(tabs).indexOf(Tab.CONTROLS):detailPageCount()-1;}
    private DashboardV2.BodyAction currentBodyAction(String id){
        DashboardV2.BodyAction a;
        if(id.startsWith("status:roof-") && state.equipment.hasSunroof)a=DashboardV2.roofAction(state);
        else if(id.startsWith("status:defog-") && state.equipment.hasRearDefog)a=DashboardV2.defogAction(state);
        else if(id.startsWith("status:diesel-") && state.equipment.hasDieselHeaterSwitch)a=DashboardV2.dieselAction(state);
        else if(id.startsWith("status:seat-driver-") && state.equipment.hasSeatHeating)a=DashboardV2.seatAction(state,true);
        else if(id.startsWith("status:seat-passenger-") && state.equipment.hasSeatHeating)a=DashboardV2.seatAction(state,false);
        else return null;
        return a.id.equals(id)?a:null;
    }
    private int controlCapabilities(){return (state.equipment.hasAutoHold?1:0)|(state.equipment.hasHdc?2:0)|(state.equipment.hasPowerHandles?4:0)|(state.equipment.hasCreep?8:0);}
    private String[] detailNames(){
        return state.equipment.hasTpms?new String[]{"Расход","Батарея","Шины","Управление"}:new String[]{"Расход","Батарея","Управление"};
    }
    private String[] controlActions(){
        ArrayList<String> result=new ArrayList<String>();result.add("brightness");result.add("screensaver");
        if(state.equipment.hasPowerHandles)result.add("handles");
        if(state.equipment.hasAutoHold)result.add("auto-hold");
        if(state.equipment.hasCreep)result.add("creep");
        if(state.equipment.hasHdc)result.add("hdc");
        if(v2!=null && controls.hasSteering)result.add("steering-assist");
        if(v2!=null && controls.hasEsp)result.add("esp");
        return result.toArray(new String[result.size()]);
    }
    private String controlName(String action){
        if("steering-assist".equals(action))return Lang.t("Усиление руля");
        if("esp".equals(action))return "ESP";
        return "brightness".equals(action)?Lang.t("Яркость"):"screensaver".equals(action)?Lang.t("Скринсейвер"):"handles".equals(action)?Lang.t("Выдвинуть ручки"):"auto-hold".equals(action)?"AUTO HOLD":"creep".equals(action)?Lang.t("Ползущий режим"):Lang.t("Помощь при спуске");
    }
    private RectF controlBounds(int index){
        int rows=(controlActions().length+2)/3;float gap=12,w=(details.width()-60-gap*2)/3;
        float height=(details.height()-164-gap*(rows-1))/rows;
        float x=details.left+30+(index%3)*(w+gap),y=details.top+94+(index/3)*(height+gap);
        return new RectF(x,y,x+w,y+height);
    }
    private void changeDetailPage(int page){int count=detailPageCount();detailPage=(page%count+count)%count;updateNavigationPanel();layoutWidth=-1;layoutTargets();requestLayout();updateDescriptions();surface.invalidate();}
    private void changeTripPage(int page){tripPage=(page%4+4)%4;prefs.edit().putInt("trip_page",tripPage).apply();updateDescriptions();surface.invalidate();}
    private boolean hasBatteryEnergy(){Double value=state.batteryChargeKwh;return value!=null&&!value.isNaN()&&!value.isInfinite()&&value>=0;}
    private int[] batteryMetrics(){return hasBatteryEnergy()?new int[]{1,3,2,0}:new int[]{1,3,2};}
    private Double batteryValue(){return metric==0?state.batteryChargeKwh:metric==1?state.socPercent:metric==3?state.batterySohPercent:state.batteryVoltage;}
    private String batteryLabel(){return metric==0?Lang.t("Остаток энергии"):metric==1?Lang.t("Заряд"):metric==3?Lang.t("Здоровье батареи, SOH"):Lang.t("Напряжение");}
    private String tripHeading(){return new String[]{"ЭТА ПОЕЗДКА","ОБЩИЙ ПРОБЕГ","TRIP A","TRIP B"}[tripPage];}
    private Double tripDistance(){return tripPage==1?state.odometerKm:tripPage==2?state.tripAKm:tripPage==3?state.tripBKm:state.trip==null?null:state.trip.distanceKm;}
    private boolean inDetails(float x,float y){return details!=null&&x>=details.left*scale&&x<=details.right*scale&&y>=details.top*scale&&y<=details.bottom*scale;}
    private int pagingRegion(float x,float y){if(inDetails(x,y))return isEmbeddedSelected()?0:1;return trip!=null&&x>=trip.left*scale&&x<=trip.right*scale&&y>=trip.top*scale&&y<=(trip.top+184)*scale?2:0;}
    @Override public boolean onInterceptTouchEvent(MotionEvent e){
        int action=e.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN){touchDownX=e.getX();touchDownY=e.getY();gestureRegion=pagingRegion(touchDownX,touchDownY);detailsGesture=gestureRegion!=0;draggingDetails=false;if((detailsGesture||(isEmbeddedSelected()&&inDetails(touchDownX,touchDownY)))&&getParent()!=null)getParent().requestDisallowInterceptTouchEvent(true);}
        else if(action==MotionEvent.ACTION_MOVE&&detailsGesture){
            float dx=e.getX()-touchDownX,dy=e.getY()-touchDownY;
            if(Math.abs(dy)>touchSlop&&Math.abs(dy)>Math.abs(dx)){detailsGesture=false;if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(false);return false;}
            if(Math.abs(dx)>touchSlop&&Math.abs(dx)>Math.abs(dy)*1.5f){draggingDetails=true;if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(true);return true;}
        }
        if((action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL)&&!draggingDetails){detailsGesture=false;if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(false);}
        return super.onInterceptTouchEvent(e);
    }
    @Override public boolean onTouchEvent(MotionEvent e){
        int action=e.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN){touchDownX=e.getX();touchDownY=e.getY();gestureRegion=pagingRegion(touchDownX,touchDownY);detailsGesture=gestureRegion!=0;draggingDetails=false;if(detailsGesture&&getParent()!=null)getParent().requestDisallowInterceptTouchEvent(true);return detailsGesture||super.onTouchEvent(e);}
        if(!detailsGesture)return super.onTouchEvent(e);
        float dx=e.getX()-touchDownX,dy=e.getY()-touchDownY;
        if(action==MotionEvent.ACTION_MOVE){
            if(Math.abs(dy)>touchSlop&&Math.abs(dy)>Math.abs(dx)){detailsGesture=false;if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(false);return false;}
            if(Math.abs(dx)>touchSlop&&Math.abs(dx)>Math.abs(dy)*1.5f){draggingDetails=true;if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(true);}
            return true;
        }
        if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){
            if(action==MotionEvent.ACTION_UP&&draggingDetails&&Math.abs(dx)>Math.max(48*getResources().getDisplayMetrics().density,getWidth()*.09f)&&Math.abs(dx)>Math.abs(dy)*1.5f){if(gestureRegion==2)changeTripPage(tripPage+(dx<0?1:-1));else changeDetailPage(detailPage+(dx<0?1:-1));}
            detailsGesture=false;draggingDetails=false;if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(false);return true;
        }
        return true;
    }
    private void updateDescriptions(){
        ArrayList<DashboardV2.ComfortItem> comfort = v2!=null && tabs[detailPage]==Tab.COMFORT
                ? DashboardV2.comfortItems(state) : null;
        for(Target t:targets){
            if (comfort != null && t.action.startsWith("comfort:")) {
                t.button.setEnabled(false);
                for (DashboardV2.ComfortItem item : comfort) {
                    if (!item.id.equals(t.action)) continue;
                    t.button.setEnabled(item.available(state, controls));
                    t.button.setSelected(Boolean.TRUE.equals(item.state(state, prefs)));
                    t.button.setContentDescription(item.accessibilityLabel() + ". " + item.reading(state, controls, prefs));
                    break;
                }
            }
            if(t.action.startsWith("status:")){
                DashboardV2.BodyAction a=currentBodyAction(t.action);
                t.button.setEnabled(a!=null && a.available(state,controls));
                if(a!=null){
                    t.button.setContentDescription(a.description(state)+". "+(a.pending(controls)?Lang.t("Ожидание подтверждения"):a.label()));
                }
            }
            if("battery".equals(t.action))t.button.setContentDescription(batteryLabel()+": "+fmt(batteryValue(),1)+(metric==2?Lang.t(" вольт"):metric==0?Lang.t(" кВт·ч"):Lang.t(" процентов"))+Lang.t(". Нажмите для смены показания, удерживайте для энергопотребления"));
            if("range-settings".equals(t.action))t.button.setContentDescription(Lang.t("Запас хода: ")+fmt(state.rangeKm,0)+Lang.t(" км. ")+rangeModeLabel()+Lang.t(". Нажмите для настройки, удерживайте для энергопотребления"));
            if("play".equals(t.action))t.button.setContentDescription(media!=null&&media.playing?Lang.t("Пауза"):Lang.t("Воспроизвести"));
            if("trip_cycle".equals(t.action))t.button.setContentDescription(tripHeading()+": "+fmt(tripDistance(),1)+" км. Нажмите или смахните для переключения показания"+(tripPage==0?"; удерживайте для сброса этой поездки":""));
            if("trip-summary".equals(t.action))t.button.setContentDescription(Lang.t("Эта поездка: ")+fmt(state.trip==null?null:state.trip.distanceKm,1)+Lang.t(" км. Удерживайте для сброса"));
            if("state".equals(t.action))t.button.setContentDescription(v2.opensTireAlert(state)?Lang.t("Проверьте шины; открыть давление и температуру"):Lang.t("Открыть сведения об автомобиле"));
            if(t.action.startsWith("window:")){
                String window=t.action.substring(7);
                t.button.setSelected(window.equals(String.valueOf(prefs.getInt("window_km",10))));
                t.button.setContentDescription((prefs.getBoolean(DashboardV2.SPEED_CHART_KEY,false)
                        ?Lang.t("Средняя и максимальная скорость за последние "):Lang.t("Средний расход за последние "))+window+Lang.t(" км"));
            }
            if(t.action.startsWith("chart:"))t.button.setSelected("chart:speed".equals(t.action)==prefs.getBoolean(DashboardV2.SPEED_CHART_KEY,false));
            if(t.action.startsWith("detail:")){
                int page=Integer.parseInt(t.action.substring(7));
                if(page>=detailPageCount())continue;
                String label=v2!=null?tabs[page].label():detailNames()[page];
                t.button.setSelected(page==detailPage);
                t.button.setContentDescription(label+(page==detailPage?Lang.t(", выбрано"):""));
            }
            if(t.action.startsWith("control:")){
                String action=t.action.substring(8);
                if(DashboardV2.isModeControl(action))t.button.setEnabled(modeControlAvailable(action));
                t.button.setSelected(Boolean.TRUE.equals(controls.enabled(action)));
                String status=v2!=null&&"brightness".equals(action)&&v2.brightness!=null?v2.brightness+" %":controlStatus(action);
                t.button.setContentDescription(controlName(action)+". "+status);
            }
            if(t.action.startsWith("app:"))t.button.setContentDescription(appNames[Integer.parseInt(t.action.substring(4))]+Lang.t("; удерживайте для замены"));
        }
    }
    private static final class Target{final RectF bounds;final Button button;final String action;Target(RectF r,Button b,String a){bounds=new RectF(r);button=b;action=a;}}
    private String fmt(Number value,int digits){return value==null?"—":String.format(Lang.locale(),"%."+digits+"f",value.doubleValue());}
    private boolean yes(Boolean value){return Boolean.TRUE.equals(value);}
    private boolean modeControlAvailable(String action) {
        boolean supported = "steering-assist".equals(action) ? controls.hasSteering : controls.hasEsp;
        return supported && controls.available(action) && controls.pendingAction == null;
    }
    private String controlStatus(String action){
        if(DashboardV2.isModeControl(action)){
            String mode=DashboardV2.modeLabel(action,controls);
            String reason=action.equals(controls.pendingAction)?Lang.t("Отправка…"):
                    controls.available(action)?null:controls.reason(action);
            if(reason==null || reason.isEmpty())return mode==null?Lang.t("Нет данных"):mode;
            return mode==null?reason:mode+" · "+reason;
        }
        if(action.equals(controls.pendingAction))return Lang.t("Отправка…");
        if("brightness".equals(action))return Lang.t("Настроить экран");
        if("screensaver".equals(action))return Lang.t("Открыть заставку");
        if(!controls.available(action))return controls.reason(action);
        if("handles".equals(action))return Lang.t("Выдвинуть");
        Boolean enabled=controls.enabled(action);return enabled==null?Lang.t("Нет данных"):enabled?Lang.t("Включено"):Lang.t("Выключено");
    }
    private String rangeModeLabel(){return state.rangeMode==RangeEstimator.Mode.MANUAL?Lang.t("Коэффициент"):state.rangeMode==RangeEstimator.Mode.AUTO?Lang.t("Авто · ")+state.rangeAutoWindowKm+Lang.t(" км"):Lang.t("Система");}

    final class Surface extends View{
        final Paint p=new Paint(3);final Path path=new Path();
        // The firmware's default Noway fonts lack Cyrillic. Keep all labels
        // predictable by bundling its verified Roboto fonts with Cyrillic.
        final Typeface regular=font("Roboto-Medium.ttf","sans-serif"),medium=font("Roboto-Medium.ttf","sans-serif-medium"),light=font("Roboto-Light.ttf","sans-serif-light");
        Typeface font(String file,String fallback){try{return Typeface.createFromAsset(getContext().getAssets(),"fonts/"+file);}catch(RuntimeException unavailable){return Typeface.create(fallback,Typeface.NORMAL);}}
        Canvas c;
        /** Pixels of the screen in one unit of the layout. */
        float pixels(){return scale;}
        Surface(Context context){super(context);setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);}
        String[] quickControlActions(){return controlActions();}
        String quickControlName(String action){return controlName(action);}
        String quickControlStatus(String action){return controlStatus(action);}
        boolean quickControlAvailable(String action){return DashboardV2.isModeControl(action)?modeControlAvailable(action):controls.available(action);}
        void box(RectF r,int color,float radius){p.setColor(color);p.setStyle(Paint.Style.FILL);c.drawRoundRect(r,radius,radius,p);}
        void line(float x,float y,float x2,float y2,int color,float width){p.setColor(color);p.setStrokeWidth(width);p.setStyle(Paint.Style.STROKE);p.setStrokeCap(Paint.Cap.ROUND);c.drawLine(x,y,x2,y2,p);p.setStyle(Paint.Style.FILL);}
        void text(String s,float x,float y,float size,int color,Typeface face){p.setColor(color);p.setTypeface(face);p.setTextSize(size);c.drawText(s==null?"":s,x,y,p);}
        void fit(String s,float x,float y,float max,float size,int color){if(s==null)s="";p.setTypeface(medium);p.setTextSize(size);if(p.measureText(s)>max){while(s.length()>0&&p.measureText(s+"…")>max)s=s.substring(0,s.length()-1);s+="…";}text(s,x,y,size,color,medium);}
        void dot(float x,float y,int color,float radius){p.setColor(color);c.drawCircle(x,y,radius,p);}
        @Override protected void onDraw(Canvas canvas){
            super.onDraw(canvas);if(details==null)return;c=canvas;c.save();c.scale(scale,scale);
            if(v2!=null){
                v2.draw(this,state,controls,media,detailPage,tabs,appNames,maxSpeed,metric,
                        batteryValue(),hasBatteryEnergy(),prefs.getInt("window_km",10),rangeModeLabel(),timeFormat,dateFormat,displayTimeMillis,prefs);
            }else{
                c.drawColor(BG);drawMusic();drawClock();drawBattery();drawTrip();drawVehicle();drawDetails();drawDock();
            }
            c.restore();
        }
        void drawMusic(){
            box(music,CARD,26);box(new RectF(48,40,165,162),0xff203c43,21);
            icon("music",83,74,47,MINT);
            String title=media==null||!media.connected?"Музыка с телефона":media.title.length()==0?"Bluetooth Audio":media.title;
            String subtitle=media==null?"Ожидание Bluetooth":media.connected?(media.artist.length()>0?media.artist:media.phoneName):media.status;
            text("СЕЙЧАС ИГРАЕТ",191,62,18,MINT,medium);
            fit(title,191,102,640,32,WHITE);fit(subtitle,191,137,540,22,MUTED);
            box(new RectF(883,40,1032,100),media!=null&&media.connected?0xff244a47:0xff20303f,17);
            icon("bluetooth",899,54,30,media!=null&&media.connected?MINT:MUTED);
            text(media!=null&&media.connected?"Связь":"Связать",939,79,20,WHITE,medium);
            icon("previous",779,125,31,WHITE);icon(media!=null&&media.playing?"pause":"play",873,123,34,WHITE);icon("next",971,125,31,WHITE);
            if(media!=null&&media.durationMs>0){float ratio=Math.min(1f,media.positionMs/(float)media.durationMs);line(191,158,704,158,LINE,3);line(191,158,191+513*ratio,158,MINT,3);}
        }
        void drawClock(){
            text(timeFormat.format(new Date()),32,clock.top+89,90,WHITE,light);
            String date=dateFormat.format(new Date());date=date.substring(0,1).toUpperCase(new Locale("ru"))+date.substring(1);
            text(date,36,clock.top+136,25,MUTED,regular);
            int mode=state.driveModeRaw==null?-1:state.driveModeRaw;
            icon(mode==1?"eco":mode==2?"sport":"car",480,clock.top+15,72,mode==2?AMBER:MINT);
            text(state.driveModeLabel(),475,clock.top+111,22,mode==2?AMBER:MINT,medium);
            fit("Рекуп. "+state.recuperationLabel().toLowerCase(new Locale("ru")),425,clock.top+145,210,18,state.recuperationLevel==null?MUTED:MINT);
            text(state.gearLabel(),657,clock.top+95,65,WHITE,medium);
            Double speed=maxSpeed&&state.trip!=null?state.trip.maxSpeedKmh:state.speedKmh;
            text(fmt(speed,0),790,clock.top+91,56,WHITE,light);
            text(maxSpeed?"МАКС · км/ч":"км/ч",790,clock.top+131,18,MUTED,medium);
            icon("settings",962,clock.top+55,42,MUTED);
        }
        void drawBattery(){
            box(battery,0xff172c31,26);float x=battery.left+26,y=battery.top;
            text("БАТАРЕЯ",x,y+41,20,MINT,medium);
            icon(yes(state.charging)?"charging":"battery",battery.right-77,y+25,44,MINT);
            String value,unit,label;
            if(metric==0){value=fmt(state.batteryChargeKwh,1);unit="кВт·ч";label="ОСТАТОК ЭНЕРГИИ";}
            else if(metric==1){value=fmt(state.socPercent,1);unit="%";label="ЗАРЯД";}
            else if(metric==3){value=fmt(state.batterySohPercent,1);unit="%";label="ЗДОРОВЬЕ БАТАРЕИ · SOH";}
            else{value=fmt(state.batteryVoltage,1);unit="В";label="НАПРЯЖЕНИЕ";}
            text(value,x,y+124,69,WHITE,light);p.setTextSize(69);p.setTypeface(light);float size=p.measureText(value);
            text(unit,x+size+14,y+120,29,MUTED,regular);text(label,x,y+158,18,MUTED,medium);
            Double percent=metric==3?state.batterySohPercent:state.socPercent;
            float fraction=percent==null?0f:Math.max(0f,Math.min(1f,percent.floatValue()/100f));
            box(new RectF(x,y+181,battery.right-26,y+189),0xff2a4548,4);
            if(fraction>0)box(new RectF(x,y+181,x+(battery.width()-52)*fraction,y+189),MINT,4);
            String lower;
            if(yes(state.charging)){lower="Заряжается";if(state.chargeMinutesRemaining!=null){int n=state.chargeMinutesRemaining;lower+=" · "+(n/60>0?n/60+" ч ":"")+n%60+" мин";}}
            else lower=state.rangeKm==null?"Запас хода · —":(state.rangeEstimated?"≈ ":"")+fmt(state.rangeKm,0)+" км · "+rangeModeLabel().toLowerCase(new Locale("ru"));
            fit(lower,x,y+220,battery.width()-52,22,MINT);
            String rangeCaption;
            if(yes(state.charging))rangeCaption=(state.rangeEstimated?"≈ ":"")+fmt(state.rangeKm,0)+" км · "+rangeModeLabel()+"   ›";
            else if(state.rangeKm==null)rangeCaption=(state.rangeStatus==null||state.rangeStatus.length()==0?"Ожидание данных автомобиля":state.rangeStatus)+"   ›";
            else if(state.rangeMode==RangeEstimator.Mode.MANUAL)rangeCaption="Запас хода · ×"+fmt(state.rangeManualFactor,2)+"   ›";
            else if(state.rangeMode==RangeEstimator.Mode.AUTO)rangeCaption="За "+state.rangeAutoWindowKm+" км: "+fmt(state.rangeConsumptionKwhPer100Km,1)+" кВт·ч/100 км   ›";
            else rangeCaption="Штатный запас хода   ›";
            fit(rangeCaption,x,y+251,battery.width()-52,18,MUTED);
            String thermal=yes(state.batteryFuelHeating)?"Дизель · нагрев батареи":yes(state.batteryPtcHeating)?"PTC · нагрев батареи":yes(state.batteryCooling)?"Охлаждение батареи":"";
            if(temperatureValid(state.batteryTempC))thermal=fmt(state.batteryTempC,1)+" °C"+(thermal.length()>0?" · "+thermal:"");
            fit(thermal,x,y+281,battery.width()-52,18,(yes(state.batteryFuelHeating)||yes(state.batteryPtcHeating))?AMBER:MINT);
            int[] modes=batteryMetrics();for(int i=0;i<modes.length;i++)dot(battery.right-26-(modes.length-1-i)*14,y+151,modes[i]==metric?MINT:0xff3c5659,3);
        }
        void drawTrip(){
            box(trip,CARD,26);float x=trip.left+26,y=trip.top;
            fit(tripHeading(),x,y+41,trip.width()-188,20,MUTED);
            float arrowY=y+36;
            line(trip.right-119,arrowY-7,trip.right-127,arrowY,MUTED,3);line(trip.right-127,arrowY,trip.right-119,arrowY+7,MUTED,3);
            line(trip.right-53,arrowY-7,trip.right-45,arrowY,MUTED,3);line(trip.right-45,arrowY,trip.right-53,arrowY+7,MUTED,3);
            Double distance=tripDistance();
            text(distance==null?"—":(tripPage==0&&!state.trip.byOdometer?"≈ ":"")+fmt(distance,1),x,y+114,58,WHITE,light);text("км",trip.right-85,y+112,25,MUTED,regular);
            String energy=state.trip==null||state.trip.estimatedConsumptionKwh==null?"Энергия: нет данных":"≈ "+fmt(state.trip.estimatedConsumptionKwh,2)+" кВт·ч · оценка";
            if(tripPage!=0)energy=state.trip==null?"Поездка: нет данных":"С запуска: "+(state.trip.byOdometer?"":"≈ ")+fmt(state.trip.distanceKm,1)+" км";
            fit(energy,x,y+155,trip.width()-136,22,MINT);
            for(int i=0;i<4;i++)dot(trip.right-78+i*13,y+149,i==tripPage?MINT:LINE,3);
            line(x,y+178,trip.right-26,y+178,LINE,1);
            int window=prefs.getInt("window_km",10);Double avg=window==10?state.consumption10:window==50?state.consumption50:state.consumption100;
            text(fmt(avg,1),x,y+239,47,WHITE,light);text("кВт·ч/100 км",x+154,y+237,20,MUTED,regular);
            text("ПОСЛЕДНИЕ "+window+" КМ   ›",x,y+273,18,MUTED,medium);
            if(tripPage==0&&state.trip!=null&&(state.trip.incomplete||state.trip.energyIncomplete))dot(trip.left+13,y+34,AMBER,3);
        }
        void drawVehicle(){
            box(vehicle,CARD,26);float y=vehicle.top;
            CarSchematic.draw(c,new RectF(vehicle.left+14,y+10,vehicle.left+260,vehicle.bottom-10),state);
            float x=vehicle.left+280,w=vehicle.width()-306;
            text("АВТОМОБИЛЬ",x,y+34,18,MUTED,medium);
            dot(vehicle.right-163,y+28,state.connected?MINT:AMBER,4);
            text(state.connected?"СВЯЗЬ ЕСТЬ":"НЕТ СВЯЗИ",vehicle.right-149,y+34,16,state.connected?MINT:AMBER,medium);
            int openCount=0;boolean unknown=false;
            for(Boolean open:state.doorsOpen){if(yes(open))openCount++;if(open==null)unknown=true;}
            String status;
            if(openCount==1){int index=0;for(int i=0;i<4;i++)if(yes(state.doorsOpen[i]))index=i;status=new String[]{"Передняя левая дверь открыта","Передняя правая дверь открыта","Задняя левая дверь открыта","Задняя правая дверь открыта"}[index];}
            else if(openCount>1)status="Открыто дверей: "+openCount;
            else status=unknown?"Состояние дверей неизвестно":"Двери закрыты";
            boolean tireWarning=false;
            for(int i=0;i<4;i++)if(yes(state.tireCommunicationFault[i])||(state.tirePressureWarning[i]!=null&&state.tirePressureWarning[i]!=0))tireWarning=true;
            if(openCount==0&&tireWarning)status="TPMS · проверьте шины";
            fit(status,x,y+78,w,26,openCount>0||tireWarning?AMBER:WHITE);
            String ports="DC: "+portLabel(0)+"   ·   AC: "+portLabel(1);
            boolean hasPtc=state.equipment.hasBatteryPtcHeating;
            fit(ports,x,y+112,hasPtc?w-279:w,20,yes(state.chargePortsOpen[0])||yes(state.chargePortsOpen[1])?AMBER:MUTED);
            if(hasPtc){
                boolean ptcActive=yes(state.batteryPtcHeating)||yes(state.batteryPtcClimateSignal);
                float left=vehicle.right-288;int color=ptcActive?AMBER:MUTED;
                box(new RectF(left,y+88,vehicle.right-26,y+120),ptcActive?0xff3c3028:0xff1b2836,10);
                icon("heat",left+10,y+94,20,color);
                fit(state.ptcLabel(),left+39,y+110,212,17,color);
            }
            boolean hasLightData=state.positionLightsOn!=null||state.lowBeamOn!=null||state.highBeamOn!=null;
            float chipWidth=state.equipment.hasSunroof?w/4:w/3;
            if(hasLightData){
                drawLampStatus("Габариты",state.positionLightsOn,x,y+147,chipWidth-8,MINT);
                drawLampStatus("Ближний",state.lowBeamOn,x+chipWidth,y+147,chipWidth-8,MINT);
                drawLampStatus("Дальний",state.highBeamOn,x+chipWidth*2,y+147,chipWidth-8,0xff7ebaff);
            }
            if(state.equipment.hasSunroof)fit(sunroofLabel(),hasLightData?x+chipWidth*3:x,y+147,hasLightData?chipWidth-4:w,hasLightData?16:20,yes(state.sunroofOpen)?AMBER:MUTED);
            line(x,y+162,vehicle.right-26,y+162,LINE,1);
            if(state.equipment.hasFuelHeater){
                int heaterColor=yes(state.heaterError)?RED:yes(state.heaterEnabled)||yes(state.batteryFuelHeating)?AMBER:MUTED;
                icon("heat",x,y+174,24,heaterColor);
                fit(state.heaterLabel(),x+39,y+192,w-39,21,heaterColor);
                if(state.isReady())fit(state.fuelLabel(),x+39,y+215,w-39,18,state.fuelLevel!=null&&state.fuelLevel<2?AMBER:MUTED);
            }else fit(state.statusMessage,x,y+196,w,22,MUTED);
        }
        void drawLampStatus(String label,Boolean on,float x,float y,float width,int activeColor){
            dot(x+3,y-5,on==null?LINE:yes(on)?activeColor:MUTED,3);
            fit(label+" · "+(on==null?"—":yes(on)?"вкл":"выкл"),x+13,y,width-13,16,yes(on)?activeColor:MUTED);
        }
        String sunroofLabel(){
            Integer raw=state.sunroofRaw;
            if(raw==null||raw==7)return "Люк · —";
            if(raw==3)return "Люк закрыт";
            if(raw==0)return "Люк приподнят";
            if(raw==1)return "Люк · вентиляция";
            if(raw==2||raw==4)return "Люк · защита";
            if(raw==5)return "Люк приоткрыт";
            if(raw==6)return "Люк открыт";
            return "Люк · —";
        }
        String portLabel(int index){return yes(state.connectorsPresent[index])?"кабель":yes(state.chargePortsOpen[index])?"открыт":state.chargePortsOpen[index]==null?"—":"закрыт";}
        void drawDetails(){
            box(details,CARD,26);float tw=(details.width()-40)/detailPageCount();
            String[] names=detailNames();
            for(int i=0;i<detailPageCount();i++){
                float x=details.left+20+i*tw;
                if(i==detailPage)box(new RectF(x,details.top+14,x+tw,details.top+72),0xff24413f,16);
                p.setTypeface(medium);p.setTextSize(23);float width=p.measureText(names[i]);
                text(names[i],x+(tw-width)/2,details.top+52,23,i==detailPage?MINT:MUTED,medium);
            }
            if(detailPage==0)drawConsumptionChart();else if(detailPage==1)drawTemperatureChart();else if(detailPage==controlsPage())drawControls();else drawTires();
            float yy=details.bottom-31;
            line(details.left+43,yy-7,details.left+35,yy, MUTED,3);line(details.left+35,yy,details.left+43,yy+7,MUTED,3);
            line(details.right-43,yy-7,details.right-35,yy,MUTED,3);line(details.right-35,yy,details.right-43,yy+7,MUTED,3);
            for(int i=0;i<detailPageCount();i++)dot(540-(detailPageCount()-1)*7.5f+i*15,yy,i==detailPage?MINT:LINE,4);
        }
        void drawControls(){
            String[] actions=controlActions();
            for(int i=0;i<actions.length;i++){
                String action=actions[i];RectF r=controlBounds(i);Boolean enabled=controls.enabled(action);
                boolean active=yes(enabled),pending=action.equals(controls.pendingAction),available=controls.available(action);
                int color=pending?AMBER:active?MINT:available?WHITE:MUTED;
                box(r,pending?0xff3c3028:active?0xff24413f:0xff1b2836,16);
                float iconSize=Math.min(37,Math.max(25,r.height()-66));
                icon(action,r.left+18,r.top+13,iconSize,color);
                if(enabled!=null)dot(r.right-19,r.top+20,active?MINT:MUTED,4);
                if(r.height()<108)fit(controlName(action),r.left+iconSize+30,r.top+31,r.width()-iconSize-48,18,color);
                else fit(controlName(action),r.left+18,r.bottom-38,r.width()-36,20,color);
                fit(controlStatus(action),r.left+18,r.bottom-14,r.width()-36,16,pending?AMBER:MUTED);
            }
        }
        void emptyChart(String title,String message){
            float y=details.top+details.height()*.49f;
            fit(title,details.left+45,y,details.width()-90,27,WHITE);
            fit(message,details.left+45,y+42,details.width()-90,21,MUTED);
        }
        RectF chartBounds(){return new RectF(details.left+83,details.top+153,details.right-35,details.bottom-99);}
        void chartGrid(RectF r,double min,double max,String unit){
            for(int i=0;i<3;i++){
                float y=r.top+r.height()*i/2f;line(r.left,y,r.right,y,LINE,1);
                double value=max-(max-min)*i/2;
                text(fmt(value,value==Math.rint(value)?0:1),details.left+25,y+6,17,MUTED,regular);
            }
        }
        void drawConsumptionChart(){
            int window=prefs.getInt("window_km",10);
            int[] values=window==10?state.history10:window==50?state.history50:state.history100;
            fit("Последние "+window+" км · кВт·ч/100 км",details.left+30,details.top+115,details.width()-60,22,MUTED);
            if(values==null||values.length<2){emptyChart("Ожидание истории расхода","Здесь появится график штатных показаний");return;}
            double maximum=10;boolean any=false;
            for(int v:values)if(v>=0&&v<65535){maximum=Math.max(maximum,v);any=true;}
            if(!any){emptyChart("История расхода недоступна","Проверьте подключение к автомобилю");return;}
            maximum=Math.ceil(maximum/10)*10;RectF r=chartBounds();chartGrid(r,0,maximum,"кВт·ч/100 км");
            c.save();c.clipRect(r);
            float previousX=0,previousY=0;boolean previous=false;
            for(int i=0;i<values.length;i++){
                if(values[i]<0||values[i]>=65535){previous=false;continue;}
                float x=r.left+r.width()*i/(values.length-1f),y=r.bottom-(float)(values[i]/maximum)*r.height();
                if(previous){
                    path.reset();path.moveTo(previousX,r.bottom);path.lineTo(previousX,previousY);path.lineTo(x,y);path.lineTo(x,r.bottom);path.close();p.setColor(0x1871e2c3);p.setStyle(Paint.Style.FILL);c.drawPath(path,p);
                    line(previousX,previousY,x,y,MINT,4);
                }
                previousX=x;previousY=y;previous=true;
            }
            c.restore();
            text(window+" км назад",r.left,r.bottom+30,17,MUTED,regular);text("Сейчас",r.right-66,r.bottom+30,17,MUTED,regular);
            fit("Смахните, чтобы сменить карточку",details.left+30,details.bottom-47,details.width()-60,16,MUTED);
        }
        void drawTemperatureChart(){
            long[] times=state.temperatureHistoryElapsedMs;Double[] values=state.temperatureHistoryC;
            int count=Math.min(times==null?0:times.length,values==null?0:values.length),valid=0;
            long now=state.temperatureHistoryNowElapsedMs,from=now-1800000;
            double min=120,max=-60;
            for(int i=0;i<count;i++)if(temperatureValid(values[i])&&times[i]>=from&&times[i]<=now){min=Math.min(min,values[i]);max=Math.max(max,values[i]);valid++;}
            if(valid==0){
                drawBatteryOverview();return;
            }
            fit("Температура батареи · последние 30 мин",details.left+30,details.top+115,details.width()-60,22,MUTED);
            min=Math.floor((min-2)/5)*5;max=Math.ceil((max+2)/5)*5;
            RectF r=chartBounds();chartGrid(r,min,max,"°C");c.save();c.clipRect(r);
            boolean previous=false;float px=0,py=0;long previousTime=0;
            for(int i=0;i<count;i++){
                if(!temperatureValid(values[i])||times[i]<from||times[i]>now){if(previous)dot(px,py,MINT,4);previous=false;continue;}
                float x=r.left+r.width()*(times[i]-from)/1800000f,y=r.bottom-(float)((values[i]-min)/(max-min))*r.height();
                if(previous&&times[i]>previousTime&&times[i]-previousTime<=30000)line(px,py,x,y,MINT,3);
                else {if(previous)dot(px,py,MINT,4);dot(x,y,MINT,4);}
                previous=true;px=x;py=y;previousTime=times[i];
            }
            if(previous)dot(px,py,MINT,4);
            c.restore();text("−30 мин",r.left,r.bottom+30,17,MUTED,regular);text("Сейчас",r.right-66,r.bottom+30,17,MUTED,regular);
            fit("°C · разрывы означают отсутствие показаний",details.left+30,details.bottom-47,details.width()-60,16,MUTED);
        }
        void drawBatteryOverview(){
            boolean roomy=details.height()>=420;
            if(roomy)text("Состояние батареи",details.left+30,details.top+115,22,MUTED,regular);
            float gap=14,width=(details.width()-60-gap)/2;
            float top=details.top+(roomy?139:94),height=(details.bottom-70-top-gap)/2;
            boolean rawIsolation=state.isolationResistanceKOhm==null&&state.isolationResistanceRaw!=null;
            Double isolation=state.isolationResistanceKOhm;
            if(rawIsolation)isolation=Double.valueOf(state.isolationResistanceRaw.doubleValue());
            Double[] values={state.socPercent,state.batterySohPercent,state.batteryVoltage,isolation};
            String[] labels={"ЗАРЯД","ЗДОРОВЬЕ · SOH","НАПРЯЖЕНИЕ","СОПРОТИВЛЕНИЕ ИЗОЛЯЦИИ"};
            String[] units={"%","%","В",rawIsolation?"raw":"кОм"};
            for(int i=0;i<4;i++){
                float x=details.left+30+(i%2)*(width+gap),y=top+(i/2)*(height+gap);
                RectF card=new RectF(x,y,x+width,y+height);
                box(card,0xff1b2836,17);fit(labels[i],x+20,y+28,width-40,17,MUTED);
                String number=fmt(values[i],i==3?0:1);float baseline=y+height-18;
                float numberSize=Math.min(46,Math.max(32,height-46));
                p.setTypeface(light);p.setTextSize(numberSize);float numberWidth=p.measureText(number);
                if(numberWidth>width-112)numberSize*=((width-112)/numberWidth);
                text(number,x+20,baseline,numberSize,WHITE,light);
                p.setTypeface(light);p.setTextSize(numberSize);numberWidth=p.measureText(number);
                text(units[i],x+32+numberWidth,baseline-2,23,MUTED,regular);
            }
        }
        boolean temperatureValid(Double value){return value!=null&&!value.isNaN()&&!value.isInfinite()&&value>=-60&&value<=120;}
        void drawTires(){
            if(!state.equipment.hasTpms){emptyChart("TPMS отсутствует в комплектации","Другие показания доступны на соседних карточках");return;}
            text("Давление и температура шин",details.left+30,details.top+111,22,MUTED,regular);
            float top=details.top+133,bottom=details.bottom-71,middle=(top+bottom)/2;
            CarSchematic.draw(c,new RectF(398,top-9,682,bottom+3),state,false);
            drawTireCard(0,new RectF(details.left+26,top,details.left+302,middle-6));
            drawTireCard(1,new RectF(details.right-302,top,details.right-26,middle-6));
            drawTireCard(2,new RectF(details.left+26,middle+6,details.left+302,bottom));
            drawTireCard(3,new RectF(details.right-302,middle+6,details.right-26,bottom));
        }
        void drawTireCard(int index,RectF r){
            boolean warning=yes(state.tireCommunicationFault[index])||(state.tirePressureWarning[index]!=null&&state.tirePressureWarning[index]!=0);
            box(r,warning?0xff3c3028:0xff1b2836,15);
            text(new String[]{"ПЕРЕДНЯЯ ЛЕВАЯ","ПЕРЕДНЯЯ ПРАВАЯ","ЗАДНЯЯ ЛЕВАЯ","ЗАДНЯЯ ПРАВАЯ"}[index],r.left+15,r.top+24,16,MUTED,medium);
            float baseline=r.top+Math.min(65,r.height()-15);
            text(fmt(state.tirePressureKpa[index]==null?null:state.tirePressureKpa[index]/100.0,2),r.left+15,baseline,32,warning?AMBER:WHITE,medium);
            text("bar",r.left+100,baseline-2,16,MUTED,regular);
            text(fmt(state.tireTempC[index],0)+" °C",r.right-91,baseline-2,21,MUTED,regular);
        }
        boolean shortcutAssigned(int slot) { return appComponents[slot] != null; }
        void drawShortcutIcon(int slot, float x, float y, float size) {
            Drawable drawable = appIcons[slot];
            if (drawable == null) {
                // Assigned but Android has not supplied even its default application icon.
                p.setColor(MUTED);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(2);
                c.drawRoundRect(new RectF(x + 4, y + 4, x + size - 4, y + size - 4), 8, 8, p);
                p.setStyle(Paint.Style.FILL);
                return;
            }
            drawable.setBounds((int)x, (int)y, (int)(x + size), (int)(y + size));
            drawable.draw(c);
        }
        void drawDock(){
            float cell=(dock.width()-50)/6f;
            for(int i=0;i<6;i++){
                float x=dock.left+i*(cell+10);box(new RectF(x,dock.top,x+cell,dock.bottom),CARD,23);
                if(!shortcutAssigned(i)){icon("plus",x+cell/2-19,(dock.top+dock.bottom)/2-19,38,MUTED);}
                else{
                    drawShortcutIcon(i,x+cell/2-29,dock.top+20,58);
                    String label=appNames[i];p.setTypeface(medium);p.setTextSize(19);
                    if(p.measureText(label)>cell-28){while(label.length()>0&&p.measureText(label+"…")>cell-28)label=label.substring(0,label.length()-1);label+="…";}
                    text(label,x+(cell-p.measureText(label))/2,dock.top+118,19,WHITE,medium);
                }
            }
        }
        void driveIcon(boolean sport){
            // A shared solid vehicle keeps the two modes recognisable at 48 px.
            // The leaf/trees and flame carry the mode, rather than extra lettering.
            p.setStyle(Paint.Style.FILL);p.setColor(sport?0xff38291e:0xff183a34);c.drawCircle(24,24,23,p);
            if(sport){
                path.reset();path.moveTo(13,34);path.cubicTo(4,34,2,27,4,20);
                path.cubicTo(6,25,9,23,8,15);path.cubicTo(17,22,19,27,17,32);path.close();
                p.setColor(0xffd87942);c.drawPath(path,p);
                path.reset();path.moveTo(12,33);path.cubicTo(7,32,7,28,9,25);
                path.cubicTo(9,29,13,25,13,23);path.cubicTo(17,28,17,31,15,34);path.close();
                p.setColor(AMBER);c.drawPath(path,p);
                line(22,11,34,11,0xffa96a3e,1.5f);line(28,15,40,15,0xffa96a3e,1.5f);
            }else{
                line(7,14,7,26,0xff4d9e80,1.4f);line(13,19,13,28,0xff4d9e80,1.2f);
                path.reset();path.moveTo(7,6);path.lineTo(2,17);path.lineTo(5,17);path.lineTo(2,21);
                path.lineTo(12,21);path.lineTo(9,17);path.lineTo(12,17);path.close();
                p.setColor(0xff43836e);c.drawPath(path,p);
                path.reset();path.moveTo(13,12);path.lineTo(9,21);path.lineTo(11,21);path.lineTo(8,25);
                path.lineTo(18,25);path.lineTo(15,21);path.lineTo(17,21);path.close();
                p.setColor(0xff5fb494);c.drawPath(path,p);
                path.reset();path.moveTo(28,19);path.cubicTo(24,11,30,6,42,5);
                path.cubicTo(42,16,38,23,28,19);path.close();
                p.setColor(MINT);c.drawPath(path,p);
                path.reset();path.moveTo(26,23);path.cubicTo(29,17,33,13,38,10);
                p.setColor(0xff235b48);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.5f);c.drawPath(path,p);
            }
            path.reset();path.moveTo(8,28);path.lineTo(14,26);path.lineTo(20,20);
            path.cubicTo(22,18,29,18,31,21);path.lineTo(35,26);path.lineTo(41,27);
            path.cubicTo(44,28,44,30,44,34);path.lineTo(8,34);
            path.cubicTo(6,33,6,30,8,28);path.close();
            p.setStyle(Paint.Style.FILL);p.setColor(sport?AMBER:0xffb6e8d6);c.drawPath(path,p);
            path.reset();path.moveTo(17,26);path.lineTo(22,21);path.lineTo(28,21);path.lineTo(32,26);path.close();
            p.setColor(sport?0xff49392e:0xff25574d);c.drawPath(path,p);
            line(25,21,25,26,sport?AMBER:0xffb6e8d6,1);
            line(39,29,42,29,WHITE,1.5f);line(8,30,10,30,sport?0xffe56f50:0xff5b9d87,1.5f);
            for(int wheel=0;wheel<2;wheel++){
                float xx=wheel==0?14:36;
                p.setColor(BG);p.setStyle(Paint.Style.FILL);c.drawCircle(xx,35,4.5f,p);
                p.setColor(sport?AMBER:MINT);c.drawCircle(xx,35,2.1f,p);
            }
            line(11,42,39,42,sport?0xff895c3b:0xff386e5c,1.2f);
        }
        void icon(String name,float x,float y,float size,int color){
            c.save();c.translate(x,y);c.scale(size/48,size/48);p.setColor(color);p.setStrokeWidth(3);p.setStyle(Paint.Style.STROKE);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);path.reset();
            if("bluetooth".equals(name)){path.moveTo(23,3);path.lineTo(37,14);path.lineTo(12,36);path.moveTo(23,3);path.lineTo(23,45);path.lineTo(37,34);path.lineTo(12,12);c.drawPath(path,p);}
            else if("music".equals(name)){path.moveTo(17,35);path.lineTo(17,10);path.lineTo(36,6);path.lineTo(36,30);c.drawPath(path,p);p.setStyle(Paint.Style.FILL);c.drawOval(new RectF(6,30,18,40),p);c.drawOval(new RectF(25,25,37,35),p);}
            else if("play".equals(name)){path.moveTo(15,8);path.lineTo(38,24);path.lineTo(15,40);path.close();p.setStyle(Paint.Style.FILL);c.drawPath(path,p);}
            else if("pause".equals(name)){p.setStyle(Paint.Style.FILL);c.drawRoundRect(new RectF(12,8,20,40),2,2,p);c.drawRoundRect(new RectF(29,8,37,40),2,2,p);}
            else if("next".equals(name)||"previous".equals(name)){
                if("previous".equals(name)){c.translate(48,0);c.scale(-1,1);}path.moveTo(9,9);path.lineTo(31,24);path.lineTo(9,39);path.close();p.setStyle(Paint.Style.FILL);c.drawPath(path,p);c.drawRect(35,9,39,39,p);
            }
            else if("battery".equals(name)||"charging".equals(name)){c.drawRoundRect(new RectF(3,11,42,37),5,5,p);c.drawLine(46,20,46,28,p);if("charging".equals(name)){path.moveTo(27,15);path.lineTo(17,25);path.lineTo(25,25);path.lineTo(20,34);c.drawPath(path,p);}else{p.setStyle(Paint.Style.FILL);c.drawRoundRect(new RectF(8,16,29,32),2,2,p);}}
            else if("plus".equals(name)){c.drawLine(7,24,41,24,p);c.drawLine(24,7,24,41,p);}
            else if("heat".equals(name)){for(int i=0;i<3;i++){path.reset();float xx=10+i*14;path.moveTo(xx,42);path.cubicTo(xx+12,30,xx-12,20,xx,6);c.drawPath(path,p);}}
            else if("settings".equals(name)){c.drawCircle(24,24,14,p);c.drawCircle(24,24,5,p);for(int i=0;i<8;i++){c.save();c.rotate(i*45,24,24);c.drawLine(24,4,24,9,p);c.restore();}}
            else if("brightness".equals(name)){c.drawCircle(24,24,9,p);for(int i=0;i<8;i++){c.save();c.rotate(i*45,24,24);c.drawLine(24,3,24,8,p);c.restore();}}
            else if("screensaver".equals(name)){c.drawRoundRect(new RectF(4,6,44,35),4,4,p);c.drawLine(17,43,31,43,p);c.drawLine(24,35,24,43,p);path.moveTo(27,12);path.cubicTo(14,9,12,29,28,29);path.cubicTo(20,26,20,17,27,12);c.drawPath(path,p);}
            else if("auto-hold".equals(name)){c.drawCircle(24,24,14,p);path.moveTo(8,6);path.cubicTo(-1,17,-1,31,8,42);path.moveTo(40,6);path.cubicTo(49,17,49,31,40,42);path.moveTo(17,31);path.lineTo(24,15);path.lineTo(31,31);path.moveTo(20,25);path.lineTo(28,25);c.drawPath(path,p);}
            else if("handles".equals(name)){c.drawRoundRect(new RectF(5,15,43,34),5,5,p);c.drawRoundRect(new RectF(13,20,36,27),3,3,p);c.drawLine(24,10,24,2,p);c.drawLine(19,6,24,2,p);c.drawLine(29,6,24,2,p);}
            else if("hdc".equals(name)){c.drawLine(4,29,44,43,p);c.save();c.rotate(20,24,21);c.drawRoundRect(new RectF(8,15,38,28),4,4,p);path.moveTo(13,15);path.lineTo(18,7);path.lineTo(29,7);path.lineTo(34,15);c.drawPath(path,p);c.drawCircle(14,29,3,p);c.drawCircle(32,29,3,p);c.restore();}
            else if("creep".equals(name)){c.drawRoundRect(new RectF(8,18,39,31),4,4,p);path.moveTo(13,18);path.lineTo(18,10);path.lineTo(29,10);path.lineTo(34,18);c.drawPath(path,p);c.drawCircle(15,33,3,p);c.drawCircle(33,33,3,p);c.drawLine(4,42,41,42,p);c.drawLine(35,37,41,42,p);c.drawLine(35,47,41,42,p);}
            else if("steering-assist".equals(name)){
                c.drawCircle(24,24,19,p);
                c.drawCircle(24,24,5,p);
                c.drawLine(6,19,19,23,p);c.drawLine(42,19,29,23,p);
                c.drawLine(24,29,24,43,p);
            }
            else if("esp".equals(name)){
                c.drawRoundRect(new RectF(9,15,39,27),4,4,p);
                path.moveTo(13,15);path.lineTo(18,7);path.lineTo(30,7);path.lineTo(35,15);
                path.moveTo(14,27);path.lineTo(14,31);path.moveTo(34,27);path.lineTo(34,31);
                path.moveTo(14,34);path.cubicTo(9,39,17,40,12,45);
                path.moveTo(34,34);path.cubicTo(29,39,37,40,32,45);
                c.drawPath(path,p);
            }
            else if("eco".equals(name)||"sport".equals(name)){driveIcon("sport".equals(name));}
            else{
                c.drawRoundRect(new RectF(12,19,39,35),4,4,p);path.moveTo(16,19);path.lineTo(20,11);path.lineTo(32,11);path.lineTo(36,19);c.drawPath(path,p);p.setStyle(Paint.Style.FILL);c.drawCircle(18,36,4,p);c.drawCircle(34,36,4,p);
            }
            p.setStyle(Paint.Style.FILL);c.restore();
        }
    }
}
