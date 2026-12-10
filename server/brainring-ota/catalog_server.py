#!/usr/bin/env python3
"""Serve only verified, explicitly approved OTA artifacts, never build folders."""
import argparse
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import ssl
import re
import json
import sys
from datetime import datetime, timezone
from pathlib import Path
from release_gate import digest
from urllib.parse import urlsplit, parse_qsl
from release_gate import served_release


ANDROID_CATALOG = "BrainRing_Android_brainring_latest.json"
ANDROID_CATALOG_STORAGE = "index-inline-v1"


def handler(repository, publickey):
    class Handler(BaseHTTPRequestHandler):
        def do_GET(self):
            try:
                path = urlsplit(self.path)
                bootstrap=re.fullmatch(r'/bootstrap/([A-Za-z0-9_-][A-Za-z0-9_.-]{0,180})',path.path)
                if bootstrap and (not path.query or all(k in ('utm_source','utm_medium','utm_campaign','utm_content','utm_term') for k,v in parse_qsl(path.query,keep_blank_values=True))):
                    folder=Path(repository).parent/'bootstrap';index=folder/'index.json'
                    if not index.exists():self.send_error(404);return
                    records=json.loads(index.read_text());record=records.get(bootstrap[1]);target=folder/bootstrap[1]
                    if not record or record.get('delivery') != 'manual-bootstrap':
                        self.send_error(404); return
                    is_android = bootstrap[1] == ANDROID_CATALOG
                    if 'content_utf8' in record:
                        content = record['content_utf8']
                        if not is_android or not isinstance(content, str):
                            raise ValueError('Unexpected inline bootstrap entry')
                        data = content.encode('utf-8')
                        if not 1 <= len(data) <= 4096:
                            raise ValueError('Invalid inline Android catalog size')
                    else:
                        if target.is_symlink():
                            self.send_error(404); return
                        data = target.read_bytes()
                    if len(data) != record['size'] or digest(data).hex() != record['sha256']:
                        raise ValueError('Bootstrap changed')
                    self.send_response(200)
                    self.send_header('Content-Type', 'application/octet-stream')
                    self.send_header('Content-Length', str(len(data)))
                    self.send_header('Content-Disposition', 'attachment; filename="' + bootstrap[1] + '"')
                    self.send_header('X-BrainRing-Delivery', 'manual-bootstrap-only')
                    if is_android:
                        self.send_header('X-BrainRing-Android-Catalog-Storage', ANDROID_CATALOG_STORAGE)
                    self.end_headers()
                    self.wfile.write(data)
                    return
                if path.path == '/health'  and not path.query:
                    current=served_release(repository,publickey)
                    data=json.dumps({'service':'brainring-ota','policy':'approved-only','current_release':current[0] if current else None}).encode()
                    self.send_response(200);self.send_header('Content-Type','application/json');self.send_header('Content-Length',str(len(data)));self.end_headers();self.wfile.write(data);return
                match = re.fullmatch(r'/v2/releases/([1-9][0-9]{0,9})/(manifest\.bin|lamp\.bin|button\.bin)', path.path)
                package = path.path == '/v2/current/package.brota'
                latest = path.path == '/v2/current/manifest.bin'
                if path.query or not (match or latest or package): self.send_error(404); return
                current = served_release(repository, publickey, int(match[1]) if match else None)
                if current is None:
                    self.send_response(204 if latest or package else 404); self.end_headers(); return
                seq, blobs = current
                paths = {'/v2/current/manifest.bin': 'manifest.bin'}
                paths.update({f'/v2/releases/{seq}/{name}': name for name in blobs})
                name = paths.get(path.path) if not path.query else None
                if name is None and not package:
                    self.send_error(404); return
                data = b''.join(blobs[k] for k in ('manifest.bin','lamp.bin','button.bin')) if package else blobs[name]
                self.send_response(200)
                self.send_header('Content-Type', 'application/octet-stream')
                self.send_header('Content-Length', str(len(data)))
                if package:self.send_header('Content-Disposition','attachment; filename="BrainRing_'+str(seq)+'.brota"')
                self.send_header('X-Content-Type-Options', 'nosniff')
                self.end_headers(); self.wfile.write(data)
            except Exception:
                # No fallback to unverified binaries on corruption/key/error.
                self.send_error(503, 'OTA catalogue unavailable')
        def end_headers(self):
            self.send_header('Cache-Control','no-store, no-cache, max-age=0, must-revalidate')
            self.send_header('Pragma','no-cache')
            self.send_header('Expires','0')
            super().end_headers()
        def log_request(self, code='-', size='-'):
            path=urlsplit(self.path).path
            if path in ('/v2/current/manifest.bin','/v2/current/package.brota') or re.fullmatch(r'/v2/releases/[0-9]+/(manifest\.bin|lamp\.bin|button\.bin)',path):
                print(json.dumps({'at':datetime.now(timezone.utc).isoformat(),'route':path,'status':str(code)}),file=sys.stderr,flush=True)
        def log_message(self, *args): pass
    return Handler


def main():
    p = argparse.ArgumentParser()
    p.add_argument('--repository', required=True); p.add_argument('--public-key', required=True)
    p.add_argument('--bind', default='127.0.0.1'); p.add_argument('--port', type=int, default=48742)
    p.add_argument('--certificate'); p.add_argument('--tls-key')
    a = p.parse_args()
    if bool(a.certificate) != bool(a.tls_key): p.error('Both TLS files are required')
    if a.bind not in ('127.0.0.1', '::1') and not a.certificate: p.error('Non-loopback listeners require TLS')
    server = ThreadingHTTPServer((a.bind,a.port), handler(a.repository,a.public_key))
    if a.certificate:
        context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
        context.minimum_version = ssl.TLSVersion.TLSv1_2
        context.load_cert_chain(a.certificate,a.tls_key)
        server.socket = context.wrap_socket(server.socket,server_side=True)
    server.serve_forever()


if __name__ == '__main__': main()
