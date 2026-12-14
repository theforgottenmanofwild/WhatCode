#!/usr/bin/env bash
# Builds the script engine that runs plugins (js-engine/: QuickJS and the bridge to the app) for every architecture
# the app ships for and puts the libraries in js-engine/prebuilt/, each with a .sha256 file, plus a VERSION file. The
# built files are committed, and Gradle packages them as native libraries, so the normal build never needs a C
# compiler; run this only after changing js-engine/.
#
# On Termux the compiler is clang with the ndk-multilib package; anywhere else set ANDROID_NDK_HOME to an NDK.
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
src="$root/js-engine"
out="$src/prebuilt"
version="$(tr -d '[:space:]' < "$src/VERSION")"
api=26

# The name of the architecture as the terminal server's assets spell it, then clang's target.
targets=(
  "aarch64 aarch64-linux-android$api"
  "arm armv7a-linux-androideabi$api"
  "x86_64 x86_64-linux-android$api"
  "i686 i686-linux-android$api"
)

cc=clang
if [[ -n "${ANDROID_NDK_HOME:-}" ]]; then
  cc="$(echo "$ANDROID_NDK_HOME"/toolchains/llvm/prebuilt/*/bin/clang)"
fi
command -v "$cc" > /dev/null || { echo "No C compiler: install clang and ndk-multilib, or set ANDROID_NDK_HOME." >&2; exit 1; }

sources=(
  "$src/core/engine.c"
  "$src/jni/jni.c"
  "$src/quickjs/quickjs.c"
  "$src/quickjs/libregexp.c"
  "$src/quickjs/libunicode.c"
  "$src/quickjs/dtoa.c"
)

mkdir -p "$out"
printf '%s\n' "$version" > "$out/VERSION"

for t in "${targets[@]}"; do
  read -r arch triple <<< "$t"
  dir="$out/$arch"
  mkdir -p "$dir"
  # 16 KB pages (max-page-size) so the library loads on devices that use them; no build id and no paths in the file,
  # so that the same source gives the same bytes.
  "$cc" --target="$triple" -shared -fPIC -O2 -std=gnu11 \
    -fvisibility=hidden -ffunction-sections -fdata-sections \
    -fno-omit-frame-pointer -ffile-prefix-map="$root"=. \
    -D_GNU_SOURCE -DQUICKJS_NG_BUILD -I"$src/quickjs" \
    -Wall -Wno-unused-function -Wno-sign-compare \
    -Wl,--gc-sections -Wl,-z,max-page-size=16384 -Wl,-z,noexecstack -Wl,--build-id=none -Wl,-soname,libwcjs.so -s \
    "${sources[@]}" -lm -o "$dir/libwcjs.so"
  # One line in sha256sum format; the app and the unit test read the first field.
  (cd "$dir" && sha256sum libwcjs.so > libwcjs.so.sha256)
done

echo "Script engine $version:"
for t in "${targets[@]}"; do
  read -r arch _ <<< "$t"
  printf '  %-8s %8s bytes  %s\n' "$arch" "$(wc -c < "$out/$arch/libwcjs.so" | tr -d ' ')" "$(cut -d' ' -f1 "$out/$arch/libwcjs.so.sha256" | cut -c1-12)"
done
