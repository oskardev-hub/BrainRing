#!/usr/bin/env python3
"""Check real BrainRing firmware over HTTP in Espressif esp-emu."""
import argparse
import gzip
import json
import secrets
import urllib.error
import urllib.parse
import urllib.request


def run(base, request_access):
    def fetch(path, data=None):
        body = urllib.parse.urlencode(data).encode() if data is not None else None
        request = urllib.request.Request(
            base + path, data=body, headers={"X-BrainRing": "1", "Accept-Encoding": "gzip"}
        )
        try:
            response = urllib.request.urlopen(request, timeout=5)
        except urllib.error.HTTPError as error:
            response = error
        with response:
            content = response.read()
            if response.headers.get("Content-Encoding") == "gzip":
                content = gzip.decompress(content)
            return response.status, response.headers.get_content_type(), content

    def v2(path, expected_status, data=None):
        status, content_type, content = fetch(path, data)
        assert status == expected_status and content_type == "application/json", (path, status, content_type)
        return json.loads(content)

    for path, marker in (("/", b'id="pairVeil"'), ("/arena", b'id="pairVeil"'),
                         ("/arena/", b'id="pairVeil"'), ("/arena/public", b'id="veilText"'),
                         ("/arena/public/", b'id="veilText"')):
        status, content_type, content = fetch(path)
        assert status == 200 and content_type == "text/html" and marker in content, (path, status, content_type)
    for path in ("/arena/api/v2/public", "/arena/api/v2/public?view=audience"):
        state = v2(path, 200)
        assert state["v"] == 2 and isinstance(state["teams"], list), state
        if not state["live"]:
            assert state["phase"] in ("lamp", "pause") and state["teams"] == [], state
    assert v2("/arena/api/v2/state", 401)["res"] == "auth"
    assert v2("/arena/api/v2/pair", 401, {"mode": "session"})["res"] == "auth"
    if request_access:
        answer = v2("/arena/api/v2/pair", 200, {"mode": "request", "proof": secrets.token_hex(16)})
        assert answer["res"] == "waiting" and 1000 <= answer["code"] <= 9999
    for path in ("/arena/unknown", "/arena/api/v2/unknown", "/arena/api/v2/public/unknown"):
        status, _, _ = fetch(path)
        assert status == 404, (path, status)
    print("PASS firmware HTTP: separate HTML pages, JSON v2 public, pairing and state API, unknown path 404")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("base", help="HTTP base forwarded to the virtual ESP32-S3")
    parser.add_argument("--request-access", action="store_true", help="create one pending request on this test lamp")
    args = parser.parse_args()
    run(args.base.rstrip("/"), args.request_access)
