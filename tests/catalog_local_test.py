"""Offline smoke test for the checked-in catalog, using a disposable repository."""
from http.client import HTTPConnection
from http.server import ThreadingHTTPServer
import json
from pathlib import Path
import sys
import tempfile
import threading

root = Path(__file__).resolve().parents[1]
server = root / 'server/brainring-ota'
assert (server / 'release_gate.py').read_bytes() == (root / 'tools/release_gate.py').read_bytes()
sys.path.insert(0, str(server))
from catalog_server import handler

with tempfile.TemporaryDirectory() as temp:
    repo = Path(temp) / 'repository'
    repo.mkdir()
    with ThreadingHTTPServer(('127.0.0.1', 0), handler(repo, server / 'approval-public.pem')) as http:
        worker = threading.Thread(target=http.serve_forever, daemon=True)
        worker.start()
        try:
            for path, status in [('/health', 200), ('/v2/current/package.brota', 204),
                                 ('/v2/current/manifest.bin', 204)]:
                client = HTTPConnection(*http.server_address, timeout=5)
                client.request('GET', path)
                response = client.getresponse()
                data = response.read()
                assert response.status == status and 'no-store' in response.getheader('Cache-Control')
                if path == '/health':
                    assert json.loads(data)['current_release'] is None
                else:
                    assert not data
                client.close()
        finally:
            http.shutdown()
            worker.join()
print('PASS catalog parity, health and empty repository')
