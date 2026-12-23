"""Run the production alert player with deterministic host-side Android audio callbacks."""
from pathlib import Path
import subprocess
import uuid

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
APP = ROOT / "app/src/main/java/com/welt/launcher"
FIXTURES = ROOT / "tests/vehicle"

sources = list(HERE.rglob("*.java"))
sources += [APP / "VehicleAlertPlayer.java"]
# The interface language: the real classes word their texts through it.
sources += [APP / "Lang.java", APP / "Translations.java"]
sources += [APP / "vehicle" / (name + ".java") for name in (
    "VehicleAlertPolicy", "AlertConfig", "VehicleState", "TelemetryCodec", "TripStatistics", "SpeedHistory", "RangeEstimator")]
sources += [FIXTURES / "repository_reset/com/welt/launcher/vehicle/Equipment.java"]
sources += [FIXTURES / "quick_controls/android/os" / (name + ".java") for name in ("Looper", "SystemClock")]

classes = ROOT / "build" / ("alerts-playback-" + uuid.uuid4().hex)
classes.mkdir(parents=True)
subprocess.run(["javac", "--release", "8", "-encoding", "UTF-8", "-cp", str(ROOT / "tools/android-6.0/android.jar"),
                "-d", str(classes), *map(str, sources)], check=True)
subprocess.run(["java", "-Dalerts.assets=" + str(ROOT / "app/src/v2/assets"), "-cp", str(classes),
                "com.welt.launcher.VehicleAlertPlayerTest"], check=True, timeout=30)
