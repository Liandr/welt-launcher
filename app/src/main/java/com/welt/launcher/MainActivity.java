package com.welt.launcher;

import android.media.AudioManager;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.provider.Settings;
import android.text.InputType;
import android.widget.EditText;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import com.welt.launcher.SettingsMenuV2.Item;
import com.welt.launcher.media.MediaState;
import com.welt.launcher.vehicle.AlertConfig;
import com.welt.launcher.vehicle.VehicleAlertPolicy;
import com.welt.launcher.vehicle.VehicleState;
import com.welt.launcher.vehicle.RangeEstimator;
import com.welt.launcher.vehicle.VehicleControls;
import com.welt.launcher.vehicle.VehicleRepository;
import com.welt.launcher.vehicle.VoiceVehicleControlService;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Locale;

public final class MainActivity extends Activity implements LauncherService.Observer, DashboardView.Actions {
    private DashboardView dashboard;
    private Intent musicAppIntent;
    private LauncherService service;
    private DisplayClock.Reference startupPhone, startupNtp, startupGps;
    private static final int CLOCK_GPS_PERMISSION = 33;
    private boolean bound;
    private final Handler handler = new Handler();
    private int shortcutRetryIndex;
    private static final long[] SHORTCUT_RETRY_MS = {1000, 2000, 4000, 8000, 16000, 30000, 60000};
    private static final String HOME_PINNED_MESSAGE = Lang.key("Лаучер закреплён в качестве основного");
    private final Runnable retryShortcuts = new Runnable() {
        @Override public void run() {
            if (dashboard.retryShortcutIcons(shortcutRetryIndex == SHORTCUT_RETRY_MS.length)) scheduleShortcutRetry();
        }
    };
    private final BroadcastReceiver packageChanges = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            refreshMusicApp();
            boolean affected = false;
            if (Intent.ACTION_PACKAGE_REMOVED.equals(intent.getAction())) {
                if (ShortcutRemovalReceiver.removeIfUninstalled(preferences, intent)) {
                    dashboard.reloadShortcuts();
                    restartShortcutRetries();
                }
                return;
            }
            if (intent.getData() != null) {
                affected = dashboard.reloadShortcutPackage(intent.getData().getSchemeSpecificPart());
            } else {
                String[] changed = intent.getStringArrayExtra(Intent.EXTRA_CHANGED_PACKAGE_LIST);
                if (changed != null) {
                    for (String name : changed) affected |= dashboard.reloadShortcutPackage(name);
                }
            }
            if (affected) restartShortcutRetries();
        }
    };
    private SharedPreferences preferences;
    private VehicleState vehicleState;
    private QuickControlsState latestControls;
    private TelemetryDialog telemetryDialog;
    private SystemControls systemControls;
    private ScreenRotation screenRotation;
    private SettingsMenuV2 settingsMenu;
    private android.app.Dialog languagePrompt;
    private boolean adbRequestPending;
    private final Runnable adbSampler = new Runnable() {
        @Override public void run() { refreshAdbStatus(); }
    };
    private final Runnable clock = new Runnable() {
        @Override public void run() {
            updateClock();
            handler.postDelayed(this, 1000);
        }
    };
    private void updateClock() {
        long now = System.currentTimeMillis();
        dashboard.setClockSample(now, clockSource(now) != DisplayClock.Source.MANUAL);
    }

    private DisplayClock.Source clockSource(long now) {
        long elapsed = android.os.SystemClock.elapsedRealtime();
        if (service != null) {
            boolean ntp = service.networkTimeConfirmed(now, elapsed);
            if (ntp && GpsClockMonitor.hasInternet(this)) return DisplayClock.Source.NTP;
            if (service.gpsTimeConfirmed(now, elapsed)) return DisplayClock.Source.GPS;
            if (service.phoneTimeConfirmed(now, elapsed)) return DisplayClock.Source.BLUETOOTH;
            if (ntp) return DisplayClock.Source.NTP;
        } else {
            if (GpsClockMonitor.isEnabled(preferences) && startupGps != null && startupGps.matches(now, elapsed))
                return DisplayClock.Source.GPS;
            if (startupPhone != null && startupPhone.matches(now, elapsed)) return DisplayClock.Source.BLUETOOTH;
            if (startupNtp != null && startupNtp.matches(now, elapsed)) return DisplayClock.Source.NTP;
        }
        return DisplayClock.Source.MANUAL;
    }

    private void readClockReferences() {
        if (!LauncherEdition.isV2(this)) return;
        startupPhone = PhoneClockSync.atStartup(this);
        startupNtp = NetworkClockMonitor.atStartup(this);
        startupGps = GpsClockMonitor.atStartup(this);
    }
    private final ServiceConnection connection = new ServiceConnection() {
        public void onServiceConnected(ComponentName name, IBinder binder) { service = ((LauncherService.LocalBinder) binder).service(); service.observe(MainActivity.this); updateClock(); }
        public void onServiceDisconnected(ComponentName name) {
            service = null;
            readClockReferences();
            latestControls = null;
            refreshTelemetry();
        }
    };
    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        preferences = getSharedPreferences("ui", MODE_PRIVATE);
        systemControls=new SystemControls(this);
        screenRotation = new ScreenRotation(this);
        dashboard = new DashboardView(this, this, preferences);
        if (LauncherEdition.isV2(this)) {
            dashboard.setClockListener(new Runnable() {
                @Override public void run() {
                    getContentResolver().notifyChange(LanguageProvider.clockUri(MainActivity.this), null);
                }
            });
            V2Dialogs.applyTheme();
            applyWindowTheme();
            applyNavigationPreferences();
            applyVideoPreferences();
            readClockReferences();
            updateClock();
            // Use the bounds left by SystemUI, including the reserved climate area.
            setContentView(dashboard);
        } else {
            ScrollView scroll = new ScrollView(this);
            scroll.setFillViewport(true);
            scroll.setBackgroundColor(Color.rgb(11,16,24));
            scroll.addView(dashboard, new ScrollView.LayoutParams(-1,-1));
            setContentView(scroll);
        }
        applyBottomInset();
        if (saved == null ? voiceNavigationRequested(getIntent()) : saved.getBoolean("navigation_selected"))
            dashboard.showNavigation();
        startService(new Intent(this, LauncherService.class));
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (voiceNavigationRequested(intent)) dashboard.showNavigation();
    }

    private boolean voiceNavigationRequested(Intent intent) {
        return LauncherEdition.isV2(this) && intent != null && intent.getComponent() != null
                && VoiceVehicleControlService.VOICE_NAVIGATION_ACTIVITY.equals(intent.getComponent().getClassName());
    }
    @Override protected void onStart() {
        super.onStart();
        dashboard.setNavigationStarted(true);
        screenRotation.start();
        bound = bindService(new Intent(this, LauncherService.class), connection, BIND_AUTO_CREATE);
        handler.post(clock);
        IntentFilter packages = new IntentFilter();
        packages.addAction(Intent.ACTION_PACKAGE_ADDED);
        packages.addAction(Intent.ACTION_PACKAGE_CHANGED);
        packages.addAction(Intent.ACTION_PACKAGE_REMOVED);
        packages.addAction(Intent.ACTION_PACKAGE_REPLACED);
        packages.addDataScheme("package");
        registerReceiver(packageChanges, packages);
        IntentFilter storage = new IntentFilter(Intent.ACTION_EXTERNAL_APPLICATIONS_AVAILABLE);
        storage.addAction(Intent.ACTION_EXTERNAL_APPLICATIONS_UNAVAILABLE);
        registerReceiver(packageChanges, storage);
        refreshMusicApp();
        dashboard.reloadShortcuts();
        restartShortcutRetries();
    }
    private void restartShortcutRetries() {
        handler.removeCallbacks(retryShortcuts);
        shortcutRetryIndex = 0;
        if (dashboard.hasPendingShortcutIcons()) scheduleShortcutRetry();
    }
    private void scheduleShortcutRetry() {
        if (shortcutRetryIndex < SHORTCUT_RETRY_MS.length) {
            handler.postDelayed(retryShortcuts, SHORTCUT_RETRY_MS[shortcutRetryIndex++]);
        }
    }
    @Override protected void onResume() {
        super.onResume();
        dashboard.setNavigationResumed(true);
        if (LauncherEdition.isV2(this)) offerLanguage();
        if (LauncherEdition.isV2(this)) systemControls.readBrightness(new SystemControls.Callback<Integer>() {
            public void onResult(Integer value, String error) { dashboard.setBrightness(value); }
        });
    }
    @Override protected void onPause() {
        dashboard.setNavigationResumed(false);
        super.onPause();
    }
    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putBoolean("navigation_selected", dashboard.isNavigationSelected());
    }
    @Override protected void onStop() {
        dashboard.setNavigationStarted(false);
        screenRotation.stop();
        if (telemetryDialog != null) {
            telemetryDialog.dismiss();
            telemetryDialog = null;
        }
        latestControls = null;
        handler.removeCallbacks(clock);
        handler.removeCallbacks(retryShortcuts);
        unregisterReceiver(packageChanges);
        if (service != null) service.remove(this);
        if (bound) { unbindService(connection); bound = false; }
        service = null;
        super.onStop();
    }
    @Override public void onBackPressed() {
        // HOME stays HOME; dialogs handle their own back action. The browser of the video tab goes a page back.
        if (dashboard != null) dashboard.handleBack();
    }
    @Override protected void onDestroy() {
        handler.removeCallbacks(adbSampler);
        if (systemControls != null) systemControls.close();
        if (dashboard != null) dashboard.releaseVideo();
        super.onDestroy();
    }
    public void vehicle(VehicleState state) {
        vehicleState = state;
        dashboard.setVehicle(state);
        refreshTelemetry();
    }
    public void media(MediaState state) { dashboard.setMedia(state); }
    public void controls(QuickControlsState state) {
        latestControls = state;
        dashboard.setControls(state);
        refreshTelemetry();
    }
    public void controlMessage(String message){toast(message);}
    private void applyBottomInset() { dashboard.setPadding(0,0,0,(int)(preferences.getInt("extra_bottom_dp",0)*getResources().getDisplayMetrics().density)); }
    public void action(String action) {
        if ("music-app".equals(action)) {
            if (musicAppIntent != null) {
                try { startActivity(musicAppIntent); }
                catch (ActivityNotFoundException | SecurityException unavailable) {
                    refreshMusicApp();
                    toast(Lang.t("Не удалось открыть приложение «Музыка»"));
                }
            }
            return;
        }
        if (action.startsWith("app:")) { launchSlot(Integer.parseInt(action.substring(4))); return; }
        if (action.startsWith("edit:")) { chooseApp(Integer.parseInt(action.substring(5))); return; }
        if ("settings".equals(action)) { showSettings(); return; }
        if ("video-settings".equals(action)) {
            if (moving()) toast(Lang.t("Настройки доступны после остановки"));
            else openSetting(Item.VIDEO);
            return;
        }
        if ("rotate-screen".equals(action)) {
            String refusal = screenRotation.toggle(vehicleState);
            if (refusal != null) Notice.show(this, Lang.t(refusal));
            return;
        }
        if ("speed-alert".equals(action)) { toggleSpeedAlert(); return; }
        if ("telemetry".equals(action)) { showTelemetry(); return; }
        if ("range-settings".equals(action)) { showRangeSettings(); return; }
        if(action.startsWith("control:")){controlAction(action.substring(8));return;}
        if (action.startsWith("comfort:") && LauncherEdition.isV2(this)) { comfortAction(action); return; }
        if ("energy".equals(action)) {
            Intent energy=new Intent().setComponent(new ComponentName("com.yftech.vehiclecenter", "com.yftech.vehiclecenter.ui.activites.EnergyActivity"));
            try { startActivity(energy); } catch (RuntimeException e) { toast(Lang.t("VehicleCenter недоступен")); }
            return;
        }
        if ("diagnostics".equals(action)) { showDiagnostics(); return; }
        if (service==null) { toast(Lang.t("Подключение к службам…")); return; }
        if (action.startsWith("status:") && LauncherEdition.isV2(this)) {
            switch (action) {
                case "status:roof-open": service.controls.setSunroofOpen(true); break;
                case "status:roof-close": service.controls.setSunroofOpen(false); break;
                case "status:defog-on": service.setRearDefogEnabled(true); break;
                case "status:defog-off": service.setRearDefogEnabled(false); break;
                case "status:diesel-on": service.controls.setDieselHeaterEnabled(true); break;
                case "status:diesel-off": service.controls.setDieselHeaterEnabled(false); break;
                case "status:seat-driver-on": service.setDriverSeatHeatingEnabled(true); break;
                case "status:seat-driver-off": service.setDriverSeatHeatingEnabled(false); break;
                case "status:seat-passenger-on": service.setPassengerSeatHeatingEnabled(true); break;
                case "status:seat-passenger-off": service.setPassengerSeatHeatingEnabled(false); break;
            }
            return;
        }
        if ("trip-reset".equals(action)) {
            toast(service.vehicle.resetTrip() ? Lang.t("Параметры поездки сброшены") : Lang.t("Поездка сброшена; не удалось сохранить результат"));
            return;
        }
        if ("bluetooth".equals(action)) service.bluetooth.connectLastPhone();
        if ("pairing".equals(action) && !service.bluetooth.openPairing()) toast(Lang.t("Штатный интерфейс Bluetooth недоступен"));
        if ("previous".equals(action)) service.bluetooth.previous();
        if ("next".equals(action)) service.bluetooth.next();
        if ("play".equals(action)) service.bluetooth.togglePlayback();
    }

    private void comfortAction(String action) {
        if (vehicleState == null) return;
        for (DashboardV2.ComfortItem item : DashboardV2.comfortItems(vehicleState)) {
            if (!item.id.equals(action)) continue;
            if (item.preference != null) {
                boolean enabled = preferences.getBoolean(item.preference, false);
                preferences.edit().putBoolean(item.preference, !enabled).apply();
                dashboard.comfortPreferencesChanged();
            } else if (service != null && latestControls != null && item.available(vehicleState, latestControls)) {
                service.setReverseSoundEnabled(!Boolean.TRUE.equals(vehicleState.reverseSoundEnabled));
            }
            return;
        }
    }
    private void refreshMusicApp() {
        if (LauncherEdition.isV2(this)) {
            musicAppIntent = getPackageManager().getLaunchIntentForPackage("com.welt.music");
            dashboard.setMusicAppAvailable(musicAppIntent != null);
        }
    }

    private void showTelemetry() {
        if (telemetryDialog != null && telemetryDialog.isShowing()) return;
        telemetryDialog = TelemetryDialog.show(this, service == null ? null : vehicleState, latestControls);
    }
    private void refreshTelemetry() {
        if (telemetryDialog == null) return;
        if (telemetryDialog.isShowing()) telemetryDialog.update(service == null ? null : vehicleState, latestControls);
        else telemetryDialog = null;
    }
    private void launchSlot(int slot) {
        String value=preferences.getString("app_"+slot, "");
        if (value.length()==0) { chooseApp(slot); return; }
        ComponentName component=ComponentName.unflattenFromString(value);
        if (component==null) { chooseApp(slot);return; }
        try { startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(component).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)); }
        catch (RuntimeException e) {
            boolean removed = e instanceof android.content.ActivityNotFoundException
                    && dashboard.removeShortcutsIfUninstalled(component.getPackageName());
            if (removed) dashboard.reloadShortcuts();
            toast(removed ? Lang.t("Приложение удалено") : Lang.t("Приложение сейчас недоступно"));
        }
    }
    private boolean moving() { return vehicleState != null && vehicleState.speedKmh != null && vehicleState.speedKmh > 0.5; }
    private void chooseApp(final int slot) {
        if (moving()) { toast(Lang.t("Настройте приложения после остановки")); return; }
        final ArrayList<ResolveInfo> apps=new ArrayList<ResolveInfo>(getPackageManager().queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),0));
        Collections.sort(apps,new Comparator<ResolveInfo>() { public int compare(ResolveInfo a, ResolveInfo b) { return a.loadLabel(getPackageManager()).toString().compareToIgnoreCase(b.loadLabel(getPackageManager()).toString()); } });
        if (LauncherEdition.isV2(this)) {
            boolean assigned = !preferences.getString("app_" + slot, "").isEmpty();
            V2Dialogs.showApps(this, apps, assigned, new V2Dialogs.AppSelection() {
                @Override public boolean select(ResolveInfo app) {
                    if (moving()) { toast(Lang.t("Настройте приложения после остановки")); return false; }
                    saveAppSlot(slot, app);
                    return true;
                }
            });
            return;
        }
        final AppPickerAdapter adapter=new AppPickerAdapter(this,apps);
        alert().setTitle("Приложение · ячейка "+(slot+1)).setAdapter(adapter,new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface dialog,int index) {
                saveAppSlot(slot, adapter.getItem(index));
            }
        }).setNegativeButton("Отмена",null).show();
    }
    private void saveAppSlot(int slot, ResolveInfo app) {
        String value = app == null ? "" : new ComponentName(app.activityInfo.packageName,
                app.activityInfo.name).flattenToString();
        preferences.edit().putString("app_" + slot, value).apply();
        dashboard.reloadShortcuts();
        restartShortcutRetries();
    }
    private void showSettings() {
        if (moving()) { toast(Lang.t("Настройки доступны после остановки"));return; }
        if (LauncherEdition.isV2(this)) {
            if (settingsMenu != null && settingsMenu.isShowing()) return;
            String version = "";
            try { version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName; }
            catch (PackageManager.NameNotFoundException ignored) { }
            settingsMenu = SettingsMenuV2.show(this, dashboard.getPaddingBottom(), version, new SettingsMenuV2.Selection() {
                @Override public void open(Item item) {
                    if (moving()) { toast(Lang.t("Настройки доступны после остановки")); return; }
                    openSetting(item);
                }
            });
            refreshAdbStatus();
            return;
        }
        final Item[] legacyItems = {Item.RANGE, Item.AVERAGE_WINDOW, Item.CLIMATE_INSET, Item.BLUETOOTH, Item.AUTOPLAY,
                Item.SYSTEM, Item.HELP, Item.SPEED, Item.NETWORK};
        String[] labels = new String[legacyItems.length];
        for (int i = 0; i < labels.length; i++) labels[i] = legacyItems[i].label();
        alert().setTitle("WELT · настройки")
                .setItems(labels, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int index) { openSetting(legacyItems[index]); }
                })
                .setNegativeButton("Закрыть", null).show();
    }

    private void refreshAdbStatus() {
        handler.removeCallbacks(adbSampler);
        SettingsMenuV2 menu = settingsMenu;
        if (menu == null || !menu.isShowing()) return;
        if (adbRequestPending) {
            menu.setAdbStatus(Lang.t("Выполняется…"), false);
            return;
        }
        systemControls.readAdbStatus(new SystemControls.Callback<SystemControls.AdbStatus>() {
            @Override public void onResult(SystemControls.AdbStatus value, String error) {
                if (menu != settingsMenu || !menu.isShowing() || adbRequestPending) return;
                showAdbStatus(menu, value);
                handler.postDelayed(adbSampler, 2000L);
            }
        });
    }

    private void showAdbStatus(SettingsMenuV2 menu, SystemControls.AdbStatus status) {
        boolean running = status == SystemControls.AdbStatus.RUNNING;
        boolean stopped = status == SystemControls.AdbStatus.STOPPED;
        boolean between = status == SystemControls.AdbStatus.TRANSITIONING;
        String label = running ? Lang.t("Запущен") : stopped ? Lang.t("Отключён") : between ? Lang.t("Перезапуск…") : Lang.t("Нет данных");
        // Between two states the button stays live: a press repeats the command if the system got stuck there.
        menu.setAdbStatus(label, (running || stopped || between) && systemControls.canControlAdb());
        menu.setAdbAddress(systemControls.adbAddress());
    }

    private void startOrRestartAdb() {
        if (adbRequestPending || settingsMenu == null || !settingsMenu.isShowing()) return;
        adbRequestPending = true;
        refreshAdbStatus();
        systemControls.startOrRestartAdb(new SystemControls.Callback<SystemControls.AdbStatus>() {
            @Override public void onResult(SystemControls.AdbStatus value, String error) {
                // SystemControls answers every press within its time limit, so the button cannot stay waiting.
                adbRequestPending = false;
                if (settingsMenu != null && settingsMenu.isShowing()) showAdbStatus(settingsMenu, value);
                showAdbResult(error);
                handler.removeCallbacks(adbSampler);
                handler.postDelayed(adbSampler, 2000L);
            }
        });
    }

    /**
     * A refusal says what to do next and is read to the end, so it waits for a tap while the menu is open;
     * a success, or a refusal that finds the menu closed, passes by as a notice.
     */
    private void showAdbResult(String error) {
        if (error == null) {
            Notice.show(this, systemControls.adbSummary());
            return;
        }
        if (isFinishing() || settingsMenu == null || !settingsMenu.isShowing()) {
            Notice.show(this, error);
            return;
        }
        try {
            alert().setTitle("ADB").setMessage(error).setPositiveButton(Lang.t("Понятно"), null).show();
        } catch (RuntimeException windowGone) {
            Notice.show(this, error);
        }
    }

    private void applyNavigationPreferences() {
        dashboard.setNavigationOptions(NavigationPreferences.isEnabled(preferences));
    }

    private void applyVideoPreferences() {
        dashboard.setVideoOptions(VideoPreferences.isEnabled(preferences), VideoPreferences.title(preferences),
                VideoPreferences.startUrl(preferences), VideoPreferences.hidesInMotion(preferences));
    }

    /** Samples of the alerts come from the service's player, so they sound as the alerts do. */
    private final SoundAlertsEditor.Sound alertSound = new SoundAlertsEditor.Sound() {
        private AudioManager audio() { return (AudioManager) getSystemService(AUDIO_SERVICE); }
        @Override public boolean play(VehicleAlertPolicy.Cue cue) { return service != null && service.previewAlert(cue); }
        @Override public int maxVolume() { return VehicleAlertPlayer.maxVolume(audio()); }
        @Override public int volume() { return VehicleAlertPlayer.volume(audio()); }
        @Override public void setVolume(int index) { VehicleAlertPlayer.setVolume(audio(), index); }
    };

    private final V2Dialogs.EditGuard settingsEditGuard = new V2Dialogs.EditGuard() {
        @Override public boolean mayEdit() {
            if (!moving()) return true;
            toast(Lang.t("Настройки доступны после остановки"));
            return false;
        }
    };

    /** Dialogs of the second edition follow the selected palette without recreating the activity. */
    private AlertDialog.Builder alert() {
        if (!LauncherEdition.isV2(this)) return new AlertDialog.Builder(this);
        return new AlertDialog.Builder(this, Theme.get().light ? R.style.V2AlertLight : R.style.V2AlertDark);
    }

    private void applyWindowTheme() {
        Theme theme = Theme.get();
        android.view.Window window = getWindow();
        window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(theme.bgBottom));
        window.setStatusBarColor(theme.bgTop);
        window.setNavigationBarColor(theme.bgBottom);
        android.view.View decor = window.getDecorView();
        int flags = decor.getSystemUiVisibility();
        decor.setSystemUiVisibility(theme.light ? flags | android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                : flags & ~android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
    }

    private void chooseTheme() {
        V2Dialogs.showChoices(this, Lang.t("Тема оформления"), new String[]{Theme.label(Theme.DARK), Theme.label(Theme.LIGHT)},
                Theme.mode(), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int index) {
                        dialog.dismiss();
                        int mode = index == 1 ? Theme.LIGHT : Theme.DARK;
                        if (mode == Theme.mode()) return;
                        preferences.edit().putInt(Theme.KEY, mode).apply();
                        dashboard.applyTheme();
                        V2Dialogs.applyTheme();
                        applyWindowTheme();
                    }
                });
    }

    private void chooseLanguage() {
        V2Dialogs.showLanguages(this, false, new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface dialog, int language) {
                dialog.dismiss();
                if (settingsEditGuard.mayEdit()) setLanguage(language);
            }
        });
    }

    /**
     * A new owner picks the language once, at the first start. An update never asks: it keeps the language
     * the launcher already speaks (see LanguageStartup).
     */
    private void offerLanguage() {
        if (!LanguageStartup.asks(preferences) || languagePrompt != null && languagePrompt.isShowing() || moving()) return;
        languagePrompt = V2Dialogs.showLanguages(this, true, new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface dialog, int language) {
                dialog.dismiss();
                setLanguage(language);
            }
        });
    }

    /** Saves the choice and shows the launcher in it at once, without a restart. */
    private void setLanguage(int language) {
        boolean changed = language != Lang.current();
        LanguageStartup.choose(preferences, language);
        if (!changed) return;
        // Apps that follow the launcher's language (LanguageProvider) are told at once.
        getContentResolver().notifyChange(LanguageProvider.uri(this), null);
        dashboard.languageChanged();
        applyVideoPreferences();
        if (service != null) service.languageChanged();
    }

    private void openSetting(Item item) {
        switch (item) {
            case THEME: chooseTheme(); break;
            case LANGUAGE: chooseLanguage(); break;
            case RANGE: showRangeSettings(); break;
            case AVERAGE_WINDOW: chooseWindow(); break;
            case SPEED: calibrateSpeed(); break;
            case NAVIGATION:
                NavigationPreferences.show(this, preferences, settingsEditGuard, new Runnable() {
                    @Override public void run() { applyNavigationPreferences(); }
                });
                break;
            case VIDEO:
                VideoPreferences.show(this, preferences, settingsEditGuard, new Runnable() {
                    @Override public void run() { applyVideoPreferences(); }
                });
                break;
            case SHORTCUTS: chooseShortcutCount(); break;
            case SOUND_ALERTS:
                V2Dialogs.showSoundAlerts(this, preferences, vehicleState == null ? null : vehicleState.equipment,
                        settingsEditGuard, alertSound);
                break;
            case BLUETOOTH:
                if (service != null && !service.bluetooth.openPairing()) toast(Lang.t("Штатный интерфейс Bluetooth недоступен"));
                break;
            case AUTOPLAY: chooseAutoplay(); break;
            case NETWORK: resetNetwork(); break;
            case ADB: startOrRestartAdb(); break;
            case CLOCK: showClockOffset(); break;
            case CLIMATE_INSET: chooseInset(); break;
            case PIN_HOME: showPinnedHomeSetting(); break;
            case SYSTEM:
                try { startActivity(new Intent(Settings.ACTION_SETTINGS)); }
                catch (RuntimeException unavailable) { toast(Lang.t("Настройки недоступны")); }
                break;
            case HELP: showDiagnostics(); break;
        }
    }
    private void showClockOffset() {
        int saved = preferences.getInt(DisplayClock.OFFSET_KEY, 0);
        V2Dialogs.showClockOffset(this, saved, new V2Dialogs.ClockOffsetSelection() {
            @Override public DisplayClock.Source source() { return clockSource(System.currentTimeMillis()); }
            @Override public boolean gpsSyncEnabled() { return GpsClockMonitor.isEnabled(preferences); }
            @Override public boolean setGpsSyncEnabled(boolean enabled) {
                if (!settingsEditGuard.mayEdit()) return false;
                GpsClockMonitor.setEnabled(preferences, enabled);
                if (service != null) service.refreshGpsTime();
                else readClockReferences();
                updateClock();
                return true;
            }
            @Override public boolean save(int minutes) {
                if (!settingsEditGuard.mayEdit() || !source().permitsOffsetEditing()) return false;
                preferences.edit().putInt(DisplayClock.OFFSET_KEY, minutes).apply();
                updateClock();
                return true;
            }
            @Override public boolean needsGpsPermission() {
                return checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED;
            }
            @Override public void requestGpsPermission() {
                if (gpsSyncEnabled() && settingsEditGuard.mayEdit()) requestPermissions(
                        new String[]{android.Manifest.permission.ACCESS_FINE_LOCATION}, CLOCK_GPS_PERMISSION);
            }
        });
    }
    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (code == CLOCK_GPS_PERMISSION && service != null) service.refreshGpsTime();
    }
    private void showPinnedHomeSetting() {
        final PackageManager pm = getPackageManager();
        final ComponentName alias = new ComponentName(this, "com.welt.launcher.PinnedHomeActivity");
        final int previous;
        try { previous = pm.getComponentEnabledSetting(alias); }
        catch (RuntimeException error) { toast(Lang.t("Не удалось проверить домашний экран")); return; }
        final boolean pinRequested = previous == PackageManager.COMPONENT_ENABLED_STATE_ENABLED;
        ApplicationInfo app = getApplicationInfo();
        boolean systemApp = (app.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
        boolean systemBase = systemApp && (app.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0
                && app.sourceDir != null && app.sourceDir.startsWith("/system/");
        AlertDialog.Builder dialog = alert().setTitle(Lang.t("Домашний экран после загрузки"));
        String message;
        if (!systemBase) {
            message = systemApp
                    ? Lang.t("Сейчас работает обновление Welt Launcher. При загрузке ГУ может открыть штатный экран раньше, чем Android увидит обновление. Для постоянного запуска нужна системная сборка Welt Launcher с номером выше активного обновления.")
                    : Lang.t("На раннем этапе загрузки ГУ выбирает домашний экран из системных приложений. Для постоянного запуска установите Welt Launcher в системный раздел.");
            if (!pinRequested) {
                dialog.setMessage(message).setPositiveButton(Lang.t("Понятно"), null).show();
                return;
            }
            message = Lang.t("Ваш выбор Welt Launcher сохранён. ") + message;
        } else {
            message = pinRequested ? Lang.t(HOME_PINNED_MESSAGE) + Lang.t(". После снятия можно выбрать домашний экран в настройках Android.")
                    : Lang.t("Сейчас домашний экран выбирает Android. Закрепить Welt Launcher для кнопки «Домой» и запуска после перезагрузки?");
        }
        String action = !systemBase ? Lang.t("Отменить выбор Welt Launcher") : pinRequested ? Lang.t("Снять закрепление") : Lang.t("Закрепить Welt Launcher");
        dialog.setMessage(message).setNegativeButton(Lang.t("Отмена"), null)
                .setPositiveButton(action, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface ignored, int which) {
                        if (moving()) { toast(Lang.t("Настройки доступны после остановки")); return; }
                        changePinnedHome(alias, !pinRequested, previous);
                    }
                }).show();
    }
    private void changePinnedHome(ComponentName alias, boolean enable, int previous) {
        PackageManager pm = getPackageManager();
        try {
            pm.setComponentEnabledSetting(alias, enable ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED :
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP);
        } catch (RuntimeException error) {
            toast(Lang.t("Не удалось изменить домашний экран"));
            return;
        }
        if (enable) {
            Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
            ComponentName selected;
            try { selected = home.resolveActivity(pm); }
            catch (RuntimeException error) { selected = null; }
            if (alias.equals(selected)) {
                toast(Lang.t(HOME_PINNED_MESSAGE));
                return;
            }
            try { pm.setComponentEnabledSetting(alias, previous, PackageManager.DONT_KILL_APP); }
            catch (RuntimeException error) { toast(Lang.t("Проверьте домашний экран в настройках Android")); return; }
            toast(Lang.t("Android не подтвердил выбор Welt Launcher. Сохранён прежний режим."));
            return;
        }
        try { startActivity(new Intent(Settings.ACTION_HOME_SETTINGS)); }
        catch (RuntimeException error) { toast(Lang.t("Закрепление снято. Выберите главный экран в настройках Android.")); }
    }
    private void controlAction(String action){
        if("brightness".equals(action)){showBrightness();return;}
        if("screensaver".equals(action)){
            systemControls.screensaver(new SystemControls.Callback<Boolean>(){public void onResult(Boolean value,String error){
                if(error!=null)toast(error);
            }});return;
        }
        if(service==null){toast(Lang.t("Подключение к службам…"));return;}
        if("handles".equals(action)){service.controls.extendHandles();return;}
        if (LauncherEdition.isV2(this) && ("steering-assist".equals(action) || "esp".equals(action))) {
            showVehicleMode(action);
            return;
        }
        VehicleControls.State state=service.controls.getState();
        Boolean current="auto-hold".equals(action)?state.autoHoldEnabled:"creep".equals(action)?state.creepEnabled:state.hdcEnabled;
        if(current==null){service.controls.refresh();toast(Lang.t("Ожидание состояния автомобиля"));return;}
        if("auto-hold".equals(action))service.controls.setAutoholdEnabled(!current);
        if("creep".equals(action))service.controls.setCreepEnabled(!current);
        if("hdc".equals(action))service.controls.setHdcEnabled(!current);
    }

    private void showVehicleMode(String action) {
        QuickControlsState state = latestControls;
        if (state == null || !state.available(action)) {
            String reason = state == null ? null : state.reason(action);
            toast(reason == null || reason.isEmpty() ? Lang.t("Ожидание состояния автомобиля") : reason);
            return;
        }
        boolean steering = "steering-assist".equals(action);
        Integer current = steering ? state.steeringMode : state.espMode;
        String offReason = steering ? null : state.espOffReason;
        VehicleControls controls = service.controls;
        V2Dialogs.showChoices(this, steering ? Lang.t("Усиление руля") : "ESP",
                steering ? new String[]{Lang.t("Стандарт"), Lang.t("Спорт")} : new String[]{Lang.t("Нормальный"), Lang.t("Спорт"), Lang.t("Отключить")},
                current == null ? -1 : current, offReason == null ? -1 : 2, offReason,
                new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int choice) {
                        dialog.dismiss();
                        if (service == null || service.controls != controls) {
                            toast(Lang.t("Подключение к службам…"));
                            return;
                        }
                        if (steering) controls.setSteeringMode(choice);
                        else controls.setEspMode(choice);
                    }
                });
    }

    private void showBrightness(){
        systemControls.readBrightness(new SystemControls.Callback<Integer>(){public void onResult(Integer value,String error){
            if(isFinishing())return;
            dashboard.setBrightness(value);
            if(error!=null||value==null){toast(error==null?Lang.t("Яркость недоступна"):error);return;}
            final SeekBar slider=new SeekBar(MainActivity.this);slider.setMax(80);slider.setProgress(value-20);
            final TextView label=new TextView(MainActivity.this);label.setTextSize(26);label.setText(value+" %");label.setPadding(20,12,20,12);
            LinearLayout form=new LinearLayout(MainActivity.this);form.setOrientation(LinearLayout.VERTICAL);
            form.addView(label,new LinearLayout.LayoutParams(-1,-2));form.addView(slider,new LinearLayout.LayoutParams(-1,72));
            slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
                public void onProgressChanged(SeekBar bar,int progress,boolean fromUser){label.setText((progress+20)+" %");}
                public void onStartTrackingTouch(SeekBar bar){}
                public void onStopTrackingTouch(SeekBar bar){}
            });
            final AlertDialog dialog=alert().setTitle(Lang.t("Яркость экрана")).setView(form)
                    .setPositiveButton(Lang.t("Применить"),null).setNegativeButton(Lang.t("Отмена"),null).create();
            dialog.setOnShowListener(new DialogInterface.OnShowListener(){public void onShow(DialogInterface ignored){
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new android.view.View.OnClickListener(){public void onClick(android.view.View view){
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
                    systemControls.setBrightness(slider.getProgress()+20,new SystemControls.Callback<Integer>(){public void onResult(Integer actual,String failure){
                        if(actual!=null)dashboard.setBrightness(actual);
                        if(failure!=null){toast(failure);if(dialog.isShowing())dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);}
                        else dialog.dismiss();
                    }});
                }});
            }});dialog.show();
        }});
    }
    private void resetNetwork(){
        alert().setTitle(Lang.t("Обновить сеть 4G?"))
                .setMessage(Lang.t("Штатное переподключение TBox занимает около двух минут. В это время мобильный интернет ГУ может быть недоступен."))
                .setPositiveButton(Lang.t("Обновить"),new DialogInterface.OnClickListener(){public void onClick(DialogInterface dialog,int which){
                    systemControls.resetNetwork(new SystemControls.Callback<Boolean>(){public void onResult(Boolean value,String error){
                        toast(error!=null?error:Lang.t("Запрос обновления сети отправлен"));
                    }});
                }}).setNegativeButton(Lang.t("Отмена"),null).show();
    }
    private String rangeModeName(RangeEstimator.Mode mode) {
        return mode==RangeEstimator.Mode.MANUAL?"Коэффициент":mode==RangeEstimator.Mode.AUTO?"Автоматически":"Система";
    }
    private void showRangeSettings() {
        if (moving()) { toast(Lang.t("Настройки доступны после остановки")); return; }
        if (service==null) { toast(Lang.t("Подключение к службам…")); return; }
        if (LauncherEdition.isV2(this)) {
            VehicleRepository repository = service.vehicle;
            V2Dialogs.showRange(this, repository, new V2Dialogs.RangeSelection() {
                @Override public boolean save(RangeEstimator.Mode mode, double factor, int windowKm, double capacity) {
                    if (moving()) { toast(Lang.t("Настройки доступны после остановки")); return false; }
                    if (service == null || service.vehicle != repository) {
                        toast(Lang.t("Откройте настройки после подключения к службам"));
                        return false;
                    }
                    repository.setRangeConfiguration(mode, factor, windowKm, capacity);
                    return true;
                }
            });
            return;
        }
        String[] entries={"Режим · "+rangeModeName(service.vehicle.getRangeMode()),
                "Ручной коэффициент · "+String.format(new Locale("ru"),"%.2f",service.vehicle.getManualRangeFactor()),
                "Расход для авто · последние "+service.vehicle.getAutoRangeWindowKm()+" км",
                "Номинальная ёмкость АКБ · "+String.format(new Locale("ru"),"%.2f",service.vehicle.getNominalBatteryCapacityKwh())+" кВт·ч"};
        alert().setTitle("Запас хода").setItems(entries,new DialogInterface.OnClickListener(){
            public void onClick(DialogInterface d,int n){
                if(n==0)chooseRangeMode();
                if(n==1)editRangeNumber(false);
                if(n==2)chooseRangeWindow();
                if(n==3)editRangeNumber(true);
            }
        }).setNegativeButton("Закрыть",null).show();
    }
    private void chooseRangeMode() {
        if(service==null)return;
        final RangeEstimator.Mode[] modes={RangeEstimator.Mode.SYSTEM,RangeEstimator.Mode.MANUAL,RangeEstimator.Mode.AUTO};
        int selected=service.vehicle.getRangeMode()==modes[1]?1:service.vehicle.getRangeMode()==modes[2]?2:0;
        alert().setTitle("Источник запаса хода").setSingleChoiceItems(new String[]{
                "Система · штатное показание","Коэффициент · система × коэффициент","Автоматически · по расходу и заряду"},selected,
                new DialogInterface.OnClickListener(){public void onClick(DialogInterface d,int n){
                    if(service!=null)service.vehicle.setRangeMode(modes[n]);d.dismiss();
                }}).setNegativeButton("Отмена",null).show();
    }
    private void chooseRangeWindow() {
        if(service==null)return;
        int km=service.vehicle.getAutoRangeWindowKm();
        alert().setTitle("Расход для автоматического прогноза").setSingleChoiceItems(
                new String[]{"Последние 10 км","Последние 50 км","Последние 100 км"},km==10?0:km==50?1:2,
                new DialogInterface.OnClickListener(){public void onClick(DialogInterface d,int n){
                    if(service!=null)service.vehicle.setAutoRangeWindowKm(new int[]{10,50,100}[n]);d.dismiss();
                }}).setNegativeButton("Отмена",null).show();
    }
    private void editRangeNumber(final boolean capacity) {
        if(service==null)return;
        final EditText input=new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setSingleLine(true);input.setTextSize(26);
        input.setText(String.format(Locale.US,"%.2f",capacity?service.vehicle.getNominalBatteryCapacityKwh():service.vehicle.getManualRangeFactor()));
        input.setHint(capacity?"кВт·ч":"Коэффициент от 0 до 1");
        LinearLayout form=new LinearLayout(this);form.setOrientation(LinearLayout.VERTICAL);
        form.addView(input,new LinearLayout.LayoutParams(-1,-2));
        if(!capacity){
            LinearLayout presets=new LinearLayout(this);presets.setOrientation(LinearLayout.HORIZONTAL);
            for(final double factor:new double[]{0.70,0.80,0.90,1.00}){
                Button preset=new Button(this);preset.setText(String.format(new Locale("ru"),"%.2f",factor));
                preset.setTextSize(21);preset.setMinHeight(64);
                preset.setOnClickListener(new android.view.View.OnClickListener(){public void onClick(android.view.View v){input.setText(String.format(Locale.US,"%.2f",factor));}});
                presets.addView(preset,new LinearLayout.LayoutParams(0,-2,1));
            }
            form.addView(presets,new LinearLayout.LayoutParams(-1,-2));
        }
        final AlertDialog dialog=alert().setTitle(capacity?"Номинальная ёмкость АКБ":"Ручной коэффициент")
                .setMessage(capacity?"Паспортная энергия батареи. Для вашего автомобиля: 351,4 В × 150 А·ч = 52,71 кВт·ч. Автопрогноз учитывает заряд и доступный SOH; вводить поправку на износ повторно не нужно.":
                        "Штатный запас хода умножается на это число. Например, 0,80 уменьшает 300 км до 240 км. Диапазон от 0 до 1.")
                .setView(form).setPositiveButton("Сохранить",null).setNegativeButton("Отмена",null).create();
        dialog.setOnShowListener(new DialogInterface.OnShowListener(){public void onShow(DialogInterface d){
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new android.view.View.OnClickListener(){public void onClick(android.view.View v){
                try{
                    double number=Double.parseDouble(input.getText().toString().trim().replace(',','.'));
                    if(Double.isNaN(number)||Double.isInfinite(number)||(capacity?(number<1||number>200):(number<0||number>1)))throw new IllegalArgumentException();
                    if(service!=null){if(capacity)service.vehicle.setNominalBatteryCapacityKwh(number);else service.vehicle.setManualRangeFactor(number);}
                    dialog.dismiss();
                }catch(IllegalArgumentException invalid){input.setError(capacity?"Введите ёмкость от 1 до 200 кВт·ч":"Введите коэффициент от 0 до 1");}
            }});
        }});dialog.show();
    }
    private void chooseWindow() {
        final int[] distances = {10, 50, 100};
        DialogInterface.OnClickListener select = new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface dialog, int index) {
                preferences.edit().putInt("window_km", distances[index]).apply();
                dashboard.invalidate();
                dialog.dismiss();
            }
        };
        if (LauncherEdition.isV2(this)) {
            int current = preferences.getInt("window_km", 10);
            V2Dialogs.showChoices(this, Lang.t("Окно среднего расхода"),
                    new String[]{Lang.t("10 км"), Lang.t("50 км"), Lang.t("100 км")}, Arrays.binarySearch(distances, current), select);
        } else {
            alert().setTitle("Средний расход").setItems(
                    new String[]{"Последние 10 км", "Последние 50 км", "Последние 100 км"}, select).show();
        }
    }
    private void chooseShortcutCount() {
        final int first = DashboardV2.MIN_SHORTCUTS;
        String[] labels = new String[DashboardV2.SHORTCUTS - first + 1];
        for (int i = 0; i < labels.length; i++) labels[i] = String.valueOf(first + i);
        V2Dialogs.showChoices(this, Lang.t("Ярлыков в нижней строке"), labels, DashboardV2.shortcutCount(preferences) - first, -1,
                Lang.t("Скрытые ячейки сохраняют своё приложение и возвращаются вместе с ним."),
                new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int index) {
                        if (!settingsEditGuard.mayEdit()) return;
                        preferences.edit().putInt(DashboardV2.SHORTCUT_COUNT_KEY, first + index).apply();
                        dashboard.applyShortcutCount();
                        dialog.dismiss();
                    }
                });
    }
    private void chooseInset() {
        final int[] insets = {0, 120, 240, 340};
        int current = preferences.getInt("extra_bottom_dp", 0);
        int selected = Math.max(0, Arrays.binarySearch(insets, current));
        DialogInterface.OnClickListener select = new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface dialog, int index) {
                preferences.edit().putInt("extra_bottom_dp", insets[index]).apply();
                applyBottomInset();
                dialog.dismiss();
            }
        };
        if (LauncherEdition.isV2(this)) {
            V2Dialogs.showChoices(this, Lang.t("Отступ над климатом"),
                    new String[]{Lang.t("Авто"), "+120 dp", "+240 dp", "+340 dp"}, selected, select);
        } else {
            alert().setTitle("Дополнительное место для климата").setSingleChoiceItems(
                    new String[]{"Авто · штатные границы окна", "+ 120 dp", "+ 240 dp", "+ 340 dp"},
                    selected, select).show();
        }
    }
    private void chooseAutoplay() {
        String current=service!=null&&service.bluetooth.isAutoPlay()?Lang.t("Сейчас включено. "):Lang.t("Сейчас выключено. ");
        alert().setTitle(Lang.t("Автовоспроизведение после подключения")).setMessage(current+Lang.t("Запускать музыку при подключении телефона. После ручной паузы музыка возобновится автоматически только при новом подключении или включении автомобиля.")).setPositiveButton(Lang.t("Включить"),new DialogInterface.OnClickListener(){public void onClick(DialogInterface d,int n){if(service!=null)service.bluetooth.setAutoPlay(true);}}).setNegativeButton(Lang.t("Выключить"),new DialogInterface.OnClickListener(){public void onClick(DialogInterface d,int n){if(service!=null)service.bluetooth.setAutoPlay(false);}}).show();
    }
    /** A tap on the speed switches its alert, at any speed of the car: that is what the tap is for. */
    private void toggleSpeedAlert() {
        AlertConfig alerts = AlertPreferences.read(preferences);
        AlertPreferences.setSpeedEnabled(preferences, !alerts.speedEnabled);
        toast(alerts.speedEnabled ? Lang.t("Лимит скорости выключен")
                : Lang.t("Лимит скорости включён: ") + alerts.speedKmh + Lang.t(" км/ч"));
    }
    private void calibrateSpeed() {
        if (service==null) { toast(Lang.t("Подключение к службам…")); return; }
        final EditText input=new EditText(this);
        // The OEM number keypad ignores DECIMAL/SIGNED and exposes neither key.
        input.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setSingleLine(true); input.setTextSize(26);
        input.setHint(Lang.t("Поправка, %"));
        input.setText(String.format(Locale.US,"%.2f",(service.vehicle.getSpeedDisplayFactor()-1)*100));
        DecimalFormat percentFormat = new DecimalFormat("+0.##;-0.##", new DecimalFormatSymbols(Lang.locale()));
        String defaultLabel = percentFormat.format((service.vehicle.getDefaultSpeedDisplayFactor() - 1) * 100) + " %";
        final Button defaults=new Button(this); defaults.setText(Lang.t("По умолчанию · ") + defaultLabel);
        defaults.setTextSize(22); defaults.setMinHeight(64);
        LinearLayout form=new LinearLayout(this); form.setOrientation(LinearLayout.VERTICAL);
        form.addView(input,new LinearLayout.LayoutParams(-1,-2));
        form.addView(defaults,new LinearLayout.LayoutParams(-1,-2));
        final AlertDialog dialog=alert().setTitle(Lang.t("Скорость на приборной панели"))
                .setMessage(Lang.t("Поправка к текущей и максимальной скорости от −20 до +20 %. По умолчанию ")
                        + defaultLabel + Lang.t(". Поездка рассчитывается по исходной скорости автомобиля."))
                .setView(form).setPositiveButton(Lang.t("Сохранить"),null)
                .setNegativeButton(Lang.t("Отмена"),null).create();
        defaults.setOnClickListener(new android.view.View.OnClickListener(){public void onClick(android.view.View v){
            if(service!=null)service.vehicle.resetSpeedDisplayFactor();
            dialog.dismiss();
        }});
        dialog.setOnShowListener(new DialogInterface.OnShowListener(){public void onShow(DialogInterface d){dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new android.view.View.OnClickListener(){public void onClick(android.view.View view){try{
            double percent=Double.parseDouble(input.getText().toString().replace(',','.'));
            if(Double.isNaN(percent)||Double.isInfinite(percent)||percent< -20||percent>20)throw new IllegalArgumentException();
            if(service!=null)service.vehicle.setSpeedDisplayFactor(1+percent/100);
            dialog.dismiss();
        }catch(IllegalArgumentException invalid){input.setError(Lang.t("Введите поправку от −20 до +20 %"));}}});}});
        dialog.show();
    }
    private void showDiagnostics() {
        VehicleState s=vehicleState;
        if (LauncherEdition.isV2(this)) {
            showV2Help(s);
            return;
        }
        String message="Музыка\nКнопка Bluetooth подключает последний телефон. Удерживайте её для штатного списка устройств. Кнопки плеера: предыдущий трек, пауза / воспроизведение, следующий трек. Автозапуск музыки включается в настройках. После ручной паузы он ждёт нового подключения или включения автомобиля.\n\n"+
                "Скорость\nНажмите на скорость, чтобы показать максимум за текущую поездку. Поправка к приборной панели настраивается отдельно и применяется к обоим показаниям.\n\n"+
                "Поездка\nНажимайте, смахивайте или используйте стрелки для переключения: эта поездка, общий пробег, Trip A, Trip B. Удержание «Эта поездка» обнуляет её расстояние, максимум скорости и энергию. Штатные пробеги не сбрасываются. Новый запуск после замеченного выключения автомобиля также начинает новую поездку. Янтарная точка отмечает неполные данные поездки.\n\n"+
                "Расход\nНажмите на средний расход для выбора последних 10 / 50 / 100 км. Эти данные приходят от автомобиля и сохраняются при ручном сбросе поездки. Энергия поездки оценивается по расходу и расстоянию; раздельный счётчик рекуперации эта прошивка не передаёт.\n\n"+
                "Запас хода\nНажмите на строку запаса хода в карточке батареи или выберите её в настройках. «Система» показывает штатные километры. «Коэффициент» умножает их на ваше число от 0 до 1. «Автоматически» оценивает остаток энергии по номинальной ёмкости, заряду и SOH, затем делит его на расход за выбранные 10 / 50 / 100 км. Это отдельное окно, оно не меняет график расхода. Для этой машины исходная ёмкость 52,71 кВт·ч по данным владельца; она редактируется. Используются положительные точки штатной истории: нули, в том числе возможное заполнение неполной истории, пропускаются. Полное покрытие окна неизвестно, а энергия отопления на стоянке в прогнозе отдельно не измеряется. Знак ≈ означает оценку. Если нужных данных нет, показывается причина.\n\n"+
                "Батарея\nНажатие переключает заряд, здоровье SOH и напряжение. Удержание открывает энергопотребление VehicleCenter. Внизу вкладка «Батарея» содержит заряд, SOH, напряжение и изоляцию. Пометка raw у изоляции означает исходное число ЭБУ, без подтверждённого пересчёта в кОм. Прочерк означает отсутствие самого значения. После сопоставления температуры в настройках и накопления истории вместо сводки появляется её график. При зарядке показывается оставшееся время, а отметки AC/DC различают медленную и быструю зарядку, если автомобиль передаёт эти данные.\n\n"+
                "Автомобиль\nОткрытые двери и зарядные лючки отмечаются на схеме. Люк отображается только в комплектации с люком: закрыт, приподнят, проветривание, частичное или полное открытие. Неизвестное состояние не считается закрытым. Подтверждённого сигнала включения габаритов, ближнего и дальнего света в этой прошивке пока нет. Рядом показаны режим движения и рекуперация"+
                (s!=null&&s.equipment.hasBatteryPtcHeating?", а также PTC АКБ. «Нагрев» означает сигнал BMS о нагреве батареи, «активен / не активен» — состояние её термоуправления. Этот индикатор не определяет работу салонного PTC":"")+"."+
                (s!=null&&s.equipment.hasFuelHeater?" Блок подогревателя показывает его состояние. Уровень топлива виден только в режиме READY.":"")+"\n\n"+
                "Нижние карточки\nПереключайте вкладками, стрелками или смахиванием. Нажатие на схему автомобиля"+
                (s!=null&&s.equipment.hasTpms?" открывает шины: давление и температура.":" открывает график расхода.")+"\n\n"+
                "Управление\nВ отдельной нижней вкладке находятся яркость экрана, штатный скринсейвер, ползущий режим и функции вашей комплектации: AUTO HOLD, помощь при спуске и выдвижение ручек. Яркость регулируется от 20 до 100 % и применяется кнопкой в диалоге. Автомобильные переключатели показывают прочитанное состояние, а не только отправленную команду. Условия доступности соответствуют штатному лаунчеру; причина недоступности указана под кнопкой. «Выдвинуть ручки» — разовая команда, она не складывает ручки и не показывает их физическое положение. Сеть 4G обновляется из настроек, соединение при этом может временно пропасть.\n\n"+
                "Приложения\nНажмите «+» для выбора приложения с иконкой. Удерживайте заполненную ячейку для замены или очистки.\n\n"+
                "Настройки\nВ шестерёнке — окно расхода, место над климатом, Bluetooth, автозапуск музыки, сопоставление температуры и поправка скорости. Выбор приложений и настройки доступны после остановки.";
        if(s!=null)message+="\n\n"+s.statusMessage;
        alert().setTitle("Помощь · Welt Launcher").setMessage(message).setPositiveButton("Понятно",null).show();
    }
    private void showV2Help(VehicleState state) {
        String message = Lang.t("Музыка\nЕсли установлено приложение «Музыка», нажатие на обложку в строке плеера открывает его. Плеер находится в верхней строке экрана. Удержание Bluetooth открывает штатный список устройств. Короткое нажатие подключает последний телефон. Автовоспроизведение настраивается отдельно. Пока музыку ведёт Android Auto, кнопки плеера и кнопки «вперёд», «назад» и «пауза» на руле управляют телефоном через Android Auto. Карточку музыки на приборной панели рисует приложение «Музыка» (Weltmeister Audio). Когда музыка идёт по Bluetooth, лаунчер сам запускает его в фоне, открывать приложение не нужно; в нём должна быть выбрана вкладка Bluetooth.\n\n")
                + Lang.t("Навигация\nОткройте «Настройки» → «Экран лаунчера» → «Навигация», чтобы включить вкладку и выбрать вид экрана. Вкладка находится над «Поездкой» в колонке слева. На ней плеер скрыт. Вернитесь на другую вкладку, чтобы снова его увидеть.\n")
                + Lang.t("Вид «Карта и ярлыки» оставляет над картой одну строку приборов: скорость, передачу, режим, заряд и запас хода. Кнопка с автомобилем в этой строке открывает «Состояние» и становится жёлтой при предупреждении. Вид «Только карта» дополнительно скрывает ярлыки приложений. Вид «Все приборы» оставляет над картой часы, режимы и строку предупреждений.\n")
                + Lang.t("Open HeadUnit показывает Android Auto с телефона. WELT.4 переносит во вкладку уже открытую карту и возвращает её туда после переподключения, пока вкладка открыта. Для полного экрана откройте Open HeadUnit WELT обычным ярлыком. В режиме Native Wi-Fi вкладка сама запрашивает подключение. Для первого сопряжения нажмите «Настроить подключение», для повторной попытки — «Подключить по Wi-Fi».\n")
                + Lang.t("Пункт «Карта при запуске Android Auto» в тех же настройках переводит приборную панель на страницу карты, когда Android Auto начинает показ. Нажимать кнопку на руле для этого не нужно. Пункт включён по умолчанию и не зависит от вкладки навигации.\n\n")
                + Lang.t("Звуковые уведомления\nВ настройках можно включить предупреждение о превышении скорости, задать его скорость и период повтора. Скорость предупреждения сравнивается с текущей скоростью на экране с учётом поправки. При превышении цифры мигают красным и звучит двойной тон. Нажатие на блок скорости на главном экране включает и выключает предупреждение: пока оно включено, над скоростью написано «Лимит» и его значение. Значок ▶ рядом с уведомлением проигрывает его, даже если оно выключено. Ползунок «Громкость уведомлений» вверху страницы меняет громкость голосовых подсказок головного устройства — через этот канал звучат и уведомления лаунчера.\n\n")
                + Lang.t("Голосовые уведомления\nПо отдельности включаются предупреждения о снижении заряда до 20 и 10 %.")
                + (state != null && state.equipment.hasTpms ? Lang.t(" После перехода в READY и в поездке проверяется давление в шинах. Порог — ниже 2 бар.") : "")
                + (state != null && state.equipment.hasFuelHeater ? Lang.t(" В режиме READY лаунчер предупреждает голосом, когда топлива становится мало или оно заканчивается. Оба сообщения включены по умолчанию. Каждое можно отключить в настройках «Звуковые уведомления» в разделе «Голосовые предупреждения о топливе».") : "") + "\n\n"
                + Lang.t("Часы\nВ настройках «Экран лаунчера» → «Коррекция часов» можно включить синхронизацию по GPS или задать поправку от −60 до +60 минут. По умолчанию GPS включён и сверяет время без интернета при наличии разрешения на местоположение. Часовой пояс берётся из настроек ГУ. После подтверждения времени GPS или Bluetooth ручная поправка отключается. При доступном интернете системное время сверяется по NTP.\n\n")
                + Lang.t("Поездка\nВкладки переключаются в узкой колонке слева. Во вкладке «Поездка» видны текущая поездка, общий пробег, Trip A и Trip B. Удержание «Эта поездка» сбрасывает её расстояние, максимум скорости и оценку энергии. Штатные счётчики сохраняются. Справа в этой карточке — пробег по одометру за сегодня, за последние 7 и за последние 30 дней, считая сегодняшний. Счёт идёт с установки версии 3.6.2: пока не прошло 7 или 30 дней, в этих строках пройденное с того дня. Удержание блока скорости показывает максимум за поездку. Переключатель «Расход / Скорость» выбирает, что показывает график. Средний и мгновенный расход показаны в кВт·ч/100 км. Мгновенный расход появляется при движении. Кнопки 10 / 50 / 100 км меняют период графика и показаний над ним. Линия расхода сглажена, средний расход считается по исходным данным. На «Скорости» видны средняя и максимальная скорость за выбранный период, а каждая точка линии — средняя скорость на своём отрезке пути. Остановки на светофорах и в пробках входят в среднюю скорость, стоянка на P не входит. Историю скорости ведёт сам лаунчер с установки версии 3.6.8. Пунктир на графике показывает среднее значение.\n\n")
                + Lang.t("Запас хода\nЯрлык запаса хода открывает выбор. «Система» показывает данные автомобиля. «Коэффициент» умножает их на заданное число от 0 до 1. «Автоматически» оценивает пробег по заряду, ёмкости и расходу. Окно 10 / 50 / 100 км для прогноза настраивается отдельно от графика поездки. Знаком ≈ отмечены оценки.\n\n")
                + Lang.t("Батарея\nНажатие на верхний показатель переключает заряд, SOH и напряжение. Удержание открывает энергопотребление VehicleCenter. На вкладке «Батарея» видны сводка и, при зарядке, тип подключения и оставшееся время, если автомобиль передаёт эти данные. На изображении автомобиля подсвечены секции батареи: каждые начатые 10 % заряда зажигают одну из десяти. Пометка raw у сопротивления изоляции означает исходное число ЭБУ.\n\n")
                + Lang.t("Состояние\nНа схеме автомобиля видны открытые двери, положение люка и включённые фары. Справа показаны зарядные порты AC и DC. В верхней карточке видны режим движения и рекуперация.")
                + (state != null && state.equipment.hasSunroof ? Lang.t(" В строке «Люк» кнопка открывает закрытый люк или закрывает открытый, приоткрытый и приподнятый. При срабатывании защиты от защемления управление недоступно.") : "")
                + (state != null && state.equipment.hasRearDefog ? Lang.t(" Строка «") + state.rearDefogLabel() + Lang.t("» показывает состояние штатного выключателя. Кнопка справа включает или выключает обогрев.") : "")
                + (state != null && state.equipment.hasDieselHeaterSwitch ? Lang.t(" В режиме READY кнопки «Включить» и «Выключить» в строке «Дизельный подогреватель» меняют штатное разрешение на вспомогательный догрев. При ошибке отопителя или недостатке топлива кнопка недоступна.") : "")
                + (state != null && (state.equipment.hasRearDefog || state.equipment.hasSunroof || state.equipment.hasDieselHeaterSwitch) ? Lang.t(" Кнопки доступны при включённом питании автомобиля. После нажатия показание обновится по ответу ГУ.") : "")
                + (state != null && state.equipment.hasSeatHeating ? Lang.t(" Обогрев передних сидений включается отдельными кнопками для водителя и пассажира.") : "")
                + (state != null && state.equipment.hasFuelHeater ? Lang.t(" В верхней полосе видно состояние дизельного подогревателя. Запас топлива появляется рядом только в режиме READY.") : "")
                + (state != null && state.equipment.hasBatteryFuelHeating ? Lang.t(" Дизельный подогреватель также может греть тяговую батарею. На вкладках «Батарея» и «Состояние» строка «Подогрев АКБ дизелем» показывает, сообщает ли автомобиль о нагреве батареи сейчас, в том числе при зарядке.") : "")
                + (state != null && state.equipment.hasBatteryPtcHeating ? Lang.t(" PTC АКБ показывает нагрев или термоуправление батареи.") : "") + "\n\n"
                + Lang.t("Телеметрия\nКнопка «Данные» рядом с шестерёнкой открывает вкладки с текущими показаниями и расшифровками. Пометка raw обозначает код ЭБУ. Отдельные строки подписаны как расчётные.\n\n")
                + (state != null && state.equipment.hasTpms ? Lang.t("Шины\nПоказания давления и температуры сгруппированы по колёсам.\n\n") : "")
                + Lang.t("Управление\nВкладка содержит регулировку яркости, заставку и функции комплектации. Кнопки автомобиля показывают текущее состояние. «Выдвинуть ручки» отправляет разовую команду.")
                + (latestControls != null && latestControls.hasSteering ? Lang.t(" Нажмите «Усиление руля», чтобы выбрать «Стандарт» или «Спорт».") : "")
                + (latestControls != null && latestControls.hasEsp ? Lang.t(" Нажмите «ESP», чтобы выбрать «Нормальный», «Спорт» или «Отключить». Отключение ESP доступно после остановки.") : "")
                + Lang.t(" Обновление сети 4G находится в настройках.\n\n")
                + (state != null && DashboardV2.comfortCapabilities(state) != 0
                        ? Lang.t("Комфорт\nДоступные настройки зависят от комплектации. «Запоминать настройку» восстанавливает состояние внешнего звука заднего хода при READY. «Поддерживать обогрев» снова включает обогрев заднего стекла и зеркал, когда его отключает штатный таймер. Если обогрев выключили вручную — кнопкой автомобиля, голосовой командой или в лаунчере, — поддержка останавливается и продолжается после того, как обогрев снова включат вручную; сама настройка при этом не меняется. Ручное выключение лаунчер определяет по времени: обогрев погас раньше, чем его отключает таймер. Длительность таймера лаунчер узнаёт сам по первому полному циклу обогрева. Можно отдельно включить обогрев стекла и выбранных передних сидений при READY.\n\n") : "")
                + Lang.t("Оформление\n«Настройки» → «Экран лаунчера» → «Тема оформления» переключает тёмную и светлую тему. Выбор сохраняется. Пункт «Язык» рядом переключает язык лаунчера: русский, английский или китайский.\n\n")
                + Lang.t("ADB\nКнопка в разделе «Связь и система» показывает состояние службы ADB на ГУ. При состоянии «Отключён» она запускает службу, при состоянии «Запущен» — перезапускает её. Текущее подключение при перезапуске прерывается. ГУ обслуживает одно сетевое подключение ADB. Пока оно занято, другие компьютеры видят устройство как offline. Перезапуск освобождает подключение и сообщает, сколько их было сброшено. Если служба застряла в состоянии «Перезапуск…», нажмите кнопку ещё раз. В названии кнопки в скобках стоит адрес ГУ, по которому к нему подключается ADB: адрес текущего подключения, а без него — адрес ГУ в сети Wi-Fi. Вне сети адреса нет.\n\n")
                + Lang.t("Видео\n«Настройки» → «Экран лаунчера» → «Видео» включает вкладку «Видео» под «Комфортом». В ней открывается выбранный сайт: YouTube, RUTUBE, VK Видео или свой адрес, который вводится с клавиатуры. Кнопки над страницей: назад, обновить, первая страница сайта, поворот экрана и настройки видео. Вид экрана выбирается там же, где сайт: «Видео и ярлыки» оставляет над видео одну строку приборов, «Только видео» дополнительно скрывает ярлыки, «Все приборы» оставляет часы, режимы и строку предупреждений. Кнопка поворота переводит экран в альбомное положение и возвращает его в портрет; экран поворачивается при включённом питании автомобиля. Пока автомобиль едет, изображение закрыто заставкой, а звук продолжает играть; это отключается в тех же настройках. Страницы показывает системный WebView головного устройства. Он старый, поэтому часть сайтов работает не полностью.\n\n")
                + Lang.t("Альбомный экран\nКогда экран повёрнут горизонтально — кнопкой автомобиля или кнопкой над видео, — лаунчер перестраивается. Слева остаются колонка вкладок и открытая вкладка. Справа стоят плеер, часы с приборами, строка предупреждений и ярлыки в два ряда. Нажатия и удержания работают так же, как в портрете. Во вкладках «Навигация» и «Видео» карта или видео занимают всю ширину между вкладками и правым краем, а скорость, передача, режим, рекуперация, заряд, запас хода и кнопки состояния, данных и настроек стоят у правого края столбцом. С видом «Все приборы» и на этих вкладках справа остаются плеер, приборы и ярлыки. Чтобы экран оставался в альбомном положении, нужен «Русский SystemUI» от 12.12.2026 или новее. Он оставляет экран повёрнутым только для программ из своего списка, поэтому приложение, открытое с ярлыка, может вернуть экран в портрет.\n\n")
                + Lang.t("Приложения\nВ нижней строке от шести до восьми ярлыков, число выбирается в «Настройки» → «Экран лаунчера» → «Ярлыки приложений». Скрытая ячейка сохраняет своё приложение. Нажмите «+», чтобы увидеть установленные приложения с иконками. Удерживайте ярлык, чтобы заменить или очистить его. Настройки и выбор приложений доступны после остановки. Пункт «Домашний экран после загрузки» позволяет закрепить системную сборку Welt Launcher или вернуться к выбору Android.");
        if (state != null) message += "\n\n" + state.statusMessage;
        alert().setTitle(Lang.t("Помощь · Welt Launcher")).setMessage(message)
                .setPositiveButton(Lang.t("Понятно"), null).show();
    }
    private void toast(String value) { Notice.show(this, value); }
}
