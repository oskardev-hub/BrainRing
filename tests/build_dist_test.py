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

    def build(out, parts="web"):
        return subprocess.run(["bash", str(script)], cwd=base, text=True,
                              env=dict(os.environ, BR_DIST=str(out), BR_BUILD=parts),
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
print("PASS fresh package and check selection, stale output and symlink preserved")
