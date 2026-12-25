#!/usr/bin/env python3
"""Compile actual DashboardView with minimal desktop Android graphics adapters."""
from pathlib import Path
import argparse
import importlib.util
import hashlib
import json
import re
import subprocess
import sys

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--v2", action="store_true", help=argparse.SUPPRESS)
parser.add_argument("--language", choices=["ru", "en", "zh"],
                    help="Check that the texts of this language fit: no text cut, outside the picture or over another one")
options = parser.parse_args()
spec = importlib.util.spec_from_file_location("launcher_build", ROOT / "build.py")
build = importlib.util.module_from_spec(spec)
spec.loader.exec_module(build)
java, javac, _, _ = build.java_tools()
classes = ROOT / "build/preview-v2-classes"
classes.mkdir(parents=True, exist_ok=True)
source = ROOT / "app/src/main/java/com/welt/launcher"
files = list((HERE / "src").rglob("*.java")) + [
    source / "DashboardView.java", source / "CarSchematic.java", source / "media/MediaState.java",
    source / "vehicle/VehicleState.java", source / "vehicle/TripStatistics.java",
    source / "vehicle/SpeedHistory.java",
    source / "vehicle/TelemetryCodec.java", source / "vehicle/Equipment.java",
    source / "vehicle/RangeEstimator.java", source / "vehicle/ComfortPreferences.java",
    source / "QuickControlsState.java"]
files.extend([source / "DashboardV2.java", source / "Theme.java", source / "DisplayClock.java", source / "LauncherEdition.java",
              source / "ShortcutArtworkCache.java", source / "TelemetryDetails.java",
              source / "Icon.java", source / "CarTopView.java", source / "ClockOnScreen.java"])
# The interface language and its table: the dashboard words every text through them.
files.extend([source / "Lang.java", source / "Translations.java"])
# Use generated R.java from the latest full build, avoiding a duplicate resource map.
rfiles = sorted((ROOT / "build").glob("native-*/generated/com/welt/launcher/R.java"), key=lambda p:p.stat().st_mtime)
if not rfiles:
    raise SystemExit("Run build.py first to generate R.java")
files.append(rfiles[-1])
args = ROOT / "build/preview-v2.args"
build.write_javac_args(args, ["--release", "8", "-encoding", "UTF-8", "-classpath", ROOT / "tools/android-6.0/android.jar", "-d", classes, *files])
build.run([javac, "@" + str(args)])
out = ROOT / "dist"
out.mkdir(exist_ok=True)
reports = []
entry = "com.welt.launcher.PreviewV2"
prefix = "preview-v2-"
report = "preview-v2-qa.json"
scenarios = ["trip", "trip-speed", "battery", "charging", "tyres", "status", "sport", "controls-known",
             "controls-absent", "without-tpms", "unknown", "comfort", "status-seats", "navigation",
             "player-aa", "player-aa-empty"]
jobs = [(1080, 1580, scenario, "") for scenario in scenarios]
jobs += [(720, 1002, scenario, "-compact-short") for scenario in scenarios]
jobs += [(1080, 1580, "status-diesel-active", "")]
jobs += [(1080, 1300, scenario, "-tight") for scenario in ("status", "status-seats", "comfort")]
jobs = [job + ("dark", 0) for job in jobs]
# The day theme reuses the same fixtures and assertions on the tabs with the most graphics.
jobs += [(1080, 1580, scenario, "-light", "light", 0)
         for scenario in ("trip", "trip-speed", "battery", "charging", "tyres", "status-seats", "controls-known", "comfort", "navigation")]
# The navigation tab has two more arrangements: map without the dock (1) and all instruments (2).
for style, name in ((1, "-map-only"), (2, "-all-instruments")):
    jobs += [(1080, 1580, "navigation", name, "dark", style), (720, 1002, "navigation", name + "-compact-short", "dark", style),
             (1080, 1580, "navigation", name + "-light", "light", style)]
jobs = [job + (False,) for job in jobs]
# The head unit (Android 6) rounds every glyph advance to a whole pixel, so text is a little wider there than in
# the pictures. The dark variants run once more with such metrics; their pictures stay in build/, not in dist/.
device_out = ROOT / "build/preview-device-metrics"
device_out.mkdir(parents=True, exist_ok=True)
jobs += [job[:-1] + (True,) for job in jobs if job[4] == "dark"]
language_out = ROOT / "build/preview-language" / (options.language or "ru")
fit = {"problems": {}, "russian": set(), "stages": set(), "drawings": 0, "texts": 0, "skipped": 0}
language_args = []
if options.language:
    # The colours do not change where a text stands: the dark pictures are enough, with both ways of measuring.
    jobs = [job for job in jobs if job[4] == "dark"]
    language_args = ["-Dpreview.language=" + options.language, "-Dpreview.fit=true", "-Dsun.stdout.encoding=UTF-8"]
    (language_out / "device-metrics").mkdir(parents=True, exist_ok=True)
