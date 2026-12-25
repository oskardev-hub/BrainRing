#!/usr/bin/env python3
"""Embeds the Arena web interface into the firmware.

Reads web/arena/* (operator console, public screen, shared format library)
and the two web/og redirect pages, gzips each file and writes
src/arena/ArenaAssets.h and ArenaAssets.cpp. Documentation and examples
are not included; Android exports only web/arena. The pinned build-only
compressor produces deterministic output (mtime=0).

    python3 -m pip install -r tools/requirements-web.txt
    python3 tools/arena_web_build.py [--check]
    python3 tools/arena_web_build.py --export DIR   (Android assets)
"""
import base64
import hashlib
import importlib.util
import io
import json
import lzma
import re
from pathlib import Path
import os
import sys
import zipfile
from web_gzip import compress
from web_minify import minify

HERE = os.path.dirname(os.path.abspath(__file__))
FW = os.path.dirname(HERE)
# Repository root = nearest parent holding docs/arena (the tree may sit at any depth under source/).
REPO = os.path.abspath(FW)
while not os.path.isdir(os.path.join(REPO, "docs", "arena")) and os.path.dirname(REPO) != REPO:
    REPO = os.path.dirname(REPO)
WEB = os.path.join(FW, "web", "arena")
DOCS = os.path.join(REPO, "docs", "arena")
OUT = os.path.join(FW, "src", "arena", "ArenaAssets.h")
SOURCE = os.path.join(FW, "src", "arena", "ArenaAssets.cpp")
BASE = "/arena/scenarios"

TYPES = {
    ".html": "text/html; charset=utf-8",
    ".js": "text/javascript; charset=utf-8",
    ".css": "text/css; charset=utf-8",
    ".json": "application/json; charset=utf-8",
    ".jsonl": "application/x-ndjson; charset=utf-8",
    ".md": "text/markdown; charset=utf-8",
    ".svg": "image/svg+xml",
    ".zip": "application/zip",
    ".webmanifest": "application/manifest+json",
}

# The kit a host gives to an AI assistant (web/ai-kit) as one ZIP. proba.html
# is the simulator page with the same runtime the pult uses.
KIT = os.path.join(FW, "web", "ai-kit")
def build_kit(samples=False):
    kit = {}
    spec = importlib.util.spec_from_file_location("zibraty", os.path.join(KIT, "zibraty.py"))
    pack = importlib.util.module_from_spec(spec)
    sys.dont_write_bytecode, keep = True, sys.dont_write_bytecode
    spec.loader.exec_module(pack)
    sys.dont_write_bytecode = keep
    root = Path(KIT)
    for p in sorted(root.rglob("*")):
        if p.is_file() and p.name != "proba.src.html" and "__pycache__" not in p.parts:
            kit[p.relative_to(root).as_posix()] = p.read_bytes()
    games = []
    for name in ("gra", "pryklady/arena", "pryklady/aukcion"):
        files, meta, bad, _ = pack.check(root / name)
        if bad:
            raise RuntimeError("ai-kit/%s: %s" % (name, "; ".join(bad)))
        data = io.BytesIO()
        pack.pack(files, data)
        games.append({"title": meta["title"], "zip": base64.b64encode(data.getvalue()).decode()})
    page = (root / "proba.src.html").read_text("utf-8")
    libs = "".join(Path(WEB, n).read_text("utf-8") + "\n" for n in ("zip.js", "htmlgame.js"))
    if samples:  # on the lamp this place stays empty: the pult fills it, see aigame.js
        page = page.replace('<script id="libs"></script>', "<script>" + libs + "</script>")
        page = page.replace("/*SAMPLES*/[]", json.dumps(games, ensure_ascii=False))
    kit["proba.html"] = minify(page.encode("utf-8"), ".html")
    if samples:  # a complete kit; the pult adds this file itself, see aigame.js
        kit["gra/sezon.js"] = minify(Path(WEB, "scenery.js").read_bytes(), ".js")
    for name in ("gra/scena.js", "gra/scena.css", "gra/zahotovky.js"):  # nobody edits these: DYZAIN.md and SKILL.md describe them
        kit[name] = minify(kit[name], os.path.splitext(name)[1])
    out = io.BytesIO()
    if samples:
        pack.pack(kit, out)
    else:  # stored: the asset itself is gzip, and one stream over similar files is much smaller
        with zipfile.ZipFile(out, "w", zipfile.ZIP_STORED) as z:
            for name in sorted(kit, key=lambda n: (not n.endswith(".md"), not n.endswith(".js"), n)):  # alike files side by side
                z.writestr(zipfile.ZipInfo(name, (2026, 1, 1, 0, 0, 0)), kit[name])
    return out.getvalue(), kit["proba.html"]


