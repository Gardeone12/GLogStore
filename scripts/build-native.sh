#!/usr/bin/env sh
set -eu

ROOT=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
STRICT=0
if [ "${1:-}" = "--strict" ]; then
  STRICT=1
  shift
fi
if [ "$#" -ne 0 ]; then
  echo "usage: $0 [--strict]" >&2
  exit 2
fi
TEMP_BASE=${TMPDIR:-/tmp}
WORK_ROOT=$(mktemp -d "$TEMP_BASE/gardelogstore-native.XXXXXXXX")
SOURCE_ROOT="$WORK_ROOT/source"

cleanup() {
  case "$WORK_ROOT" in
    "$TEMP_BASE"/gardelogstore-native.*)
      if [ -d "$WORK_ROOT" ] && [ ! -L "$WORK_ROOT" ]; then
        rm -rf -- "$WORK_ROOT"
      fi
      ;;
    *)
      echo "error: refusing to clean unexpected temporary path: $WORK_ROOT" >&2
      ;;
  esac
}
trap cleanup EXIT HUP INT TERM

mkdir -p "$SOURCE_ROOT"
(
  cd "$ROOT"
  tar --exclude='target' --exclude='build' --exclude='build-check' -cf - native test-vectors
) | (
  cd "$SOURCE_ROOT"
  tar -xf -
)

if command -v cargo >/dev/null 2>&1; then
  MANIFEST="$SOURCE_ROOT/native/rust-core/Cargo.toml"
  export CARGO_TARGET_DIR="$WORK_ROOT/cargo-target"
  cargo fmt --manifest-path "$MANIFEST" --check
  cargo clippy --manifest-path "$MANIFEST" --all-targets --all-features -- -D warnings
  cargo test --manifest-path "$MANIFEST" --all-features
else
  if [ "$STRICT" -eq 1 ]; then
    echo "error: cargo is required in strict mode" >&2
    exit 1
  fi
  echo "warning: cargo is not installed; Rust checks were not run" >&2
fi

if command -v cmake >/dev/null 2>&1; then
  if [ "$(uname -s)" = "Linux" ]; then
    for compiler in gcc clang; do
      if ! command -v "$compiler" >/dev/null 2>&1; then
        if [ "$STRICT" -eq 1 ]; then
          echo "error: $compiler is required for the Linux C API matrix in strict mode" >&2
          exit 1
        fi
        echo "warning: $compiler is not installed; its C API matrix entry was skipped" >&2
        continue
      fi
      source="$SOURCE_ROOT/native/c-api"
      build="$WORK_ROOT/c-api-$compiler"
      cmake -S "$source" -B "$build" -DCMAKE_BUILD_TYPE=Release -DCMAKE_C_COMPILER="$compiler"
      cmake --build "$build" --parallel
      ctest --test-dir "$build" --output-on-failure
    done
  else
    source="$SOURCE_ROOT/native/c-api"
    build="$SOURCE_ROOT/native/c-api/build-check"
    cmake -S "$source" -B "$build" -DCMAKE_BUILD_TYPE=Release
    cmake --build "$build" --config Release
    ctest --test-dir "$build" -C Release --output-on-failure
  fi

  for project in cpp-wrapper cpp-tools; do
    source="$SOURCE_ROOT/native/$project"
    build="$source/build-check"
    cmake -S "$source" -B "$build" -DCMAKE_BUILD_TYPE=Release
    cmake --build "$build" --config Release
    if [ "$project" = "cpp-wrapper" ]; then
      ctest --test-dir "$build" -C Release --output-on-failure
    fi
  done
else
  if [ "$STRICT" -eq 1 ]; then
    echo "error: cmake is required in strict mode" >&2
    exit 1
  fi
  echo "warning: cmake is not installed; C and C++ checks were not run" >&2
fi

echo "Native checks completed successfully."
