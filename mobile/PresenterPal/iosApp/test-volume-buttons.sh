#!/usr/bin/env bash
set -euo pipefail

ios_dir="$(cd "$(dirname "$0")" && pwd)"
test_dir="$(mktemp -d "${TMPDIR:-/tmp}/presenter-volume-tests.XXXXXX")"
trap 'rm -rf "$test_dir"' EXIT

developer_dir="$(xcrun --sdk macosx --show-sdk-platform-path)/Developer"
frameworks="$developer_dir/Library/Frameworks"
xcrun --sdk macosx swiftc -F "$frameworks" -I "$developer_dir/usr/lib" -L "$developer_dir/usr/lib" \
    -Xlinker -rpath -Xlinker "$frameworks" -Xlinker -rpath -Xlinker "$developer_dir/usr/lib" \
    "$ios_dir/iosApp/VolumeButtonTracker.swift" "$ios_dir/tests/main.swift" -o "$test_dir/volume-tests"
"$test_dir/volume-tests"
