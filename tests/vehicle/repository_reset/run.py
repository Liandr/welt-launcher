"""Compile the real repository against deterministic fakes; never uses Android/device I/O."""
from pathlib import Path
import json
import hashlib
import subprocess
import sys
import tempfile

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[2]
SOURCE = ROOT / 'app/src/main/java/com/welt/launcher/vehicle'


def main():
    build = Path(tempfile.mkdtemp(prefix='host-build-', dir=HERE))
    actual = ['VehicleRepository.java', 'VehicleState.java', 'TelemetryCodec.java', 'RangeEstimator.java',
              'TripStatistics.java', 'BatteryTemperatureHistory.java', 'MileageJournal.java', 'SpeedHistory.java']
    stubs = [p for p in HERE.rglob('*.java') if not any(part.startswith('host-build-') for part in p.parts)]
    subprocess.run(['javac', '--release', '8', '-Xlint:-options', '-encoding', 'UTF-8', '-d', str(build),
                    *map(str, stubs), str(HERE.parent / 'RangeEstimatorTest.java'),
                    *map(str, (SOURCE / name for name in actual)),
                    # The interface language: the real classes word their texts through it.
                    str(SOURCE.parent / 'Lang.java'), str(SOURCE.parent / 'Translations.java')], check=True)
    results = []
    for name in ['com.welt.launcher.vehicle.RangeEstimatorTest', 'com.welt.launcher.vehicle.RepositoryResetTest']:
        reply = subprocess.run(['java', '-cp', str(build), name],
                               capture_output=True, text=True, timeout=20)
        if reply.returncode:
            print(reply.stdout, end='')
            print(reply.stderr, end='', file=sys.stderr)
            reply.check_returncode()
        print(reply.stdout.strip())
        results.append({'test': name, 'result': reply.stdout.strip()})
    (HERE / 'results.json').write_text(json.dumps({'passed': True, 'results': results,
        'actualSources': actual,
        'sourceSha256': {name: hashlib.sha256((SOURCE / name).read_bytes()).hexdigest() for name in actual},
        'build': str(build), 'deviceOperations': False}, indent=2) + '\n', encoding='utf-8')


if __name__ == '__main__':
    main()
