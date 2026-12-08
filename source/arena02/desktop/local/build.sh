#!/bin/sh
# Builds Bible Arena Local for Windows and macOS into ./dist (not in Git).
#   sh build.sh
# Needs Go 1.22+ and zip. No certificates, keys or network access at run time.
set -eu
cd "$(dirname "$0")"
VERSION="${VERSION:-1.0.0}"
OUT=dist
rm -rf "$OUT"; mkdir -p "$OUT/win" "$OUT/mac"
go test ./...
flags="-trimpath -ldflags=-s -ldflags=-w"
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
(cd "$OUT/win" && zip -qr "../BibleArenaLocal-Windows-$VERSION.zip" .)
(cd "$OUT/mac" && zip -qry "../BibleArenaLocal-Mac-$VERSION.zip" .)
(cd "$OUT" && sha256sum *.zip > SHA256SUMS.txt)
ls -l "$OUT"/*.zip
