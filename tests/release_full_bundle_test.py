#!/usr/bin/env python3
"""Dry run the exact release ZIP builder; signing/GitHub are never invoked."""
from pathlib import Path
import hashlib
import io
import re
import subprocess
import sys
import tempfile
import zipfile

root = Path(__file__).resolve().parents[1]
workflow = (root / ".github/workflows/attach-signed-apk.yml").read_text(encoding="utf-8")
builder = re.search(r"<<'PY_BUNDLE'\n(.*?)\n          PY_BUNDLE", workflow, re.S)
assert builder, "missing release ZIP recipe"
script = "\n".join(line.removeprefix("          ") for line in builder[1].splitlines())
files = {"BrainRing-601.apk": b"signed fixture bytes only", "INSTALL-RU.txt": b"instructions",
         "RELEASE-NOTES.md": b"changelog", "CHECKS.txt": b"checks",
         "BUILD-INFO.txt": b"build", "README.txt": b"readme",
         "BrainRing-source-abcdef0123.zip": b""}
source = io.BytesIO()
with zipfile.ZipFile(source,"w") as archive:archive.writestr("sample.java","class Sample {}")
files["BrainRing-source-abcdef0123.zip"] = source.getvalue()
for role in ("lamp", "button"):
    for form in ("APP_0x10000", "FULL_0x0"):
        files[f"BrainRing_{role}_abcdef0123_USB_ONLY_{form}.bin"] = f"{role}:{form}".encode()

with tempfile.TemporaryDirectory(prefix="brainring-release-bundle-") as temp:
    root = Path(temp)
    for case in ("valid", "missing", "bad_revision", "unsigned", "nested_apk"):
        work = root / case
        work.mkdir()
        for name, data in files.items():
            if case == "missing" and name.endswith("APP_0x10000.bin"):
                continue
            if case == "bad_revision" and name.endswith("APP_0x10000.bin"):
                name = name.replace("abcdef0123", "0123456789")
            (work / name).write_bytes(data)
        if case == "nested_apk":
            with zipfile.ZipFile(work / "BrainRing-source-abcdef0123.zip","a") as archive: archive.writestr("old.apk", b"never package")
        if case == "unsigned":
            (work / "BrainRing_Android_601_UNSIGNED_test.apk").write_bytes(b"unsigned fixture")
        result = subprocess.run([sys.executable, "-", str(work), "601", "abcdef01"],
                                input=script, text=True, capture_output=True, timeout=10)
        bundle = work / "BrainRing-601.zip"
        assert (result.returncode == 0) == (case == "valid"), result.stderr
        if case != "valid":
            assert not bundle.exists()
            continue
        with zipfile.ZipFile(bundle) as archive:
            assert archive.testzip() is None
            assert set(archive.namelist()) == set(files) | {"SHA256SUMS.txt"}
            recorded = dict(line.split("  ", 1)[::-1]
                            for line in archive.read("SHA256SUMS.txt").decode().splitlines())
            for name, data in files.items():
                assert archive.read(name) == data
                assert recorded[name] == hashlib.sha256(data).hexdigest()
print("PASS full release bundle inventory, byte equality and checksums")
