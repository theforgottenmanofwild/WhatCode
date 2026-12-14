#!/usr/bin/env bash
# Builds the tests of the script engine core (js-engine/test/) for this computer and runs them: the time and memory
# limits, that a stopped engine stays stopped, and that a plugin's world holds nothing of the device. No Android needed.
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
src="$root/js-engine"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT

cc="${CC:-clang}"
command -v "$cc" > /dev/null || cc=gcc

"$cc" -O1 -g -std=gnu11 -pthread -D_GNU_SOURCE -DQUICKJS_NG_BUILD -I"$src/quickjs" \
  -Wall -Wextra -Wno-unused-function -Wno-sign-compare -Wno-unused-parameter \
  "$src/test/engine_test.c" "$src/core/engine.c" \
  "$src/quickjs/quickjs.c" "$src/quickjs/libregexp.c" "$src/quickjs/libunicode.c" "$src/quickjs/dtoa.c" \
  -lm -o "$work/engine_test"

"$work/engine_test"