def write_kit():
    data, _ = build_kit()
    target = os.path.join(WEB, "ai-kit.zip")
    if not os.path.exists(target) or Path(target).read_bytes() != data:
        Path(target).write_bytes(data)


# (served path, source file, long cache)
def entries():
    yield BASE, os.path.join(WEB, "index.html"), False
    yield BASE + "/public", os.path.join(WEB, "public.html"), False
    for name in sorted(os.listdir(WEB)):
        if name in ("index.html", "public.html") or name.startswith("."):
            continue
        yield BASE + "/" + name, os.path.join(WEB, name), False



# The biggest files of the pult and the AI kit go into one LZMA file, web/lz.js
# unpacks it in the browser. The hall screen shares none of them.
PACKED = ("htmlgame.js", "aigame.js", "console.js", "editor.js")
def packed_payload():
    parts = [(n, minify(Path(WEB, n).read_bytes(), ".js")) for n in PACKED] + [("ai-kit.zip", Path(WEB, "ai-kit.zip").read_bytes())]
    return json.dumps([[n, len(d)] for n, d in parts], separators=(",", ":")).encode() + b"\n" + b"".join(d for _, d in parts)


def lzma_pack(data, known=b""):
    # Another liblzma may choose other bytes for the same content: keep the ones we have.
    try:
        if known and lzma.decompress(known[:5] + b"\xff" * 8 + known[13:], lzma.FORMAT_ALONE) == data:
            return known
    except lzma.LZMAError:
        pass
    best = min((lzma.compress(data, lzma.FORMAT_ALONE, filters=[{"id": lzma.FILTER_LZMA1, "preset": 9 | lzma.PRESET_EXTREME,
                "lc": lc, "lp": 0, "pb": 0, "dict_size": 1 << 20}]) for lc in (2, 3, 4)), key=len)
    return best[:5] + len(data).to_bytes(8, "little") + best[13:]


def known_pack():
    if not os.path.exists(SOURCE):
        return b""
    text = Path(SOURCE).read_text("utf-8")
    entry = re.search(r'\{"[^"]*/pult\.lz", asset(\d+),', text)
    body = entry and re.search(r"asset%s\[\] PROGMEM = \{([\d,]+)\}" % entry[1], text)
    return bytes(map(int, body[1].split(","))) if body else b""


def lamp_page(page):
    page, n = re.subn(r"(?:<script src=\"/arena/scenarios/(?:%s)\"></script>\s*)+" % "|".join(PACKED).replace(".", r"\."),
                      lambda _: "<script>" + Path(FW, "web", "lz.js").read_text("utf-8") + "</script>\n", page.decode("utf-8"))
    if n != 1:
        raise RuntimeError("index.html: the packed scripts must stand together")
    return page.encode("utf-8")


# Served by the lamp itself: the one web app (pult, hall screen, editor).
# Format docs and examples stay in docs/arena: the app partition is nearly full.
# The installed 588 Android app still opens /arena/og («Покоління»): send it to the new pages.
OG = os.path.join(FW, "web", "og")
def firmware_entries():
    for path, src, cache in entries():
        if os.path.basename(src) not in PACKED + ("ai-kit.zip",):
            yield path, src, cache
    yield BASE + "/pult.lz", "", False
    yield "/arena/og", os.path.join(OG, "index.html"), False
    yield "/arena/og/hall", os.path.join(OG, "hall.html"), False



