# Системная установка Welt Launcher

Инструкция рассчитана на **Weltmeister EX5** с головным устройством **CQ1301** и Android 6.0.1 (API 23). Системная установка даёт лаунчеру доступ к штатным данным и функциям в пределах разрешений прошивки. Выбор домашнего экрана выполняется отдельно, после загрузки ГУ.

## Подготовка

1. Скачайте готовый APK на странице [релизов](https://github.com/Liandr/welt-launcher/releases). Скачайте или клонируйте исходники этого же релиза, чтобы получить `install-privileged.ps1` и исходник его утилиты проверки.
2. На компьютере с Windows подготовьте [ADB](https://developer.android.com/tools/releases/platform-tools), PowerShell и JDK 11. Для установщика нужны Android SDK Platform 23 и Build Tools 30.0.3. Разложите их в `tools/android-6.0/` и `tools/android-11/` по [схеме из руководства по сборке](build.md#подготовка-sdk) или передайте свой каталог через `-ToolsRoot`.
3. На стоянке включите разрешённую на вашем ГУ отладку ADB и подключите компьютер. Для системной записи нужен root-доступ через ADB, который предоставляет совместимая прошивка.

Пример для сетевого ADB. Вместо `IP_ГУ:5555` укажите адрес и порт своего ГУ. Для USB используйте серийный номер из `adb devices -l` и пропустите `adb connect`.

```powershell
$serial = 'IP_ГУ:5555'
$apk = 'C:\Downloads\WeltLauncher-3.6.11.apk'
adb connect $serial
adb devices -l
adb -s $serial shell getprop ro.product.model
adb -s $serial shell getprop ro.build.version.sdk
```

Для изученной конфигурации модель должна быть `CQ1301`, SDK — `23`. Сверьте SHA-256 скачанного файла со страницей релиза.

```powershell
Get-FileHash -LiteralPath $apk -Algorithm SHA256
.\install-privileged.ps1 -Serial $serial -ApkPath $apk
```

Проверка без `-Install` показывает модель, пакет и путь установки. Если другая копия Welt Launcher установлена только для пользователя или подписана другим сертификатом, сначала разберите этот случай отдельно. Скрипт проверяет зарегистрированное системное обновление и версии APK перед заменой.

## Запись в системный раздел

Выполните `adb -s $serial root`, если прошивка поддерживает эту команду. Если ADB перезапустился, снова дождитесь статуса `device`. Для установки вывод `id` должен содержать `uid=0`.

```powershell
adb -s $serial shell id
.\install-privileged.ps1 -Serial $serial -ApkPath $apk -Install
```

Установщик проверяет подпись и SHA-256 и записывает APK по системному пути `/system/priv-app/WeltLauncherV2/WeltLauncherV2.apk`. Этот путь нужен для совместимости с предыдущими установками. После записи он возвращает системный раздел в режим только чтения и подтверждает контрольную сумму файла на ГУ. Для обновления используйте тот же системный способ.

После сообщения **APK installed and verified** перезагрузите ГУ. Если записан уже установленный файл, проверка SHA-256 подтвердит это отдельным сообщением.

```powershell
adb -s $serial reboot
```

После загрузки подключитесь снова и проверьте путь пакета. Для привилегированной установки также проверьте флаг `PRIVILEGED` и фактически выданные разрешения в `dumpsys package`.

```powershell
adb -s $serial shell pm path com.welt.launcher.v2
adb -s $serial shell dumpsys package com.welt.launcher.v2 |
    Select-String 'versionName|PRIVILEGED|USE_CARINFO|USE_CARCONTROL|USE_AIRCONDITION'
```

## Выбор основного экрана

1. Откройте **Welt Launcher**. При необходимости запустите его командой `adb -s $serial shell am start -n com.welt.launcher.v2/com.welt.launcher.MainActivity`.
2. В лаунчере откройте **Настройки → Экран лаунчера → Домашний экран после загрузки** и подтвердите закрепление. Если Android предложит выбрать приложение «Главный экран», выберите Welt Launcher и подтвердите постоянный выбор.
3. Нажмите **Домой**, затем проверьте запуск после перезагрузки. Welt Launcher должен открыться без ручного запуска. На исследованной конфигурации активный компонент — `com.welt.launcher.v2/com.welt.launcher.PinnedHomeActivity`.

Для возврата на штатный экран в том же меню нажмите **Снять закрепление** и выберите штатный лаунчер в настройках главного экрана Android.

[Справочник ADB](https://developer.android.com/tools/adb)
