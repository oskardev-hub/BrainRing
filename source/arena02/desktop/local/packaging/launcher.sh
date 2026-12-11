#!/bin/sh
# Starts the helper built for this Mac (Apple silicon or Intel).
here="$(cd "$(dirname "$0")" && pwd)"
case "$(uname -m)" in
  arm64) exec "$here/bible-arena-local-arm64" "$@" ;;
  *)     exec "$here/bible-arena-local-amd64" "$@" ;;
esac
