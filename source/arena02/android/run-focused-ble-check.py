"""Run the focused Android BLE tests with the production transport and GATT fakes."""
from pathlib import Path
import json
import os
import subprocess
import tempfile

root = Path(__file__).resolve().parent
sdk = Path(os.environ.get(
    "BR_ANDROID_API", Path.home() / "work/brainring-ota-priority-test7-20261127/android-37.jar"
))
deps = Path(os.environ.get("BR_TEST_DEPS", root / "test-deps"))
runtime = deps / "android-all-15-robolectric-12650502.jar"
json_jar = Path.home() / "projects/keyora-pocket/tools/json.jar"
result_path = root / "build/model-results.json"
result_path.parent.mkdir(parents=True, exist_ok=True)

with tempfile.TemporaryDirectory() as directory:
    production = Path(directory) / "production"
    fakes = Path(directory) / "fakes"
    sources = sorted((root / "src/com/quizbuzzer/kolyademo").glob("*.java"))
    doubles = sorted((root / "test-ble-fakes").rglob("*.java"))
    tests = [root / "test" / name for name in ["MiniBleTransportTest.java", "BleResources428Test.java"]]

    # Use the real API to type-check the app. The GATT doubles shadow its Android
    # classes only for the focused test, and need not implement unrelated APIs.
    subprocess.run([
        "javac", "-encoding", "UTF-8", "-classpath", str(sdk),
        "-d", str(production), *map(str, sources),
    ], check=True)
    subprocess.run([
        "javac", "-encoding", "UTF-8", "-classpath", os.pathsep.join(map(str, [production, sdk])),
        "-d", str(fakes), *map(str, doubles + tests),
    ], check=True)
    classpath = os.pathsep.join(map(str, [fakes, production, json_jar, runtime]))
    result = subprocess.run(["java", "-cp", classpath, "BleResources428Test"])
    result_path.write_text(json.dumps([{"test": "BleResources428Test", "exit": result.returncode}], indent=2))
    result.check_returncode()
