#!/usr/bin/env bash
# Fetches the native helpers that must travel with the APK.
#
# Usage:
#   bash scripts/fetch-proot.sh [aarch64|arm|x86_64|i686]
#
# Default is aarch64 (the officially released build). The matching Gradle ABI is
# selected with -PlmAbi=arm64-v8a|armeabi-v7a|x86_64|x86 (default arm64-v8a).
#
# Outputs:
#   app/src/main/jniLibs/<abi>/libproot.so            <- proot binary
#   app/src/main/jniLibs/<abi>/libproot-loader.so     <- proot's ELF loader
#   app/src/main/assets/toolchain/lib/libtalloc.so.2
#   app/src/main/assets/toolchain/lib/libandroid-shmem.so
#   app/src/main/assets/toolchain/bin/ttyd            <- static web terminal
set -euo pipefail

ARCH="${1:-${LM_ARCH:-aarch64}}"
case "$ARCH" in
    aarch64) ABI="arm64-v8a";   TTYD_ASSET="ttyd.aarch64" ;;
    arm)     ABI="armeabi-v7a"; TTYD_ASSET="ttyd.arm" ;;
    x86_64)  ABI="x86_64";      TTYD_ASSET="ttyd.x86_64" ;;
    i686)    ABI="x86";         TTYD_ASSET="ttyd.i686" ;;
    *) echo "!! unknown architecture: $ARCH" >&2; exit 2 ;;
esac

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
BASE="https://packages.termux.dev/apt/termux-main"
IDX="$BASE/dists/stable/main/binary-$ARCH/Packages.gz"
TTYD_URL="https://github.com/tsl0922/ttyd/releases/download/1.7.7/$TTYD_ASSET"

# Only the aarch64 asset has a pinned checksum. Other architectures must supply
# the checksum printed by the official release/verified by the contributor.
TTYD_SHA256="${TTYD_SHA256:-}"
if [ "$ARCH" = "aarch64" ] && [ -z "$TTYD_SHA256" ]; then
    TTYD_SHA256="b38acadd89d1d396a0f5649aa52c539edbad07f4bc7348b27b4f4b7219dd4165"
fi

TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

echo "== $ARCH index"
curl -fsSL "$IDX" -o "$TMP/Packages.gz"

url_for() {
  gzip -dc "$TMP/Packages.gz" | awk -v pkg="$1" '
    BEGIN { RS=""; FS="\n" }
    $1 == "Package: " pkg {
      for (i = 1; i <= NF; i++)
        if ($i ~ /^Filename: /) { sub(/^Filename: /, "", $i); print $i; exit }
    }'
}

fetch_deb() { # name -> prints extracted prefix dir
  local pkg="$1" path out
  path="$(url_for "$pkg")"
  [ -n "$path" ] || { echo "!! package not found for $ARCH: $pkg" >&2; exit 1; }
  out="$TMP/$pkg.deb"
  curl -fsSL "$BASE/$path" -o "$out"
  mkdir -p "$TMP/$pkg"
  dpkg-deb -x "$out" "$TMP/$pkg"
  echo "$TMP/$pkg"
}

echo "== proot"
PROOT_DIR="$(fetch_deb proot)"
echo "== libtalloc"
TALLOC_DIR="$(fetch_deb libtalloc)"
echo "== libandroid-shmem"
SHMEM_DIR="$(fetch_deb libandroid-shmem)"

JNI="$ROOT/app/src/main/jniLibs/$ABI"
LIBDIR="$ROOT/app/src/main/assets/toolchain/lib"
BINDIR="$ROOT/app/src/main/assets/toolchain/bin"
mkdir -p "$JNI" "$LIBDIR" "$BINDIR"

cp "$PROOT_DIR/data/data/com.termux/files/usr/bin/proot" "$JNI/libproot.so"
cp "$PROOT_DIR/data/data/com.termux/files/usr/libexec/proot/loader" "$JNI/libproot-loader.so"

TALLOC_SO="$(ls "$TALLOC_DIR"/data/data/com.termux/files/usr/lib/libtalloc.so.2.* | head -1)"
cp "$TALLOC_SO" "$LIBDIR/libtalloc.so.2"
cp "$SHMEM_DIR/data/data/com.termux/files/usr/lib/libandroid-shmem.so" "$LIBDIR/libandroid-shmem.so"

echo "== ttyd ($TTYD_ASSET)"
curl -fsSL "$TTYD_URL" -o "$BINDIR/ttyd"
if [ -n "$TTYD_SHA256" ]; then
    echo "$TTYD_SHA256  $BINDIR/ttyd" | sha256sum -c -
else
    echo "!! no TTYD_SHA256 provided for $ARCH. Computed value:"
    sha256sum "$BINDIR/ttyd"
    echo "!! Re-run with TTYD_SHA256=<verified hash> for a reproducible build."
fi
chmod 755 "$JNI/libproot.so" "$JNI/libproot-loader.so" "$BINDIR/ttyd"
ls -l "$JNI" "$LIBDIR" "$BINDIR"
