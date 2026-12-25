#!/usr/bin/env python3
"""Offline Java/Android APK build. No Gradle, network or device access required."""
from __future__ import annotations

import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile
import xml.etree.ElementTree as ET
import zipfile


ROOT = Path(__file__).resolve().parent
ANDROID = "{http://schemas.android.com/apk/res/android}"
V2_PACKAGE = "com.welt.launcher.v2"
V2_VERSION = "3.6.11"
V2_VERSION_CODE = "70"
EMBED_PERMISSION = "android.permission.MANAGE_ACTIVITY_STACKS"
# Lets the player read the Android Auto receiver's media session (the phone's track); privileged installs only.
MEDIA_SESSIONS_PERMISSION = "android.permission.MEDIA_CONTENT_CONTROL"


def sha256(path: Path) -> str:
    return hashlib.sha256(path.read_bytes()).hexdigest()


def run(args: list[str | Path], cwd: Path | None = None, capture: bool = False) -> str:
    command = [str(arg) for arg in args]
    result = subprocess.run(command, cwd=str(cwd or ROOT), check=True,
                            text=True, encoding="utf-8", errors="replace",
                            stdout=subprocess.PIPE if capture else None,
                            stderr=subprocess.STDOUT if capture else None)
    return result.stdout or ""


def require(path: Path) -> Path:
    if not path.is_file():
        raise RuntimeError(f"Required tool is missing: {path}\nSee docs/build.md; this script never downloads software.")
    return path


def java_tools() -> tuple[Path, Path, Path, str]:
    # Resolve the actual JDK even when Oracle's PATH entries are forwarding links.
    java_home = os.environ.get("JAVA_HOME")
    java = Path(java_home) / "bin/java.exe" if java_home else None
    if java is None or not java.exists():
        found = shutil.which("java")
        if not found:
            raise RuntimeError("A JDK (Java 11 or newer) must be available in JAVA_HOME or PATH.")
        java = Path(found)
    output = run([java, "-XshowSettings:properties", "-version"], capture=True)
    match = re.search(r"^\s*java\.home\s*=\s*(.+?)\s*$", output, re.MULTILINE)
    if not match:
        raise RuntimeError("Cannot determine java.home from the selected Java executable.")
    jdk = Path(match.group(1))
    # D8 2.1.7 from Build Tools 30.0.3 fails on some anonymous-class metadata
    # emitted by javac 21 even for --release 8. Prefer an installed JDK 11
    # sibling unless the caller explicitly selected JAVA_HOME.
    if not java_home:
        siblings = sorted(jdk.parent.glob("jdk-11*"), reverse=True)
        compatible = next((p for p in siblings if (p / "bin/javac.exe").is_file()), None)
        if compatible:
            jdk = compatible
            output = run([jdk / "bin/java.exe", "-XshowSettings:properties", "-version"], capture=True)
            print(f"Using JDK 11 for Android Build Tools 30.0.3: {jdk}", flush=True)
    suffix = ".exe" if os.name == "nt" else ""
    version = run([jdk / f"bin/java{suffix}", "-version"], capture=True).strip()
    return (require(jdk / f"bin/java{suffix}"), require(jdk / f"bin/javac{suffix}"),
            require(jdk / f"bin/keytool{suffix}"), version)


def write_javac_args(path: Path, values: list[str | Path]) -> None:
    # javac @argfile has its own quoting syntax, independent of shell quoting.
    lines = ['"' + str(value).replace("\\", "/").replace('"', '\\"') + '"' for value in values]
    path.write_text("\n".join(lines) + "\n", encoding="utf-8")


def source_digest(files: list[Path]) -> str:
    digest = hashlib.sha256()
    for path in sorted(files):
        digest.update(path.relative_to(ROOT).as_posix().encode("utf-8") + b"\0")
        digest.update(path.read_bytes())
    return digest.hexdigest()


def pack_classes(directory: Path, jar: Path) -> None:
    with zipfile.ZipFile(jar, "w", compression=zipfile.ZIP_DEFLATED) as archive:
        for file in sorted(directory.rglob("*.class")):
            entry = zipfile.ZipInfo(file.relative_to(directory).as_posix(), (2000, 1, 1, 0, 0, 0))
            entry.compress_type = zipfile.ZIP_DEFLATED
            archive.writestr(entry, file.read_bytes())


