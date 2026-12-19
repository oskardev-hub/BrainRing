"""Run the focused Android BLE tests with the production transport and GATT fakes."""
from pathlib import Path
import argparse
import json
import os
import subprocess
import tempfile

root = Path(__file__).resolve().parent
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--android-api", type=Path, default=os.environ.get(
    "BR_COMPILE_API", os.environ.get("BR_ANDROID_API")))
parser.add_argument("--deps", type=Path, default=os.environ.get("BR_TEST_DEPS"))
parser.add_argument("--resources", type=Path, default=os.environ.get(
    "BR_R_JAVA_DIR", str(root / "build/arena/gen")))
args = parser.parse_args()
sdk, deps = args.android_api, args.deps
if sdk is None or deps is None:
    parser.error("set BR_COMPILE_API and BR_TEST_DEPS (or supply --android-api and --deps)")
runtime = deps / "android-all-15-robolectric-12650502.jar"
json_jar = deps / "json.jar"
symbols = args.resources / "com/quizbuzzer/kolyademo/R.java"
for item in (sdk, runtime, json_jar, symbols):
    if not item.is_file():
        parser.error(f"missing test input: {item}; generate R.java with the APK build first")
result_path = root / "build/focused-ble-results.json"
result_path.parent.mkdir(parents=True, exist_ok=True)

with tempfile.TemporaryDirectory() as directory:
    production = Path(directory) / "production"
    fakes = Path(directory) / "fakes"
    sources = [p for p in sorted((root / "src/com/quizbuzzer/kolyademo").glob("*.java"))
               if p.name != "R.java"] + [symbols]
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
    results = []
    for name in ("MiniBleTransportTest", "BleResources428Test"):
        result = subprocess.run(["java", "-cp", classpath, name])
        results.append({"test": name, "exit": result.returncode})
    result_path.write_text(json.dumps(results, indent=2) + "\n")
    if any(result["exit"] for result in results):
        raise SystemExit(1)
