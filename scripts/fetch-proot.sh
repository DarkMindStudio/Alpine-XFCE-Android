#!/usr/bin/env bash
# Fetches proot + its shared libraries (Termux aarch64 debs) and lays them out
# where the Android build expects them:
#   app/src/main/jniLibs/arm64-v8a/libproot.so            <- proot binary (executable)
#   app/src/main/jniLibs/arm64-v8a/libproot-loader.so     <- proot's ELF loader
#   app/src/main/assets/toolchain/lib/libtalloc.so.2
#   app/src/main/assets/toolchain/lib/libandroid-shmem.so
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
BASE="https://packages.termux.dev/apt/termux-main"
IDX="$BASE/dists/stable/main/binary-aarch64/Packages.gz"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

echo "== index"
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
  [ -n "$path" ] || { echo "!! package not found: $pkg" >&2; exit 1; }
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

JNI="$ROOT/app/src/main/jniLibs/arm64-v8a"
LIBDIR="$ROOT/app/src/main/assets/toolchain/lib"
mkdir -p "$JNI" "$LIBDIR"

cp "$PROOT_DIR/data/data/com.termux/files/usr/bin/proot" "$JNI/libproot.so"
cp "$PROOT_DIR/data/data/com.termux/files/usr/libexec/proot/loader" "$JNI/libproot-loader.so"

TALLOC_SO="$(ls "$TALLOC_DIR"/data/data/com.termux/files/usr/lib/libtalloc.so.2.* | head -1)"
cp "$TALLOC_SO" "$LIBDIR/libtalloc.so.2"
cp "$SHMEM_DIR/data/data/com.termux/files/usr/lib/libandroid-shmem.so" "$LIBDIR/libandroid-shmem.so"

chmod 755 "$JNI/libproot.so" "$JNI/libproot-loader.so"
ls -l "$JNI" "$LIBDIR"