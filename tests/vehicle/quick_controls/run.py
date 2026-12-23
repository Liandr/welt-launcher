"""Exercise actual VehicleControls against deterministic host fakes; never opens Binder/ADB."""
from pathlib import Path
import hashlib
import json
import subprocess
import sys
import tempfile

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[2]
SOURCE = ROOT / 'app/src/main/java/com/welt/launcher/vehicle/VehicleControls.java'


def main():
    build = Path(tempfile.mkdtemp(prefix='host-build-', dir=HERE))
    java = [p for p in HERE.rglob('*.java') if not any(x.startswith('host-build-') for x in p.parts)]
    actual = ['VehicleControls', 'VoiceVehicleCommands', 'AlertConfig', 'ComfortPreferences', 'ReadyComfort',
              'VehicleState', 'TelemetryCodec', 'RangeEstimator', 'TripStatistics', 'SpeedHistory']
    subprocess.run(['javac', '--release', '8', '-Xlint:-options', '-encoding', 'UTF-8',
                    '-d', str(build), *map(str, java),
                    *(str(SOURCE.with_name(name + '.java')) for name in actual),
                    # The interface language: the real classes word their texts through it.
                    str(SOURCE.parent.with_name('Lang.java')), str(SOURCE.parent.with_name('Translations.java'))],
                   check=True)
    result = subprocess.run(['java', '-cp', str(build), 'com.welt.launcher.vehicle.VehicleControlsTest'],
                            capture_output=True, text=True, timeout=30)
    print(result.stdout.strip())
    if result.returncode:
        print(result.stderr, end='', file=sys.stderr)
        result.check_returncode()
    (HERE / 'results.json').write_text(json.dumps({'passed': True,
        'result': result.stdout.strip(), 'actualSource': str(SOURCE),
        'sourceSha256': hashlib.sha256(SOURCE.read_bytes()).hexdigest(),
        'deviceOperations': False, 'build': str(build)}, indent=2) + '\n', encoding='utf-8')


if __name__ == '__main__':
    main()