def build(tools: Path, check_api23: bool, variant: str = "v2") -> Path:
    if variant != "v2":
        raise RuntimeError("Unsupported build variant.")

    platform31 = require(tools / "android-12/android.jar")
    platform23 = require(tools / "android-6.0/android.jar") if check_api23 else None
    build_tools = tools / "android-11"
    aapt = require(build_tools / "aapt.exe")
    zipalign = require(build_tools / "zipalign.exe")
    d8 = require(build_tools / "lib/d8.jar")
    apksigner = require(build_tools / "lib/apksigner.jar")
    java, javac, keytool, java_version = java_tools()
    manifest_source = require(ROOT / "app/src/main/AndroidManifest.xml")
    manifest_xml = ET.parse(manifest_source)
    manifest_root = manifest_xml.getroot()
    package, version, version_code = V2_PACKAGE, V2_VERSION, V2_VERSION_CODE
    artifact_name = "WeltLauncher"
    metadata_name = "build-info-v2.json"
    resources = ROOT / "app/src/main/res"
    source = ROOT / "app/src/main/java"
    java_sources = sorted(source.rglob("*.java"))
    if not java_sources:
        raise RuntimeError(f"No Java sources in {source}")

    build_root = ROOT / "build"
    build_root.mkdir(exist_ok=True)
    # A unique, empty directory avoids stale class/resource files without removing
    # any existing workspace directory. Build diagnostics are retained on error.
    work = Path(tempfile.mkdtemp(prefix="native-", dir=build_root))
    application = manifest_root.find("application")
    if application is None:
        raise RuntimeError("Manifest is missing the application element.")
    for permission in ("android.permission.INTERNET", "android.permission.ACCESS_NETWORK_STATE",
                       "android.permission.GET_TASKS", EMBED_PERMISSION,
                       "android.permission.SET_TIME", "android.permission.SET_TIME_ZONE",
                       "android.permission.ACCESS_FINE_LOCATION", MEDIA_SESSIONS_PERMISSION):
        manifest_root.insert(list(manifest_root).index(application),
                             ET.Element("uses-permission", {ANDROID + "name": permission}))
    alias = ET.SubElement(application, "activity-alias", {
        ANDROID + "name": "com.welt.launcher.PinnedHomeActivity",
        ANDROID + "targetActivity": "com.welt.launcher.MainActivity",
        ANDROID + "enabled": "false",
        ANDROID + "exported": "true",
    })
    home_filter = ET.SubElement(alias, "intent-filter", {ANDROID + "priority": "1"})
    ET.SubElement(home_filter, "action", {ANDROID + "name": "android.intent.action.MAIN"})
    for category in ("HOME", "DEFAULT"):
        ET.SubElement(home_filter, "category", {ANDROID + "name": "android.intent.category." + category})
    # Weltmeister Audio reads the language here. WELT SystemUI reads whether the launcher shows its clock.
    ET.SubElement(application, "provider", {
        ANDROID + "name": "com.welt.launcher.LanguageProvider",
        ANDROID + "authorities": package + ".language",
        ANDROID + "exported": "true",
    })
    ET.register_namespace("android", ANDROID[1:-1])
    manifest = work / "AndroidManifest.xml"
    manifest_xml.write(manifest, encoding="utf-8", xml_declaration=True)
    # aapt keeps Java R and manifest component classes in the source namespace.
    package_args = ["--rename-manifest-package", package, "--replace-version",
                    "--version-code", version_code, "--version-name", version]
    gen = work / "generated"
    classes = work / "classes"
    dex = work / "dex"
    for directory in [gen, classes, dex]:
        directory.mkdir()

    print("[1/7] Packaging Welt Launcher resources with compile SDK 31", flush=True)
    resource_apk = work / "resources.apk"
    shared_assets = ROOT / "app/src/main/assets"
    v2_assets = ROOT / "app/src/v2/assets"
    asset_sources = [shared_assets, v2_assets]
    assets = work / "assets"
    if shared_assets.is_dir():
        shutil.copytree(shared_assets, assets)
    shutil.copytree(v2_assets, assets, dirs_exist_ok=True)
    asset_args = ["-A", assets]
    run([aapt, "package", "-f", "-m", "-M", manifest, "-S", resources, *asset_args,
         "-I", platform31, "-J", gen, "-F", resource_apk,
         "--min-sdk-version", "23", "--target-sdk-version", "23",
         "--auto-add-overlay", "--no-crunch", *package_args])
    generated_sources = sorted(gen.rglob("*.java"))
    all_sources = java_sources + generated_sources

    print("[2/7] Compiling Java 8 bytecode against SDK 31", flush=True)
    firmware_source = require(ROOT / "compile-only/android/app/ActivityView.java")
    firmware_classes = work / "firmware-api"
    firmware_classes.mkdir()
    run([javac, "-source", "8", "-target", "8", "-Xlint:-options", "-encoding", "UTF-8",
         "-bootclasspath", platform23 or platform31, "-d", firmware_classes, firmware_source])
    firmware_jar = work / "firmware-api.jar"
    pack_classes(firmware_classes, firmware_jar)
    compile_args = work / "compile.args"
    write_javac_args(compile_args, ["--release", "8", "-encoding", "UTF-8",
                                   "-Xlint:-options", "-classpath", os.pathsep.join(map(str, (platform31, firmware_jar))),
                                   "-d", classes, *all_sources])
    run([javac, "@" + str(compile_args)])

    if check_api23:
        print("[3/7] Verifying all source APIs against Android 6.0 (API 23)", flush=True)
        compatibility = work / "api23-classes"
        compatibility.mkdir()
        # bootclasspath is deliberate: this also rejects java.* APIs absent from
        # Android 6 (e.g. java.time / streams), unlike a classpath-only check.
        compatibility_args = work / "api23.args"
        write_javac_args(compatibility_args, ["-source", "8", "-target", "8",
                                              "-Xlint:-options", "-encoding", "UTF-8",
                                              "-bootclasspath", platform23, "-classpath", firmware_jar,
                                              "-d", compatibility, *all_sources])
        run([javac, "@" + str(compatibility_args)])
    else:
        print("[3/7] API 23 compatibility check explicitly skipped", flush=True)

    print("[4/7] Converting to DEX with min API 23", flush=True)
    class_jar = work / "classes.jar"
    if (classes / "android").exists():
        raise RuntimeError("Framework classes cannot be packaged with the launcher.")
    pack_classes(classes, class_jar)
    run([java, "-cp", d8, "com.android.tools.r8.D8", "--min-api", "23",
         "--lib", platform31, "--lib", firmware_jar, "--output", dex, class_jar])
    unsigned = work / "unsigned.apk"
    shutil.copyfile(resource_apk, unsigned)
    with zipfile.ZipFile(unsigned, "a", compression=zipfile.ZIP_DEFLATED) as archive:
        for file in sorted(dex.glob("*.dex")):
            entry = zipfile.ZipInfo(file.name, (2000, 1, 1, 0, 0, 0))
            entry.compress_type = zipfile.ZIP_DEFLATED
            archive.writestr(entry, file.read_bytes())

    print("[5/7] Aligning APK", flush=True)
    aligned = work / "aligned.apk"
    run([zipalign, "-f", "4", unsigned, aligned])

    print("[6/7] Signing with the persistent local development key", flush=True)
    signing = ROOT / "signing"
    signing.mkdir(exist_ok=True)
    keystore = signing / "launcher-debug.jks"
    if not keystore.exists():
        run([keytool, "-genkeypair", "-noprompt", "-keystore", keystore,
             "-storetype", "JKS", "-alias", "welt-launcher", "-storepass", "android",
             "-keypass", "android", "-keyalg", "RSA", "-keysize", "2048",
             "-validity", "10000", "-dname", "CN=Welt Launcher Development,O=Local Development,C=RU"])
    dist = ROOT / "dist"
    dist.mkdir(exist_ok=True)
    output = dist / f"{artifact_name}-{version}.apk"
    # v1 is necessary for Android 6. v2 is kept for external APK inspection and
    # newer test devices; there is no platform certificate or shared UID claim.
    run([java, "-jar", apksigner, "sign", "--ks", keystore,
         "--ks-key-alias", "welt-launcher", "--ks-pass", "pass:android",
         "--key-pass", "pass:android", "--min-sdk-version", "23",
         "--v1-signing-enabled", "true", "--v2-signing-enabled", "true",
         "--out", output, aligned])

    print("[7/7] Verifying signature, alignment and packaged manifest", flush=True)
    signature = run([java, "-jar", apksigner, "verify", "--verbose", "--print-certs", output], capture=True)
    print(signature)
    if "Verified using v1 scheme (JAR signing): true" not in signature:
        raise RuntimeError("APK did not verify with Android 6-compatible v1 signature.")
    run([zipalign, "-c", "4", output])
    badging = run([aapt, "dump", "badging", output], capture=True)
    if "sdkVersion:'23'" not in badging or "targetSdkVersion:'23'" not in badging:
        raise RuntimeError("Packaged SDK levels do not match API 23.")
    expected_package = f"package: name='{package}' versionCode='{version_code}' versionName='{version}'"
    if expected_package not in badging:
        raise RuntimeError("Unexpected APK package name or version.")
    if EMBED_PERMISSION not in badging:
        raise RuntimeError("APK is missing the ActivityView permission.")
    if MEDIA_SESSIONS_PERMISSION not in badging:
        raise RuntimeError("APK is missing the media session permission.")
    if "launchable-activity: name='com.welt.launcher.MainActivity'" not in badging:
        raise RuntimeError("The manifest does not point to the compiled launcher activity.")
    tree = run([aapt, "dump", "xmltree", output, "AndroidManifest.xml"], capture=True)
    if "com.welt.launcher.LanguageProvider" not in tree or package + ".language" not in tree:
        raise RuntimeError("APK does not share its interface language (LanguageProvider).")
    with zipfile.ZipFile(output) as archive:
        if "classes.dex" not in archive.namelist():
            raise RuntimeError("APK has no classes.dex")
        # The recordings of the other languages lie in a folder of their own: alerts/en, alerts/zh.
        for sound in (v2_assets / "alerts").rglob("*"):
            if not sound.is_file():
                continue
            entry = archive.getinfo("assets/" + sound.relative_to(v2_assets).as_posix())
            if entry.compress_type != zipfile.ZIP_STORED or archive.read(entry) != sound.read_bytes():
                raise RuntimeError(f"Alert asset cannot be played directly from the APK: {sound.name}")
    checksum = sha256(output)
    (dist / (output.name + ".sha256")).write_text(checksum + "  " + output.name + "\n", encoding="ascii")
    inputs = java_sources + list(resources.rglob("*")) + [f for folder in asset_sources for f in folder.rglob("*")] + [manifest_source, firmware_source, Path(__file__)]
    inputs = [path for path in inputs if path.is_file()]
    info = {
        "artifact": output.name, "variant": variant, "version": version, "package": package,
        "compileSdk": 31, "minSdk": 23, "targetSdk": 23, "javaBytecode": 8,
        "api23CompatibilityCompile": check_api23, "sourceSha256": source_digest(inputs),
        "apkSha256": checksum, "apkBytes": output.stat().st_size,
        "signing": "Persistent local development key; v1 + v2; no platform signature",
        "tools": {str(p.relative_to(tools)): sha256(p) for p in
                  [platform31, aapt, zipalign, d8, apksigner] + ([platform23] if platform23 else [])},
        "java": java_version, "signatureVerification": signature, "aaptBadging": badging,
        "buildDirectory": str(work.relative_to(ROOT)),
    }
    info_text = json.dumps(info, ensure_ascii=False, indent=2) + "\n"
    (dist / metadata_name).write_text(info_text, encoding="utf-8")
    (dist / f"{output.stem}.build-info.json").write_text(info_text, encoding="utf-8")
    print(f"Built: {output}\nSHA-256: {checksum}", flush=True)
    return output


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--variant", choices=["v2"], default="v2", help=argparse.SUPPRESS)
    parser.add_argument("--tools", type=Path, default=ROOT / "tools", help="Offline SDK bundle root")
    parser.add_argument("--skip-api23-check", action="store_true", help="Skip the second compilation against Android 6")
    args = parser.parse_args()
    try:
        build(args.tools.resolve(), not args.skip_api23_check, args.variant)
        return 0
    except (RuntimeError, subprocess.CalledProcessError, OSError, ET.ParseError) as error:
        print(f"Build failed: {error}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
