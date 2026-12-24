#!/usr/bin/env bash
# Build the Rust JNI library into app/src/main/jniLibs (arm64-v8a + x86_64).
# CI runs the same command; see .github/workflows/ci.yml.
set -euo pipefail
cd "$(dirname "$0")"
rustup target add aarch64-linux-android x86_64-linux-android
cargo install cargo-ndk --locked || true
cargo ndk -t arm64-v8a -t x86_64 -o ../app/src/main/jniLibs build --release -p multitimer-ffi
echo "Built:"; find ../app/src/main/jniLibs -name '*.so' -print