for width, height, scenario, suffix, theme, navigation, device_metrics in jobs:
    output = (device_out if device_metrics else out) / (prefix + scenario + suffix + ".png")
    if options.language:
        output = (language_out / "device-metrics" if device_metrics else language_out) / (prefix + scenario + suffix + ".png")
    try:
        log = build.run([java, "-Djava.awt.headless=true", "-Dpreview.fonts=" + str(ROOT / "app/src/main/assets/fonts"),
            *language_args,
            "-Dpreview.res=" + str(ROOT / "app/src/main/res"), "-Dpreview.theme=" + theme,
            "-Dpreview.navigation=" + str(navigation), "-Dpreview.deviceAdvances=" + str(device_metrics).lower(),
            "-cp", str(classes) + (";" if sys.platform == "win32" else ":") + str(ROOT / "tools/android-6.0/android.jar"),
            entry, output, str(width), str(height), scenario], capture=True)
    except subprocess.CalledProcessError as error:
        print(error.stdout or "Preview fixture failed without stdout", file=sys.stderr)
        raise
    if options.language:
        where = scenario + suffix + (" device-metrics" if device_metrics else "")
        for line in log.splitlines():
            if line.startswith("FIT-PROBLEM "):
                fit["problems"].setdefault(line[12:].split(" @ ")[0], where + " @ " + line.split(" @ ")[-1])
            elif line.startswith("FIT-RUSSIAN "):
                fit["russian"].add(line[12:])
            elif line.startswith("FIT-STAGE "):
                fit["stages"].add(line[10:])
        counted = re.search(r"Fit in \w+: (\d+) drawings, (\d+) texts, \d+ problems, (\d+) Russian-only", log)
        if not counted:
            raise SystemExit("No fit report for " + where)
        fit["drawings"] += int(counted.group(1))
        fit["texts"] += int(counted.group(2))
        fit["skipped"] += int(counted.group(3))
        continue
    print(log, end="")
    assertions = re.search(r"Passed (\d+) drawing", log)
    reports.append({"image": output.name, "width": width, "height": height,
        "scenario": scenario, "theme": theme, "navigationStyle": navigation, "deviceTextMetrics": device_metrics,
        "assertionsPassed": int(assertions.group(1)),
        "textOutsideCanvas": 0, "imageSha256": hashlib.sha256(output.read_bytes()).hexdigest()})
if options.language:
    summary = {"language": options.language, "variants": len(jobs), "drawingsChecked": fit["drawings"],
               "textsChecked": fit["texts"], "problems": fit["problems"],
               "russianTextsDrawn": sorted(fit["russian"]), "stagesCutShort": sorted(fit["stages"]),
               "russianOnlyChecksSkipped": fit["skipped"], "pictures": str(language_out)}
    (out / ("preview-v2-fit-" + options.language + ".json")).write_text(
        json.dumps(summary, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    for problem, where in fit["problems"].items():
        print("PROBLEM", problem, "@", where)
    for text in sorted(fit["russian"]):
        print("RUSSIAN", text)
    for stage in sorted(fit["stages"]):
        print("STAGE", stage)
    print(f"Fit in {options.language}: {len(jobs)} variants, {fit['drawings']} drawings, {fit['texts']} texts, "
          f"{len(fit['problems'])} problems")
    raise SystemExit(1 if fit["problems"] else 0)
metadata = {
    "renderer": "Actual DashboardView.Surface.onDraw through Java2D-backed Android graphics adapter",
    "limits": "Fixture states; no device, Binder, ripple, full accessibility or SystemUI validation",
    "dashboardSourceSha256": hashlib.sha256((source / "DashboardView.java").read_bytes()).hexdigest(),
    "carSchematicSourceSha256": hashlib.sha256((source / "CarSchematic.java").read_bytes()).hexdigest(),
    "variantCount": len(reports),
    "minimumAssertionsPerVariant": min(report["assertionsPassed"] for report in reports),
    "maximumAssertionsPerVariant": max(report["assertionsPassed"] for report in reports),
    "assertionsPassedTotal": sum(report["assertionsPassed"] for report in reports),
    "variants": reports}
metadata["dashboardV2SourceSha256"] = hashlib.sha256((source / "DashboardV2.java").read_bytes()).hexdigest()
(out / report).write_text(json.dumps(metadata, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
