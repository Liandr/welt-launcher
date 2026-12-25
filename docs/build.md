# Сборка и установка

Лаунчер собирается локально. Для сборки нужны Python 3.10+, JDK 11, Android SDK Platform 31, Platform 23 и Android Build Tools 30.0.3. Локальная сборка проверяет совместимость исходников с API 23 и формирует APK с подписью, которую поддерживает Android 6. [Android SDK](https://developer.android.com/tools)

## Подготовка SDK

Положите компоненты SDK в `tools/` или передайте путь через `--tools`.

    tools/
      android-12/android.jar
      android-6.0/android.jar
      android-11/
        aapt.exe
        zipalign.exe
        lib/d8.jar
        lib/apksigner.jar

Имена каталогов соответствуют формату сборщика. `android-11/` содержит полный каталог Build Tools 30.0.3 вместе с DLL. `android-12/` содержит Platform 31, а `android-6.0/` — Platform 23.

## Штатные изображения Weltmeister EX5

Для сборки подготовьте `VehicleCenter.apk` и `Launcher.apk` из своей совместимой прошивки CQ1301. Команда берёт из них изображения кузова, батареи и вкладки шин и записывает подготовленные PNG в локальные ресурсы приложения. Оригинальные APK и подготовленные изображения хранятся вне истории Git.

```powershell
python .\scripts\prepare-car-art.py --vehicle-center 'C:\firmware\VehicleCenter.apk' --factory-launcher 'C:\firmware\Launcher.apk'
```

Имена исходных ресурсов рассчитаны на прошивку CQ1301. `car_colour` и конфигурация модельного года определяют изображение на главной карточке. Шрифты берутся из системы. При необходимости локально можно добавить совместимые `Roboto-Light.ttf` и `Roboto-Medium.ttf` в `app/src/main/assets/fonts/`.

## APK и тесты

```powershell
python .\build.py
python .\tests\run.py
```

Сборка создаёт `dist/WeltLauncher-3.6.11.apk`, SHA-256 и отчёт о подписи. При первой сборке генерируется локальный ключ разработки. В дальнейшем он используется для совместимых обновлений этой сборки. Обновление установленного приложения требует того же сертификата подписи.

Для проверки интерфейса используйте обычную установку на тестовом Android-устройстве. Для телеметрии и управления на CQ1301 подготовьте головное устройство и выполните [системную установку](install.md).

Для локальной проверки компоновки можно выполнить `python .\preview-harness\render.py --language en`. Стенд использует заданные тестовые показания и пишет результаты в `dist/` и `build/`.
