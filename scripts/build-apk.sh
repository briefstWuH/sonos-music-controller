#!/usr/bin/env bash
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SIGNING_ENV="${HOME}/.config/sonos-music-controller/signing.env"
ARTIFACT_DIR="${REPO_ROOT}/deployment/artifacts"
TARGET_APK="${ARTIFACT_DIR}/sonos-music-controller.apk"

if [[ -f "$SIGNING_ENV" ]]; then
  set -a
  # shellcheck disable=SC1090
  source "$SIGNING_ENV"
  set +a
fi

cd "${REPO_ROOT}/android"
export ANDROID_HOME="${ANDROID_HOME:-/opt/android-sdk}"
export ANDROID_SDK_ROOT="${ANDROID_SDK_ROOT:-/opt/android-sdk}"

./gradlew --no-daemon testDebugUnitTest assembleRelease

BUILT_APK="${REPO_ROOT}/android/app/build/outputs/apk/release/app-release.apk"
if [[ ! -f "$BUILT_APK" ]]; then
  BUILT_APK="${REPO_ROOT}/android/app/build/outputs/apk/release/app-release-unsigned.apk"
fi
if [[ ! -f "$BUILT_APK" ]]; then
  echo "ERROR: Release APK not found" >&2
  exit 1
fi

mkdir -p "$ARTIFACT_DIR"
cp "$BUILT_APK" "$TARGET_APK"
chmod 644 "$TARGET_APK"

APKSIGNER="${ANDROID_HOME}/build-tools/36.0.0/apksigner"
if [[ -x "$APKSIGNER" ]]; then
  "$APKSIGNER" verify --verbose "$TARGET_APK"
fi

echo "APK ready: $TARGET_APK"
sha256sum "$TARGET_APK"
ls -lh "$TARGET_APK"
