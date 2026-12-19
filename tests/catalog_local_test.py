"""Offline smoke test for the checked-in catalog, using a disposable repository."""
from http.client import HTTPConnection
from http.server import ThreadingHTTPServer
import json
import shutil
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
            def get(path, status):
                client = HTTPConnection(*http.server_address, timeout=5)
                client.request('GET', path)
                response = client.getresponse()
                data = response.read()
                assert response.status == status and 'no-store' in response.getheader('Cache-Control')
                client.close()
                return data

            manifest = '/v2/current/manifest.bin'
            package = '/v2/current/package.brota'
            assert json.loads(get('/health', 200))['current_release'] is None
            assert not get(package, 204) and not get(manifest, 204)
            get('/v2/releases/2160037/manifest.bin', 404)
            # A committed pointer whose files are missing is an outage, not "up to date".
            pointer = repo / 'current.json'
            pointer.write_text(json.dumps({'release': 2160037, 'manifest_sha256': '0' * 64}))
            for uri in ('/health', manifest, package):
                get(uri, 503)
            # If the checked-in signed historical fixture is available, exercise the real
            # phone-facing reads. The source-only distribution intentionally omits the BINs.
            fixture = server / 'repository'
            if (fixture / '2160037/manifest.bin').is_file():
                shutil.copyfile(fixture / 'current.json', pointer)
                shutil.copytree(fixture / '2160037', repo / '2160037')
                assert json.loads(get('/health', 200))['current_release'] == 2160037
                chunks = []
                for name in ('manifest.bin', 'lamp.bin', 'button.bin'):
                    data = get('/v2/releases/2160037/' + name, 200)
                    assert data == (fixture / '2160037' / name).read_bytes()
                    chunks.append(data)
                assert get(manifest, 200) == chunks[0]
                assert get(package, 200) == b''.join(chunks)

        finally:
            http.shutdown()
            worker.join()
print('PASS catalog parity, empty channel, missing pointed files and available signed bytes')
