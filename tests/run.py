"""Verify actual pure-Java telemetry and Bluetooth policies without an Android device."""
from pathlib import Path
import subprocess
import tempfile
import json
import os
import sys

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / 'app/src/main/java/com/welt/launcher'
build = ROOT / 'build'
build.mkdir(exist_ok=True)
work = Path(tempfile.mkdtemp(prefix='tests-', dir=build))
sources = [SOURCE / 'vehicle/TelemetryCodec.java', SOURCE / 'vehicle/TripStatistics.java',
           SOURCE / 'vehicle/BatteryTemperatureHistory.java', ROOT / 'tests/vehicle/BatteryTemperatureHistoryTest.java',
           SOURCE / 'vehicle/MileageJournal.java', ROOT / 'tests/vehicle/MileageJournalTest.java',
           SOURCE / 'vehicle/SpeedHistory.java', ROOT / 'tests/vehicle/SpeedHistoryTest.java',
           SOURCE / 'media/AutoPlaybackPolicy.java', ROOT / 'tests/vehicle/VehicleBackendTest.java',
           ROOT / 'tests/media/AutoPlaybackPolicyTest.java']
sources.extend(SOURCE / 'media' / (name + '.java') for name in
               ['PlaybackInference', 'MediaState', 'MediaKeyRoute', 'ClusterWidgetPolicy', 'ProjectionPlayback'])
sources.extend(ROOT / 'tests/media' / (name + '.java') for name in ['PlaybackInferenceTest', 'MediaRoutingTest',
                                                              'ProjectionPlaybackTest'])
sources.extend(SOURCE / 'vehicle' / (name + '.java') for name in
               ['AlertConfig', 'VehicleAlertPolicy', 'VehicleState', 'RangeEstimator', 'Equipment', 'EquipmentStartup'])
sources.append(ROOT / 'tests/vehicle/VehicleAlertPolicyTest.java')
sources.append(ROOT / 'tests/vehicle/EquipmentStartupTest.java')
sources.extend([SOURCE / 'ClusterMapRule.java', SOURCE / 'ClusterMapSwitch.java', SOURCE / 'OpenHeadUnitSession.java',
                SOURCE / 'LauncherEdition.java', ROOT / 'tests/cluster/ClusterMapRuleTest.java'])
sources.extend([SOURCE / 'ScreenRotationRule.java', ROOT / 'tests/rotation/ScreenRotationRuleTest.java'])
sources.extend([SOURCE / 'VideoSites.java', SOURCE / 'VideoTrust.java', ROOT / 'tests/video/VideoSitesTest.java',
                ROOT / 'tests/video/VideoTrustTest.java'])
# The interface language: every class that shows a text needs it, and it has a test of its own.
sources.extend([SOURCE / 'Lang.java', SOURCE / 'Translations.java', SOURCE / 'LanguageStartup.java',
                ROOT / 'tests/i18n/LangTest.java'])
platform = ROOT / 'tools/android-6.0/android.jar'
subprocess.run(['javac', '--release', '8', '-Xlint:-options', '-encoding', 'UTF-8', '-cp', str(platform), '-d', str(work),
                *map(str, sources)], check=True)
results=[]
texts = subprocess.run([sys.executable, str(ROOT / 'tests/i18n/check_sources.py')], check=True,
                       capture_output=True, text=True, encoding='utf-8')
print(texts.stdout.strip())
results.append({'test': 'Interface texts', 'result': texts.stdout.strip(), 'passed': True})
for test in ['com.welt.launcher.vehicle.VehicleBackendTest', 'com.welt.launcher.media.AutoPlaybackPolicyTest',
             'com.welt.launcher.media.PlaybackInferenceTest', 'com.welt.launcher.media.MediaRoutingTest',
             'com.welt.launcher.media.ProjectionPlaybackTest',
             'com.welt.launcher.vehicle.BatteryTemperatureHistoryTest', 'com.welt.launcher.vehicle.MileageJournalTest',
             'com.welt.launcher.vehicle.SpeedHistoryTest',
             'com.welt.launcher.vehicle.VehicleAlertPolicyTest',
             'com.welt.launcher.vehicle.EquipmentStartupTest', 'com.welt.launcher.ClusterMapRuleTest',
             'com.welt.launcher.ScreenRotationRuleTest',
             'com.welt.launcher.LangTest',
             'com.welt.launcher.VideoSitesTest', 'com.welt.launcher.VideoTrustTest']:
    result=subprocess.run(['java', '-cp', str(work) + os.pathsep + str(platform), test], check=True, capture_output=True, text=True)
    print(result.stdout.strip())
    results.append({'test': test, 'result': result.stdout.strip(), 'passed': True})

repository = subprocess.run([sys.executable, str(ROOT / 'tests/vehicle/repository_reset/run.py')],
                            check=True, capture_output=True, text=True, encoding='utf-8')
print(repository.stdout.strip())
results.append({'test': 'com.welt.launcher.vehicle.RepositoryResetTest',
                'result': repository.stdout.strip(), 'passed': True})

for name, script in [('DisplayClock', 'tests/clock/run.py'),
                     ('VehicleAlertPlayer', 'tests/alerts_playback/run.py'),
                     ('SystemControls', 'tests/system_controls/run.py'),
                     ('VehicleControls', 'tests/vehicle/quick_controls/run.py')]:
    checked = subprocess.run([sys.executable, str(ROOT / script)], check=True,
                             capture_output=True, text=True, encoding='utf-8')
    print(checked.stdout.strip())
    results.append({'test': name, 'result': checked.stdout.strip(), 'passed': True})
dist=ROOT/'dist'
dist.mkdir(exist_ok=True)
(dist/'test-results.json').write_text(json.dumps(results,ensure_ascii=False,indent=2)+'\n',encoding='utf-8')
