"""Run the same-boot clock policy and SNTP packet regressions offline."""
import subprocess
import tempfile
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
SRC = ROOT / "app/src/main/java/com/welt/launcher"
with tempfile.TemporaryDirectory() as work:
    sources = [SRC / "DisplayClock.java", SRC / "SntpClockProbe.java", SRC / "PhoneClockWire.java", SRC / "GpsTimeConsensus.java",
               ROOT / "tests/vehicle/repository_reset/android/os/SystemClock.java",
               HERE / "DisplayClockTest.java", HERE / "SntpClockProbeTest.java", HERE / "PhoneClockWireTest.java",
               HERE / "GpsTimeConsensusTest.java"]
    subprocess.run(["javac", "--release", "8", "-encoding", "UTF-8", "-d", work, *sources], check=True)
    for test in ("DisplayClockTest", "SntpClockProbeTest", "PhoneClockWireTest", "GpsTimeConsensusTest"):
        subprocess.run(["java", "-cp", work, "com.welt.launcher." + test], check=True)
