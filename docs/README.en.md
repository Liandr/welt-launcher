# Welt Launcher

[Русский](../README.md) · English · [简体中文](README.zh-CN.md) · [Screenshots](../README.md#скриншоты) · [Build guide](build.md) · [System installation (Russian)](install.md)

Welt Launcher is an Android home screen for the CQ1301 head unit in the Weltmeister EX5. It runs on Android 6.0.1 and brings vehicle readings, media, navigation, and controls together on one screen. Version 3.6.11 offers Russian, English, and Simplified Chinese, with light and dark themes for portrait and landscape layouts.

The dashboard uses the factory EX5 artwork and selects the body color from the vehicle configuration. The tire and battery tabs load their corresponding images from the same head-unit firmware. [Prepare local artwork](build.md#штатные-изображения-weltmeister-ex5)

## Dashboard and vehicle data

| Tab | What it shows and does |
| --- | --- |
| **Trip** | Current trip, total odometer, Trip A and B, and distance driven today and over the last 7 and 30 calendar days. Includes an energy-use estimate and a chart that switches between consumption and speed for the last 10, 50, or 100 km. It shows average and instantaneous consumption, or average and maximum speed for the selected distance. Speed history is stored on the head unit. Hold the current trip card to reset the launcher's trip counters. |
| **Battery** | State of charge, battery health (SOH), voltage, and insulation reading. Also shows charging mode and estimated time remaining when reported, plus auxiliary heating or cooling when available. Opens the factory energy-use screen through VehicleCenter. |
| **Tires** | Individual pressure and temperature readings, low-pressure highlighting, and sensor communication warnings on vehicles with TPMS. |
| **Status** | Door and charge-port status, the sunroof and its controls, rear-window and mirror heating, front seat heaters, and diesel or electric battery heating as supported by the vehicle. |
| **Controls** | Brightness, factory screensaver, Auto Hold, creep mode, hill descent control, door-handle extension, steering assistance mode, and ESP. Available controls depend on trim and vehicle state. |
| **Comfort** | Exterior reversing sound and its remembered setting, maintaining rear defrost, and automatic rear defrost or front seat heating when the vehicle reaches READY. |

The top of the dashboard shows time, speed, gear, drive mode, regenerative braking level, charge, and estimated range. A compatible WELT SystemUI hides its top-bar clock while the launcher shows its own clock. Tap the battery reading to cycle through charge, health, and voltage. Hold the speed reading to see the trip maximum. Range can come from the factory estimate, a user multiplier, or a battery and consumption estimate using a separate 10, 50, or 100 km window. The **Data** button opens grouped live readings and shows which values come directly from the vehicle and which are estimates.

## Media, navigation, and video

- **Bluetooth and Android Auto media**. The launcher can reconnect to the last paired phone and optionally start playback. Its media bar shows track details and artwork when provided, with previous, play/pause, and next controls. With a compatible Open HeadUnit WELT receiver, media controls can be routed to Android Auto, including steering-wheel media keys.
- **Navigation**. The optional tab embeds Android Auto from Open HeadUnit WELT. It can reconnect after a link interruption, open the receiver full-screen, and, with the appropriate integration, request the instrument cluster's map page. Three layouts let you prioritize the map or keep the dashboard instruments visible.
- **Video**. The optional tab opens YouTube, RUTUBE, VK Video, or a custom address in the head unit's WebView. It has page navigation, refresh, layout, and rotation controls. The default motion setting hides the picture while the vehicle is moving and lets audio continue. Site support depends on the installed WebView and the network. Landscape rotation depends on a compatible SystemUI.

## Alerts and settings

- **Speed warning**. Tap the speed tile to toggle the warning. Set one threshold and a repeat interval. Exceeding the threshold flashes the speed readout red and plays a double tone.
- **Voice alerts**. Recordings cover charge falling to 20% and 10%, tire pressure below 2 bar, and low or depleted heater fuel on supported vehicles. The Sound alerts settings offer individual toggles, samples, and alert volume. The head unit mixes alerts over media using its voice prompt channel.
- **Home screen**. Choose the interface language, theme, six to eight app shortcuts, navigation and video layouts, and extra space above the factory climate panel. Shortcuts support installing an app tile, replacing it, or clearing it. The launcher can be set as HOME on supported installations.
- **Clock and service settings**. The launcher supports GPS time and compatible phone-based clock synchronization, monitors network time, and offers a manual display correction when appropriate. Settings also provide the paired phone selector, autoplay, the factory 4G refresh, ADB service status and restart when supported, Android settings, and in-app Help.

## Hardware and build

Welt Launcher is compiled with SDK 31 and targets API 23. Live vehicle data and factory controls require a compatible CQ1301 installation with the necessary vendor permissions. Readings are shown where supported by the vehicle and firmware. Uncalibrated insulation readings are marked `raw`. The Android Auto receiver, compatible SystemUI, and voice companion are separate integrations. See the [build guide](build.md) for SDK requirements and local build instructions.
