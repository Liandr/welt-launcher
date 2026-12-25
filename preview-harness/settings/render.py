#!/usr/bin/env python3
"""Exercise the compiled V2 settings with Robolectric and render its actual native dialog."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import zipfile

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
DIST = ROOT / "dist"
WORK = ROOT / "build/settings-ui-tests"
ANDROID_JAR = ROOT / "tools/android-12/android.jar"


def find_build(apk, explicit):
    with zipfile.ZipFile(apk) as archive:
        dex_digest = hashlib.sha256(archive.read("classes.dex")).digest()
        resources_digest = hashlib.sha256(archive.read("resources.arsc")).digest()
    candidates = [explicit] if explicit else sorted((ROOT / "build").glob("native-*"),
                                                     key=lambda item: item.stat().st_mtime, reverse=True)
    for candidate in candidates:
        dex = candidate / "dex/classes.dex"
        if dex.exists() and hashlib.sha256(dex.read_bytes()).digest() == dex_digest:
            with zipfile.ZipFile(candidate / "resources.apk") as resources:
                if hashlib.sha256(resources.read("resources.arsc")).digest() == resources_digest:
                    return candidate
    raise SystemExit("Matching classes and resources are missing. Build the V2 APK first.")


def run_java(tool, args):
    argfile = WORK / (Path(tool).stem + ".args")
    argfile.write_text("\n".join('"' + str(arg).replace("\\", "/").replace('"', '\\"') + '"'
                                 for arg in args), encoding="utf-8")
    subprocess.run([str(tool), "@" + str(argfile)], check=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--build-dir", type=Path, help="native build containing classes.jar corresponding to the APK")
    parser.add_argument("--gradle", type=Path, help="Gradle 8+ executable")
    parser.add_argument("--jdk", type=Path, help="JDK 17+ root")
    parser.add_argument("--offline", action="store_true", help="use the local Gradle cache and Maven repository only")
    parser.add_argument("--only", action="append", metavar="CLASS",
                        help="run only this test class of com.welt.launcher (may be given more than once)")
    args = parser.parse_args()
    metadata = json.loads((DIST / "build-info-v2.json").read_text(encoding="utf-8"))
    apk = DIST / metadata["artifact"]
    build = find_build(apk, args.build_dir)
    WORK.mkdir(parents=True, exist_ok=True)
    gradle_name = "gradle.bat" if os.name == "nt" else "gradle"
    installed = sorted((Path.home() / ".gradle/wrapper/dists").glob("gradle-8*/*/*/bin/" + gradle_name))
    gradle = args.gradle or shutil.which(gradle_name) or (installed[-1] if installed else None)
    if not gradle:
        parser.error("provide --gradle with the Gradle executable")
    javac = args.jdk / "bin/javac" if args.jdk else shutil.which("javac")
    java = args.jdk / "bin/java" if args.jdk else shutil.which("java")
    if not java or not javac:
        parser.error("provide --jdk with a JDK 17+ installation")
    paths = WORK / "classpath.txt"
    gradle_options = ["--offline"] if args.offline else []
    subprocess.run([str(gradle), "-q", *gradle_options, "-p", str(HERE),
                    "--project-cache-dir", str(WORK / ".gradle"), "-PclasspathFile=" + str(paths),
                    "exportClasspath"], check=True)
    libraries = []
    for line in paths.read_text(encoding="utf-8").splitlines():
        dependency = Path(line)
        if dependency.suffix == ".aar":
            with zipfile.ZipFile(dependency) as aar:
                unpacked = WORK / (dependency.stem + ".jar")
                unpacked.write_bytes(aar.read("classes.jar"))
            dependency = unpacked
        libraries.append(dependency)
    classes = WORK / "classes"
    config = classes / "com/android/tools/test_config.properties"
    config.parent.mkdir(parents=True, exist_ok=True)
    config.write_text("android_resource_apk=" + apk.as_posix() +
                      "\nandroid_merged_manifest=" + (build / "AndroidManifest.xml").as_posix() +
                      "\nandroid_custom_package=" + metadata["package"] + "\n", encoding="utf-8")
    classpath = os.pathsep.join(map(str, [classes, build / "classes.jar", *libraries, ANDROID_JAR]))
    run_java(javac, ["-encoding", "UTF-8", "-classpath", classpath + os.pathsep + str(build / "firmware-api.jar"),
                     "-d", classes, HERE / "RussianTexts.java", HERE / "SettingsMenuTest.java", HERE / "OpenHeadUnitSessionTest.java",
                     HERE / "OpenHeadUnitPanelTest.java", HERE / "NavigationDisplayTest.java",
                     HERE / "BluetoothClockClientTest.java", HERE / "PhoneClockSyncTest.java",
                     HERE / "VideoPanelTest.java", HERE / "LanguageTest.java",
                     HERE / "ClockOnScreenTest.java"])
    repository = ["-Drobolectric.dependency.repo.url=" + (Path.home() / ".m2/repository").as_uri()] if args.offline else []
    tests = args.only or ["SettingsMenuTest", "OpenHeadUnitSessionTest", "OpenHeadUnitPanelTest", "NavigationDisplayTest",
                          "BluetoothClockClientTest", "PhoneClockSyncTest", "VideoPanelTest", "LanguageTest",
                          "ClockOnScreenTest"]
    run_java(java, ["-Djava.awt.headless=true", "-Dfile.encoding=UTF-8", "-Dstdout.encoding=UTF-8",
                    "-Dstderr.encoding=UTF-8", "-Dsettings.dist=" + str(DIST),
                    "-Dsettings.windows=" + str(ROOT / "build/preview-language"),
                    *repository, "--add-opens=java.base/java.lang=ALL-UNNAMED", "-classpath", classpath,
                    "org.junit.runner.JUnitCore", *("com.welt.launcher." + name for name in tests)])


if __name__ == "__main__":
    main()
