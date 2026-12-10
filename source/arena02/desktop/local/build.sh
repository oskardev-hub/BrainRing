#!/bin/sh
# Builds Bible Arena Local for Windows and macOS into ./dist (not in Git).
#   sh build.sh
# Needs Go 1.24.7+ and Python 3. No certificates or keys are read by this build.
set -eu
cd "$(dirname "$0")"
VERSION="${VERSION:-1.0.1}"
OUT=dist
rm -rf "$OUT"; mkdir -p "$OUT/win" "$OUT/mac"
go test ./...
# Windows: GUI subsystem, so double-click opens Chrome and no console window appears.
GOOS=windows GOARCH=amd64 CGO_ENABLED=0 go build -trimpath -ldflags "-s -w -H=windowsgui" -o "$OUT/win/BibleArenaLocal.exe" .
cp packaging/ПРОЧИТАЙ-Windows.txt "$OUT/win/"
# macOS: an .app bundle with both architectures and a tiny launcher.
APP="$OUT/mac/Bible Arena Local.app"
mkdir -p "$APP/Contents/MacOS"
for arch in arm64 amd64; do
  GOOS=darwin GOARCH=$arch CGO_ENABLED=0 go build -trimpath -ldflags "-s -w" -o "$APP/Contents/MacOS/bible-arena-local-$arch" .
done
cp packaging/launcher.sh "$APP/Contents/MacOS/bible-arena-local"
chmod 755 "$APP/Contents/MacOS/"*
sed "s/VERSION/$VERSION/g" packaging/Info.plist > "$APP/Contents/Info.plist"
cp packaging/ПРОЧИТАЙ-Mac.txt "$OUT/mac/"
python3 - "$OUT" "$VERSION" <<'PY'
from pathlib import Path
import hashlib, sys, zipfile
root, version = Path(sys.argv[1]), sys.argv[2]
hashes = []
for folder, platform in [('win', 'Windows'), ('mac', 'Mac')]:
    source = root / folder
    target = root / ('BibleArenaLocal-' + platform + '-' + version + '.zip')
    with zipfile.ZipFile(target, 'w', zipfile.ZIP_DEFLATED, compresslevel=9) as archive:
        for path in sorted(source.rglob('*')):
            if path.is_file(): archive.write(path, path.relative_to(source))
    with zipfile.ZipFile(target) as archive:
        assert archive.testzip() is None
        assert any(name.endswith('.txt') for name in archive.namelist()), 'installation notes missing'
        if platform == 'Mac':
            launcher = archive.getinfo('Bible Arena Local.app/Contents/MacOS/bible-arena-local')
            assert (launcher.external_attr >> 16) & 0o111, 'macOS launcher lost executable mode'
    hashes.append(hashlib.sha256(target.read_bytes()).hexdigest() + '  ' + target.name)
(root / 'SHA256SUMS.txt').write_text('\n'.join(hashes) + '\n')
PY
ls -l "$OUT"/*.zip
