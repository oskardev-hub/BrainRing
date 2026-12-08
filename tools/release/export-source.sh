#!/usr/bin/env bash
# Export the tracked build inputs from the exact candidate or release commit.
set -euo pipefail
if [[ $# != 2 ]]; then
  printf 'Usage: %s <commit-or-tag> <new-output.zip>\n' "$0" >&2
  exit 2
fi
root=$(git -C "$(dirname "$0")/../.." rev-parse --show-toplevel)
commit=$(git -C "$root" rev-parse --verify --end-of-options "$1^{commit}")
[[ "$2" == *.zip && ! -e "$2" ]] || { echo 'Choose a new .zip output path' >&2; exit 2; }
out=$(realpath -m -- "$2")
scratch=$(mktemp -- "${out}.XXXXXX")
trap 'rm -f -- "$scratch"' EXIT
# The local OTA server, release artifacts and history are not build inputs.
inputs=(source docs README.md)
for optional in scripts tests tools; do
  if git -C "$root" cat-file -e "$commit:$optional" 2>/dev/null; then inputs+=("$optional"); fi
done
git -C "$root" archive --format=zip --prefix=BrainRing/ --output="$scratch" "$commit" -- "${inputs[@]}"
python3 - "$scratch" "$commit" <<'PY'
import sys, zipfile
with zipfile.ZipFile(sys.argv[1]) as z:
    assert z.testzip() is None
    assert z.comment.decode() == sys.argv[2], 'archive commit does not match'
PY
mv --no-clobber -- "$scratch" "$out"
[[ ! -e "$scratch" ]] || { echo 'Output already exists' >&2; exit 2; }
printf 'Source commit: %s\n' "$commit"
sha256sum -- "$out"
