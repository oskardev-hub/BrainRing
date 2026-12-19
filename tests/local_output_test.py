#!/usr/bin/env python3
"""The standalone build must never overwrite an existing output directory."""
import os
from pathlib import Path
import shutil
import subprocess
import tempfile

root = Path(__file__).resolve().parents[1]
current = root / (root / "source/CURRENT").read_text().strip()
with tempfile.TemporaryDirectory(prefix="brainring-local-output-") as temp:
    base = Path(temp)
    script = base / "build-all-local.sh"
    shutil.copyfile(current / script.name, script)
    output = base / "existing"
    output.mkdir()
    sentinel = output / "keep.txt"
    sentinel.write_text("preserve")
    symlink = base / "symlink"
    symlink.symlink_to(output, target_is_directory=True)

    def invoke(path, extra=None):
        env = dict(os.environ, BR_DIST=str(path))
        if extra:
            env.update(extra)
        return subprocess.run(["bash", str(script)], capture_output=True,
                              text=True, env=env, timeout=15)

    for occupied in [output, symlink]:
        result = invoke(occupied)
        assert result.returncode == 2, result.stderr
        assert sentinel.read_text() == "preserve"
        assert "must be a new directory" in result.stderr
    assert symlink.is_symlink()
    # External compilers are stubbed. Verify only output orchestration/checksums.
    lamp = base / "firmware/BrainRing"
    button = base / "firmware/WirelessButtons"
    android = base / "android"
    bin_dir = base / "bin"
    for directory in [lamp, button, android, bin_dir]:
        directory.mkdir(parents=True)
    def stub(file, text):
        file.write_text("#!/usr/bin/env bash\nset -eu\n" + text + "\n")
        file.chmod(0o700)
    stub(lamp / "build-local.sh", 'cd "$(dirname "$0")"; mkdir -p .pio/build/brainring_s3; printf lamp > .pio/build/brainring_s3/firmware.bin')
    stub(bin_dir / "pio", 'mkdir -p .pio/build/button_4led_s3; printf button > .pio/build/button_4led_s3/firmware.bin')
    (android / "build").mkdir()
    old_apk = android / "build/BrainRing_Android_0.7.2_602_RELEASE_KEY.apk"
    old_apk.write_bytes(b"previous signed release")
    same_name = android / "build/BrainRing_Android_0.7.7_607_LOCAL_KEY.apk"
    same_name.write_bytes(b"keep previous build, same name")
    same_bytes = android / "build/BrainRing_Android_0.7.2_602_LOCAL_KEY.apk"
    same_bytes.write_bytes(b"apk")
    stub(android / "build-arena-apk.sh",
         'mkdir -p build/arena; printf apk > build/arena/signed.apk; '
         'cp build/arena/signed.apk "${BR_APK_EXPORT_DIR:-build}/BrainRing_Android_0.7.7_607_LOCAL_KEY.apk"')
    new = base / "new"
    result = invoke(new, {"PATH": str(bin_dir) + os.pathsep + os.environ["PATH"],
                          "BR_LAMP_ENV": "brainring_s3", "BR_BUTTON_ENV": "button_4led_s3"})
    assert result.returncode == 0, result.stderr
    files = {p.name for p in new.iterdir()}
    assert files == {"BrainRing_lamp_APP_0x10000_LOCAL.bin", "BrainRing_button_APP_0x10000_LOCAL.bin",
                     "BrainRing_Android_0.7.7_607_LOCAL_KEY.apk", "SHA256SUMS.txt"}, files
    assert old_apk.read_bytes() == b"previous signed release"
    assert same_name.read_bytes() == b"keep previous build, same name"
    assert same_bytes.read_bytes() == b"apk"
    subprocess.run(["sha256sum", "--strict", "-c", "SHA256SUMS.txt"], cwd=new, check=True)
print("PASS existing output and symlink preserved; isolated new output complete")
