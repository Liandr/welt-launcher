#!/usr/bin/env python3
"""Prepare local EX5 drawables from the owner's original firmware APKs."""

import argparse
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
from zipfile import ZipFile


ROOT = Path(__file__).resolve().parents[1]
SOURCES = ROOT / "scripts/car-art"
DESTINATION = ROOT / "app/src/main/res/drawable-nodpi"


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--vehicle-center", type=Path, required=True, help="Local VehicleCenter.apk")
    parser.add_argument("--factory-launcher", type=Path, required=True, help="Local factory Launcher.apk")
    java_home = os.environ.get("JAVA_HOME")
    java_name = "java.exe" if os.name == "nt" else "java"
    default_java = str(Path(java_home) / "bin" / java_name) if java_home else java_name
    parser.add_argument("--java", default=default_java, help="Java 11 executable")
    args = parser.parse_args()

    with tempfile.TemporaryDirectory(prefix="welt-car-art-") as work:
        work = Path(work)
        drawables = work / "drawables"
        drawables.mkdir()
        energy = work / "energy_car.png"
        with ZipFile(args.vehicle_center) as apk:
            energy.write_bytes(apk.read("res/mipmap-mdpi-v4/energy_car.png"))
        with ZipFile(args.factory_launcher) as apk:
            (drawables / "car_tires.png").write_bytes(apk.read("res/drawable/bg_maintain_car.png"))

        subprocess.run([args.java, str(SOURCES / "CarAssets.java"),
                        str(args.vehicle_center), str(drawables)], check=True)
        subprocess.run([args.java, str(SOURCES / "EnergyAssets.java"), str(energy), str(drawables)], check=True)
        DESTINATION.mkdir(parents=True, exist_ok=True)
        for drawable in sorted(drawables.glob("car_*.png")):
            shutil.copyfile(drawable, DESTINATION / drawable.name)
    print(f"Prepared local resources in {DESTINATION.relative_to(ROOT)}.")


if __name__ == "__main__":
    main()
