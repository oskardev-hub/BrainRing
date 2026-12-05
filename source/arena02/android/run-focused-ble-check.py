"""Compile the actual application, then overlay deterministic Android/GATT fakes."""
from pathlib import Path
import json, os, subprocess

root = Path(__file__).resolve().parent
build = root / 'build' / 'focused-ble'
classes, fakes = build / 'classes', build / 'fakes'
for target in (classes, fakes):
    target.mkdir(parents=True, exist_ok=True)
jdk = Path(os.environ.get('BR_JDK', str(Path.home() / 'projects/hardware/obd-dashboard/.android-build/jdk/sysroot/usr/lib/jvm/java-21-openjdk-arm64/bin')))
api = Path(os.environ.get('BR_ANDROID_API', str(Path.home() / 'work/brainring-ota-priority-test7-20261127/android-37.jar')))
deps = Path(os.environ.get('BR_TEST_DEPS', str(root / 'test-deps')))
runtime = deps / 'android-all-15-robolectric-12650502.jar'
# The fixture Android API jar has stub org.json methods. Use the same
# functional JSON library as the existing model tests.
json_jar = Path(os.environ.get('BR_JSON_JAR', str(Path.home() / 'projects/keyora-pocket/tools/json.jar')))
for path in (jdk / 'java', jdk / 'javac', api, runtime, json_jar):
    if not path.is_file():
        raise SystemExit(f'Missing test prerequisite: {path}; set BR_JDK, BR_ANDROID_API, BR_TEST_DEPS, BR_JSON_JAR')
src = root / 'src/com/quizbuzzer/kolyademo'
tests = ['MiniBleTransportTest', 'BleResources428Test']
subprocess.run([str(jdk / 'javac'), '-source', '8', '-target', '8', '-encoding', 'UTF-8',
                '-cp', str(api), '-d', str(classes), *map(str, sorted(src.glob('*.java')))], check=True)
subprocess.run([str(jdk / 'javac'), '-encoding', 'UTF-8', '-cp', os.pathsep.join(map(str, (classes, json_jar, runtime))),
                '-d', str(fakes), *map(str, sorted((root / 'test-ble-fakes').rglob('*.java'))),
                *[str(root / 'test' / (t + '.java')) for t in tests]], check=True)
results = []
for name in tests:
    run = subprocess.run([str(jdk / 'java'), '-cp', os.pathsep.join(map(str, (fakes, classes, json_jar, runtime))), name],
                         capture_output=True, text=True)
    print(name, 'EXIT', run.returncode, flush=True)
    print(run.stdout, end='', flush=True)
    if run.stderr:
        print(run.stderr, end='', flush=True)
    results.append({'test': name, 'exit': run.returncode})
(build / 'results.json').write_text(json.dumps(results, indent=2))
if any(r['exit'] != 0 for r in results):
    raise SystemExit(1)
print('ALL_FOCUSED_BLE_TESTS_PASSED', len(results), flush=True)