def build():
    write_kit()
    header = ["#pragma once",
           "// Generated by tools/arena_web_build.py - do not edit.",
           "#include <stddef.h>", "#include <stdint.h>", "#include <string.h>",
           "namespace Arena {",
           "struct Asset { const char *path; const uint8_t *data; size_t length; const char *type; bool gzip; bool cache; };",
           "extern const Asset assets[];", "extern const size_t assetsCount;",
           "extern const char AssetsDigest[];", "const Asset *findAsset(const char *path);", "}"]
    out = ['#include "ArenaAssets.h"', '#ifdef ARDUINO', '#include <pgmspace.h>', '#else', '#define PROGMEM  // the simulator serves the very same bytes', '#endif', 'namespace Arena {']
    table = []
    total = 0
    digest = hashlib.sha256()
    buffers = {}
    for i, (path, src, cache) in enumerate(firmware_entries()):
        ext = os.path.splitext(src)[1]
        if src:
            raw = Path(src).read_bytes()
            raw = minify(lamp_page(raw) if path == BASE else raw, ext)
        else:
            raw = packed_payload()
        digest.update(path.encode() + b"\0" + raw)
        if src not in buffers:
            data = compress(raw) if src else lzma_pack(raw, known_pack())
            total += len(data)
            out.append("static const uint8_t asset%d[] PROGMEM = {%s};" % (i, ",".join(str(b) for b in data)))
            buffers[src] = i, len(data)
        index, length = buffers[src]
        table.append('{"%s", asset%d, %d, "%s", %s, %s}' % (path, index, length, TYPES.get(ext, "application/octet-stream"), "true" if src else "false", "true" if cache else "false"))
    out.append("const Asset assets[] = {\n  " + ",\n  ".join(table) + "\n};")
    out.append('const size_t assetsCount = sizeof(assets)/sizeof(assets[0]);')
    out.append('const char AssetsDigest[] = "%s";' % digest.hexdigest()[:16])
    out.append("const Asset *findAsset(const char *path) {")
    out.append("  size_t n = strlen(path); if (n > 1 && path[n - 1] == '/') --n;")
    out.append("  for (const Asset &a : assets) if (strlen(a.path) == n && !strncmp(a.path, path, n)) return &a;")
    out.append("  return nullptr;")
    out.append("}")
    out.append("} // namespace Arena")
    return "\n".join(header)+"\n", "\n".join(out)+"\n", total, len(table)


def export(target):
    """Copies the same files for the Android app (assets/scenarios/...): the app
    serves them from its own virtual origin, so the console opens offline."""
    write_kit()
    count = 0
    for path, src, _ in entries():
        rel = "scenarios/index.html" if path == BASE else "scenarios/public.html" if path == BASE+"/public" else "scenarios/"+path[len(BASE)+1:]
        dst = os.path.join(target, rel)
        os.makedirs(os.path.dirname(dst), exist_ok=True)
        with open(src,'rb') as f:
            data=minify(f.read(),os.path.splitext(src)[1])
        with open(dst,'wb') as f:
            f.write(data)
        count += 1
    print("exported %d files to %s" % (count, target))
    return 0


def main():
    if "--kit" in sys.argv:  # the same ZIP the pult gives out
        Path(sys.argv[sys.argv.index("--kit") + 1]).write_bytes(build_kit(True)[0])
        return 0
    if "--proba" in sys.argv:  # the simulator page with the three sample games inside
        Path(sys.argv[sys.argv.index("--proba") + 1]).write_bytes(build_kit(True)[1])
        return 0
    if "--export" in sys.argv:
        return export(sys.argv[sys.argv.index("--export") + 1])
    header, text, total, count = build()
    if "--check" in sys.argv:
        for path, expected in ((OUT,header),(SOURCE,text)):
            if not os.path.exists(path) or open(path,encoding="utf-8").read()!=expected:
                print("Arena assets are stale: run tools/arena_web_build.py")
                return 1
        print("Arena assets up to date (%d files, %d bytes packed)" % (count, total))
        return 0
    with open(OUT, "w", encoding="utf-8") as f:
        f.write(header)
    with open(SOURCE, "w", encoding="utf-8") as f:
        f.write(text)
    print("wrote %s: %d routes, %d bytes embedded" % (os.path.relpath(OUT, REPO), count, total))
    return 0


if __name__ == "__main__":
    sys.exit(main())

