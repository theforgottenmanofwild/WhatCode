#!/usr/bin/env bash
# Builds the terminal server (terminal-server/) for every architecture Termux comes in and puts the programs in the
# app's assets, each with a .sha256 file, plus a VERSION file. The built files are committed, so the normal Gradle
# build never needs Go; run this only after changing terminal-server/.
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
src="$root/terminal-server"
out="$root/app/src/main/assets/terminal-server"
version="$(tr -d '[:space:]' < "$src/VERSION")"

# Termux's name for the architecture, then Go's GOARCH (and GOARM).
targets=(
  "aarch64 arm64 -"
  "arm arm 7"
  "x86_64 amd64 -"
  "i686 386 -"
)

mkdir -p "$out"
printf '%s\n' "$version" > "$out/VERSION"

cd "$src"
for t in "${targets[@]}"; do
  read -r arch goarch goarm <<< "$t"
  dir="$out/$arch"
  mkdir -p "$dir"
  env CGO_ENABLED=0 GOOS=linux GOARCH="$goarch" ${goarm:+GOARM=$goarm} \
    go build -trimpath -buildvcs=false -ldflags "-s -w -buildid= -X main.version=$version" -o "$dir/wcterm" .
  # One line in sha256sum format; the app and the unit test read the first field.
  (cd "$dir" && sha256sum wcterm > wcterm.sha256)
done

echo "Terminal server $version:"
for t in "${targets[@]}"; do
  read -r arch _ <<< "$t"
  printf '  %-8s %8s bytes  %s\n' "$arch" "$(wc -c < "$out/$arch/wcterm" | tr -d ' ')" "$(cut -d' ' -f1 "$out/$arch/wcterm.sha256" | cut -c1-12)"
done
