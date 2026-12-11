#!/usr/bin/env bash
# Puts the Alpine rootfs where the app can read it as an asset.
#   ROOTFS_FILE=/path/to/alpine-xfce-arm64-rootfs.tar.gz   (local build)
#   ROOTFS_URL=https://github.com/<you>/<repo>/releases/download/v1/alpine-xfce-arm64-rootfs.tar.gz
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
DEST="$ROOT/app/src/main/assets/rootfs.tar.gz"
mkdir -p "$(dirname "$DEST")"

if [ -n "${ROOTFS_FILE:-}" ]; then
  echo "== copying local rootfs: $ROOTFS_FILE"
  cp "$ROOTFS_FILE" "$DEST"
elif [ -n "${ROOTFS_URL:-}" ]; then
  echo "== downloading rootfs: $ROOTFS_URL"
  curl -fL --retry 3 --retry-delay 5 -o "$DEST" "$ROOTFS_URL"
else
  cat >&2 <<'TXT'
!! No rootfs given.
   Either set ROOTFS_URL (repo variable) to a GitHub Release asset URL, or run:
       ROOTFS_FILE=../alpine-xfce-arm64-rootfs.tar.gz bash scripts/fetch-rootfs.sh
TXT
  exit 1
fi

SIZE=$(wc -c < "$DEST")
if [ "$SIZE" -lt 200000000 ]; then
  echo "!! rootfs looks too small ($SIZE bytes) — aborting" >&2
  exit 1
fi
echo "== rootfs in place: $((SIZE / 1024 / 1024)) MB"
sha256sum "$DEST" | awk '{print "   sha256 " $1}'