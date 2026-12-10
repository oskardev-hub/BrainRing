"""Canonical, deterministic web bytes for firmware, Android and browser tests."""
from pathlib import Path
import subprocess

HERE = Path(__file__).resolve().parent
def minify(data: bytes, extension: str) -> bytes:
    if extension not in ('.html', '.js', '.css', '.json'):
        return data
    result = subprocess.run(['node', str(HERE / 'web_minify.cjs'), extension], input=data,
                            capture_output=True, cwd=HERE.parent, timeout=90)
    if result.returncode:
        raise RuntimeError('Web minification failed. Run npm ci in BrainRing firmware.\n' +
                           result.stderr.decode('utf-8', errors='replace'))
    return result.stdout
