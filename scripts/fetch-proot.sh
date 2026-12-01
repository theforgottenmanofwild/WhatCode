#!/usr/bin/env bash
# Fetches proot (the program that lets the built-in Linux environment run its own programs) and the two libraries it
# needs from the Termux package repository, for every architecture Termux comes in, and puts them in the app's assets,
# with a SHA256SUMS file for each. The fetched files are committed, so the normal Gradle build needs no network; run
# this only to change the pinned versions below.
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
out="$root/app/src/main/assets/proot"
repo="https://packages.termux.dev/apt/termux-main/pool/main"

PROOT_VERSION="5.1.107.102"
TALLOC_VERSION="2.5.0"
SHMEM_VERSION="0.7"

# Termux's name for the architecture.
arches=(aarch64 arm x86_64 i686)

work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT

mkdir -p "$out"
for arch in "${arches[@]}"; do
  dest="$out/$arch"
  rm -rf "$dest"
  mkdir -p "$dest"
  ex="$work/$arch"
  mkdir -p "$ex"
  curl -fsS -o "$work/proot.deb"  "$repo/p/proot/proot_${PROOT_VERSION}_${arch}.deb"
  curl -fsS -o "$work/talloc.deb" "$repo/libt/libtalloc/libtalloc_${TALLOC_VERSION}_${arch}.deb"
  curl -fsS -o "$work/shmem.deb"  "$repo/liba/libandroid-shmem/libandroid-shmem_${SHMEM_VERSION}_${arch}.deb"
  for d in proot talloc shmem; do dpkg-deb -x "$work/$d.deb" "$ex"; done
  usr="$ex/data/data/com.termux/files/usr"
  cp "$usr/bin/proot" "$dest/proot"
  cp "$usr/libexec/proot/loader" "$dest/loader"
  cp "$(readlink -f "$usr/lib/libtalloc.so.2")" "$dest/libtalloc.so"
  cp "$usr/lib/libandroid-shmem.so" "$dest/libandroid-shmem.so"
  chmod 644 "$dest"/*
  (cd "$dest" && sha256sum proot loader libtalloc.so libandroid-shmem.so > SHA256SUMS)
done

cat > "$out/NOTICE" <<EOF
proot $PROOT_VERSION, libtalloc $TALLOC_VERSION and libandroid-shmem $SHMEM_VERSION, built by the Termux project.

proot is free software under the GNU General Public License, version 2 or later.
Source: https://github.com/termux/proot (the packaging: https://github.com/termux/termux-packages).
libtalloc is part of Samba, under the GNU Lesser General Public License, version 3 or later.
Source: https://www.samba.org/ftp/talloc/
libandroid-shmem is under the BSD 3-clause license.
Source: https://github.com/termux/libandroid-shmem

The files are used unchanged, started by the app as separate programs.
EOF
printf '%s\n' "$PROOT_VERSION" > "$out/VERSION"

echo "proot $PROOT_VERSION:"
for arch in "${arches[@]}"; do
  printf '  %-8s %8s bytes\n' "$arch" "$(wc -c < "$out/$arch/proot" | tr -d ' ')"
done
