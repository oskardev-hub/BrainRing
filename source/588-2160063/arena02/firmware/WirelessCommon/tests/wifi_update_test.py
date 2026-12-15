"""3.82 replaces per-device AP upload with the shared DirectOta implementation."""
from pathlib import Path
import subprocess,tempfile
r=Path(__file__).resolve().parents[1]
with tempfile.TemporaryDirectory() as d:
 binary=Path(d)/'direct-ota'
 subprocess.run(['g++','-std=c++17','-Wno-deprecated-declarations','-I'+str(r/'tests/direct_fakes'),'-I'+str(r),str(r/'tests/direct_ota_test.cpp'),'-lcrypto','-o',str(binary)],check=True)
 subprocess.run([str(binary)],check=True)
