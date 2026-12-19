#!/usr/bin/env python3
"""Reproduce stale mixed builds without an Android SDK, secrets or hardware."""
import hashlib
import os
from pathlib import Path
import shutil
import subprocess
import tempfile

root = Path(__file__).resolve().parents[1]
with tempfile.TemporaryDirectory(prefix="brainring-build-dist-") as temp:
    base = Path(temp)
    (base / "scripts").mkdir()
    (base / "source").mkdir()
    (base / "source/CURRENT").write_text("source/fixture\n")
    script = base / "scripts/build-all.sh"
    shutil.copyfile(root / "scripts/build-all.sh", script)
    tools = base / "source/fixture/firmware/BrainRing/tools"
    tools.mkdir(parents=True)
    for filename in ("operator_web_build.py", "arena_web_build.py"):
        (tools / filename).write_text("print('synthetic web build step')\n")
    android = base / "source/fixture/android"
    android.mkdir()
    (android / "AndroidManifest.xml").write_text('versionCode="607" versionName="0.7.7"\n')

    def build(out, parts="web", **env):
        return subprocess.run(["bash", str(script)], cwd=base, text=True,
                              env=dict(os.environ, BR_DIST=str(out), BR_BUILD=parts, **env),
                              capture_output=True, timeout=20)

    previous = base / "previous"
    previous.mkdir()
    old = previous / "BrainRing_Android_0.7.2_602.apk"
    old.write_bytes(b"older release")
    stale = previous / "SHA256SUMS.txt"
    stale.write_bytes(b"previous checksums")
    result = build(previous)
    assert result.returncode != 0, "mixed build was presented as a successful new output"
    assert "new output directory" in result.stderr, result.stderr
    assert stale.read_bytes() == b"previous checksums" and old.read_bytes() == b"older release"
    assert not (previous / "BUILD-INFO.txt").exists()

    linked = base / "link"
    linked.symlink_to(previous, target_is_directory=True)
    assert build(linked).returncode != 0 and linked.is_symlink()
    assert stale.read_bytes() == b"previous checksums"

    for parts in ("", "   ", "web invalid", "web web", "web\nlamp"):
        incorrect = base / "invalid"
        result = build(incorrect, parts)
        assert result.returncode != 0 and not incorrect.exists(), result
        assert "BR_BUILD" in result.stderr

    # Spaces in a fresh output path and running lightweight web-only are valid.
    clean = base / "out space" / "new build"
    success = build(clean)
    assert success.returncode == 0, success.stderr
    assert {p.name for p in clean.iterdir()} == {"BUILD-INFO.txt", "SHA256SUMS.txt"}
    digest = hashlib.sha256((clean / "BUILD-INFO.txt").read_bytes()).hexdigest()
    assert (clean / "SHA256SUMS.txt").read_text() == f"{digest}  BUILD-INFO.txt\n"
    # The shared orchestrator must not remove APKs from previous builds. In particular,
    # a later compile failure must never destroy a previously signed local artifact.
    build_dir = android / "build"
    build_dir.mkdir()
    old_export = build_dir / "BrainRing_Android_0.7.6_606_RELEASE_KEY.apk"
    current_name = "BrainRing_Android_0.7.7_607_LOCAL_KEY.apk"
    same_name = build_dir / current_name
    saved = {old_export: b"previous-version fixture", same_name: b"previous build, same filename"}
    leaf = android / "build-arena-apk.sh"
    leaf.write_text("""#!/usr/bin/env bash
set -eu
[[ ${FAIL_BUILD:-0} != 1 ]] || exit 17
mkdir -p build/arena
printf signed-fixture > build/arena/signed.apk
printf unsigned-fixture > build/arena/aligned.apk
cp build/arena/signed.apk "${BR_APK_EXPORT_DIR:-build}/BrainRing_Android_0.7.7_607_LOCAL_KEY.apk"
""")
    for failure in (False, True):
        for path, data in saved.items():
            path.write_bytes(data)
        output = base / ("failed android" if failure else "new android")
        result = build(output, "android", ANDROID_SDK_ROOT=str(base / "dummy-sdk"),
                       BR_SIGNING_KEYSTORE=str(base / "not-opened-by-fixture"), FAIL_BUILD=str(int(failure)))
        assert result.returncode == (17 if failure else 0), result.stderr
        assert all(path.is_file() and path.read_bytes() == data for path, data in saved.items()), (
            "Building in a fresh BR_DIST modified the previous APKs", failure)
        if failure:
            assert not (output / "SHA256SUMS.txt").exists()
        else:
            apks = sorted(output.glob("*.apk"))
            assert len(apks) == 2 and sorted(p.read_bytes() for p in apks) == [b"signed-fixture", b"unsigned-fixture"]
            assert all("_607_" in p.name for p in apks) and not any("_606_" in p.name for p in apks)
            subprocess.run(["sha256sum", "--strict", "-c", "SHA256SUMS.txt"], cwd=output, check=True)
print("PASS fresh package, check selection and preservation of older APKs on success and failure")
